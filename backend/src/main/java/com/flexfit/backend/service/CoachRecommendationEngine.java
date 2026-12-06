package com.flexfit.backend.service;

import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.dto.response.CoachOverviewDto.DataAvailabilityDto;
import com.flexfit.backend.dto.response.CoachOverviewDto.WeeklyProgressDto;
import com.flexfit.backend.dto.response.FoodRecommendationDto;
import com.flexfit.backend.dto.response.NutritionTargetDto;
import com.flexfit.backend.dto.response.RecommendedWorkoutDto;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.WorkoutLog;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic Java coaching engine that synthesizes FitnessProfile,
 * recent workout/nutrition/task history, and existing recommendation engines
 * into daily insights, recovery guidance, weekly progress, and 0-point bonus tasks.
 */
@Component
public class CoachRecommendationEngine {

    public static final String SOURCE_JAVA_DETERMINISTIC = "JAVA_DETERMINISTIC";
    private static final String DISCLAIMER =
            "Coaching insights and recovery suggestions are general wellness guidance based on your logged activity, not medical advice.";

    private final WorkoutRecommendationEngine workoutRecommendationEngine;
    private final NutritionRecommendationEngine nutritionRecommendationEngine;

    public CoachRecommendationEngine(WorkoutRecommendationEngine workoutRecommendationEngine,
                                       NutritionRecommendationEngine nutritionRecommendationEngine) {
        this.workoutRecommendationEngine = workoutRecommendationEngine;
        this.nutritionRecommendationEngine = nutritionRecommendationEngine;
    }

    public record BonusTaskSpec(String taskKey, String title, String category, String rationale) {
    }

    public record CoachPlan(CoachOverviewDto overview, List<BonusTaskSpec> bonusTaskSpecs, NutritionTargetDto targets) {
        public CoachPlan(CoachOverviewDto overview, List<BonusTaskSpec> bonusTaskSpecs) {
            this(overview, bonusTaskSpecs, null);
        }
    }

    public CoachPlan generatePlan(FitnessProfile profile,
                                  List<WorkoutLog> recentWorkouts14d,
                                  List<NutritionLog> recentNutrition7d,
                                  List<DailyTaskCompletion> recentTasks7d,
                                  LocalDate today) {
        LocalDate effectiveToday = today != null ? today : LocalDate.now();
        LocalDate weekStart = effectiveToday.minusDays(6);

        List<WorkoutLog> safeWorkouts14d = recentWorkouts14d != null ? recentWorkouts14d : List.of();
        List<NutritionLog> safeNutrition7d = recentNutrition7d != null ? recentNutrition7d : List.of();
        List<DailyTaskCompletion> safeTasks7d = recentTasks7d != null ? recentTasks7d : List.of();

        List<WorkoutLog> weeklyWorkouts = safeWorkouts14d.stream()
                .filter(w -> w.getCompletedAt() != null
                        && !w.getCompletedAt().toLocalDate().isBefore(weekStart)
                        && !w.getCompletedAt().toLocalDate().isAfter(effectiveToday))
                .toList();

        List<NutritionLog> weeklyNutrition = safeNutrition7d.stream()
                .filter(n -> n.getLoggedDate() != null
                        && !n.getLoggedDate().isBefore(weekStart)
                        && !n.getLoggedDate().isAfter(effectiveToday))
                .toList();

        WeeklyProgressDto weekly = buildWeeklyProgress(
                safeWorkouts14d, weeklyWorkouts, weeklyNutrition, safeTasks7d, effectiveToday);

        NutritionTargetDto targets = nutritionRecommendationEngine.calculateTargets(profile, weekly.getWorkoutsCompleted());
        DataAvailabilityDto availability = buildDataAvailability(profile, targets, weekly, safeTasks7d);

        CoachOverviewDto overview = new CoachOverviewDto();
        overview.setGeneratedDate(effectiveToday);
        overview.setRecommendationSource(SOURCE_JAVA_DETERMINISTIC);
        overview.setDisclaimer(DISCLAIMER);
        overview.setWeeklyProgress(weekly);
        overview.setDataAvailability(availability);
        overview.setDailyInsights(buildDailyInsights(profile, weekly, targets));
        overview.setRecoverySuggestions(buildRecoverySuggestions(profile, weekly));
        overview.setWorkoutRecommendations(buildWorkoutRecommendations(profile, weekly));
        overview.setNutritionRecommendations(buildNutritionRecommendations(profile, weekly, targets));

        List<BonusTaskSpec> bonusTasks = buildBonusTasks(profile, weekly, targets);
        return new CoachPlan(overview, bonusTasks, targets);
    }

