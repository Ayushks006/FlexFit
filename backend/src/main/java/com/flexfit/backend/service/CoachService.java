package com.flexfit.backend.service;

import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.dto.response.BonusTaskDto;
import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.dto.response.CoachOverviewDto.WeeklyProgressDto;
import com.flexfit.backend.dto.response.MlCoachInsightsResponse;
import com.flexfit.backend.dto.response.NutritionTargetDto;
import com.flexfit.backend.entity.DailyBonusTask;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.DailyBonusTaskRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.service.CoachRecommendationEngine.BonusTaskSpec;
import com.flexfit.backend.service.CoachRecommendationEngine.CoachPlan;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinates personalized AI Fitness Coach overview generation and
 * zero-point intelligent bonus task tracking.
 *
 * Bonus tasks are strictly isolated in daily_bonus_tasks and never award points
 * or modify daily_task_completions, workout_logs, nutrition_logs, or leaderboard scores.
 */
@Service
public class CoachService {

    private static final Logger log = LoggerFactory.getLogger(CoachService.class);
    public static final String SOURCE_JAVA_WITH_ML = "JAVA_DETERMINISTIC_WITH_ML_ENRICHMENT";

    private final UserRepository userRepository;
    private final FitnessProfileRepository fitnessProfileRepository;
    private final WorkoutLogRepository workoutLogRepository;
    private final NutritionLogRepository nutritionLogRepository;
    private final DailyTaskCompletionRepository dailyTaskCompletionRepository;
    private final DailyBonusTaskRepository dailyBonusTaskRepository;
    private final CoachRecommendationEngine coachRecommendationEngine;
    private final MlCoachClient mlCoachClient;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, Object> userCoachLocks = new ConcurrentHashMap<>();

    public CoachService(UserRepository userRepository,
                        FitnessProfileRepository fitnessProfileRepository,
                        WorkoutLogRepository workoutLogRepository,
                        NutritionLogRepository nutritionLogRepository,
                        DailyTaskCompletionRepository dailyTaskCompletionRepository,
                        DailyBonusTaskRepository dailyBonusTaskRepository,
                        CoachRecommendationEngine coachRecommendationEngine) {
        this(userRepository, fitnessProfileRepository, workoutLogRepository, nutritionLogRepository,
                dailyTaskCompletionRepository, dailyBonusTaskRepository, coachRecommendationEngine, null, null);
    }

    public CoachService(UserRepository userRepository,
                        FitnessProfileRepository fitnessProfileRepository,
                        WorkoutLogRepository workoutLogRepository,
                        NutritionLogRepository nutritionLogRepository,
                        DailyTaskCompletionRepository dailyTaskCompletionRepository,
                        DailyBonusTaskRepository dailyBonusTaskRepository,
                        CoachRecommendationEngine coachRecommendationEngine,
                        MlCoachClient mlCoachClient) {
        this(userRepository, fitnessProfileRepository, workoutLogRepository, nutritionLogRepository,
                dailyTaskCompletionRepository, dailyBonusTaskRepository, coachRecommendationEngine, mlCoachClient, null);
    }

    @Autowired
    public CoachService(UserRepository userRepository,
                        FitnessProfileRepository fitnessProfileRepository,
                        WorkoutLogRepository workoutLogRepository,
                        NutritionLogRepository nutritionLogRepository,
                        DailyTaskCompletionRepository dailyTaskCompletionRepository,
                        DailyBonusTaskRepository dailyBonusTaskRepository,
                        CoachRecommendationEngine coachRecommendationEngine,
                        MlCoachClient mlCoachClient,
                        PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.fitnessProfileRepository = fitnessProfileRepository;
        this.workoutLogRepository = workoutLogRepository;
        this.nutritionLogRepository = nutritionLogRepository;
        this.dailyTaskCompletionRepository = dailyTaskCompletionRepository;
        this.dailyBonusTaskRepository = dailyBonusTaskRepository;
        this.coachRecommendationEngine = coachRecommendationEngine;
        this.mlCoachClient = mlCoachClient;
        this.transactionTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    }

    private record DeterministicCoachState(CoachOverviewDto overview, FitnessProfile profile, NutritionTargetDto targets) {
    }

