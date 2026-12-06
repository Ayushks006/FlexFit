package com.flexfit.backend;

import com.flexfit.backend.entity.DailyMealReplacement;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.NutritionLog;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.entity.WorkoutLog;
import com.flexfit.backend.repository.DailyMealReplacementRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.security.JwtTokenProvider;
import com.flexfit.backend.service.DailyTaskService;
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
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class DataIntegrityHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private NutritionLogRepository nutritionLogRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private DailyMealReplacementRepository dailyMealReplacementRepository;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private User user;
    private String token;

    @BeforeEach
    void setUp() {
        user = userRepository.save(new User("Integrity Tester", "integrity_user", "integrity@example.com", "hash"));

        FitnessProfile profile = new FitnessProfile();
        profile.setUser(user);
        profile.setAge(27);
        profile.setGender("Male");
        profile.setDistrict("Pune");
        profile.setState("Maharashtra");
        profile.setHeightCm(new BigDecimal("176"));
        profile.setCurrentWeightKg(new BigDecimal("72"));
        profile.setTargetWeightKg(new BigDecimal("68"));
        profile.setFitnessGoal("Weight loss");
        profile.setExperienceLevel("Beginner");
        profile.setWorkoutLocation("Home");
        profile.setAvailableEquipment("Bodyweight");
        profile.setPreferredWorkoutDurationMin(30);
        profile.setDietPreference("Vegetarian");
        fitnessProfileRepository.save(profile);

        token = jwtTokenProvider.generateToken(user.getUsername(), user.getId(), "USER");
    }

    @Test
    @DisplayName("Nutrition: negative calories, negative macros, and excessive values are rejected with 400")
    void testMealCompletionValidationRejectsInvalidValues() throws Exception {
        String negCalories = """
                {"mealType":"Breakfast","mealName":"Oats","calories":-10,"proteinG":10,"carbsG":20,"fatsG":5,"confirmed":true}
                """;
        mockMvc.perform(post("/api/v1/nutrition/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(negCalories))
                .andExpect(status().isBadRequest());

        String negMacro = """
                {"mealType":"Breakfast","mealName":"Oats","calories":300,"proteinG":-5,"carbsG":20,"fatsG":5,"confirmed":true}
                """;
        mockMvc.perform(post("/api/v1/nutrition/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(negMacro))
                .andExpect(status().isBadRequest());

        String excessive = """
                {"mealType":"Breakfast","mealName":"Oats","calories":9999,"proteinG":900,"carbsG":20,"fatsG":5,"confirmed":true}
                """;
        mockMvc.perform(post("/api/v1/nutrition/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(excessive))
                .andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("Nutrition: client-submitted macros cannot override server-resolved replacement meal and duplicate awards 0 pts")
    void testMealCompletionResolvesServerReplacementAndPreventsDuplicatePoints() throws Exception {
        LocalDate today = LocalDate.now();
        DailyMealReplacement replacement = new DailyMealReplacement();
        replacement.setUser(user);
        replacement.setReplacementDate(today);
        replacement.setMealSlot("BREAKFAST");
        replacement.setMealName("Besan Chilla & Mint Chutney");
        replacement.setCategory("Vegetarian");
        replacement.setServingSize("2 chillas");
        replacement.setCalories(240);
        replacement.setProteinG(14);
        replacement.setCarbsG(28);
        replacement.setFatsG(7);
        replacement.setReason("Selected replacement");
        dailyMealReplacementRepository.save(replacement);

        String spoofedClientPayload = """
                {"mealType":"Breakfast","mealName":"Spoofed Burger","calories":1234,"proteinG":99,"carbsG":88,"fatsG":77,"confirmed":true}
                """;

        mockMvc.perform(post("/api/v1/nutrition/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(spoofedClientPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pointsAwarded", is(DailyTaskService.POINTS_BREAKFAST)))
                .andExpect(jsonPath("$.data.duplicate", is(false)))
                .andExpect(jsonPath("$.data.taskTitle", is("Besan Chilla & Mint Chutney")));

        List<NutritionLog> logs = nutritionLogRepository.findByUserIdAndLoggedDateOrderByCreatedAtDesc(user.getId(), today);
        assertEquals(1, logs.size());
        assertEquals("Besan Chilla & Mint Chutney", logs.get(0).getMealName());
        assertEquals(240, logs.get(0).getCalories());
        assertEquals(0, new BigDecimal("14.00").compareTo(logs.get(0).getProteinG()));

        // Duplicate completion awards 0 points
        mockMvc.perform(post("/api/v1/nutrition/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(spoofedClientPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pointsAwarded", is(0)))
                .andExpect(jsonPath("$.data.duplicate", is(true)));

        assertEquals(DailyTaskService.POINTS_BREAKFAST, dailyTaskService.getPointsEarnedToday(user.getId(), today));
    }

    @Test
    @DisplayName("Workout: invalid duration, unsupported workoutType, and inflated calories are rejected or overridden")
    void testWorkoutCompletionValidationAndServerCalories() throws Exception {
        String zeroDuration = """
                {"title":"Circuit","workoutType":"Strength","durationMin":0}
                """;
        mockMvc.perform(post("/api/v1/workouts/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(zeroDuration))
                .andExpect(status().isBadRequest());

        String overMaxDuration = """
                {"title":"Circuit","workoutType":"Strength","durationMin":361}
                """;
        mockMvc.perform(post("/api/v1/workouts/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(overMaxDuration))
                .andExpect(status().isBadRequest());

        String badType = """
                {"title":"Circuit","workoutType":"FakeSport99","durationMin":30}
                """;
        mockMvc.perform(post("/api/v1/workouts/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(badType))
                .andExpect(status().isBadRequest());

        // Valid request with inflated caloriesBurned and spoofed AI-verified label
        String inflated = """
                {"title":"Morning Circuit","workoutType":"Strength","durationMin":30,"caloriesBurned":4999,"verificationMethod":"AI-verified"}
                """;
        mockMvc.perform(post("/api/v1/workouts/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inflated))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pointsAwarded", is(20)))
                .andExpect(jsonPath("$.data.duplicate", is(false)));

        List<WorkoutLog> logs = workoutLogRepository.findByUserIdOrderByCompletedAtDesc(user.getId());
        assertEquals(1, logs.size());
        assertTrue(logs.get(0).getCaloriesBurned() < 500, "Server must recalculate calories instead of persisting 4999");
        assertTrue(logs.get(0).getNotes().contains("Client-assisted (AI Camera)"));
        assertFalse(logs.get(0).getNotes().contains("Verification: AI-verified"));

        // Duplicate completion awards 0 points
        mockMvc.perform(post("/api/v1/workouts/complete-recommended")
                        .header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(inflated))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pointsAwarded", is(0)))
                .andExpect(jsonPath("$.data.duplicate", is(true)));
    }
}