    private WeeklyProgressDto buildWeeklyProgress(List<WorkoutLog> workouts14d,
                                                  List<WorkoutLog> weeklyWorkouts,
                                                  List<NutritionLog> weeklyNutrition,
                                                  List<DailyTaskCompletion> weeklyTasks,
                                                  LocalDate today) {
        WeeklyProgressDto dto = new WeeklyProgressDto();
        dto.setWorkoutsCompleted(weeklyWorkouts.size());
        dto.setActiveWorkoutMinutes(weeklyWorkouts.stream()
                .mapToInt(w -> w.getDurationMin() != null ? w.getDurationMin() : 0)
                .sum());
        dto.setCaloriesBurned(weeklyWorkouts.stream()
                .mapToInt(w -> w.getCaloriesBurned() != null ? w.getCaloriesBurned() : 0)
                .sum());
        dto.setHasWorkoutHistory(!weeklyWorkouts.isEmpty());
        dto.setConsecutiveActiveDays(calculateConsecutiveActiveDays(workouts14d, today));

        Set<LocalDate> loggedDays = new HashSet<>();
        int totalCalories = 0;
        BigDecimal totalProtein = BigDecimal.ZERO;
        for (NutritionLog log : weeklyNutrition) {
            if (log.getLoggedDate() != null) {
                loggedDays.add(log.getLoggedDate());
            }
            if (log.getCalories() != null) {
                totalCalories += log.getCalories();
            }
            if (log.getProteinG() != null) {
                totalProtein = totalProtein.add(log.getProteinG());
            }
        }

        int daysWithLogs = loggedDays.size();
        dto.setDaysWithNutritionLogs(daysWithLogs);
        dto.setHasNutritionHistory(daysWithLogs > 0);
        if (daysWithLogs > 0) {
            dto.setAverageDailyCalories((int) Math.round(totalCalories / (double) daysWithLogs));
            dto.setAverageDailyProteinG(totalProtein.divide(BigDecimal.valueOf(daysWithLogs), 1, RoundingMode.HALF_UP));
        } else {
            dto.setAverageDailyCalories(null);
            dto.setAverageDailyProteinG(null);
        }

        dto.setCoreTasksCompletedThisWeek(weeklyTasks.size());
        return dto;
    }

    int calculateConsecutiveActiveDays(List<WorkoutLog> workouts14d, LocalDate today) {
        Set<LocalDate> activeDates = new HashSet<>();
        for (WorkoutLog log : workouts14d) {
            if (log.getCompletedAt() != null) {
                activeDates.add(log.getCompletedAt().toLocalDate());
            }
        }
        LocalDate cursor = activeDates.contains(today) ? today : today.minusDays(1);
        if (!activeDates.contains(cursor)) {
            return 0;
        }
        int streak = 0;
        while (activeDates.contains(cursor)) {
            streak++;
            cursor = cursor.minusDays(1);
        }
        return streak;
    }

    private DataAvailabilityDto buildDataAvailability(FitnessProfile profile,
                                                      NutritionTargetDto targets,
                                                      WeeklyProgressDto weekly,
                                                      List<DailyTaskCompletion> tasks7d) {
        DataAvailabilityDto dto = new DataAvailabilityDto();
        dto.setProfileComplete(profile != null && targets.isCalculable());
        dto.setHasWorkoutHistory(weekly.isHasWorkoutHistory());
        dto.setHasNutritionHistory(weekly.isHasNutritionHistory());
        dto.setHasTaskHistory(!tasks7d.isEmpty());
        dto.setHasInjuriesRecorded(profile != null
                && profile.getInjuriesLimitations() != null
                && !profile.getInjuriesLimitations().isBlank());

        List<String> notes = new ArrayList<>();
        if (!dto.isProfileComplete()) {
            notes.add("Complete your fitness profile for more accurate calorie, macro, and training targets.");
        }
        if (!dto.isHasWorkoutHistory()) {
            notes.add("No workouts logged in the past 7 days yet.");
        }
        if (!dto.isHasNutritionHistory()) {
            notes.add("No meals logged in the past 7 days; nutrition averages will appear once you log meals.");
        }
        dto.setNotes(notes);
        return dto;
    }

