package com.flexfit.backend;

import com.flexfit.backend.dto.request.MlCoachInsightsRequest;
import com.flexfit.backend.service.MlCoachClient;
import com.flexfit.backend.service.MlCoachClient.MlCoachResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestTemplate;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.util.List;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class MlCoachClientTest {

    private RestTemplate restTemplate;
    private MockRestServiceServer mockServer;
    private MlCoachClient client;

    @BeforeEach
    void setUp() {
        restTemplate = new RestTemplate();
        mockServer = MockRestServiceServer.createServer(restTemplate);
        client = new MlCoachClient(restTemplate, "http://127.0.0.1:8000");
    }

    private MlCoachInsightsRequest sampleRequest() {
        MlCoachInsightsRequest req = new MlCoachInsightsRequest();
        req.setFitnessGoal("Weight loss");
        req.setExperienceLevel("Beginner");
        req.setWorkoutLocation("Home");
        req.setDietPreference("Vegetarian");
        req.setAgeBracket("18-29");
        req.setWorkoutsCompleted7d(3);
        req.setActiveWorkoutMinutes7d(90);
        req.setCaloriesBurned7d(600);
        req.setConsecutiveActiveDays(2);
        req.setDaysWithNutritionLogs7d(4);
        req.setAverageDailyCalories(1800);
        req.setTargetCalories(1900);
        req.setAverageDailyProteinG(65.0);
        req.setTargetProteinG(90.0);
        req.setCoreTasksCompleted7d(5);
        req.setPreferredWorkoutDurationMin(30);
        req.setLimitations(List.of("mild knee discomfort"));
        return req;
    }

    @Test
    @DisplayName("Successful ML enrichment parses structured insights and sends zero PII")
    void testSuccessfulEnrichment() {
        String responseJson = """
                {
                  "success": true,
                  "insights": [
                    {"category": "consistency", "title": "Building momentum", "detail": "3 workouts logged", "priority": "medium"}
                  ],
                  "recommendations": [
                    {"category": "recovery", "title": "Cool-down stretch", "explanation": "Stretch for 5-10 min", "priority": "medium"}
                  ],
                  "model_name": "flexfit-local-coach-cpu-v1",
                  "disclaimer": "General fitness guidance only."
                }
                """;

        mockServer.expect(requestTo("http://127.0.0.1:8000/api/v1/coach/insights"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(content().contentType(MediaType.APPLICATION_JSON))
                .andExpect(content().string(containsString("workouts_completed_7d")))
                .andExpect(content().string(not(containsString("username"))))
                .andExpect(content().string(not(containsString("email"))))
                .andRespond(withSuccess(responseJson, MediaType.APPLICATION_JSON));

        MlCoachResult result = client.fetchCoachInsights(sampleRequest());
        mockServer.verify();

        assertTrue(result.available());
        assertNotNull(result.response());
        assertEquals("flexfit-local-coach-cpu-v1", result.response().getModelName());
        assertEquals(1, result.response().getInsights().size());
        assertEquals(1, result.response().getRecommendations().size());
    }

    @Test
    @DisplayName("Connection refused returns graceful unavailable result")
    void testConnectionRefused() {
        mockServer.expect(requestTo("http://127.0.0.1:8000/api/v1/coach/insights"))
                .andRespond(request -> {
                    throw new ResourceAccessException("I/O error", new ConnectException("Connection refused"));
                });

        MlCoachResult result = client.fetchCoachInsights(sampleRequest());
        assertFalse(result.available());
        assertNull(result.response());
        assertTrue(result.message().toLowerCase().contains("offline"));
    }

    @Test
    @DisplayName("Read timeout returns graceful unavailable result")
    void testTimeout() {
        mockServer.expect(requestTo("http://127.0.0.1:8000/api/v1/coach/insights"))
                .andRespond(request -> {
                    throw new ResourceAccessException("Read timed out", new SocketTimeoutException("Read timed out"));
                });

        MlCoachResult result = client.fetchCoachInsights(sampleRequest());
        assertFalse(result.available());
        assertNull(result.response());
        assertTrue(result.message().toLowerCase().contains("timed out"));
    }

    @Test
    @DisplayName("HTTP 500 from FastAPI returns graceful unavailable result")
    void testHttp500() {
        mockServer.expect(requestTo("http://127.0.0.1:8000/api/v1/coach/insights"))
                .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).body("Internal error"));

        MlCoachResult result = client.fetchCoachInsights(sampleRequest());
        assertFalse(result.available());
        assertNull(result.response());
    }

    @Test
    @DisplayName("Malformed JSON response returns graceful unavailable result")
    void testMalformedResponse() {
        mockServer.expect(requestTo("http://127.0.0.1:8000/api/v1/coach/insights"))
                .andRespond(withSuccess("{not-valid-json", MediaType.APPLICATION_JSON));

        MlCoachResult result = client.fetchCoachInsights(sampleRequest());
        assertFalse(result.available());
        assertNull(result.response());
    }
}
