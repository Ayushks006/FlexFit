package com.flexfit.backend;

import com.flexfit.backend.entity.User;
import com.flexfit.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class WebCoachControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;

    @BeforeEach
    void setUp() {
        userRepository.save(new User("Coach Redirect User", "coachpageuser", "coachpage@example.com", "hash"));
    }

    @Test
    @DisplayName("Unauthenticated GET /coach redirects to /login")
    void testUnauthenticatedCoachPageRedirectsToLogin() throws Exception {
        mockMvc.perform(get("/coach"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrlPattern("**/login"));
    }

    @Test
    @WithMockUser(username = "coachpageuser")
    @DisplayName("Authenticated GET /coach redirects to /workouts")
    void testAuthenticatedCoachRedirectsToWorkouts() throws Exception {
        mockMvc.perform(get("/coach"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/workouts"));
    }

    @Test
    @WithMockUser(username = "coachpageuser")
    @DisplayName("Dashboard sidebar no longer renders standalone AI Coach link")
    void testDashboardSidebarExcludesStandaloneCoachLink() throws Exception {
        mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andExpect(content().string(not(containsString("AI Coach"))));
    }
}