    private List<String> buildDailyInsights(FitnessProfile profile,
                                            WeeklyProgressDto weekly,
                                            NutritionTargetDto targets) {
        List<String> insights = new ArrayList<>();

        if (weekly.getWorkoutsCompleted() >= 4) {
            insights.add("Strong consistency: you completed " + weekly.getWorkoutsCompleted()
                    + " workouts (" + weekly.getActiveWorkoutMinutes() + " min) over the last 7 days.");
        } else if (weekly.getWorkoutsCompleted() >= 1) {
            insights.add("Good momentum: " + weekly.getWorkoutsCompleted() + " workout(s) and "
                    + weekly.getActiveWorkoutMinutes() + " active minutes logged this week.");
        } else {
            insights.add("Start small today: even a 15-20 minute session builds your weekly workout rhythm.");
        }

        if (weekly.isHasNutritionHistory() && weekly.getAverageDailyCalories() != null) {
            if (targets.isCalculable()) {
                int diff = weekly.getAverageDailyCalories() - targets.getTargetCalories();
                if (Math.abs(diff) <= 180) {
                    insights.add("Your 7-day average intake (" + weekly.getAverageDailyCalories()
                            + " kcal/day) is closely aligned with your " + targets.getTargetCalories() + " kcal target.");
                } else if (diff < -180) {
                    insights.add("Your 7-day average intake (" + weekly.getAverageDailyCalories()
                            + " kcal/day) is below your " + targets.getTargetCalories()
                            + " kcal target; consider adding a nutrient-dense meal or snack.");
                } else {
                    insights.add("Your 7-day average intake (" + weekly.getAverageDailyCalories()
                            + " kcal/day) is above your " + targets.getTargetCalories()
                            + " kcal target; focus on lean protein and high-fiber portions.");
                }
            } else {
                insights.add("Over " + weekly.getDaysWithNutritionLogs() + " logged day(s), your average intake is "
                        + weekly.getAverageDailyCalories() + " kcal/day.");
            }
        } else {
            insights.add("Log today's meals (or use AI Food Scan) to unlock personalized calorie and protein feedback.");
        }

        String goal = profile != null && profile.getFitnessGoal() != null
                ? profile.getFitnessGoal().trim()
                : "General fitness";
        insights.add("Goal focus (" + goal + "): stay consistent with your daily core tasks and balanced recovery.");

        return insights;
    }

    private List<String> buildRecoverySuggestions(FitnessProfile profile, WeeklyProgressDto weekly) {
        List<String> suggestions = new ArrayList<>();

        if (weekly.getConsecutiveActiveDays() >= 4 || weekly.getActiveWorkoutMinutes() >= 240) {
            suggestions.add("You have trained " + weekly.getConsecutiveActiveDays()
                    + " consecutive day(s) (" + weekly.getActiveWorkoutMinutes()
                    + " min this week). Prioritize a rest day or light 10-15 minute mobility session today.");
        } else if (weekly.getConsecutiveActiveDays() >= 2) {
            suggestions.add("Back-to-back training days noted (" + weekly.getConsecutiveActiveDays()
                    + " day streak). Include a 5-10 minute cool-down stretch and prioritize 7-8 hours of sleep.");
        } else {
            suggestions.add("Recovery load is low to moderate; aim for steady hydration and light movement between sessions.");
        }

        if (profile != null && profile.getInjuriesLimitations() != null && !profile.getInjuriesLimitations().isBlank()) {
            suggestions.add("Keeping your recorded limitations in mind (\"" + profile.getInjuriesLimitations().trim()
                    + "\"), favor controlled, low-impact ranges of motion and stop any movement that causes discomfort.");
        }

        return suggestions;
    }

    private List<String> buildWorkoutRecommendations(FitnessProfile profile, WeeklyProgressDto weekly) {
        List<RecommendedWorkoutDto> plans = workoutRecommendationEngine.recommend(profile);
        List<String> recs = new ArrayList<>();

        if (weekly.getConsecutiveActiveDays() >= 4 && plans.size() >= 3) {
            RecommendedWorkoutDto mobility = plans.get(2);
            recs.add("Active recovery priority: " + mobility.getName() + " (" + mobility.getEstimatedDurationMin() + " min).");
        } else if (!plans.isEmpty()) {
            RecommendedWorkoutDto primary = plans.get(0);
            recs.add("Today's primary training focus: " + primary.getName() + " — "
                    + primary.getEstimatedDurationMin() + " min (" + primary.getDifficulty() + ").");
        }

        if (plans.size() >= 2) {
            RecommendedWorkoutDto secondary = plans.get(1);
            recs.add("Alternative session: " + secondary.getName() + " (" + secondary.getEstimatedDurationMin() + " min).");
        }

        return recs;
    }