    public CoachOverviewDto getDailyCoachOverview(String username) {
        return getDailyCoachOverview(username, LocalDate.now());
    }

    public CoachOverviewDto getDailyCoachOverview(String username, LocalDate date) {
        LocalDate targetDate = date != null ? date : LocalDate.now();

        Object lock = userCoachLocks.computeIfAbsent(username, k -> new Object());
        DeterministicCoachState state;
        synchronized (lock) {
            state = transactionTemplate != null
                    ? transactionTemplate.execute(status -> loadAndPersistDeterministicState(username, targetDate))
                    : loadAndPersistDeterministicState(username, targetDate);
        }

        if (state == null) {
            throw new ResourceNotFoundException("Unable to generate coach overview for user: " + username);
        }

        // External ML HTTP call runs strictly outside any database transaction/connection
        applyOptionalMlEnrichment(state.overview(), state.profile(), state.targets());
        return state.overview();
    }

    private DeterministicCoachState loadAndPersistDeterministicState(String username, LocalDate targetDate) {
        User user = findUser(username);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);

        LocalDateTime workoutsStart = targetDate.minusDays(13).atStartOfDay();
        LocalDateTime workoutsEnd = targetDate.plusDays(1).atStartOfDay().minusNanos(1);
        List<WorkoutLog> workouts14d = workoutLogRepository
                .findByUserIdAndCompletedAtBetweenOrderByCompletedAtDesc(user.getId(), workoutsStart, workoutsEnd);

        LocalDate weekStart = targetDate.minusDays(6);
        List<NutritionLog> nutrition7d = nutritionLogRepository
                .findByUserIdAndLoggedDateBetweenOrderByLoggedDateDescCreatedAtDesc(user.getId(), weekStart, targetDate);

        List<DailyTaskCompletion> tasks7d = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateBetween(user.getId(), weekStart, targetDate);

        CoachPlan plan = coachRecommendationEngine.generatePlan(
                profile, workouts14d, nutrition7d, tasks7d, targetDate);

        List<DailyBonusTask> persistedTasks = ensureBonusTasksPersisted(
                user, targetDate, plan.bonusTaskSpecs());

