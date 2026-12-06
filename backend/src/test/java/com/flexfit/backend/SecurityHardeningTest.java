package com.flexfit.backend;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.flexfit.backend.entity.Challenge;
import com.flexfit.backend.entity.User;
import com.flexfit.backend.repository.ChallengeRepository;
import com.flexfit.backend.repository.UserRepository;
import com.flexfit.backend.security.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class SecurityHardeningTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ChallengeRepository challengeRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    private User user;
    private String jwt;
    private Cookie authCookie;
    private Challenge challenge;

    @BeforeEach
    void setUp() {
        user = userRepository.save(new User(
                "Sec Tester",
                "sectester",
                "sectester@example.com",
                passwordEncoder.encode("StrongPass123!")
        ));
        jwt = jwtTokenProvider.generateToken(user.getUsername(), user.getId(), "USER");
        authCookie = new Cookie("FLEXFIT_TOKEN", jwt);

        Challenge c = new Challenge();
        c.setTitle("CSRF Verification Challenge");
        c.setDescription("Complete 2 workouts");
        c.setCategory("Consistency");
        c.setTargetCount(2);
        c.setPointsReward(40);
        c.setActive(true);
        challenge = challengeRepository.save(c);
    }

    @Test
    @DisplayName("Cookie-authenticated state-changing API requests without CSRF token are rejected with 403")
    void testCookieAuthenticatedApiWithoutCsrfRejected() throws Exception {
        mockMvc.perform(post("/api/v1/challenges/" + challenge.getId() + "/join")
                        .cookie(authCookie))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/workouts/999999")
                        .cookie(authCookie))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Cookie-authenticated API POST with valid CSRF token succeeds")
    void testCookieAuthenticatedApiWithValidCsrfSucceeds() throws Exception {
        mockMvc.perform(post("/api/v1/challenges/" + challenge.getId() + "/join")
                        .with(csrf())
                        .cookie(authCookie))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.status", is("In Progress")));
    }

    @Test
    @DisplayName("Bearer-authenticated API POST succeeds without CSRF token")
    void testBearerAuthenticatedApiSucceedsWithoutCsrf() throws Exception {
        mockMvc.perform(post("/api/v1/challenges/" + challenge.getId() + "/join")
                        .header("Authorization", "Bearer " + jwt))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success", is(true)));
    }

    @Test
    @DisplayName("API login and registration still work without CSRF token")
    void testApiLoginAndRegisterWork() throws Exception {
        String regJson = """
                {
                  "fullName": "New Api User",
                  "username": "new_api_user",
                  "email": "new_api_user@example.com",
                  "password": "StrongPass123!",
                  "confirmPassword": "StrongPass123!",
                  "age": 26,
                  "gender": "Male",
                  "district": "Central",
                  "state": "Metro",
                  "heightCm": 175.0,
                  "currentWeightKg": 74.0,
                  "targetWeightKg": 70.0,
                  "fitnessGoal": "Weight loss",
                  "experienceLevel": "Beginner",
                  "workoutLocation": "Home",
                  "preferredWorkoutDurationMin": 30,
                  "dietPreference": "Vegetarian"
                }
                """;
        mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(regJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.token", not(emptyString())));

        String loginJson = objectMapper.writeValueAsString(Map.of(
                "usernameOrEmail", "sectester",
                "password", "StrongPass123!"
        ));
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success", is(true)))
                .andExpect(jsonPath("$.data.token", not(emptyString())));
    }

    @Test
    @DisplayName("Actuator health is accessible without full details while metrics and info require authentication")
    void testActuatorSecurity() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));

        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.components").doesNotExist());

        mockMvc.perform(get("/actuator/metrics"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/actuator/info"))
                .andExpect(status().isUnauthorized());
    }
}