    private List<String> buildNutritionRecommendations(FitnessProfile profile,
                                                       WeeklyProgressDto weekly,
                                                       NutritionTargetDto targets) {
        List<String> recs = new ArrayList<>();

        int targetCalories = targets.isCalculable() ? targets.getTargetCalories() : 2000;
        BigDecimal targetProtein = targets.isCalculable()
                ? BigDecimal.valueOf(targets.getProteinTargetG())
                : BigDecimal.valueOf(60);

        if (targets.isCalculable() && weekly.getAverageDailyProteinG() != null) {
            double ratio = weekly.getAverageDailyProteinG().doubleValue() / Math.max(1.0, targetProtein.doubleValue());
            if (ratio < 0.85) {
                recs.add("Your 7-day protein average (" + weekly.getAverageDailyProteinG()
                        + "g/day) is below your " + targets.getProteinTargetG()
                        + "g target. Prioritize a protein-rich serving at your next meal.");
            } else {
                recs.add("Protein intake is on track (" + weekly.getAverageDailyProteinG()
                        + "g/day vs " + targets.getProteinTargetG() + "g target).");
            }
        }

        List<FoodRecommendationDto> foods = nutritionRecommendationEngine.recommendFoods(profile, targetCalories, targetProtein);
        if (!foods.isEmpty()) {
            FoodRecommendationDto top = foods.get(0);
            recs.add("Profile-safe meal idea: " + top.getName() + " (" + top.getApproxCalories()
                    + " kcal, " + top.getApproxProteinG() + "g protein).");
        }

        return recs;
    }

    private List<BonusTaskSpec> buildBonusTasks(FitnessProfile profile,
                                                WeeklyProgressDto weekly,
                                                NutritionTargetDto targets) {
        List<BonusTaskSpec> tasks = new ArrayList<>();
        String limitations = profile != null && profile.getInjuriesLimitations() != null
                ? profile.getInjuriesLimitations().toLowerCase(Locale.ROOT)
                : "";
        boolean hasLowerBodyLimitation = limitations.contains("knee")
                || limitations.contains("ankle")
                || limitations.contains("hip")
                || limitations.contains("leg")
                || limitations.contains("foot");

        // 1. Movement / Recovery bonus task (respecting recorded limitations)
        if (weekly.getConsecutiveActiveDays() >= 3 || hasLowerBodyLimitation) {
            tasks.add(new BonusTaskSpec(
                    "mobility_stretch_10m",
                    "10-minute gentle mobility & posture stretch",
                    "Recovery",
                    hasLowerBodyLimitation
                            ? "Gentle upper-body and posture mobility tailored to avoid lower-body joint strain."
                            : "Supports recovery after " + weekly.getConsecutiveActiveDays() + " consecutive active day(s)."
            ));
        } else {
            tasks.add(new BonusTaskSpec(
                    "recovery_walk_15m",
                    "15-minute easy recovery walk",
                    "Movement",
                    "Low-impact movement to boost daily circulation and active recovery."
            ));
        }

        // 2. Nutrition bonus task
        boolean needsProteinFocus = targets.isCalculable()
                && weekly.getAverageDailyProteinG() != null
                && weekly.getAverageDailyProteinG().doubleValue() < (targets.getProteinTargetG() * 0.85);
        if (needsProteinFocus) {
            tasks.add(new BonusTaskSpec(
                    "protein_rich_addition",
                    "Include a protein-rich food in your next meal",
                    "Nutrition",
                    "Helps close the gap toward your " + targets.getProteinTargetG() + "g daily protein target."
            ));
        } else {
            tasks.add(new BonusTaskSpec(
                    "mindful_meal_timing",
                    "Log all meals mindfully with portion awareness",
                    "Nutrition",
                    "Consistent meal logging improves weekly calorie and macro accuracy."
            ));
        }

        // 3. Hydration bonus task
        tasks.add(new BonusTaskSpec(
                "hydration_check",
                "Drink 2+ liters of water across the day",
                "Hydration",
                "Supports energy, focus, and muscle recovery without adding calories."
        ));

        return tasks;
    }
}
