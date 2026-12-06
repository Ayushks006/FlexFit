package com.flexfit.backend;

import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.dto.response.LeaderboardResponseDto;
import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.security.JwtTokenProvider;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.LeaderboardService;
import com.flexfit.backend.service.MlCoachClient;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import com.flexfit.backend.service.WorkoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;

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
class WorkoutAndChallengeGeneratorTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private WorkoutService workoutService;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @MockBean
    private MlCoachClient mlCoachClient;

    private User user;
    private String token;
    private Challenge approvedChallenge;

    @BeforeEach
    void setUp() {
        when(mlCoachClient.fetchCoachInsights(any(MlCoachInsightsRequest.class)))
                .thenReturn(MlCoachResult.unavailable("Offline in test"));

        user = userRepository.save(new User("Gen Athlete", "gen_athlete", "gen_athlete@example.com", "hash"));

        FitnessProfile profile = new FitnessProfile();
        profile.setUser(user);
        profile.setAge(29);
        profile.setGender("Male");
        profile.setDistrict("Pune");
        profile.setState("Maharashtra");
        profile.setHeightCm(new BigDecimal("176"));
        profile.setCurrentWeightKg(new BigDecimal("76"));
        profile.setTargetWeightKg(new BigDecimal("71"));
        profile.setFitnessGoal("Weight loss");
        profile.setExperienceLevel("Beginner");
        profile.setWorkoutLocation("Home");
        profile.setAvailableEquipment("Bodyweight");
        profile.setPreferredWorkoutDurationMin(30);
        profile.setDietPreference("Vegetarian");
        profile.setInjuriesLimitations("knee");
        fitnessProfileRepository.save(profile);

        approvedChallenge = new Challenge();
        approvedChallenge.setTitle("5-Day Cardio Starter");
        approvedChallenge.setDescription("Complete 5 cardio sessions.");
        approvedChallenge.setCategory("Cardio");
        approvedChallenge.setTargetCount(5);
        approvedChallenge.setPointsReward(60);
        approvedChallenge.setActive(true);
        approvedChallenge = challengeRepository.save(approvedChallenge);

        token = jwtTokenProvider.generateToken(user.getUsername(), user.getId(), "USER");
    }

    @Test
    @DisplayName("Unauthenticated GET /api/v1/workouts/generator is rejected with 401")
    void testGeneratorRequiresAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/workouts/generator"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Generator returns additional limitation-safe workouts without altering existing 3 plans or awarding points")
    void testGeneratorProducesSafePlansAndZeroPoints() throws Exception {
        assertEquals(3, workoutService.getRecommendationsForUser(user.getUsername()).size());

        long pointsBefore = dailyTaskService.getTotalPointsForUser(user.getId());
        long todayBefore = dailyTaskService.getPointsEarnedToday(user.getId(), LocalDate.now());
        LeaderboardResponseDto lbBefore = leaderboardService.getLeaderboard(user.getUsername(), "global");

        mockMvc.perform(get("/api/v1/workouts/generator")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.generatedWorkouts", hasSize(greaterThanOrEqualTo(2))))
                .andExpect(jsonPath("$.data.generatedWorkouts[*].exercises[*].name",
                        not(hasItem(containsStringIgnoringCase("squat")))))
                .andExpect(jsonPath("$.data.generatedWorkouts[*].exercises[*].name",
                        not(hasItem(containsStringIgnoringCase("dumbbell")))))
                .andExpect(jsonPath("$.data.suggestedChallenges", not(empty())))
                .andExpect(jsonPath("$.data.suggestedChallenges[*].id", hasItem(approvedChallenge.getId().intValue())))
                .andExpect(jsonPath("$.data.suggestedChallenges[*].pointsReward", hasItem(60)));

        assertEquals(pointsBefore, dailyTaskService.getTotalPointsForUser(user.getId()));
        assertEquals(todayBefore, dailyTaskService.getPointsEarnedToday(user.getId(), LocalDate.now()));
        LeaderboardResponseDto lbAfter = leaderboardService.getLeaderboard(user.getUsername(), "global");
        assertEquals(lbBefore.getEntries().size(), lbAfter.getEntries().size());
    }

    @Test
    @DisplayName("Joining a suggested challenge works once and prevents duplicate join")
    void testJoinSuggestedChallengeAndPreventDuplicate() throws Exception {
        mockMvc.perform(post("/api/v1/challenges/" + approvedChallenge.getId() + "/join")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.status", is("In Progress")));

        mockMvc.perform(post("/api/v1/challenges/" + approvedChallenge.getId() + "/join")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isConflict());
    }

    @Test
    @WithMockUser(username = "gen_athlete")
    @DisplayName("Workouts page renders Generator button and /workouts/active?generated=0 loads generated plan")
    void testWorkoutsPageAndGeneratedActiveWorkoutFlow() throws Exception {
        mockMvc.perform(get("/workouts"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Generate Plans &amp; Challenges")))
                .andExpect(content().string(containsString("Launch Active Workout")))
                .andExpect(content().string(containsString("/js/workout-generator.js")));

        mockMvc.perform(get("/workouts/active").param("generated", "0"))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("FLEXFIT_ACTIVE_WORKOUT")));
    }
}
