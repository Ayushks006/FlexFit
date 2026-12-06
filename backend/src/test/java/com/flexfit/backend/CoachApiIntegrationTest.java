package com.flexfit.backend;

import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.dto.response.CoachOverviewDto;
import com.flexfit.backend.dto.response.LeaderboardResponseDto;
import com.flexfit.backend.dto.response.MlCoachInsightsResponse;
import com.flexfit.backend.entity.DailyBonusTask;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.repository.DailyBonusTaskRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.security.JwtTokenProvider;
import com.flexfit.backend.service.CoachRecommendationEngine;
import com.flexfit.backend.service.CoachService;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.LeaderboardService;
import com.flexfit.backend.service.MlCoachClient;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class CoachApiIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private DailyBonusTaskRepository dailyBonusTaskRepository;

    @Autowired
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private CoachService coachService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private MlCoachClient mlCoachClient;

    private User userA;
    private User userB;
    private String tokenA;
    private String tokenB;

    @BeforeEach
    void setUp() {
        userA = userRepository.save(new User("User Alpha", "api_alpha", "api_alpha@example.com", "hash"));
        userB = userRepository.save(new User("User Beta", "api_beta", "api_beta@example.com", "hash"));

        FitnessProfile profileA = new FitnessProfile();
        profileA.setUser(userA);
        profileA.setAge(28);
        profileA.setGender("Male");
        profileA.setDistrict("Pune");
        profileA.setState("Maharashtra");
        profileA.setHeightCm(new BigDecimal("175"));
        profileA.setCurrentWeightKg(new BigDecimal("74"));
        profileA.setTargetWeightKg(new BigDecimal("70"));
        profileA.setFitnessGoal("Weight loss");
        profileA.setExperienceLevel("Beginner");
        profileA.setWorkoutLocation("Home");
        profileA.setAvailableEquipment("Bodyweight");
        profileA.setPreferredWorkoutDurationMin(30);
        profileA.setDietPreference("Vegetarian");
        profileA.setInjuriesLimitations("knee");
        fitnessProfileRepository.save(profileA);

        tokenA = jwtTokenProvider.generateToken(userA.getUsername(), userA.getId(), "USER");
        tokenB = jwtTokenProvider.generateToken(userB.getUsername(), userB.getId(), "USER");
    }

    @Test
    @DisplayName("Unauthenticated access to coach endpoints is rejected with 401")
    void testUnauthenticatedAccessRejected() throws Exception {
        mockMvc.perform(get("/api/v1/coach/today"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/v1/coach/bonus-tasks/1/complete"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("GET /api/v1/coach/today enriches overview when FastAPI ML is available")
    void testTodayEndpointWithSuccessfulMlEnrichment() throws Exception {
        MlCoachInsightsResponse mlResponse = new MlCoachInsightsResponse();
        mlResponse.setSuccess(true);
        mlResponse.setModelName("flexfit-local-coach-cpu-v1");
        mlResponse.setDisclaimer("General wellness guidance only.");

        MlCoachInsightsResponse.InsightItem insight = new MlCoachInsightsResponse.InsightItem();
        insight.setCategory("consistency");
        insight.setTitle("Fresh weekly slate");
        insight.setDetail("Start small today.");
        insight.setPriority("high");
        mlResponse.setInsights(List.of(insight));

        MlCoachInsightsResponse.RecommendationItem rec = new MlCoachInsightsResponse.RecommendationItem();
        rec.setCategory("activity");
        rec.setTitle("Favor low-impact movements");
        rec.setExplanation("Respects knee limitation.");
        rec.setPriority("high");
        mlResponse.setRecommendations(List.of(rec));

        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenReturn(MlCoachResult.ok(mlResponse));

        mockMvc.perform(get("/api/v1/coach/today")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.mlEnrichmentAvailable", is(true)))
                .andExpect(jsonPath("$.data.mlModelName", is("flexfit-local-coach-cpu-v1")))
                .andExpect(jsonPath("$.data.recommendationSource", is(CoachService.SOURCE_JAVA_WITH_ML)))
                .andExpect(jsonPath("$.data.mlInsights", hasSize(1)))
                .andExpect(jsonPath("$.data.mlRecommendations", hasSize(1)))
                .andExpect(jsonPath("$.data.workoutRecommendations", not(empty())))
                .andExpect(jsonPath("$.data.nutritionRecommendations", not(empty())))
                .andExpect(jsonPath("$.data.recoverySuggestions", not(empty())))
                .andExpect(jsonPath("$.data.bonusTasks", not(empty())));
    }

    @Test
    @DisplayName("GET /api/v1/coach/today falls back cleanly to Java engine when ML is offline")
    void testTodayEndpointDeterministicFallbackWhenMlOffline() throws Exception {
        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenReturn(MlCoachResult.unavailable("AI coach enrichment service is offline; showing deterministic Java guidance."));

        mockMvc.perform(get("/api/v1/coach/today")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.mlEnrichmentAvailable", is(false)))
                .andExpect(jsonPath("$.data.recommendationSource", is(CoachRecommendationEngine.SOURCE_JAVA_DETERMINISTIC)))
                .andExpect(jsonPath("$.data.mlInsights", empty()))
                .andExpect(jsonPath("$.data.mlRecommendations", empty()))
                .andExpect(jsonPath("$.data.workoutRecommendations", not(empty())))
                .andExpect(jsonPath("$.data.bonusTasks", not(empty())));
    }

    @Test
    @DisplayName("User A cannot retrieve or complete User B's bonus tasks")
    void testCrossUserBonusTaskIsolation() throws Exception {
        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenReturn(MlCoachResult.unavailable("Offline"));

        CoachOverviewDto overviewB = coachService.getDailyCoachOverview(userB.getUsername(), LocalDate.now());
        Long userBTaskId = overviewB.getBonusTasks().get(0).getId();

        // User A's /today returns only User A's bonus tasks, never User B's task ID
        mockMvc.perform(get("/api/v1/coach/today")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bonusTasks[*].id", not(hasItem(userBTaskId.intValue()))));

        // User A attempting to complete User B's bonus task receives 404
        mockMvc.perform(post("/api/v1/coach/bonus-tasks/" + userBTaskId + "/complete")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isNotFound());

        DailyBonusTask stillIncomplete = dailyBonusTaskRepository.findById(userBTaskId).orElseThrow();
        assertFalse(stillIncomplete.isCompleted());
    }

    @Test
    @DisplayName("Bonus task completion is idempotent, awards 0 points, and leaves core tasks and leaderboard unchanged")
    void testBonusTaskCompletionZeroPointsAndIdempotency() throws Exception {
        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenReturn(MlCoachResult.unavailable("Offline"));

        // Seed core task points for User B so leaderboard is populated
        dailyTaskService.completeRecommendedWorkout(userB.getUsername(), "Starter", "Strength", 30, 200);

        LocalDate today = LocalDate.now();
        long pointsTodayBefore = dailyTaskService.getPointsEarnedToday(userA.getId(), today);
        long totalPointsBefore = dailyTaskService.getTotalPointsForUser(userA.getId());
        long coreCompletionsBefore = dailyTaskCompletionRepository.count();
        LeaderboardResponseDto leaderboardBefore = leaderboardService.getLeaderboard(userA.getUsername(), "global");

        CoachOverviewDto overviewA = coachService.getDailyCoachOverview(userA.getUsername(), today);
        Long taskId = overviewA.getBonusTasks().get(0).getId();

        // First completion
        mockMvc.perform(post("/api/v1/coach/bonus-tasks/" + taskId + "/complete")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.completed", is(true)))
                .andExpect(jsonPath("$.data.pointsAwarded", is(0)));

        // Duplicate completion
        mockMvc.perform(post("/api/v1/coach/bonus-tasks/" + taskId + "/complete")
                        .header("Authorization", "Bearer " + tokenA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.completed", is(true)))
                .andExpect(jsonPath("$.data.pointsAwarded", is(0)));

        assertEquals(pointsTodayBefore, dailyTaskService.getPointsEarnedToday(userA.getId(), today));
        assertEquals(totalPointsBefore, dailyTaskService.getTotalPointsForUser(userA.getId()));
        assertEquals(coreCompletionsBefore, dailyTaskCompletionRepository.count());

        LeaderboardResponseDto leaderboardAfter = leaderboardService.getLeaderboard(userA.getUsername(), "global");
        assertEquals(leaderboardBefore.getEntries().size(), leaderboardAfter.getEntries().size());
        assertEquals(
                leaderboardBefore.getCurrentUserEntry() != null ? leaderboardBefore.getCurrentUserEntry().getTotalPoints() : 0L,
                leaderboardAfter.getCurrentUserEntry() != null ? leaderboardAfter.getCurrentUserEntry().getTotalPoints() : 0L
        );
    }
}
