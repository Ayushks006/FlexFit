package com.flexfit.backend;

import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.UserChallenge;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = "spring.jpa.properties.hibernate.generate_statistics=true")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RequestQueryCountPerformanceTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private NutritionLogRepository nutritionLogRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private UserChallengeRepository userChallengeRepository;

    @Autowired
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;

    @Autowired
    private EntityManagerFactory entityManagerFactory;

    private User testUser;
    private FitnessProfile testProfile;
    private Challenge testChallenge;

    @BeforeEach
    void setUp() {
        String suffix = String.valueOf(System.nanoTime());
        testUser = userRepository.save(new User(
                "Perf Request User",
                "perf_req_" + suffix,
                "perf_req_" + suffix + "@example.com",
                "hash"
        ));

        FitnessProfile fp = new FitnessProfile();
        fp.setUser(testUser);
        fp.setAge(27);
        fp.setGender("Male");
        fp.setDistrict("Pune");
        fp.setState("Maharashtra");
        fp.setHeightCm(new BigDecimal("175"));
        fp.setCurrentWeightKg(new BigDecimal("74"));
        fp.setTargetWeightKg(new BigDecimal("70"));
        fp.setFitnessGoal("Weight loss");
        fp.setExperienceLevel("Intermediate");
        fp.setWorkoutLocation("Home");
        fp.setAvailableEquipment("Dumbbells");
        fp.setPreferredWorkoutDurationMin(35);
        fp.setDietPreference("Vegetarian");
        testProfile = fitnessProfileRepository.save(fp);

        for (int i = 0; i < 4; i++) {
            WorkoutLog wl = new WorkoutLog();
            wl.setUser(testUser);
            wl.setTitle("Session " + i);
            wl.setWorkoutType(i % 2 == 0 ? "Strength" : "Cardio");
            wl.setDurationMin(30);
            wl.setCaloriesBurned(240);
            wl.setCompletedAt(LocalDateTime.now().minusDays(i));
            workoutLogRepository.save(wl);
        }

        NutritionLog nl = new NutritionLog();
        nl.setUser(testUser);
        nl.setMealName("Oats Bowl");
        nl.setMealType("Breakfast");
        nl.setCalories(350);
        nl.setProteinG(new BigDecimal("18.00"));
        nl.setCarbsG(new BigDecimal("48.00"));
        nl.setFatsG(new BigDecimal("8.00"));
        nl.setLoggedDate(LocalDate.now());
        nutritionLogRepository.save(nl);

        Challenge ch = new Challenge();
        ch.setTitle("Perf Request Challenge " + suffix);
        ch.setDescription("Complete 10 workouts");
        ch.setCategory("Strength");
        ch.setTargetCount(10);
        ch.setPointsReward(80);
        ch.setActive(true);
        testChallenge = challengeRepository.save(ch);

        UserChallenge uc = new UserChallenge();
        uc.setUser(testUser);
        uc.setChallenge(testChallenge);
        uc.setProgressCount(2);
        uc.setCompleted(false);
        uc.setJoinedAt(LocalDateTime.now().minusDays(3));
        userChallengeRepository.save(uc);

        dailyTaskCompletionRepository.save(new DailyTaskCompletion(
                testUser, LocalDate.now(), "WORKOUT", "Session 0", 20, null));
    }

    @AfterEach
    void tearDown() {
        if (testUser != null) {
            dailyTaskCompletionRepository.deleteAll(
                    dailyTaskCompletionRepository.findByUserIdAndTaskDate(testUser.getId(), LocalDate.now()));
            userChallengeRepository.deleteAll(
                    userChallengeRepository.findByUserIdOrderByJoinedAtDesc(testUser.getId()));
            nutritionLogRepository.deleteAll(
                    nutritionLogRepository.findByUserIdOrderByLoggedDateDescCreatedAtDesc(testUser.getId()));
            workoutLogRepository.deleteAll(
                    workoutLogRepository.findByUserIdOrderByCompletedAtDesc(testUser.getId()));
        }
        if (testChallenge != null) {
            challengeRepository.deleteById(testChallenge.getId());
        }
        if (testProfile != null) {
            fitnessProfileRepository.deleteById(testProfile.getId());
        }
        if (testUser != null) {
            userRepository.deleteById(testUser.getId());
        }
    }

    @Test
    @DisplayName("Measure SQL query counts and response integrity for workouts, nutrition, and dashboard")
    void measureRequestQueryCounts() throws Exception {
        Statistics stats = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        stats.setStatisticsEnabled(true);

        // 1. GET /api/v1/workouts
        stats.clear();
        long t0 = System.nanoTime();
        mockMvc.perform(get("/api/v1/workouts").with(user(testUser.getUsername())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.history", hasSize(4)))
                .andExpect(jsonPath("$.data.summary.totalWorkouts", is(4)))
                .andExpect(jsonPath("$.data.summary.weeklyWorkouts", is(4)));
        long workoutsMs = (System.nanoTime() - t0) / 1_000_000;
        long workoutsQueries = stats.getPrepareStatementCount();
        System.out.printf("[PERF][GET /api/v1/workouts] queries=%d elapsedMs=%d%n", workoutsQueries, workoutsMs);

        // 2. GET /nutrition
        stats.clear();
        t0 = System.nanoTime();
        mockMvc.perform(get("/nutrition").with(user(testUser.getUsername())))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("currentUser", "profile", "nutritionSummary",
                        "nutritionHistory", "foodRecommendations", "todayTasks"));
        long nutritionMs = (System.nanoTime() - t0) / 1_000_000;
        long nutritionQueries = stats.getPrepareStatementCount();
        System.out.printf("[PERF][GET /nutrition] queries=%d elapsedMs=%d%n", nutritionQueries, nutritionMs);

        // 3. GET /dashboard
        stats.clear();
        t0 = System.nanoTime();
        mockMvc.perform(get("/dashboard").with(user(testUser.getUsername())))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("currentUser", "profile", "workoutSummary",
                        "nutritionSummary", "challengesOverview", "todayTasks"));
        long dashboardMs = (System.nanoTime() - t0) / 1_000_000;
        long dashboardQueries = stats.getPrepareStatementCount();
        System.out.printf("[PERF][GET /dashboard] queries=%d elapsedMs=%d%n", dashboardQueries, dashboardMs);

        assertTrue(workoutsQueries <= 3, "Expected <= 3 SQL queries for GET /api/v1/workouts, got " + workoutsQueries);
        assertTrue(nutritionQueries <= 8, "Expected <= 8 SQL queries for GET /nutrition, got " + nutritionQueries);
        assertTrue(dashboardQueries <= 16, "Expected <= 16 SQL queries for GET /dashboard, got " + dashboardQueries);
    }
}
