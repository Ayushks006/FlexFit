package com.flexfit.backend;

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
import com.flexfit.backend.repository.DailyMealReplacementRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.service.ChallengeService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.NutritionRecommendationEngine;
import com.flexfit.backend.service.WorkoutRecommendationEngine;
import com.flexfit.backend.service.WorkoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DailyTaskServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private FitnessProfileRepository fitnessProfileRepository;
    @Mock
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;
    @Mock
    private WorkoutLogRepository workoutLogRepository;
    @Mock
    private NutritionLogRepository nutritionLogRepository;
    @Mock
    private UserChallengeRepository userChallengeRepository;
    @Mock
    private WorkoutService workoutService;
    @Mock
    private WorkoutRecommendationEngine workoutRecommendationEngine;
    @Mock
    private NutritionRecommendationEngine nutritionRecommendationEngine;
    @Mock
    private ChallengeService challengeService;
    @Mock
    private DailyMealReplacementRepository dailyMealReplacementRepository;

    private DailyTaskService dailyTaskService;

    private User testUser;
    private FitnessProfile testProfile;

    @BeforeEach
    void setUp() {
        dailyTaskService = new DailyTaskService(
                userRepository,
                fitnessProfileRepository,
                dailyTaskCompletionRepository,
                workoutLogRepository,
                nutritionLogRepository,
                userChallengeRepository,
                workoutService,
                workoutRecommendationEngine,
                nutritionRecommendationEngine,
                challengeService,
                dailyMealReplacementRepository
        );

        testUser = new User("Fitness Champion", "champion1", "champ@flexfit.test", "hash");
        testUser.setId(10L);

        testProfile = new FitnessProfile();
        testProfile.setId(20L);
        testProfile.setUser(testUser);
        testProfile.setCurrentWeightKg(new BigDecimal("75.0"));
        testProfile.setFitnessGoal("Muscle gain");
    }

    @Test
    @DisplayName("Completing a recommended workout records log, awards 20 points, and updates totals")
    void testCompleteRecommendedWorkoutSuccess() {
        LocalDate today = LocalDate.now();
        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDateAndTaskType(10L, today, "WORKOUT"))
                .thenReturn(Optional.empty());
        when(fitnessProfileRepository.findByUserId(10L)).thenReturn(Optional.of(testProfile));
        when(workoutRecommendationEngine.estimateCalories("HIIT", 45, new BigDecimal("75.0"))).thenReturn(320);

        when(workoutLogRepository.save(any(WorkoutLog.class))).thenAnswer(inv -> {
            WorkoutLog log = inv.getArgument(0);
            log.setId(100L);
            return log;
        });
        when(dailyTaskCompletionRepository.save(any(DailyTaskCompletion.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dailyTaskCompletionRepository.sumPointsByUserIdAndTaskDate(10L, today)).thenReturn(20L);
        when(userChallengeRepository.sumCompletedPointsByUserId(10L)).thenReturn(150L);
        when(dailyTaskCompletionRepository.sumPointsByUserId(10L)).thenReturn(20L);

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedWorkout(
                "champion1", "Metabolic HIIT Circuit", "HIIT", 45, null);

        assertNotNull(result);
        assertFalse(result.isDuplicate());
        assertEquals("WORKOUT", result.getTaskType());
        assertEquals("Metabolic HIIT Circuit", result.getTaskTitle());
        assertEquals(20, result.getPointsAwarded());
        assertEquals(20L, result.getPointsEarnedToday());
        assertEquals(170L, result.getTotalPoints());

        verify(workoutLogRepository).save(any(WorkoutLog.class));
        verify(dailyTaskCompletionRepository).save(any(DailyTaskCompletion.class));
        verify(challengeService).syncProgressForUser(10L);
    }

    @Test
    @DisplayName("Repeated workout completion does not award duplicate points")
    void testCompleteRecommendedWorkoutDuplicatePrevention() {
        LocalDate today = LocalDate.now();
        DailyTaskCompletion existing = new DailyTaskCompletion(
                testUser, today, "WORKOUT", "Metabolic HIIT Circuit", 20, 100L);

        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDateAndTaskType(10L, today, "WORKOUT"))
                .thenReturn(Optional.of(existing));
        when(dailyTaskCompletionRepository.sumPointsByUserIdAndTaskDate(10L, today)).thenReturn(20L);
        when(userChallengeRepository.sumCompletedPointsByUserId(10L)).thenReturn(150L);
        when(dailyTaskCompletionRepository.sumPointsByUserId(10L)).thenReturn(20L);

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedWorkout(
                "champion1", "Metabolic HIIT Circuit", "HIIT", 45, null);

        assertTrue(result.isDuplicate());
        assertEquals(0, result.getPointsAwarded());
        verify(workoutLogRepository, never()).save(any(WorkoutLog.class));
    }

    @Test
    @DisplayName("Completing breakfast awards 10 points and records nutrition log")
    void testCompleteBreakfastSuccess() {
        LocalDate today = LocalDate.now();
        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDateAndTaskType(10L, today, "BREAKFAST"))
                .thenReturn(Optional.empty());

        when(nutritionLogRepository.save(any(NutritionLog.class))).thenAnswer(inv -> {
            NutritionLog log = inv.getArgument(0);
            log.setId(200L);
            return log;
        });
        when(dailyTaskCompletionRepository.save(any(DailyTaskCompletion.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dailyTaskCompletionRepository.sumPointsByUserIdAndTaskDate(10L, today)).thenReturn(10L);
        when(userChallengeRepository.sumCompletedPointsByUserId(10L)).thenReturn(0L);
        when(dailyTaskCompletionRepository.sumPointsByUserId(10L)).thenReturn(10L);

        MealCompletionRequest request = new MealCompletionRequest(
                "Breakfast", "Boiled Eggs & Toast", 310,
                new BigDecimal("21.0"), new BigDecimal("16.0"), new BigDecimal("17.0"), true);

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedMeal("champion1", request);

        assertNotNull(result);
        assertFalse(result.isDuplicate());
        assertEquals("Breakfast", result.getTaskType());
        assertEquals(10, result.getPointsAwarded());
        verify(nutritionLogRepository).save(any(NutritionLog.class));
        verify(dailyTaskCompletionRepository).save(any(DailyTaskCompletion.class));
        verify(challengeService).syncProgressForUser(10L);
    }

    @Test
    @DisplayName("Completing lunch awards 15 points and dinner awards 15 points")
    void testCompleteLunchAndDinnerPoints() {
        assertEquals(15, DailyTaskService.getPointsForMealType("Lunch"));
        assertEquals(15, DailyTaskService.getPointsForMealType("Dinner"));
        assertEquals(5, DailyTaskService.getPointsForMealType("Snacks"));
        assertEquals(10, DailyTaskService.getPointsForMealType("Breakfast"));
        assertEquals(20, DailyTaskService.POINTS_WORKOUT);
    }

    @Test
    @DisplayName("Completing meal without user confirmation throws InvalidRequestException")
    void testCompleteMealUnconfirmedThrowsException() {
        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));

        MealCompletionRequest unconfirmedRequest = new MealCompletionRequest(
                "Lunch", "Grilled Chicken", 300, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, false);

        assertThrows(InvalidRequestException.class, () ->
                dailyTaskService.completeRecommendedMeal("champion1", unconfirmedRequest));
        verify(nutritionLogRepository, never()).save(any(NutritionLog.class));
    }

    @Test
    @DisplayName("Repeated meal completion prevents duplicate points")
    void testCompleteMealDuplicatePrevention() {
        LocalDate today = LocalDate.now();
        DailyTaskCompletion existing = new DailyTaskCompletion(
                testUser, today, "LUNCH", "Grilled Chicken", 15, 300L);

        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDateAndTaskType(10L, today, "LUNCH"))
                .thenReturn(Optional.of(existing));
        when(dailyTaskCompletionRepository.sumPointsByUserIdAndTaskDate(10L, today)).thenReturn(15L);
        when(userChallengeRepository.sumCompletedPointsByUserId(10L)).thenReturn(0L);
        when(dailyTaskCompletionRepository.sumPointsByUserId(10L)).thenReturn(15L);

        MealCompletionRequest request = new MealCompletionRequest(
                "Lunch", "Grilled Chicken", 300, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, true);

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedMeal("champion1", request);

        assertTrue(result.isDuplicate());
        assertEquals(0, result.getPointsAwarded());
        verify(nutritionLogRepository, never()).save(any(NutritionLog.class));
    }

    @Test
    @DisplayName("getTodayTasksSummary correctly computes completion status and daily progress percentage")
    void testTodayTasksSummaryCalculation() {
        LocalDate today = LocalDate.now();
        DailyTaskCompletion workoutDone = new DailyTaskCompletion(
                testUser, today, "WORKOUT", "Metabolic Circuit", 20, 100L);
        DailyTaskCompletion breakfastDone = new DailyTaskCompletion(
                testUser, today, "BREAKFAST", "Oats & Milk", 10, 200L);

        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDate(10L, today))
                .thenReturn(List.of(workoutDone, breakfastDone));
        when(fitnessProfileRepository.findByUserId(10L)).thenReturn(Optional.of(testProfile));
        when(nutritionRecommendationEngine.recommendFoods(eq(testProfile), anyInt(), any()))
                .thenReturn(Collections.emptyList());

        TodayTasksSummaryDto summary = dailyTaskService.getTodayTasksSummary("champion1");

        assertNotNull(summary);
        assertEquals(2, summary.getCompletedTasksCount());
        assertEquals(5, summary.getTotalTasksCount());
        assertEquals(30L, summary.getPointsEarnedToday()); // 20 + 10
        assertEquals(65L, summary.getTotalPossiblePointsToday());
        assertEquals(40, summary.getProgressPercent()); // 2 of 5 = 40%

        assertTrue(summary.getWorkoutTask().isCompleted());
        assertEquals("Completed", summary.getWorkoutTask().getStatus());
        assertEquals(20, summary.getWorkoutTask().getPointsAwarded());
    }

    @Test
    @DisplayName("Verification method normalization maps valid labels and falls back to Self-reported")
    void testNormalizeVerificationMethod() {
        assertEquals("Client-assisted (AI Camera)", DailyTaskService.normalizeVerificationMethod("AI-verified"));
        assertEquals("Client-assisted (AI Camera)", DailyTaskService.normalizeVerificationMethod("ai_verified"));
        assertEquals("Device-assisted", DailyTaskService.normalizeVerificationMethod("Device-assisted"));
        assertEquals("Device-assisted", DailyTaskService.normalizeVerificationMethod("device"));
        assertEquals("Self-reported", DailyTaskService.normalizeVerificationMethod("Self-reported"));
        assertEquals("Self-reported", DailyTaskService.normalizeVerificationMethod("unknown-spoofed"));
        assertEquals("Self-reported", DailyTaskService.normalizeVerificationMethod(null));
    }

    @Test
    @DisplayName("Active workout completion records verification label in notes and awards fixed 20 points")
    void testCompleteActiveWorkoutWithVerificationLabel() {
        LocalDate today = LocalDate.now();
        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDateAndTaskType(10L, today, "WORKOUT"))
                .thenReturn(Optional.empty());
        when(fitnessProfileRepository.findByUserId(10L)).thenReturn(Optional.of(testProfile));
        when(workoutRecommendationEngine.estimateCalories("Strength", 32, new BigDecimal("75.0"))).thenReturn(220);

        WorkoutLog[] capturedLog = new WorkoutLog[1];
        when(workoutLogRepository.save(any(WorkoutLog.class))).thenAnswer(inv -> {
            WorkoutLog log = inv.getArgument(0);
            log.setId(101L);
            capturedLog[0] = log;
            return log;
        });
        when(dailyTaskCompletionRepository.save(any(DailyTaskCompletion.class))).thenAnswer(inv -> inv.getArgument(0));
        when(dailyTaskCompletionRepository.sumPointsByUserIdAndTaskDate(10L, today)).thenReturn(20L);
        when(userChallengeRepository.sumCompletedPointsByUserId(10L)).thenReturn(0L);
        when(dailyTaskCompletionRepository.sumPointsByUserId(10L)).thenReturn(20L);

        TaskCompletionResultDto result = dailyTaskService.completeRecommendedWorkout(
                "champion1", "Lower Body Strength", "Strength", 32, null,
                "AI-verified", "AI-verified: 2, Self-reported: 1");

        assertFalse(result.isDuplicate());
        assertEquals(DailyTaskService.POINTS_WORKOUT, result.getPointsAwarded());
        assertNotNull(capturedLog[0]);
        assertTrue(capturedLog[0].getNotes().contains("Completed via Active Workout"));
        assertTrue(capturedLog[0].getNotes().contains("Verification: Client-assisted (AI Camera)"));
        assertTrue(capturedLog[0].getNotes().contains("AI-verified: 2, Self-reported: 1"));
    }

    @Test
    @DisplayName("getTodayTasksSummary populates macro targets and replaceRecommendedMeal persists to repository without logs or points")
    void testMealMacrosAndReplacementPersistence() {
        LocalDate today = LocalDate.now();
        testProfile.setDietPreference("Vegetarian");
        when(userRepository.findByUsername("champion1")).thenReturn(Optional.of(testUser));
        when(fitnessProfileRepository.findByUserId(10L)).thenReturn(Optional.of(testProfile));
        when(dailyTaskCompletionRepository.existsByUserIdAndTaskDateAndTaskType(10L, today, "BREAKFAST"))
                .thenReturn(false);
        when(nutritionRecommendationEngine.findEligibleFoodByName(testProfile, "Besan Chilla & Mint Chutney"))
                .thenReturn(new FoodRecommendationDto(
                        "Besan Chilla & Mint Chutney", "Vegetarian", "Breakfast / Snacks",
                        "2 chillas (160 g)", 240, 14, 28, 7, "Selected replacement"));

        DailyMealReplacement[] stored = new DailyMealReplacement[1];
        when(dailyMealReplacementRepository.findByUserIdAndReplacementDateAndMealSlot(10L, today, "BREAKFAST"))
                .thenAnswer(inv -> Optional.ofNullable(stored[0]));
        when(dailyMealReplacementRepository.save(any(DailyMealReplacement.class))).thenAnswer(inv -> {
            DailyMealReplacement entity = inv.getArgument(0);
            if (entity.getId() == null) entity.setId(500L);
            stored[0] = entity;
            return entity;
        });

        FoodRecommendationDto replaced = dailyTaskService.replaceRecommendedMeal(
                "champion1", "Breakfast", "Besan Chilla & Mint Chutney", today);
        assertEquals("Besan Chilla & Mint Chutney", replaced.getName());
        verify(dailyMealReplacementRepository, times(1)).save(any(DailyMealReplacement.class));
        verify(nutritionLogRepository, never()).save(any());
        verify(dailyTaskCompletionRepository, never()).save(any());

        when(dailyMealReplacementRepository.findByUserIdAndReplacementDate(10L, today))
                .thenAnswer(inv -> List.of(stored[0]));
        when(dailyTaskCompletionRepository.findByUserIdAndTaskDate(10L, today)).thenReturn(Collections.emptyList());
        when(nutritionRecommendationEngine.recommendFoods(eq(testProfile), anyInt(), any()))
                .thenReturn(Collections.emptyList());

        TodayTasksSummaryDto summary = dailyTaskService.getTodayTasksSummary("champion1");
        TaskItemDto breakfast = summary.getMealTasks().get(0);
        assertEquals("Besan Chilla & Mint Chutney", breakfast.getTitle());
        assertEquals(240, breakfast.getCalories());
        assertEquals(14, breakfast.getProteinG());
        assertEquals(28, breakfast.getCarbsG());
        assertEquals(7, breakfast.getFatsG());
    }
}
