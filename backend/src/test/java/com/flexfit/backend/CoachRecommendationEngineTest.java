package com.flexfit.backend.service;

import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.service.CoachRecommendationEngine.BonusTaskSpec;
import com.flexfit.backend.service.CoachRecommendationEngine.CoachPlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CoachRecommendationEngineTest {

    private CoachRecommendationEngine engine;

    @BeforeEach
    void setUp() {
        engine = new CoachRecommendationEngine(
                new WorkoutRecommendationEngine(),
                new NutritionRecommendationEngine()
        );
    }

    private FitnessProfile buildProfile(String goal, String diet, String injuries) {
        FitnessProfile p = new FitnessProfile();
        p.setAge(27);
        p.setGender("Male");
        p.setDistrict("Bengaluru");
        p.setState("Karnataka");
        p.setHeightCm(new BigDecimal("175"));
        p.setCurrentWeightKg(new BigDecimal("75"));
        p.setTargetWeightKg(new BigDecimal("72"));
        p.setFitnessGoal(goal);
        p.setExperienceLevel("Intermediate");
        p.setWorkoutLocation("Home");
        p.setAvailableEquipment("Dumbbells");
        p.setPreferredWorkoutDurationMin(40);
        p.setDietPreference(diet);
        p.setInjuriesLimitations(injuries);
        return p;
    }

    private WorkoutLog workoutOn(LocalDate date, int durationMin, int calories) {
        WorkoutLog w = new WorkoutLog();
        w.setTitle("Session " + date);
        w.setWorkoutType("Strength");
        w.setDurationMin(durationMin);
        w.setCaloriesBurned(calories);
        w.setCompletedAt(date.atTime(9, 0));
        return w;
    }

    private NutritionLog mealOn(LocalDate date, int calories, BigDecimal protein) {
        NutritionLog n = new NutritionLog();
        n.setMealName("Meal " + date);
        n.setMealType("Lunch");
        n.setCalories(calories);
        n.setProteinG(protein);
        n.setCarbsG(new BigDecimal("40"));
        n.setFatsG(new BigDecimal("12"));
        n.setLoggedDate(date);
        return n;
    }

    @Test
    @DisplayName("Missing profile and empty history produce safe fallback without inventing zero-calorie averages")
    void testMissingProfileAndHistoryHandling() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        CoachPlan plan = engine.generatePlan(null, List.of(), List.of(), List.of(), today);
        CoachOverviewDto dto = plan.overview();

        assertEquals(today, dto.getGeneratedDate());
        assertEquals(CoachRecommendationEngine.SOURCE_JAVA_DETERMINISTIC, dto.getRecommendationSource());
        assertFalse(dto.getDataAvailability().isProfileComplete());
        assertFalse(dto.getDataAvailability().isHasWorkoutHistory());
        assertFalse(dto.getDataAvailability().isHasNutritionHistory());
        assertEquals(0, dto.getWeeklyProgress().getWorkoutsCompleted());
        assertEquals(0, dto.getWeeklyProgress().getDaysWithNutritionLogs());
        assertNull(dto.getWeeklyProgress().getAverageDailyCalories(),
                "Unlogged days must not be treated as zero-calorie meals");
        assertNull(dto.getWeeklyProgress().getAverageDailyProteinG());
        assertFalse(dto.getDailyInsights().isEmpty());
        assertFalse(dto.getRecoverySuggestions().isEmpty());
        assertFalse(dto.getWorkoutRecommendations().isEmpty());
        assertFalse(dto.getNutritionRecommendations().isEmpty());
        assertTrue(plan.bonusTaskSpecs().size() >= 2 && plan.bonusTaskSpecs().size() <= 3);
    }

    @Test
    @DisplayName("Consecutive workout days trigger active recovery guidance and safe bonus tasks")
    void testConsecutiveWorkoutDaysAndInjuryLimitationSafety() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        FitnessProfile profile = buildProfile("Muscle gain", "Vegetarian", "Mild right knee discomfort");

        List<WorkoutLog> workouts = List.of(
                workoutOn(today, 45, 320),
                workoutOn(today.minusDays(1), 40, 290),
                workoutOn(today.minusDays(2), 50, 350),
                workoutOn(today.minusDays(3), 45, 310),
                workoutOn(today.minusDays(10), 35, 220) // outside 7-day window
        );

        CoachPlan plan = engine.generatePlan(profile, workouts, List.of(), List.of(), today);
        CoachOverviewDto dto = plan.overview();

        assertEquals(4, dto.getWeeklyProgress().getWorkoutsCompleted());
        assertEquals(180, dto.getWeeklyProgress().getActiveWorkoutMinutes());
        assertEquals(1270, dto.getWeeklyProgress().getCaloriesBurned());
        assertEquals(4, dto.getWeeklyProgress().getConsecutiveActiveDays());
        assertTrue(dto.getDataAvailability().isHasInjuriesRecorded());

        String recoveryJoined = String.join(" ", dto.getRecoverySuggestions()).toLowerCase();
        assertTrue(recoveryJoined.contains("4 consecutive"));
        assertTrue(recoveryJoined.contains("knee"));
        assertFalse(recoveryJoined.contains("diagnos"));

        List<BonusTaskSpec> tasks = plan.bonusTaskSpecs();
        assertTrue(tasks.stream().anyMatch(t -> t.taskKey().equals("mobility_stretch_10m")));
        assertFalse(tasks.stream().anyMatch(t -> t.title().toLowerCase().contains("jump")
                || t.title().toLowerCase().contains("sprint")));
    }

    @Test
    @DisplayName("Weekly nutrition averages divide only by days with actual logs and flag protein gaps")
    void testWeeklyNutritionAveragesAndProteinGap() {
        LocalDate today = LocalDate.of(2026, 12, 4);
        FitnessProfile profile = buildProfile("Muscle gain", "Vegetarian", null);

        // 2 logged days out of 7: Day 1 = 1800 kcal / 60g protein, Day 2 = 2000 kcal / 80g protein
        List<NutritionLog> nutrition = List.of(
                mealOn(today, 900, new BigDecimal("30.00")),
                mealOn(today, 900, new BigDecimal("30.00")),
                mealOn(today.minusDays(2), 2000, new BigDecimal("80.00")),
                mealOn(today.minusDays(9), 3000, new BigDecimal("150.00")) // outside 7-day window
        );

        DailyTaskCompletion task = new DailyTaskCompletion();
        task.setTaskDate(today);
        task.setTaskType("BREAKFAST");

        CoachPlan plan = engine.generatePlan(profile, List.of(), nutrition, List.of(task), today);
        CoachOverviewDto dto = plan.overview();

        assertEquals(2, dto.getWeeklyProgress().getDaysWithNutritionLogs());
        assertEquals(1900, dto.getWeeklyProgress().getAverageDailyCalories());
        assertEquals(new BigDecimal("70.0"), dto.getWeeklyProgress().getAverageDailyProteinG());
        assertEquals(1, dto.getWeeklyProgress().getCoreTasksCompletedThisWeek());
        assertTrue(plan.bonusTaskSpecs().stream().anyMatch(t -> t.taskKey().equals("protein_rich_addition")));
    }
}
