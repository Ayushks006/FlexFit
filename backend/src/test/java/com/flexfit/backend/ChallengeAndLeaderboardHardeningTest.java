package com.flexfit.backend;

import com.flexfit.backend.dto.request.NutritionLogRequest;
import com.flexfit.backend.dto.request.WorkoutLogRequest;
import com.flexfit.backend.dto.response.ChallengeViewDto;
import com.flexfit.backend.dto.response.LeaderboardResponseDto;
import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.UserChallenge;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.exception.InvalidRequestException;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.security.JwtTokenProvider;
import com.flexfit.backend.service.ChallengeService;
import com.flexfit.backend.service.LeaderboardService;
import com.flexfit.backend.service.NutritionService;
import com.flexfit.backend.service.WorkoutService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ChallengeAndLeaderboardHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private UserChallengeRepository userChallengeRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private NutritionLogRepository nutritionLogRepository;

    @Autowired
    private ChallengeService challengeService;

    @Autowired
    private WorkoutService workoutService;

    @Autowired
    private NutritionService nutritionService;

    @Autowired
    private LeaderboardService leaderboardService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private User userA;
    private User userB;
    private User userC;
    private String tokenA;

    private Challenge cardioChallenge;
    private Challenge consistencyChallenge;
    private Challenge nutritionChallenge;

    @BeforeEach
    void setUp() {
        userA = userRepository.save(new User("Alpha", "h3_alpha", "h3_alpha@example.com", "hash"));
        userB = userRepository.save(new User("Beta", "h3_beta", "h3_beta@example.com", "hash"));
        userC = userRepository.save(new User("Gamma", "h3_gamma", "h3_gamma@example.com", "hash"));

        saveProfile(userA, "Central", "Maharashtra");
        saveProfile(userB, "Central", "Karnataka");
        saveProfile(userC, "Central", "Maharashtra");

        cardioChallenge = saveChallenge("Cardio Endurance Push", "Cardio", 5, 200);
        consistencyChallenge = saveChallenge("7-Day Consistency Streak", "Consistency", 7, 150);
        nutritionChallenge = saveChallenge("Balanced Macro Week", "Nutrition", 7, 180);

        tokenA = jwtTokenProvider.generateToken(userA.getUsername(), userA.getId(), "USER");
    }

    private void saveProfile(User u, String district, String state) {
        FitnessProfile fp = new FitnessProfile();
        fp.setUser(u);
        fp.setAge(26);
        fp.setGender("Male");
        fp.setDistrict(district);
        fp.setState(state);
        fp.setHeightCm(new BigDecimal("175"));
        fp.setCurrentWeightKg(new BigDecimal("72"));
        fp.setTargetWeightKg(new BigDecimal("70"));
        fp.setFitnessGoal("Weight loss");
        fp.setExperienceLevel("Beginner");
        fp.setWorkoutLocation("Home");
        fp.setPreferredWorkoutDurationMin(30);
        fp.setDietPreference("Vegetarian");
        fitnessProfileRepository.save(fp);
    }

    private Challenge saveChallenge(String title, String category, int target, int points) {
        Challenge c = new Challenge();
        c.setTitle(title + " " + System.nanoTime());
        c.setDescription(title);
        c.setCategory(category);
        c.setTargetCount(target);
        c.setPointsReward(points);
        c.setActive(true);
        return challengeRepository.save(c);
    }

    @Test
    @DisplayName("Cardio challenge ignores 1-min cardio logs and advances on >= 20-min cardio logs")
    void testCardioDurationRequirement() {
        challengeService.joinChallenge(userA.getUsername(), cardioChallenge.getId());

        WorkoutLogRequest shortCardio = new WorkoutLogRequest();
        shortCardio.setTitle("1-min Sprint");
        shortCardio.setWorkoutType("Cardio");
        shortCardio.setDurationMin(1);
        workoutService.logWorkout(userA.getUsername(), shortCardio);

        ChallengeViewDto afterShort = challengeService.getChallengeDetails(userA.getUsername(), cardioChallenge.getId());
        assertEquals(0, afterShort.getProgressCount());

        WorkoutLogRequest validCardio = new WorkoutLogRequest();
        validCardio.setTitle("20-min Run");
        validCardio.setWorkoutType("Cardio");
        validCardio.setDurationMin(20);
        workoutService.logWorkout(userA.getUsername(), validCardio);

        ChallengeViewDto afterValid = challengeService.getChallengeDetails(userA.getUsername(), cardioChallenge.getId());
        assertEquals(1, afterValid.getProgressCount());
    }

    @Test
    @DisplayName("Consistency challenge counts distinct dates and prevents same-day workout spam")
    void testConsistencyDistinctDatesAndNoDuplicatePoints() {
        UserChallenge uc = new UserChallenge();
        uc.setUser(userA);
        uc.setChallenge(consistencyChallenge);
        uc = userChallengeRepository.saveAndFlush(uc);
        uc.setJoinedAt(LocalDateTime.now().minusDays(10));
        userChallengeRepository.saveAndFlush(uc);

        // 7 workouts on today's date count as only 1 consistency day
        for (int i = 0; i < 7; i++) {
            WorkoutLogRequest req = new WorkoutLogRequest();
            req.setTitle("Session " + i);
            req.setWorkoutType("Strength");
            req.setDurationMin(25);
            workoutService.logWorkout(userA.getUsername(), req);
        }

        ChallengeViewDto afterSameDay = challengeService.getChallengeDetails(userA.getUsername(), consistencyChallenge.getId());
        assertEquals(1, afterSameDay.getProgressCount());
        assertEquals("In Progress", afterSameDay.getStatus());

        // 6 additional distinct past dates complete the 7-day challenge once
        for (int d = 1; d <= 6; d++) {
            WorkoutLog log = new WorkoutLog();
            log.setUser(userA);
            log.setTitle("Past Day " + d);
            log.setWorkoutType("Strength");
            log.setDurationMin(25);
            log.setCaloriesBurned(180);
            log.setCompletedAt(LocalDateTime.now().minusDays(d));
            workoutLogRepository.save(log);
        }

        ChallengeViewDto completed = challengeService.getChallengeDetails(userA.getUsername(), consistencyChallenge.getId());
        assertEquals(7, completed.getProgressCount());
        assertEquals("Completed", completed.getStatus());
        assertEquals(150L, userChallengeRepository.sumCompletedPointsByUserId(userA.getId()));

        // Re-syncing does not award duplicate points
        challengeService.syncProgressForUser(userA.getId());
        assertEquals(150L, userChallengeRepository.sumCompletedPointsByUserId(userA.getId()));
    }

    @Test
    @DisplayName("Future-dated nutrition logs are rejected and ignored, while historical logs within 365 days work")
    void testNutritionDateBoundsAndChallengeIsolation() throws Exception {
        UserChallenge uc = new UserChallenge();
        uc.setUser(userA);
        uc.setChallenge(nutritionChallenge);
        uc = userChallengeRepository.saveAndFlush(uc);
        uc.setJoinedAt(LocalDateTime.now().minusDays(20));
        userChallengeRepository.saveAndFlush(uc);

        String futureJson = """
                {"mealName":"Future Meal","mealType":"Lunch","calories":400,"proteinG":20,"carbsG":40,"fatsG":10,"loggedDate":"%s"}
                """.formatted(LocalDate.now().plusDays(2));

        mockMvc.perform(post("/api/v1/nutrition/logs")
                        .header("Authorization", "Bearer " + tokenA)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(futureJson))
                .andExpect(status().isBadRequest());

        // Even if a future NutritionLog row existed, ChallengeService ignores future dates
        NutritionLog futureRow = new NutritionLog();
        futureRow.setUser(userA);
        futureRow.setMealName("Injected Future");
        futureRow.setMealType("Lunch");
        futureRow.setCalories(300);
        futureRow.setProteinG(BigDecimal.TEN);
        futureRow.setCarbsG(BigDecimal.TEN);
        futureRow.setFatsG(BigDecimal.TEN);
        futureRow.setLoggedDate(LocalDate.now().plusDays(1));
        nutritionLogRepository.save(futureRow);

        ChallengeViewDto afterFuture = challengeService.getChallengeDetails(userA.getUsername(), nutritionChallenge.getId());
        assertEquals(0, afterFuture.getProgressCount());

        // Historical log within 365 days succeeds and syncs challenge progress
        NutritionLogRequest historical = new NutritionLogRequest();
        historical.setMealName("Yesterday Dal");
        historical.setMealType("Dinner");
        historical.setCalories(380);
        historical.setProteinG(new BigDecimal("18.00"));
        historical.setCarbsG(new BigDecimal("50.00"));
        historical.setFatsG(new BigDecimal("8.00"));
        historical.setLoggedDate(LocalDate.now().minusDays(1));
        nutritionService.logMeal(userA.getUsername(), historical);

        ChallengeViewDto afterHistorical = challengeService.getChallengeDetails(userA.getUsername(), nutritionChallenge.getId());
        assertEquals(1, afterHistorical.getProgressCount());
    }

    @Test
    @DisplayName("Workout logging rejects unsupported categories and unreasonable calories")
    void testWorkoutLoggingValidation() {
        WorkoutLogRequest badCat = new WorkoutLogRequest();
        badCat.setTitle("Bad");
        badCat.setWorkoutType("UnsupportedSport");
        badCat.setDurationMin(30);
        assertThrows(InvalidRequestException.class, () -> workoutService.logWorkout(userA.getUsername(), badCat));

        WorkoutLogRequest badCalories = new WorkoutLogRequest();
        badCalories.setTitle("Inflated");
        badCalories.setWorkoutType("Cardio");
        badCalories.setDurationMin(1);
        badCalories.setCaloriesBurned(5000);
        assertThrows(InvalidRequestException.class, () -> workoutService.logWorkout(userA.getUsername(), badCalories));
    }

    @Test
    @DisplayName("Workout and nutrition logging synchronize leaderboard points and district scope separates states")
    void testLeaderboardSyncAndDistrictStateSeparation() {
        Challenge oneDayChallenge = saveChallenge("1-Workout Sprint", "Consistency", 1, 100);
        challengeService.joinChallenge(userC.getUsername(), oneDayChallenge.getId());

        // User C logs a workout without visiting /challenges
        WorkoutLogRequest wReq = new WorkoutLogRequest();
        wReq.setTitle("Evening Run");
        wReq.setWorkoutType("Cardio");
        wReq.setDurationMin(25);
        workoutService.logWorkout(userC.getUsername(), wReq);

        // User A queries district leaderboard -> User C (Central, Maharashtra) has 100 pts immediately;
        // User B (Central, Karnataka) is NOT included in User A's district leaderboard!
        LeaderboardResponseDto districtLb = leaderboardService.getLeaderboard(userA.getUsername(), "district");
        assertEquals(2, districtLb.getEntries().size());
        assertTrue(districtLb.getEntries().stream().anyMatch(e -> e.getUsername().equals(userC.getUsername()) && e.getTotalPoints() == 100L));
        assertFalse(districtLb.getEntries().stream().anyMatch(e -> e.getUsername().equals(userB.getUsername())));

        // Global and State scopes work as expected
        LeaderboardResponseDto globalLb = leaderboardService.getLeaderboard(userA.getUsername(), "global");
        assertTrue(globalLb.getEntries().stream().anyMatch(e -> e.getUsername().equals(userB.getUsername())));

        LeaderboardResponseDto stateLb = leaderboardService.getLeaderboard(userB.getUsername(), "state");
        assertEquals(1, stateLb.getEntries().size());
        assertEquals(userB.getUsername(), stateLb.getEntries().get(0).getUsername());
    }
}