        CoachOverviewDto overview = plan.overview();
        overview.setBonusTasks(persistedTasks.stream().map(this::mapBonusTaskToDto).toList());
        return new DeterministicCoachState(overview, profile, plan.targets());
    }

    private void applyOptionalMlEnrichment(CoachOverviewDto overview,
                                           FitnessProfile profile,
                                           NutritionTargetDto targets) {
        if (mlCoachClient == null) {
            overview.setMlEnrichmentAvailable(false);
            overview.setMlStatusMessage("AI coach enrichment is not configured; showing deterministic Java guidance.");
            return;
        }

        try {
            MlCoachInsightsRequest request = buildAnonymizedMlRequest(profile, overview.getWeeklyProgress(), targets);
            MlCoachResult result = mlCoachClient.fetchCoachInsights(request);
            if (result != null && result.available() && result.response() != null) {
                MlCoachInsightsResponse ml = result.response();
                overview.setMlEnrichmentAvailable(true);
                overview.setMlModelName(ml.getModelName());
                overview.setMlStatusMessage("AI coach enrichment active");
                overview.setMlInsights(ml.getInsights());
                overview.setMlRecommendations(ml.getRecommendations());
                overview.setRecommendationSource(SOURCE_JAVA_WITH_ML);
            } else {
                overview.setMlEnrichmentAvailable(false);
                overview.setMlModelName(null);
                overview.setMlInsights(List.of());
                overview.setMlRecommendations(List.of());
                overview.setMlStatusMessage(result != null && result.message() != null
                        ? result.message()
                        : "AI coach enrichment is unavailable; showing deterministic Java guidance.");
            }
        } catch (RuntimeException ex) {
            log.warn("Unexpected error during optional ML coach enrichment ({}): {}",
                    ex.getClass().getSimpleName(), ex.getMessage());
            overview.setMlEnrichmentAvailable(false);
            overview.setMlModelName(null);
            overview.setMlInsights(List.of());
            overview.setMlRecommendations(List.of());
            overview.setMlStatusMessage("AI coach enrichment is unavailable; showing deterministic Java guidance.");
        }
    }

    MlCoachInsightsRequest buildAnonymizedMlRequest(FitnessProfile profile,
                                                     WeeklyProgressDto weekly,
                                                     NutritionTargetDto targets) {
        MlCoachInsightsRequest req = new MlCoachInsightsRequest();
        if (profile != null) {
            req.setFitnessGoal(profile.getFitnessGoal());
            req.setExperienceLevel(profile.getExperienceLevel());
            req.setWorkoutLocation(profile.getWorkoutLocation());
            req.setDietPreference(profile.getDietPreference());
            req.setAgeBracket(toAgeBracket(profile.getAge()));
            req.setPreferredWorkoutDurationMin(profile.getPreferredWorkoutDurationMin());
            req.setLimitations(parseLimitations(profile.getInjuriesLimitations()));
        }

        if (weekly != null) {
            req.setWorkoutsCompleted7d(weekly.getWorkoutsCompleted());
            req.setActiveWorkoutMinutes7d(weekly.getActiveWorkoutMinutes());
            req.setCaloriesBurned7d(weekly.getCaloriesBurned());
            req.setConsecutiveActiveDays(weekly.getConsecutiveActiveDays());
            req.setDaysWithNutritionLogs7d(weekly.getDaysWithNutritionLogs());
            req.setAverageDailyCalories(weekly.getAverageDailyCalories());
            req.setAverageDailyProteinG(weekly.getAverageDailyProteinG() != null
                    ? weekly.getAverageDailyProteinG().doubleValue()
                    : null);
            req.setCoreTasksCompleted7d(weekly.getCoreTasksCompletedThisWeek());
        }

        if (targets != null && targets.isCalculable()) {
            req.setTargetCalories(targets.getTargetCalories());
            req.setTargetProteinG((double) targets.getProteinTargetG());
        }
        return req;
    }

    private String toAgeBracket(Integer age) {
        if (age == null) {
            return null;
        }
        if (age < 18) {
            return "under_18";
        }
        if (age <= 29) {
            return "18-29";
        }
        if (age <= 44) {
            return "30-44";
        }
        if (age <= 59) {
            return "45-59";
        }
        return "60+";
    }

    private List<String> parseLimitations(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        return Arrays.stream(raw.split("[,;]"))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .map(s -> s.length() > 60 ? s.substring(0, 60) : s)
                .limit(10)
                .toList();
    }

    @Transactional
    public BonusTaskDto completeBonusTask(String username, Long bonusTaskId) {
        User user = findUser(username);
        DailyBonusTask task = dailyBonusTaskRepository.findByIdAndUserId(bonusTaskId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Bonus task not found"));

        if (!task.isCompleted()) {
            task.setCompleted(true);
            task.setCompletedAt(LocalDateTime.now());
            task = dailyBonusTaskRepository.save(task);
        }

        return mapBonusTaskToDto(task);
    }

    private List<DailyBonusTask> ensureBonusTasksPersisted(User user, LocalDate date, List<BonusTaskSpec> specs) {
        List<DailyBonusTask> existing = dailyBonusTaskRepository.findByUserIdAndTaskDateOrderByIdAsc(user.getId(), date);
        Map<String, DailyBonusTask> byKey = new LinkedHashMap<>();
        for (DailyBonusTask task : existing) {
            byKey.put(task.getTaskKey(), task);
        }

        List<DailyBonusTask> result = new ArrayList<>(existing);
        for (BonusTaskSpec spec : specs) {
            if (!byKey.containsKey(spec.taskKey())) {
                DailyBonusTask created = new DailyBonusTask(
                        user, date, spec.taskKey(), spec.title(), spec.category(), spec.rationale());
                DailyBonusTask saved = dailyBonusTaskRepository.save(created);
                byKey.put(saved.getTaskKey(), saved);
                result.add(saved);
            }
        }
        return result;
    }

    private BonusTaskDto mapBonusTaskToDto(DailyBonusTask task) {
        return new BonusTaskDto(
                task.getId(),
                task.getTaskKey(),
                task.getTitle(),
                task.getCategory(),
                task.getRationale(),
                task.isCompleted(),
                task.getCompletedAt()
        );
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
    }
}
