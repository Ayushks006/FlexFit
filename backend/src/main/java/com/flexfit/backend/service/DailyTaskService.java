package com.flexfit.backend.service;

import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.response.FoodRecommendationDto;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.dto.response.TaskItemDto;
import com.flexfit.backend.dto.response.TodayTasksSummaryDto;
import com.flexfit.backend.entity.DailyMealReplacement;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.DailyMealReplacementRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class DailyTaskService {

    public static final int POINTS_WORKOUT = 20;
    public static final int POINTS_BREAKFAST = 10;
    public static final int POINTS_LUNCH = 15;
    public static final int POINTS_DINNER = 15;
    public static final int POINTS_SNACKS = 5;

    private static final int MAX_WORKOUT_TITLE_LENGTH = 120;
    private static final int MIN_WORKOUT_DURATION_MIN = 1;
    private static final int MAX_WORKOUT_DURATION_MIN = 360;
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
    private final DailyTaskCompletionRepository dailyTaskCompletionRepository;
    private final WorkoutLogRepository workoutLogRepository;
    private final NutritionLogRepository nutritionLogRepository;
    private final UserChallengeRepository userChallengeRepository;
    private final WorkoutService workoutService;
    private final WorkoutRecommendationEngine workoutRecommendationEngine;
    private final NutritionRecommendationEngine nutritionRecommendationEngine;
    private final ChallengeService challengeService;
    private final DailyMealReplacementRepository dailyMealReplacementRepository;
    private final TransactionTemplate transactionTemplate;
    private final Map<String, Object> userTaskLocks = new ConcurrentHashMap<>();

    public DailyTaskService(UserRepository userRepository,
                            FitnessProfileRepository fitnessProfileRepository,
                            DailyTaskCompletionRepository dailyTaskCompletionRepository,
                            WorkoutLogRepository workoutLogRepository,
                            NutritionLogRepository nutritionLogRepository,
                            UserChallengeRepository userChallengeRepository,
                            WorkoutService workoutService,
                            WorkoutRecommendationEngine workoutRecommendationEngine,
                            NutritionRecommendationEngine nutritionRecommendationEngine,
                            ChallengeService challengeService) {
        this(userRepository, fitnessProfileRepository, dailyTaskCompletionRepository, workoutLogRepository,
                nutritionLogRepository, userChallengeRepository, workoutService, workoutRecommendationEngine,
                nutritionRecommendationEngine, challengeService, null, null);
    }

    public DailyTaskService(UserRepository userRepository,
                            FitnessProfileRepository fitnessProfileRepository,
                            DailyTaskCompletionRepository dailyTaskCompletionRepository,
                            WorkoutLogRepository workoutLogRepository,
                            NutritionLogRepository nutritionLogRepository,
                            UserChallengeRepository userChallengeRepository,
                            WorkoutService workoutService,
                            WorkoutRecommendationEngine workoutRecommendationEngine,
                            NutritionRecommendationEngine nutritionRecommendationEngine,
                            ChallengeService challengeService,
                            DailyMealReplacementRepository dailyMealReplacementRepository) {
        this(userRepository, fitnessProfileRepository, dailyTaskCompletionRepository, workoutLogRepository,
                nutritionLogRepository, userChallengeRepository, workoutService, workoutRecommendationEngine,
                nutritionRecommendationEngine, challengeService, dailyMealReplacementRepository, null);
    }

    @Autowired
    public DailyTaskService(UserRepository userRepository,
                            FitnessProfileRepository fitnessProfileRepository,
                            DailyTaskCompletionRepository dailyTaskCompletionRepository,
                            WorkoutLogRepository workoutLogRepository,
                            NutritionLogRepository nutritionLogRepository,
                            UserChallengeRepository userChallengeRepository,
                            WorkoutService workoutService,
                            WorkoutRecommendationEngine workoutRecommendationEngine,
                            NutritionRecommendationEngine nutritionRecommendationEngine,
                            ChallengeService challengeService,
                            DailyMealReplacementRepository dailyMealReplacementRepository,
                            PlatformTransactionManager transactionManager) {
        this.userRepository = userRepository;
        this.fitnessProfileRepository = fitnessProfileRepository;
        this.dailyTaskCompletionRepository = dailyTaskCompletionRepository;
        this.workoutLogRepository = workoutLogRepository;
        this.nutritionLogRepository = nutritionLogRepository;
        this.userChallengeRepository = userChallengeRepository;
        this.workoutService = workoutService;
        this.workoutRecommendationEngine = workoutRecommendationEngine;
        this.nutritionRecommendationEngine = nutritionRecommendationEngine;
        this.challengeService = challengeService;
        this.dailyMealReplacementRepository = dailyMealReplacementRepository;
        this.transactionTemplate = transactionManager != null ? new TransactionTemplate(transactionManager) : null;
    }

    public static int getPointsForMealType(String mealType) {
        if (mealType == null) return 10;
        return switch (mealType.trim().toLowerCase(Locale.ROOT)) {
            case "breakfast" -> POINTS_BREAKFAST;
            case "lunch" -> POINTS_LUNCH;
            case "dinner" -> POINTS_DINNER;
            case "snacks", "snack" -> POINTS_SNACKS;
            default -> 10;
        };
    }

    public static String normalizeMealType(String mealType) {
        if (mealType == null) return "Breakfast";
        String lower = mealType.trim().toLowerCase(Locale.ROOT);
        if (lower.contains("break")) return "Breakfast";
        if (lower.contains("lunch")) return "Lunch";
        if (lower.contains("dinner")) return "Dinner";
        if (lower.contains("snack")) return "Snacks";
        return "Breakfast";
    }

    public static String normalizeVerificationMethod(String method) {
        if (method == null || method.isBlank()) {
            return "Self-reported";
        }
        String lower = method.trim().toLowerCase(Locale.ROOT);
        if (lower.equals("ai-verified") || lower.equals("ai_verified")
                || lower.equals("ai-camera") || lower.equals("ai-assisted")
                || lower.equals("client-assisted (ai camera)") || lower.equals("ai")) {
            return "Client-assisted (AI Camera)";
        }
        if (lower.equals("device-assisted") || lower.equals("device_assisted") || lower.equals("device")) {
            return "Device-assisted";
        }
        return "Self-reported";
    }

    private String resolveStrictMealType(String mealType) {
        if (mealType == null || mealType.isBlank()) {
            throw new InvalidRequestException("Meal type is required (Breakfast, Lunch, Dinner, Snacks).");
        }
        return switch (mealType.trim().toLowerCase(Locale.ROOT)) {
            case "breakfast" -> "Breakfast";
            case "lunch" -> "Lunch";
            case "dinner" -> "Dinner";
            case "snacks", "snack" -> "Snacks";
            default -> throw new InvalidRequestException("Meal type must be Breakfast, Lunch, Dinner, or Snacks.");
        };
    }

    private String resolveValidWorkoutType(String workoutType) {
        String canonical = SUPPORTED_WORKOUT_TYPES.get(workoutType.trim().toLowerCase(Locale.ROOT));
        if (canonical == null) {
            throw new InvalidRequestException("Unsupported workout category: " + workoutType);
        }
        return canonical;
    }

    public TaskCompletionResultDto completeRecommendedWorkout(String username, String title,
                                                              String workoutType, Integer durationMin,
                                                              Integer caloriesBurned) {
        return completeRecommendedWorkout(username, title, workoutType, durationMin, caloriesBurned, null, null);
    }

    public TaskCompletionResultDto completeRecommendedWorkout(String username, String title,
                                                              String workoutType, Integer durationMin,
                                                              Integer caloriesBurned, String verificationMethod,
                                                              String verificationSummary) {
        Object lock = userTaskLocks.computeIfAbsent(username, k -> new Object());
        synchronized (lock) {
            if (transactionTemplate != null) {
                return transactionTemplate.execute(status -> doCompleteRecommendedWorkout(
                        username, title, workoutType, durationMin, caloriesBurned, verificationMethod, verificationSummary));
            }
            return doCompleteRecommendedWorkout(
                    username, title, workoutType, durationMin, caloriesBurned, verificationMethod, verificationSummary);
        }
    }

    private TaskCompletionResultDto doCompleteRecommendedWorkout(String username, String title,
                                                                 String workoutType, Integer durationMin,
                                                                 Integer caloriesBurned, String verificationMethod,
                                                                 String verificationSummary) {
        User user = findUser(username);
        LocalDate today = LocalDate.now();

        // 1. Duplicate check (Idempotent)
        Optional<DailyTaskCompletion> existing = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateAndTaskType(user.getId(), today, "WORKOUT");
        if (existing.isPresent()) {
            return new TaskCompletionResultDto(
                    "WORKOUT",
                    existing.get().getTaskTitle(),
                    0,
                    true,
                    "Today's recommended workout is already marked as completed. Duplicate points prevented.",
                    getPointsEarnedToday(user.getId(), today),
                    getTotalPointsForUser(user.getId())
            );
        }

        // 2. Validate & resolve workout parameters
        if (durationMin != null && (durationMin < MIN_WORKOUT_DURATION_MIN || durationMin > MAX_WORKOUT_DURATION_MIN)) {
            throw new InvalidRequestException("Workout duration must be between 1 and 360 minutes.");
        }

        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        String finalTitle = title != null && !title.isBlank() ? title.trim() : null;
        if (finalTitle != null && finalTitle.length() > MAX_WORKOUT_TITLE_LENGTH) {
            throw new InvalidRequestException("Workout title must not exceed 120 characters.");
        }

        String finalType = workoutType != null && !workoutType.isBlank()
                ? resolveValidWorkoutType(workoutType)
                : null;
        int finalDuration = durationMin != null ? durationMin : 45;

        if (finalTitle == null || finalType == null) {
            List<RecommendedWorkoutDto> recs = workoutService.getRecommendationsForUser(username);
            if (!recs.isEmpty()) {
                RecommendedWorkoutDto primary = recs.get(0);
                if (finalTitle == null) finalTitle = primary.getName();
                if (finalType == null) finalType = primary.getCategory();
                if (durationMin == null) finalDuration = primary.getEstimatedDurationMin();
            } else {
                if (finalTitle == null) finalTitle = "Daily Training Circuit";
                if (finalType == null) finalType = "Full Body";
            }
        }

        // 3. Always calculate calories server-side (never trust client-submitted caloriesBurned)
        int finalCalories = workoutRecommendationEngine.estimateCalories(
                finalType,
                finalDuration,
                profile != null ? profile.getCurrentWeightKg() : BigDecimal.valueOf(70));

        // 4. Record workout in workout_logs
        String notes;
        if (verificationMethod != null && !verificationMethod.isBlank()) {
            String normalizedVerification = normalizeVerificationMethod(verificationMethod);
            String cleanSummary = verificationSummary != null && !verificationSummary.isBlank()
                    ? verificationSummary.trim().replaceAll("[\\r\\n]+", " ")
                    : null;
            if (cleanSummary != null && cleanSummary.length() > 300) {
                cleanSummary = cleanSummary.substring(0, 300);
            }
            notes = "Completed via Active Workout • Verification: " + normalizedVerification
                    + (cleanSummary != null ? " • " + cleanSummary : "");
        } else {
            notes = "Completed via One-Click Daily Task (+20 pts awarded)";
        }

        WorkoutLog log = new WorkoutLog();
        log.setUser(user);
        log.setTitle(finalTitle);
        log.setWorkoutType(finalType);
        log.setDurationMin(finalDuration);
        log.setCaloriesBurned(finalCalories);
        log.setCompletedAt(LocalDateTime.now());
        log.setNotes(notes);
        WorkoutLog savedLog = workoutLogRepository.save(log);

        // 5. Record task completion and award points
        DailyTaskCompletion completion = new DailyTaskCompletion(
                user, today, "WORKOUT", finalTitle, POINTS_WORKOUT, savedLog.getId());
        dailyTaskCompletionRepository.save(completion);

        // 6. Sync challenge progress
        challengeService.syncProgressForUser(user.getId());

        long pointsToday = getPointsEarnedToday(user.getId(), today);
        long totalPoints = getTotalPointsForUser(user.getId());

        return new TaskCompletionResultDto(
                "WORKOUT",
                finalTitle,
                POINTS_WORKOUT,
                false,
                "Workout completed successfully! +" + POINTS_WORKOUT + " points awarded.",
                pointsToday,
                totalPoints
        );
    }

    public TaskCompletionResultDto completeRecommendedMeal(String username, MealCompletionRequest request) {
        Object lock = userTaskLocks.computeIfAbsent(username, k -> new Object());
        synchronized (lock) {
            if (transactionTemplate != null) {
                return transactionTemplate.execute(status -> doCompleteRecommendedMeal(username, request));
            }
            return doCompleteRecommendedMeal(username, request);
        }
    }

    private TaskCompletionResultDto doCompleteRecommendedMeal(String username, MealCompletionRequest request) {
        if (request == null) {
            throw new InvalidRequestException("Meal completion request is required.");
        }
        User user = findUser(username);
        LocalDate today = LocalDate.now();

        if (request.getConfirmed() == null || !request.getConfirmed()) {
            throw new InvalidRequestException("Confirmation required: please confirm that you actually consumed this meal.");
        }

        if (request.getCalories() == null || request.getCalories() < 0 || request.getCalories() > 5000) {
            throw new InvalidRequestException("Calories must be between 0 and 5000.");
        }
        validateNonNegativeMacro(request.getProteinG(), "Protein", 500);
        validateNonNegativeMacro(request.getCarbsG(), "Carbohydrates", 1000);
        validateNonNegativeMacro(request.getFatsG(), "Fats", 500);

        String normType = resolveStrictMealType(request.getMealType());
        int points = getPointsForMealType(normType);

        // 1. Duplicate check (Idempotent)
        Optional<DailyTaskCompletion> existing = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateAndTaskType(user.getId(), today, normType.toUpperCase());
        if (existing.isPresent()) {
            return new TaskCompletionResultDto(
                    normType,
                    existing.get().getTaskTitle(),
                    0,
                    true,
                    normType + " has already been recorded for today's tasks. Duplicate points prevented.",
                    getPointsEarnedToday(user.getId(), today),
                    getTotalPointsForUser(user.getId())
            );
        }

        // 2. Resolve meal name, calories, and macros server-side from replacement or planned slot
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        FoodRecommendationDto resolvedMeal = resolveServerMealForSlot(user.getId(), profile, normType, today);

        String serverMealName = resolvedMeal != null ? resolvedMeal.getName() : getDefaultMealName(normType);
        if (serverMealName.length() > 120) {
            serverMealName = serverMealName.substring(0, 120);
        }
        int serverCalories = resolvedMeal != null ? resolvedMeal.getApproxCalories() : getDefaultCalories(normType);
        BigDecimal serverProtein = BigDecimal.valueOf(resolvedMeal != null ? resolvedMeal.getApproxProteinG() : 15)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal serverCarbs = BigDecimal.valueOf(resolvedMeal != null ? resolvedMeal.getApproxCarbsG() : 40)
                .setScale(2, RoundingMode.HALF_UP);
        BigDecimal serverFats = BigDecimal.valueOf(resolvedMeal != null ? resolvedMeal.getApproxFatsG() : 10)
                .setScale(2, RoundingMode.HALF_UP);

        // 3. Record meal in nutrition_logs
        NutritionLog log = new NutritionLog();
        log.setUser(user);
        log.setMealName(serverMealName);
        log.setMealType(normType);
        log.setCalories(serverCalories);
        log.setProteinG(serverProtein);
        log.setCarbsG(serverCarbs);
        log.setFatsG(serverFats);
        log.setLoggedDate(today);
        NutritionLog savedLog = nutritionLogRepository.save(log);

        // 4. Record task completion and award points
        DailyTaskCompletion completion = new DailyTaskCompletion(
                user, today, normType.toUpperCase(), serverMealName, points, savedLog.getId());
        dailyTaskCompletionRepository.save(completion);

        // 5. Sync challenges
        challengeService.syncProgressForUser(user.getId());

        long pointsToday = getPointsEarnedToday(user.getId(), today);
        long totalPoints = getTotalPointsForUser(user.getId());

        return new TaskCompletionResultDto(
                normType,
                serverMealName,
                points,
                false,
                normType + " logged successfully! +" + points + " points awarded.",
                pointsToday,
                totalPoints
        );
    }

    private void validateNonNegativeMacro(BigDecimal value, String label, int maxGrams) {
        if (value == null) {
            return;
        }
        if (value.compareTo(BigDecimal.ZERO) < 0 || value.compareTo(BigDecimal.valueOf(maxGrams)) > 0) {
            throw new InvalidRequestException(label + " must be between 0 and " + maxGrams + " grams.");
        }
    }

    private FoodRecommendationDto resolveServerMealForSlot(Long userId, FitnessProfile profile, String slot, LocalDate date) {
        if (dailyMealReplacementRepository != null) {
            Optional<DailyMealReplacement> override = dailyMealReplacementRepository
                    .findByUserIdAndReplacementDateAndMealSlot(userId, date, slot.toUpperCase(Locale.ROOT));
            if (override.isPresent()) {
                return toFoodDto(override.get());
            }
        }
        List<FoodRecommendationDto> foodRecs = nutritionRecommendationEngine.recommendFoods(profile, 2000, BigDecimal.valueOf(50));
        return selectFoodForSlot(foodRecs, slot, profile);
    }

    @Transactional(readOnly = true)
    public TodayTasksSummaryDto getTodayTasksSummary(String username) {
        User user = findUser(username);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        return getTodayTasksSummary(user, profile);
    }

    @Transactional(readOnly = true)
    public TodayTasksSummaryDto getTodayTasksSummary(User user, FitnessProfile profile) {
        LocalDate today = LocalDate.now();

        List<DailyTaskCompletion> completions = dailyTaskCompletionRepository.findByUserIdAndTaskDate(user.getId(), today);
        Map<String, DailyTaskCompletion> completionMap = completions.stream()
                .collect(Collectors.toMap(c -> c.getTaskType().toUpperCase(Locale.ROOT), c -> c, (a, b) -> a));

        TodayTasksSummaryDto summary = new TodayTasksSummaryDto();

        // 1. Recommended Workout Task
        List<RecommendedWorkoutDto> recs = workoutRecommendationEngine.recommend(profile);
        RecommendedWorkoutDto primaryWorkout = !recs.isEmpty() ? recs.get(0) : null;
        DailyTaskCompletion workoutDone = completionMap.get("WORKOUT");

        String workoutTitle = workoutDone != null
                ? workoutDone.getTaskTitle()
                : (primaryWorkout != null ? primaryWorkout.getName() : "Daily Functional Workout");
        String workoutCategory = primaryWorkout != null
                ? primaryWorkout.getCategory() + " • " + primaryWorkout.getEstimatedDurationMin() + " min"
                : "Full Body • 45 min";
        int workoutCalories = primaryWorkout != null ? primaryWorkout.getApproximateCalories() : 250;

        TaskItemDto workoutItem = new TaskItemDto(
                "WORKOUT",
                workoutTitle,
                workoutCategory,
                primaryWorkout != null ? primaryWorkout.getDescription() : "Complete your daily training session to build your habit.",
                workoutCalories,
                POINTS_WORKOUT,
                workoutDone != null,
                workoutDone != null ? workoutDone.getPointsAwarded() : 0,
                workoutDone != null ? workoutDone.getCompletedAt() : null
        );
        summary.setWorkoutTask(workoutItem);

        // 2. Recommended Meals for Breakfast, Lunch, Dinner, Snacks
        List<FoodRecommendationDto> foodRecs = nutritionRecommendationEngine.recommendFoods(profile, 2000, BigDecimal.valueOf(50));

        List<DailyMealReplacement> replacements = dailyMealReplacementRepository != null
                ? dailyMealReplacementRepository.findByUserIdAndReplacementDate(user.getId(), today)
                : List.of();
        Map<String, FoodRecommendationDto> replacementMap = replacements.stream()
                .collect(Collectors.toMap(
                        r -> r.getMealSlot().toUpperCase(Locale.ROOT),
                        this::toFoodDto,
                        (a, b) -> a));

        List<TaskItemDto> mealTasks = new ArrayList<>();
        List<String> mealSlots = List.of("Breakfast", "Lunch", "Dinner", "Snacks");

        for (String slot : mealSlots) {
            DailyTaskCompletion mealDone = completionMap.get(slot.toUpperCase(Locale.ROOT));
            FoodRecommendationDto overriddenFood = replacementMap.get(slot.toUpperCase(Locale.ROOT));
            FoodRecommendationDto defaultFood = overriddenFood != null
                    ? overriddenFood
                    : selectFoodForSlot(foodRecs, slot, profile);
            int slotPoints = getPointsForMealType(slot);

            String foodName = mealDone != null
                    ? mealDone.getTaskTitle()
                    : (defaultFood != null ? defaultFood.getName() : getDefaultMealName(slot));
            int calories = defaultFood != null ? defaultFood.getApproxCalories() : getDefaultCalories(slot);
            int proteinG = defaultFood != null ? defaultFood.getApproxProteinG() : 15;
            int carbsG = defaultFood != null ? defaultFood.getApproxCarbsG() : 40;
            int fatsG = defaultFood != null ? defaultFood.getApproxFatsG() : 10;
            String macroDetails = defaultFood != null
                    ? "P: " + proteinG + "g | C: " + carbsG + "g | F: " + fatsG + "g"
                    : "Balanced meal option";

            TaskItemDto mealItem = new TaskItemDto(
                    slot.toUpperCase(Locale.ROOT),
                    foodName,
                    slot,
                    macroDetails,
                    calories,
                    slotPoints,
                    mealDone != null,
                    mealDone != null ? mealDone.getPointsAwarded() : 0,
                    mealDone != null ? mealDone.getCompletedAt() : null
            );
            mealItem.setProteinG(proteinG);
            mealItem.setCarbsG(carbsG);
            mealItem.setFatsG(fatsG);
            mealTasks.add(mealItem);
        }

        summary.setMealTasks(mealTasks);

        List<TaskItemDto> allTasks = new ArrayList<>();
        allTasks.add(workoutItem);
        allTasks.addAll(mealTasks);
        summary.setAllTasks(allTasks);

        long pointsEarnedToday = completions.stream().mapToLong(DailyTaskCompletion::getPointsAwarded).sum();
        summary.setPointsEarnedToday(pointsEarnedToday);

        int completedCount = (int) allTasks.stream().filter(TaskItemDto::isCompleted).count();
        summary.setCompletedTasksCount(completedCount);
        summary.setTotalTasksCount(5);
        summary.setTotalPossiblePointsToday(POINTS_WORKOUT + POINTS_BREAKFAST + POINTS_LUNCH + POINTS_DINNER + POINTS_SNACKS);
        summary.setProgressPercent((int) Math.round((completedCount * 100.0) / 5.0));

        return summary;
    }

    public long getPointsEarnedToday(Long userId, LocalDate date) {
        return dailyTaskCompletionRepository.sumPointsByUserIdAndTaskDate(userId, date);
    }

    public long getTotalPointsForUser(Long userId) {
        long challengePoints = userChallengeRepository.sumCompletedPointsByUserId(userId);
        long taskPoints = dailyTaskCompletionRepository.sumPointsByUserId(userId);
        return challengePoints + taskPoints;
    }

    public boolean isWorkoutCompletedToday(Long userId) {
        return dailyTaskCompletionRepository.existsByUserIdAndTaskDateAndTaskType(userId, LocalDate.now(), "WORKOUT");
    }

    public boolean isMealCompletedToday(Long userId, String mealType) {
        String norm = normalizeMealType(mealType).toUpperCase(Locale.ROOT);
        return dailyTaskCompletionRepository.existsByUserIdAndTaskDateAndTaskType(userId, LocalDate.now(), norm);
    }

    @Transactional(readOnly = true)
    public List<FoodRecommendationDto> getMealAlternatives(String username, String mealType, LocalDate date) {
        User user = findUser(username);
        LocalDate targetDate = date != null ? date : LocalDate.now();
        String normSlot = normalizeMealType(mealType);
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);

        RemainingNutrition remaining = computeRemainingNutrition(user.getId(), profile, targetDate);
        String currentMealName = resolveCurrentSlotMealName(username, user.getId(), profile, normSlot, targetDate);

        return nutritionRecommendationEngine.recommendAlternativesForSlot(
                profile, normSlot, remaining.calories(), remaining.proteinG(), currentMealName);
    }

    public FoodRecommendationDto replaceRecommendedMeal(String username, String mealType, String newMealName, LocalDate date) {
        Object lock = userTaskLocks.computeIfAbsent(username, k -> new Object());
        synchronized (lock) {
            if (transactionTemplate != null) {
                return transactionTemplate.execute(status -> doReplaceRecommendedMeal(username, mealType, newMealName, date));
            }
            return doReplaceRecommendedMeal(username, mealType, newMealName, date);
        }
    }

    private FoodRecommendationDto doReplaceRecommendedMeal(String username, String mealType, String newMealName, LocalDate date) {
        User user = findUser(username);
        LocalDate targetDate = date != null ? date : LocalDate.now();
        String normSlot = normalizeMealType(mealType);

        if (dailyTaskCompletionRepository.existsByUserIdAndTaskDateAndTaskType(
                user.getId(), targetDate, normSlot.toUpperCase(Locale.ROOT))) {
            throw new InvalidRequestException(normSlot + " has already been completed for this date and cannot be replaced.");
        }

        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        FoodRecommendationDto eligible = nutritionRecommendationEngine.findEligibleFoodByName(profile, newMealName);
        if (eligible == null) {
            throw new InvalidRequestException("Selected meal alternative is not eligible for your dietary profile or restrictions.");
        }

        // Persist replacement in daily_meal_replacements without creating nutrition logs or awarding points
        if (dailyMealReplacementRepository != null) {
            String slotKey = normSlot.toUpperCase(Locale.ROOT);
            DailyMealReplacement entity = dailyMealReplacementRepository
                    .findByUserIdAndReplacementDateAndMealSlot(user.getId(), targetDate, slotKey)
                    .orElseGet(DailyMealReplacement::new);
            entity.setUser(user);
            entity.setReplacementDate(targetDate);
            entity.setMealSlot(slotKey);
            entity.setMealName(eligible.getName());
            entity.setCategory(eligible.getCategory());
            entity.setServingSize(eligible.getServingSize());
            entity.setCalories(eligible.getApproxCalories());
            entity.setProteinG(eligible.getApproxProteinG());
            entity.setCarbsG(eligible.getApproxCarbsG());
            entity.setFatsG(eligible.getApproxFatsG());
            entity.setReason(eligible.getReason());
            dailyMealReplacementRepository.save(entity);
        }
        return eligible;
    }

    private record RemainingNutrition(int calories, BigDecimal proteinG) {}

    private RemainingNutrition computeRemainingNutrition(Long userId, FitnessProfile profile, LocalDate targetDate) {
        LocalDateTime weekAgo = LocalDate.now().minusDays(6).atStartOfDay();
        LocalDateTime nowEnd = LocalDate.now().plusDays(1).atStartOfDay().minusNanos(1);
        long recentWorkouts = workoutLogRepository.countByUserIdAndCompletedAtBetween(userId, weekAgo, nowEnd);
        var target = nutritionRecommendationEngine.calculateTargets(profile, recentWorkouts);

        if (!target.isCalculable()) {
            return new RemainingNutrition(500, BigDecimal.valueOf(40));
        }

        List<NutritionLog> dayLogs = nutritionLogRepository
                .findByUserIdAndLoggedDateOrderByCreatedAtDesc(userId, targetDate);
        int consumedCal = dayLogs.stream().mapToInt(NutritionLog::getCalories).sum();
        BigDecimal consumedPro = dayLogs.stream()
                .map(NutritionLog::getProteinG)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        int remCal = Math.max(0, target.getTargetCalories() - consumedCal);
        BigDecimal remPro = BigDecimal.valueOf(target.getProteinTargetG()).subtract(consumedPro).max(BigDecimal.ZERO);
        return new RemainingNutrition(remCal, remPro);
    }

    private String resolveCurrentSlotMealName(String username, Long userId, FitnessProfile profile, String slot, LocalDate date) {
        if (dailyMealReplacementRepository != null) {
            Optional<DailyMealReplacement> override = dailyMealReplacementRepository
                    .findByUserIdAndReplacementDateAndMealSlot(userId, date, normalizeMealType(slot).toUpperCase(Locale.ROOT));
            if (override.isPresent()) {
                return override.get().getMealName();
            }
        }
        List<FoodRecommendationDto> recs = nutritionRecommendationEngine.recommendFoods(profile, 2000, BigDecimal.valueOf(50));
        FoodRecommendationDto slotFood = selectFoodForSlot(recs, slot, profile);
        return slotFood != null ? slotFood.getName() : null;
    }

    private FoodRecommendationDto toFoodDto(DailyMealReplacement entity) {
        return new FoodRecommendationDto(
                entity.getMealName(),
                entity.getCategory(),
                entity.getMealSlot(),
                entity.getServingSize(),
                entity.getCalories(),
                entity.getProteinG(),
                entity.getCarbsG(),
                entity.getFatsG(),
                entity.getReason()
        );
    }

    private FoodRecommendationDto selectFoodForSlot(List<FoodRecommendationDto> recs, String slot, FitnessProfile profile) {
        if (recs != null) {
            for (FoodRecommendationDto f : recs) {
                if (f.getMealSlot() != null && f.getMealSlot().toLowerCase(Locale.ROOT).contains(slot.toLowerCase(Locale.ROOT))) {
                    return f;
                }
            }
        }
        List<FoodRecommendationDto> slotAlternatives = nutritionRecommendationEngine
                .recommendAlternativesForSlot(profile, slot, 500, BigDecimal.valueOf(30), null);
        if (slotAlternatives != null && !slotAlternatives.isEmpty()) {
            return slotAlternatives.get(0);
        }
        boolean isVeg = profile != null && profile.getDietPreference() != null
                && profile.getDietPreference().equalsIgnoreCase("Vegetarian");

        return switch (slot) {
            case "Breakfast" -> isVeg
                    ? new FoodRecommendationDto("Low-Fat Milk & Rolled Oats", "Vegetarian", "Breakfast", "250ml milk + 45g oats", 285, 14, 42, 6, "High-fiber breakfast")
                    : new FoodRecommendationDto("Boiled Eggs & Whole-Grain Toast", "Non-Vegetarian", "Breakfast", "3 whole eggs + 1 slice", 310, 21, 16, 17, "High-protein breakfast");
            case "Lunch" -> isVeg
                    ? new FoodRecommendationDto("Grilled Paneer & Herb Bowl", "Vegetarian", "Lunch", "150g paneer", 360, 24, 8, 26, "Nutrient-dense lunch")
                    : new FoodRecommendationDto("Grilled Chicken Breast & Veggies", "Non-Vegetarian", "Lunch", "160g chicken breast", 290, 38, 10, 9, "Lean protein lunch");
            case "Dinner" -> isVeg
                    ? new FoodRecommendationDto("Moong Dal & Brown Rice", "Vegetarian", "Dinner", "1 bowl (300g)", 340, 15, 58, 4, "Complete plant protein dinner")
                    : new FoodRecommendationDto("Baked Fish Fillet & Quinoa", "Non-Vegetarian", "Dinner", "150g fish + 100g quinoa", 340, 32, 24, 12, "Omega-3 rich dinner");
            case "Snacks" -> new FoodRecommendationDto("Sprouted Moong & Veg Chaat", "Vegetarian", "Snacks", "1 bowl (180g)", 195, 13, 30, 2, "Low-calorie recovery snack");
            default -> null;
        };
    }

    private String getDefaultMealName(String slot) {
        return switch (slot) {
            case "Breakfast" -> "Balanced Morning Breakfast";
            case "Lunch" -> "Nutrient-Dense Lunch";
            case "Dinner" -> "Recovery & Macro Dinner";
            case "Snacks" -> "Healthy Energizing Snack";
            default -> "Scheduled Meal";
        };
    }

    private int getDefaultCalories(String slot) {
        return switch (slot) {
            case "Breakfast" -> 350;
            case "Lunch" -> 550;
            case "Dinner" -> 500;
            case "Snacks" -> 200;
            default -> 400;
        };
    }

    private User findUser(String username) {
        return userRepository.findByUsername(username)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + username));
    }
}
