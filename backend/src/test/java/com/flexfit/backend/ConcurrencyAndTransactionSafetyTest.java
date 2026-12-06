package com.flexfit.backend;

import com.flexfit.backend.dto.request.FoodScanConfirmRequest;
import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.dto.response.TaskCompletionResultDto;
import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.DailyBonusTask;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.exception.DuplicateResourceException;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.DailyBonusTaskRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.service.ChallengeService;
import com.flexfit.backend.service.CoachService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.FoodScanService;
import com.flexfit.backend.service.FoodScanService.FoodConfirmResult;
import com.flexfit.backend.service.MlCoachClient;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import com.flexfit.backend.service.NutritionService;
import com.flexfit.backend.service.WorkoutService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class ConcurrencyAndTransactionSafetyTest {

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private UserChallengeRepository userChallengeRepository;

    @Autowired
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;

    @Autowired
    private DailyBonusTaskRepository dailyBonusTaskRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private NutritionLogRepository nutritionLogRepository;

    @Autowired
    private ChallengeService challengeService;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private CoachService coachService;

    @Autowired
    private FoodScanService foodScanService;

    @Autowired
    private WorkoutService workoutService;

    @Autowired
    private NutritionService nutritionService;

    @MockBean
    private MlCoachClient mlCoachClient;

    private final List<Long> createdUserIds = new ArrayList<>();
    private final List<Long> createdChallengeIds = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (Long uid : createdUserIds) {
            dailyBonusTaskRepository.deleteAll(dailyBonusTaskRepository.findByUserIdAndTaskDateOrderByIdAsc(uid, LocalDate.now()));
            dailyTaskCompletionRepository.deleteAll(dailyTaskCompletionRepository.findByUserIdAndTaskDate(uid, LocalDate.now()));
            userChallengeRepository.deleteAll(userChallengeRepository.findByUserIdOrderByJoinedAtDesc(uid));
            nutritionLogRepository.deleteAll(nutritionLogRepository.findByUserIdOrderByLoggedDateDescCreatedAtDesc(uid));
            workoutLogRepository.deleteAll(workoutLogRepository.findByUserIdOrderByCompletedAtDesc(uid));
            fitnessProfileRepository.findByUserId(uid).ifPresent(fitnessProfileRepository::delete);
            userRepository.deleteById(uid);
        }
        createdUserIds.clear();
        for (Long cid : createdChallengeIds) {
            challengeRepository.deleteById(cid);
        }
        createdChallengeIds.clear();
    }

    private User createCommittedUser(String prefix) {
        String suffix = String.valueOf(System.nanoTime());
        User u = userRepository.save(new User("User " + prefix, prefix + "_" + suffix, prefix + "_" + suffix + "@example.com", "hash"));
        createdUserIds.add(u.getId());
        FitnessProfile fp = new FitnessProfile();
        fp.setUser(u);
        fp.setAge(28);
        fp.setGender("Male");
        fp.setDistrict("Pune");
        fp.setState("Maharashtra");
        fp.setHeightCm(new BigDecimal("175"));
        fp.setCurrentWeightKg(new BigDecimal("72"));
        fp.setTargetWeightKg(new BigDecimal("69"));
        fp.setFitnessGoal("Weight loss");
        fp.setExperienceLevel("Beginner");
        fp.setWorkoutLocation("Home");
        fp.setPreferredWorkoutDurationMin(30);
        fp.setDietPreference("Vegetarian");
        fitnessProfileRepository.save(fp);
        return u;
    }

    private <T> List<T> runConcurrently(int threads, Callable<T> task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<T>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await();
                return task.call();
            }));
        }
        try {
            ready.await();
            start.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> f : futures) {
                results.add(f.get());
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    @DisplayName("Concurrent challenge joins allow only 1 membership and reject duplicates cleanly")
    void testConcurrentChallengeJoin() throws Exception {
        User u = createCommittedUser("cjoin");
        Challenge c = new Challenge();
        c.setTitle("Concurrent Join " + System.nanoTime());
        c.setDescription("Test");
        c.setCategory("Consistency");
        c.setTargetCount(3);
        c.setPointsReward(50);
        c.setActive(true);
        Challenge saved = challengeRepository.save(c);
        createdChallengeIds.add(saved.getId());

        List<String> outcomes = runConcurrently(4, () -> {
            try {
                challengeService.joinChallenge(u.getUsername(), saved.getId());
                return "JOINED";
            } catch (DuplicateResourceException ex) {
                return "DUPLICATE";
            }
        });

        assertEquals(1, outcomes.stream().filter("JOINED"::equals).count());
        assertEquals(3, outcomes.stream().filter("DUPLICATE"::equals).count());
        assertEquals(1, userChallengeRepository.findByUserIdOrderByJoinedAtDesc(u.getId()).size());
    }

    @Test
    @DisplayName("Concurrent recommended workout and meal completions award points exactly once")
    void testConcurrentWorkoutAndMealCompletions() throws Exception {
        User u = createCommittedUser("ctask");
        LocalDate today = LocalDate.now();

        List<TaskCompletionResultDto> workoutResults = runConcurrently(4, () ->
                dailyTaskService.completeRecommendedWorkout(u.getUsername(), "Starter", "Strength", 30, null));

        assertEquals(1, workoutResults.stream().filter(r -> !r.isDuplicate() && r.getPointsAwarded() == 20).count());
        assertEquals(3, workoutResults.stream().filter(r -> r.isDuplicate() && r.getPointsAwarded() == 0).count());
        assertEquals(1, workoutLogRepository.findByUserIdOrderByCompletedAtDesc(u.getId()).size());

        MealCompletionRequest mealReq = new MealCompletionRequest(
                "Breakfast", "Oats", 280, new BigDecimal("14"), new BigDecimal("40"), new BigDecimal("6"), true);

        List<TaskCompletionResultDto> mealResults = runConcurrently(4, () ->
                dailyTaskService.completeRecommendedMeal(u.getUsername(), mealReq));

        assertEquals(1, mealResults.stream().filter(r -> !r.isDuplicate() && r.getPointsAwarded() == 10).count());
        assertEquals(3, mealResults.stream().filter(r -> r.isDuplicate() && r.getPointsAwarded() == 0).count());
        assertEquals(1, nutritionLogRepository.findByUserIdAndLoggedDateOrderByCreatedAtDesc(u.getId(), today).size());
        assertEquals(30L, dailyTaskService.getPointsEarnedToday(u.getId(), today));
    }

    @Test
    @DisplayName("Concurrent bonus task persistence is idempotent and AI HTTP call runs outside DB transaction")
    void testConcurrentCoachOverviewAndMlOutsideTransaction() throws Exception {
        User u = createCommittedUser("ccoach");
        AtomicBoolean txActiveDuringMlCall = new AtomicBoolean(false);

        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class))).thenAnswer(inv -> {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                txActiveDuringMlCall.set(true);
            }
            return MlCoachResult.unavailable("Offline in test");
        });

        List<CoachOverviewDto> overviews = runConcurrently(4, () ->
                coachService.getDailyCoachOverview(u.getUsername(), LocalDate.now()));

        assertFalse(txActiveDuringMlCall.get(), "ML HTTP call must execute outside any active DB transaction");
        assertEquals(4, overviews.size());
        for (CoachOverviewDto dto : overviews) {
            assertFalse(dto.isMlEnrichmentAvailable());
            assertFalse(dto.getWorkoutRecommendations().isEmpty());
            assertFalse(dto.getBonusTasks().isEmpty());
        }

        List<DailyBonusTask> persisted = dailyBonusTaskRepository
                .findByUserIdAndTaskDateOrderByIdAsc(u.getId(), LocalDate.now());
        assertEquals(overviews.get(0).getBonusTasks().size(), persisted.size());
    }

    @Test
    @DisplayName("Concurrent food scan confirmations with same submissionId or fingerprint create only 1 log and 0 points")
    void testConcurrentFoodScanIdempotency() throws Exception {
        User u = createCommittedUser("cscan");
        LocalDate today = LocalDate.now();

        FoodScanConfirmRequest req = new FoodScanConfirmRequest();
        req.setFoodId("roti_chapati");
        req.setMealType("Lunch");
        req.setServingMultiplier(new BigDecimal("2"));
        req.setLoggedDate(today);
        req.setSubmissionId("sub-concurrent-1");

        List<FoodConfirmResult> results = runConcurrently(4, () ->
                foodScanService.confirmAndLogMeal(u.getUsername(), req));

        assertEquals(1, results.stream().filter(r -> !r.duplicate()).count());
        assertEquals(3, results.stream().filter(FoodConfirmResult::duplicate).count());

        // Different submissionId with identical meal/multiplier/date is also caught by fingerprint
        FoodScanConfirmRequest fpReq = new FoodScanConfirmRequest();
        fpReq.setFoodId("roti_chapati");
        fpReq.setMealType("Lunch");
        fpReq.setServingMultiplier(new BigDecimal("2"));
        fpReq.setLoggedDate(today);
        fpReq.setSubmissionId("sub-concurrent-2");

        FoodConfirmResult fpResult = foodScanService.confirmAndLogMeal(u.getUsername(), fpReq);
        assertTrue(fpResult.duplicate());

        assertEquals(1, nutritionLogRepository.findByUserIdAndLoggedDateOrderByCreatedAtDesc(u.getId(), today).size());
        assertEquals(0L, dailyTaskService.getPointsEarnedToday(u.getId(), today));
    }

    @Test
    @DisplayName("Deleting referenced workout or nutrition logs clears reference_id and preserves awarded points")
    void testDeleteReferencedLogsClearsReferenceIdAndPreservesPoints() {
        User u = createCommittedUser("cdel");
        LocalDate today = LocalDate.now();

        dailyTaskService.completeRecommendedWorkout(u.getUsername(), "Starter", "Strength", 30, null);
        MealCompletionRequest mealReq = new MealCompletionRequest(
                "Breakfast", "Oats", 280, new BigDecimal("14"), new BigDecimal("40"), new BigDecimal("6"), true);
        dailyTaskService.completeRecommendedMeal(u.getUsername(), mealReq);

        DailyTaskCompletion workoutComp = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateAndTaskType(u.getId(), today, "WORKOUT").orElseThrow();
        DailyTaskCompletion mealComp = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateAndTaskType(u.getId(), today, "BREAKFAST").orElseThrow();

        Long workoutLogId = workoutComp.getReferenceId();
        Long mealLogId = mealComp.getReferenceId();
        assertNotNull(workoutLogId);
        assertNotNull(mealLogId);

        workoutService.deleteWorkout(u.getUsername(), workoutLogId);
        nutritionService.deleteMeal(u.getUsername(), mealLogId);

        DailyTaskCompletion workoutAfter = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateAndTaskType(u.getId(), today, "WORKOUT").orElseThrow();
        DailyTaskCompletion mealAfter = dailyTaskCompletionRepository
                .findByUserIdAndTaskDateAndTaskType(u.getId(), today, "BREAKFAST").orElseThrow();

        assertNull(workoutAfter.getReferenceId());
        assertNull(mealAfter.getReferenceId());
        assertEquals(30L, dailyTaskService.getPointsEarnedToday(u.getId(), today));
    }
}
