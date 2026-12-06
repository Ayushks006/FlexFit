package com.flexfit.backend;

import com.flexfit.backend.dto.request.MealCompletionRequest;
import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.entity.DailyTaskCompletion;
import com.flexfit.backend.entity.FitnessProfile;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.exception.GlobalExceptionHandler;
import com.flexfit.backend.repository.DailyTaskCompletionRepository;
import com.flexfit.backend.repository.FitnessProfileRepository;
import com.flexfit.backend.repository.NutritionLogRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.repository.WorkoutLogRepository;
import com.flexfit.backend.service.DailyTaskService;
import com.flexfit.backend.service.MlCoachClient;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import com.flexfit.backend.service.MlFoodVisionClient;
import com.flexfit.backend.service.MlFoodVisionClient.MlVisionResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.CannotGetJdbcConnectionException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.sql.SQLTransientConnectionException;
import java.util.Map;

import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.notNullValue;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Step7e2ReliabilityTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private GlobalExceptionHandler globalExceptionHandler;

    @Autowired
    private DailyTaskService dailyTaskService;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FitnessProfileRepository fitnessProfileRepository;

    @Autowired
    private WorkoutLogRepository workoutLogRepository;

    @Autowired
    private NutritionLogRepository nutritionLogRepository;

    @SpyBean
    private DailyTaskCompletionRepository dailyTaskCompletionRepository;

    @MockBean
    private MlFoodVisionClient mlFoodVisionClient;

    private User testUser;
    private FitnessProfile testProfile;

    @BeforeEach
    void setUp() {
        String suffix = String.valueOf(System.nanoTime());
        testUser = userRepository.save(new User(
                "Reliability User",
                "rel_user_" + suffix,
                "rel_user_" + suffix + "@example.com",
                "hash"
        ));

        FitnessProfile fp = new FitnessProfile();
        fp.setUser(testUser);
        fp.setAge(26);
        fp.setGender("Male");
        fp.setDistrict("Pune");
        fp.setState("Maharashtra");
        fp.setHeightCm(new BigDecimal("175"));
        fp.setCurrentWeightKg(new BigDecimal("72"));
        fp.setTargetWeightKg(new BigDecimal("70"));
        fp.setFitnessGoal("General fitness");
        fp.setExperienceLevel("Beginner");
        fp.setWorkoutLocation("Home");
        fp.setPreferredWorkoutDurationMin(30);
        fp.setDietPreference("Vegetarian");
        testProfile = fitnessProfileRepository.save(fp);
    }

    @AfterEach
    void tearDown() {
        if (testUser != null) {
            nutritionLogRepository.deleteAll(
                    nutritionLogRepository.findByUserIdOrderByLoggedDateDescCreatedAtDesc(testUser.getId()));
            workoutLogRepository.deleteAll(
                    workoutLogRepository.findByUserIdOrderByCompletedAtDesc(testUser.getId()));
        }
        if (testProfile != null) {
            fitnessProfileRepository.deleteById(testProfile.getId());
        }
        if (testUser != null) {
            userRepository.deleteById(testUser.getId());
        }
    }

    @Test
    @DisplayName("REST endpoints return 400 on malformed JSON, type mismatch, and missing params")
    void testHttp400ExceptionMappings() throws Exception {
        mockMvc.perform(post("/api/v1/workouts")
                        .with(user(testUser.getUsername()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{invalid-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)))
                .andExpect(jsonPath("$.status", is(400)));

        mockMvc.perform(delete("/api/v1/workouts/not-a-number")
                        .with(user(testUser.getUsername()))
                        .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)))
                .andExpect(jsonPath("$.status", is(400)));

        mockMvc.perform(get("/api/v1/nutrition/alternatives")
                        .with(user(testUser.getUsername())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.success", is(false)))
                .andExpect(jsonPath("$.status", is(400)));
    }

    @Test
    @DisplayName("GlobalExceptionHandler maps MaxUploadSizeExceededException to 413 and DB errors to 503")
    void testHttp413And503Mappings() {
        ResponseEntity<Map<String, Object>> r413 =
                globalExceptionHandler.handleMaxUploadSize(new MaxUploadSizeExceededException(5_242_880));
        assertEquals(413, r413.getStatusCode().value());
        assertEquals(false, r413.getBody().get("success"));

        ResponseEntity<Map<String, Object>> r503Jdbc =
                globalExceptionHandler.handleDatabaseUnavailable(
                        new CannotGetJdbcConnectionException("Simulated JDBC failure"));
        assertEquals(503, r503Jdbc.getStatusCode().value());
        assertEquals(false, r503Jdbc.getBody().get("success"));

        ResponseEntity<Map<String, Object>> r503Sql =
                globalExceptionHandler.handleDatabaseUnavailable(
                        new SQLTransientConnectionException("Simulated pool timeout"));
        assertEquals(503, r503Sql.getStatusCode().value());
        assertEquals(false, r503Sql.getBody().get("success"));
    }

    @Test
    @DisplayName("WebNutritionController JSON endpoints return ApiResponse JSON on malformed JSON and ML unavailability")
    void testNutritionJsonEndpointErrorResponses() throws Exception {
        // 1. Malformed JSON on /nutrition/scan/confirm returns 400 JSON (not HTML)
        mockMvc.perform(post("/nutrition/scan/confirm")
                        .with(user(testUser.getUsername()))
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success", is(false)))
                .andExpect(jsonPath("$.message", notNullValue()));

        // 2. Missing multipart file on /nutrition/scan returns structured 400 JSON
        mockMvc.perform(multipart("/nutrition/scan")
                        .with(user(testUser.getUsername()))
                        .with(csrf()))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.success", is(false)));

        // 3. ML service unavailable on /nutrition/scan returns graceful JSON fallback
        when(mlFoodVisionClient.predictFood(any(), any(), any()))
                .thenReturn(MlVisionResult.unavailable("ML service offline"));

        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), "jpg", baos);
        MockMultipartFile jpgFile = new MockMultipartFile(
                "image", "meal.jpg", "image/jpeg", baos.toByteArray());

        mockMvc.perform(multipart("/nutrition/scan")
                        .file(jpgFile)
                        .with(user(testUser.getUsername()))
                        .with(csrf()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.data.success", is(false)))
                .andExpect(jsonPath("$.data.mlServiceAvailable", is(false)))
                .andExpect(jsonPath("$.data.message", notNullValue()));
    }

    @Test
    @DisplayName("DailyTaskService rolls back WorkoutLog and NutritionLog if DailyTaskCompletion save fails")
    void testDailyTaskServiceRollbackOnFailure() {
        doThrow(new RuntimeException("Simulated DB failure on task completion"))
                .when(dailyTaskCompletionRepository).save(any(DailyTaskCompletion.class));

        assertThrows(RuntimeException.class, () ->
                dailyTaskService.completeRecommendedWorkout(
                        testUser.getUsername(), "RollBack Workout", "Strength", 30, 200, null, null));

        assertEquals(0, workoutLogRepository.countByUserId(testUser.getId()),
                "WorkoutLog must be rolled back when DailyTaskCompletion save fails");

        MealCompletionRequest mealReq = new MealCompletionRequest();
        mealReq.setMealType("Breakfast");
        mealReq.setMealName("Oats");
        mealReq.setCalories(300);
        mealReq.setProteinG(new BigDecimal("12"));
        mealReq.setCarbsG(new BigDecimal("45"));
        mealReq.setFatsG(new BigDecimal("6"));
        mealReq.setConfirmed(true);

        assertThrows(RuntimeException.class, () ->
                dailyTaskService.completeRecommendedMeal(testUser.getUsername(), mealReq));

        assertTrue(nutritionLogRepository
                        .findByUserIdOrderByLoggedDateDescCreatedAtDesc(testUser.getId()).isEmpty(),
                "NutritionLog must be rolled back when DailyTaskCompletion save fails");
    }

    @Test
    @DisplayName("MlFoodVisionClient and MlCoachClient handle null bytes, invalid URLs, null elements, and malformed JSON")
    void testMlClientResilience() {
        RestTemplate rt = new RestTemplate();
        MlFoodVisionClient visionClient = new MlFoodVisionClient(rt, "http://127.0.0.1:8000");

        // Null/empty image bytes
        MlVisionResult emptyRes = visionClient.predictFood(null, "a.jpg", "image/jpeg");
        assertFalse(emptyRes.available());

        // Invalid URL
        MlFoodVisionClient badUrlVision = new MlFoodVisionClient(rt, "http://[::1");
        MlVisionResult badUrlRes = badUrlVision.predictFood(new byte[]{1, 2, 3}, "a.jpg", "image/jpeg");
        assertFalse(badUrlRes.available());

        // Null elements inside predictions
        MockRestServiceServer server = MockRestServiceServer.createServer(rt);
        server.expect(requestTo("http://127.0.0.1:8000/api/v1/vision/predict-food"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"success\":true,\"predictions\":[null,{\"label\":\"apple_pie\",\"display_label\":\"Apple Pie\",\"confidence\":0.82,\"confidence_level\":\"High\"}]}",
                        MediaType.APPLICATION_JSON));
        MlVisionResult filteredRes = visionClient.predictFood(new byte[]{1, 2, 3}, "a.jpg", "image/jpeg");
        assertTrue(filteredRes.available());
        assertEquals(1, filteredRes.response().predictions().size());
        server.verify();

        // Malformed JSON for vision
        MockRestServiceServer badJsonServer = MockRestServiceServer.createServer(rt);
        badJsonServer.expect(requestTo("http://127.0.0.1:8000/api/v1/vision/predict-food"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("{not-json", MediaType.APPLICATION_JSON));
        MlVisionResult malformedRes = visionClient.predictFood(new byte[]{1, 2, 3}, "a.jpg", "image/jpeg");
        assertFalse(malformedRes.available());
        badJsonServer.verify();

        // MlCoachClient invalid URL & null elements
        MlCoachClient badUrlCoach = new MlCoachClient(rt, "http://[::1");
        MlCoachResult coachBadUrl = badUrlCoach.fetchCoachInsights(new MlCoachInsightsRequest());
        assertFalse(coachBadUrl.available());

        MlCoachClient coachClient = new MlCoachClient(rt, "http://127.0.0.1:8000");
        MockRestServiceServer coachServer = MockRestServiceServer.createServer(rt);
        coachServer.expect(requestTo("http://127.0.0.1:8000/api/v1/coach/insights"))
                .andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess(
                        "{\"success\":true,\"insights\":[null],\"recommendations\":[null],\"model_name\":\"coach\"}",
                        MediaType.APPLICATION_JSON));
        MlCoachResult coachFiltered = coachClient.fetchCoachInsights(new MlCoachInsightsRequest());
        assertTrue(coachFiltered.available());
        assertTrue(coachFiltered.response().getInsights().isEmpty());
        assertTrue(coachFiltered.response().getRecommendations().isEmpty());
        coachServer.verify();
    }
}
