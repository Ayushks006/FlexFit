package com.flexfit.backend.service;

import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.response.FoodRecommendationDto;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.dto.response.TaskItemDto;
import com.flexfit.backend.dto.response.TodayTasksSummaryDto;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.exception.ResourceNotFoundException;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class DailyTaskService {

    public static final int POINTS_WORKOUT = 20;
    public static final int POINTS_BREAKFAST = 10;
    public static final int POINTS_LUNCH = 15;
    public static final int POINTS_DINNER = 15;
    public static final int POINTS_SNACKS = 5;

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

    @Transactional
    public TaskCompletionResultDto completeRecommendedWorkout(String username, String title,
                                                              String workoutType, Integer durationMin,
                                                              Integer caloriesBurned) {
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

        // 2. Resolve workout parameters from recommendations if not provided
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        String finalTitle = title != null && !title.isBlank() ? title.trim() : null;
        String finalType = workoutType != null && !workoutType.isBlank() ? workoutType.trim() : null;
        int finalDuration = durationMin != null && durationMin > 0 ? durationMin : 45;

        if (finalTitle == null || finalType == null) {
            List<RecommendedWorkoutDto> recs = workoutService.getRecommendationsForUser(username);
            if (!recs.isEmpty()) {
                RecommendedWorkoutDto primary = recs.get(0);
                if (finalTitle == null) finalTitle = primary.getName();
                if (finalType == null) finalType = primary.getCategory();
                if (durationMin == null || durationMin <= 0) finalDuration = primary.getEstimatedDurationMin();
            } else {
                if (finalTitle == null) finalTitle = "Daily Training Circuit";
                if (finalType == null) finalType = "Full Body";
            }
        }

        // 3. Calculate calories using existing logic
        int finalCalories = caloriesBurned != null && caloriesBurned > 0
                ? caloriesBurned
                : workoutRecommendationEngine.estimateCalories(
                        finalType,
                        finalDuration,
                        profile != null ? profile.getCurrentWeightKg() : BigDecimal.valueOf(70));

        // 4. Record workout in workout_logs
        WorkoutLog log = new WorkoutLog();
        log.setUser(user);
        log.setTitle(finalTitle);
        log.setWorkoutType(finalType);
        log.setDurationMin(finalDuration);
        log.setCaloriesBurned(finalCalories);
        log.setCompletedAt(LocalDateTime.now());
        log.setNotes("Completed via One-Click Daily Task (+20 pts awarded)");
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

    @Transactional
    public TaskCompletionResultDto completeRecommendedMeal(String username, MealCompletionRequest request) {
        User user = findUser(username);
        LocalDate today = LocalDate.now();

        if (request.getConfirmed() == null || !request.getConfirmed()) {
            throw new InvalidRequestException("Confirmation required: please confirm that you actually consumed this meal.");
        }

        String normType = normalizeMealType(request.getMealType());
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

        // 2. Record meal in nutrition_logs
        NutritionLog log = new NutritionLog();
        log.setUser(user);
        log.setMealName(request.getMealName().trim());
        log.setMealType(normType);
        log.setCalories(request.getCalories() != null ? request.getCalories() : 0);
        log.setProteinG(request.getProteinG() != null ? request.getProteinG().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        log.setCarbsG(request.getCarbsG() != null ? request.getCarbsG().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        log.setFatsG(request.getFatsG() != null ? request.getFatsG().setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO);
        log.setLoggedDate(today);
        NutritionLog savedLog = nutritionLogRepository.save(log);

        // 3. Record task completion and award points
        DailyTaskCompletion completion = new DailyTaskCompletion(
                user, today, normType.toUpperCase(), request.getMealName().trim(), points, savedLog.getId());
        dailyTaskCompletionRepository.save(completion);

        // 4. Sync challenges
        challengeService.syncProgressForUser(user.getId());

        long pointsToday = getPointsEarnedToday(user.getId(), today);
        long totalPoints = getTotalPointsForUser(user.getId());

        return new TaskCompletionResultDto(
                normType,
                request.getMealName().trim(),
                points,
                false,
                normType + " logged successfully! +" + points + " points awarded.",
                pointsToday,
                totalPoints
        );
    }

    @Transactional(readOnly = true)
    public TodayTasksSummaryDto getTodayTasksSummary(String username) {
        User user = findUser(username);
        LocalDate today = LocalDate.now();

        List<DailyTaskCompletion> completions = dailyTaskCompletionRepository.findByUserIdAndTaskDate(user.getId(), today);
        Map<String, DailyTaskCompletion> completionMap = completions.stream()
                .collect(Collectors.toMap(c -> c.getTaskType().toUpperCase(Locale.ROOT), c -> c, (a, b) -> a));

        TodayTasksSummaryDto summary = new TodayTasksSummaryDto();

        // 1. Recommended Workout Task
        List<RecommendedWorkoutDto> recs = workoutService.getRecommendationsForUser(username);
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
        FitnessProfile profile = fitnessProfileRepository.findByUserId(user.getId()).orElse(null);
        List<FoodRecommendationDto> foodRecs = nutritionRecommendationEngine.recommendFoods(profile, 2000, BigDecimal.valueOf(50));

        List<TaskItemDto> mealTasks = new ArrayList<>();
        List<String> mealSlots = List.of("Breakfast", "Lunch", "Dinner", "Snacks");

        for (String slot : mealSlots) {
            DailyTaskCompletion mealDone = completionMap.get(slot.toUpperCase(Locale.ROOT));
            FoodRecommendationDto defaultFood = selectFoodForSlot(foodRecs, slot, profile);
            int slotPoints = getPointsForMealType(slot);

            String foodName = mealDone != null
                    ? mealDone.getTaskTitle()
                    : (defaultFood != null ? defaultFood.getName() : getDefaultMealName(slot));
            int calories = defaultFood != null ? defaultFood.getApproxCalories() : getDefaultCalories(slot);
            String macroDetails = defaultFood != null
                    ? "P: " + defaultFood.getApproxProteinG() + "g | C: " + defaultFood.getApproxCarbsG() + "g | F: " + defaultFood.getApproxFatsG() + "g"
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

    private FoodRecommendationDto selectFoodForSlot(List<FoodRecommendationDto> recs, String slot, FitnessProfile profile) {
        if (recs != null) {
            for (FoodRecommendationDto f : recs) {
                if (f.getMealSlot() != null && f.getMealSlot().toLowerCase(Locale.ROOT).contains(slot.toLowerCase(Locale.ROOT))) {
                    return f;
                }
            }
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
