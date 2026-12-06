package com.flexfit.backend;

import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.dto.response.ChallengeViewDto;
import com.flexfit.backend.dto.response.MlCoachInsightsResponse;
import com.flexfit.backend.dto.response.WorkoutChallengeGeneratorDto;
import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.DailyBonusTaskRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.service.ChallengeService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.MlCoachClient;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import com.flexfit.backend.service.WorkoutAndChallengeGeneratorService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class WorkoutGeneratorTransactionBoundaryTest {

    @Autowired
    private WorkoutAndChallengeGeneratorService generatorService;

    @Autowired
    private ChallengeService challengeService;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private UserChallengeRepository userChallengeRepository;

    @Autowired
    private DailyBonusTaskRepository dailyBonusTaskRepository;

    @MockBean
    private MlCoachClient mlCoachClient;

    private User user;
    private FitnessProfile profile;
    private Challenge challenge;

    @BeforeEach
    void setUp() {
        user = userRepository.save(new User(
                "Tx Boundary User",
                "tx_boundary_user",
                "tx_boundary_user@example.com",
                "hash"
        ));

        FitnessProfile fp = new FitnessProfile();
        fp.setUser(user);
        fp.setAge(28);
        fp.setGender("Male");
        fp.setDistrict("Pune");
        fp.setState("Maharashtra");
        fp.setHeightCm(new BigDecimal("175"));
        fp.setCurrentWeightKg(new BigDecimal("74"));
        fp.setTargetWeightKg(new BigDecimal("70"));
        fp.setFitnessGoal("General fitness");
        fp.setExperienceLevel("Beginner");
        fp.setWorkoutLocation("Home");
        fp.setAvailableEquipment("Bodyweight");
        fp.setPreferredWorkoutDurationMin(30);
        fp.setDietPreference("Vegetarian");
        profile = fitnessProfileRepository.save(fp);

        Challenge c = new Challenge();
        c.setTitle("Tx Boundary Challenge");
        c.setDescription("Complete 3 workouts.");
        c.setCategory("Strength");
        c.setTargetCount(3);
        c.setPointsReward(50);
        c.setActive(true);
        challenge = challengeRepository.save(c);
    }

    @AfterEach
    void tearDown() {
        if (user != null) {
            userChallengeRepository.deleteAll(userChallengeRepository.findByUserIdOrderByJoinedAtDesc(user.getId()));
            dailyBonusTaskRepository.deleteAll(dailyBonusTaskRepository.findByUserIdAndTaskDateOrderByIdAsc(user.getId(), LocalDate.now()));
        }
        if (challenge != null) {
            challengeRepository.deleteById(challenge.getId());
        }
        if (profile != null) {
            fitnessProfileRepository.deleteById(profile.getId());
        }
        if (user != null) {
            userRepository.deleteById(user.getId());
        }
    }

    @Test
    @DisplayName("MlCoachClient runs outside any active DB transaction when called via generateForUser")
    void testMlHttpRunsOutsideActiveTransactionAndMlEnabledResponse() {
        AtomicBoolean txActiveDuringMlCall = new AtomicBoolean(true);

        MlCoachInsightsResponse mlResp = new MlCoachInsightsResponse();
        mlResp.setSuccess(true);
        mlResp.setModelName("test-coach-model");
        mlResp.setInsights(List.of());
        mlResp.setRecommendations(List.of());

        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenAnswer(invocation -> {
                    txActiveDuringMlCall.set(TransactionSynchronizationManager.isActualTransactionActive());
                    return MlCoachResult.ok(mlResp);
                });

        long pointsBefore = dailyTaskService.getTotalPointsForUser(user.getId());

        WorkoutChallengeGeneratorDto dto = generatorService.generateForUser(user.getUsername());

        assertFalse(txActiveDuringMlCall.get(),
                "MlCoachClient.fetchCoachInsights() must execute outside any active DB transaction");
        assertTrue(dto.isMlEnriched());
        assertNotNull(dto.getSummary());
        assertFalse(dto.getGeneratedWorkouts().isEmpty());
        assertTrue(dto.getSuggestedChallenges().stream().anyMatch(sc -> sc.getId().equals(challenge.getId())));
        assertEquals(pointsBefore, dailyTaskService.getTotalPointsForUser(user.getId()));
    }

    @Test
    @DisplayName("Generator falls back gracefully when ML is offline, keeps bonus tasks idempotent, and challenge join works")
    void testMlOfflineFallbackBonusIdempotencyAndChallengeJoin() {
        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenReturn(MlCoachResult.unavailable("ML service offline"));

        long pointsBefore = dailyTaskService.getTotalPointsForUser(user.getId());

        WorkoutChallengeGeneratorDto first = generatorService.generateForUser(user.getUsername());
        int bonusCountAfterFirst = dailyBonusTaskRepository
                .findByUserIdAndTaskDateOrderByIdAsc(user.getId(), LocalDate.now()).size();

        WorkoutChallengeGeneratorDto second = generatorService.generateForUser(user.getUsername());
        int bonusCountAfterSecond = dailyBonusTaskRepository
                .findByUserIdAndTaskDateOrderByIdAsc(user.getId(), LocalDate.now()).size();

        assertFalse(first.isMlEnriched());
        assertFalse(second.isMlEnriched());
        assertFalse(first.getGeneratedWorkouts().isEmpty());
        assertEquals(first.getGeneratedWorkouts().size(), second.getGeneratedWorkouts().size());
        assertTrue(bonusCountAfterFirst > 0);
        assertEquals(bonusCountAfterFirst, bonusCountAfterSecond, "Repeated generator calls must not duplicate bonus tasks");
        assertEquals(pointsBefore, dailyTaskService.getTotalPointsForUser(user.getId()), "Generating plans must award 0 points");

        ChallengeViewDto joined = challengeService.joinChallenge(user.getUsername(), challenge.getId());
        assertEquals("In Progress", joined.getStatus());
    }
}
