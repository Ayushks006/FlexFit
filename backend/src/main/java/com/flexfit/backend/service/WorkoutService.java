package com.flexfit.backend.service;

import com.flexfit.backend.dto.request.WorkoutLogRequest;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.dto.response.WeeklyDayActivityDto;
import com.flexfit.backend.dto.response.WorkoutLogDto;
import com.flexfit.backend.dto.response.WorkoutSummaryDto;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

@Service
public class WorkoutService {

    private static final int MAX_CALORIES_PER_MIN = 25;
    private static final Map<String, String> SUPPORTED_WORKOUT_TYPES = Map.of(
            "strength", "Strength",
            "cardio", "Cardio",
            "hiit & conditioning", "HIIT & Conditioning",
            "hiit", "HIIT",
            "full body", "Full Body",
            "mobility", "Mobility",
            "flexibility", "Flexibility",
            "core", "Core"
    );

    private final UserRepository userRepository;
    private final FitnessProfileRepository fitnessProfileRepository;
    private final WorkoutLogRepository workoutLogRepository;
    private final WorkoutRecommendationEngine recommendationEngine;
    private final ChallengeService challengeService;
    private final DailyTaskCompletionRepository dailyTaskCompletionRepository;

    public WorkoutService(UserRepository userRepository,
                          FitnessProfileRepository fitnessProfileRepository,
                          WorkoutLogRepository workoutLogRepository,
                          WorkoutRecommendationEngine recommendationEngine) {
        this(userRepository, fitnessProfileRepository, workoutLogRepository, recommendationEngine, null, null);
    }

    public WorkoutService(UserRepository userRepository,
                          FitnessProfileRepository fitnessProfileRepository,
                          WorkoutLogRepository workoutLogRepository,
                          WorkoutRecommendationEngine recommendationEngine,
                          ChallengeService challengeService) {
        this(userRepository, fitnessProfileRepository, workoutLogRepository, recommendationEngine, challengeService, null);
    }

    @Autowired
    public WorkoutService(UserRepository userRepository,
                          FitnessProfileRepository fitnessProfileRepository,
                          WorkoutLogRepository workoutLogRepository,
                          WorkoutRecommendationEngine recommendationEngine,
                          ChallengeService challengeService,
                          DailyTaskCompletionRepository dailyTaskCompletionRepository) {
        this.userRepository = userRepository;
        this.fitnessProfileRepository = fitnessProfileRepository;
        this.workoutLogRepository = workoutLogRepository;
        this.recommendationEngine = recommendationEngine;
        this.challengeService = challengeService;
        this.dailyTaskCompletionRepository = dailyTaskCompletionRepository;
    }

    public record WorkoutOverview(WorkoutSummaryDto summary, List<WorkoutLogDto> history) {
    }

    @Transactional(readOnly = true)
    public List<RecommendedWorkoutDto> getRecommendationsForUser(String username) {
        User user = findUser(username);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        return recommendationEngine.recommend(profile);
    }

    @Transactional
    public WorkoutLogDto logWorkout(String username, WorkoutLogRequest request) {
        User user = findUser(username);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);

        if (request.getDurationMin() == null || request.getDurationMin() < 1 || request.getDurationMin() > 360) {
            throw new InvalidRequestException("Workout duration must be between 1 and 360 minutes.");
        }
        String canonicalType = resolveValidWorkoutType(request.getWorkoutType());

        int calories;
        if (request.getCaloriesBurned() != null) {
            int maxAllowedForDuration = Math.min(5000, request.getDurationMin() * MAX_CALORIES_PER_MIN);
            if (request.getCaloriesBurned() < 0 || request.getCaloriesBurned() > maxAllowedForDuration) {
                throw new InvalidRequestException(
                        "Calories burned must be between 0 and " + maxAllowedForDuration + " for a " + request.getDurationMin() + "-minute workout.");
            }
            calories = request.getCaloriesBurned();
        } else {
            calories = recommendationEngine.estimateCalories(
                    canonicalType,
                    request.getDurationMin(),
                    profile != null ? profile.getCurrentWeightKg() : BigDecimal.valueOf(70));
        }

        WorkoutLog log = new WorkoutLog();
        log.setUser(user);
        log.setTitle(request.getTitle().trim());
        log.setWorkoutType(canonicalType);
        log.setDurationMin(request.getDurationMin());
        log.setCaloriesBurned(calories);
        log.setCompletedAt(LocalDateTime.now());
        log.setNotes(request.getNotes() != null && !request.getNotes().isBlank() ? request.getNotes().trim() : null);

        WorkoutLog saved = workoutLogRepository.save(log);
        if (challengeService != null) {
            challengeService.syncProgressForUser(user.getId());
        }
        return mapToDto(saved);
    }

    private String resolveValidWorkoutType(String workoutType) {
        if (workoutType == null || workoutType.isBlank()) {
            throw new InvalidRequestException("Workout category is required.");
        }
        String canonical = SUPPORTED_WORKOUT_TYPES.get(workoutType.trim().toLowerCase(Locale.ROOT));
        if (canonical == null) {
            throw new InvalidRequestException("Unsupported workout category: " + workoutType);
        }
        return canonical;
    }

    @Transactional
    public void deleteWorkout(String username, Long workoutId) {
        User user = findUser(username);
        WorkoutLog log = workoutLogRepository.findByIdAndUserId(workoutId, user.getId())
                .orElseThrow(() -> new ResourceNotFoundException("Workout log not found"));

        // Clear dangling reference_id while preserving awarded points and uk_user_date_task
        if (dailyTaskCompletionRepository != null) {
            List<DailyTaskCompletion> refs = dailyTaskCompletionRepository
                    .findByUserIdAndTaskTypeAndReferenceId(user.getId(), "WORKOUT", workoutId);
            for (DailyTaskCompletion completion : refs) {
                completion.setReferenceId(null);
            }
            if (!refs.isEmpty()) {
                dailyTaskCompletionRepository.saveAll(refs);
            }
        }

        workoutLogRepository.delete(log);
    }

    @Transactional(readOnly = true)
    public List<WorkoutLogDto> getWorkoutHistory(String username) {
        User user = findUser(username);
        return workoutLogRepository.findByUserIdOrderByCompletedAtDesc(user.getId())
                .stream()
                .map(this::mapToDto)
                .toList();
    }

    @Transactional(readOnly = true)
    public WorkoutOverview getWorkoutOverview(String username) {
        User user = findUser(username);
        List<WorkoutLog> allLogs = workoutLogRepository.findByUserIdOrderByCompletedAtDesc(user.getId());
        WorkoutSummaryDto summary = buildSummaryFromLogs(allLogs);
        List<WorkoutLogDto> history = allLogs.stream().map(this::mapToDto).toList();
        return new WorkoutOverview(summary, history);
    }

    @Transactional(readOnly = true)
    public WorkoutSummaryDto getWorkoutSummary(String username) {
        User user = findUser(username);
        return getWorkoutSummary(user);
    }

    @Transactional(readOnly = true)
    public WorkoutSummaryDto getWorkoutSummary(User user) {
        List<WorkoutLog> allLogs = workoutLogRepository.findByUserIdOrderByCompletedAtDesc(user.getId());
        return buildSummaryFromLogs(allLogs);
    }

    private WorkoutSummaryDto buildSummaryFromLogs(List<WorkoutLog> allLogs) {
        LocalDate today = LocalDate.now();
        LocalDate startOfWeek = today.minusDays(6);
        LocalDateTime weekStartDateTime = startOfWeek.atStartOfDay();
        LocalDateTime weekEndDateTime = today.plusDays(1).atStartOfDay().minusNanos(1);

        List<WorkoutLog> weeklyLogs = allLogs.stream()
                .filter(w -> w.getCompletedAt() != null
                        && !w.getCompletedAt().isBefore(weekStartDateTime)
                        && !w.getCompletedAt().isAfter(weekEndDateTime))
                .toList();

        int totalDuration = allLogs.stream().mapToInt(WorkoutLog::getDurationMin).sum();
        int totalCalories = allLogs.stream().mapToInt(WorkoutLog::getCaloriesBurned).sum();
        int weeklyDuration = weeklyLogs.stream().mapToInt(WorkoutLog::getDurationMin).sum();
        int weeklyCalories = weeklyLogs.stream().mapToInt(WorkoutLog::getCaloriesBurned).sum();

        Map<LocalDate, List<WorkoutLog>> byDate = weeklyLogs.stream()
                .collect(Collectors.groupingBy(w -> w.getCompletedAt().toLocalDate()));

        int maxMinutes = byDate.values().stream()
                .mapToInt(list -> list.stream().mapToInt(WorkoutLog::getDurationMin).sum())
                .max()
                .orElse(0);

        List<WeeklyDayActivityDto> weeklyActivity = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            LocalDate day = startOfWeek.plusDays(i);
            List<WorkoutLog> dayLogs = byDate.getOrDefault(day, List.of());
            int dayMinutes = dayLogs.stream().mapToInt(WorkoutLog::getDurationMin).sum();
            int dayCalories = dayLogs.stream().mapToInt(WorkoutLog::getCaloriesBurned).sum();
            int heightPercent = (maxMinutes > 0 && dayMinutes > 0)
                    ? Math.max(12, (int) Math.round((dayMinutes * 100.0) / maxMinutes))
                    : 0;

            DayOfWeek dow = day.getDayOfWeek();
            String label = dow.getDisplayName(TextStyle.SHORT, Locale.ENGLISH);
            weeklyActivity.add(new WeeklyDayActivityDto(label, day, dayLogs.size(), dayMinutes, dayCalories, heightPercent));
        }

        WorkoutSummaryDto summary = new WorkoutSummaryDto();
        summary.setTotalWorkouts(allLogs.size());
        summary.setWeeklyWorkouts(weeklyLogs.size());
        summary.setWeeklyDurationMin(weeklyDuration);
        summary.setTotalDurationMin(totalDuration);
        summary.setWeeklyCaloriesBurned(weeklyCalories);
        summary.setTotalCaloriesBurned(totalCalories);
        summary.setWeeklyFrequencyPerWeek(weeklyLogs.size());
        summary.setWeeklyActivity(weeklyActivity);
        return summary;
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
    }

    private WorkoutLogDto mapToDto(WorkoutLog log) {
        return new WorkoutLogDto(
                log.getId(),
                log.getTitle(),
                log.getWorkoutType(),
                log.getDurationMin(),
                log.getCaloriesBurned(),
                log.getCompletedAt(),
                log.getNotes()
        );
    }
}
