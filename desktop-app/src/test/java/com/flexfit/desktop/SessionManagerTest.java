package com.flexfit.desktop;

import com.flexfit.desktop.model.FitnessProfileModel;
import com.flexfit.desktop.model.UserSession;
import com.flexfit.desktop.service.SessionManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

class SessionManagerTest {

    private SessionManager sessionManager;
    private final List<Consumer<UserSession>> registeredListeners = new ArrayList<>();

    @BeforeEach
    void setUp() {
        sessionManager = SessionManager.getInstance();
        sessionManager.clearSession();
    }

    @AfterEach
    void tearDown() {
        for (Consumer<UserSession> l : registeredListeners) {
            sessionManager.removeSessionListener(l);
        }
        registeredListeners.clear();
        sessionManager.clearSession();
    }

    @Test
    @DisplayName("SessionManager starts session, stores JWT token, and notifies registered listeners")
    void testSessionLifecycle() {
        AtomicBoolean listenerNotified = new AtomicBoolean(false);
        Consumer<UserSession> listener = session -> {
            if (session != null) {
                listenerNotified.set(true);
            }
        };
        registeredListeners.add(listener);
        sessionManager.addSessionListener(listener);

        FitnessProfileModel profile = new FitnessProfileModel();
        profile.setFitnessGoal("Muscle gain");
        profile.setCurrentWeightKg(new BigDecimal("75.0"));
        profile.setHeightCm(new BigDecimal("180.0"));

        UserSession userSession = new UserSession(
                1L, "Jordan Smith", "jsmith", "jordan@flexfit.test", "ROLE_USER", "mock-jwt-token-xyz", profile
        );

        sessionManager.startSession(userSession);

        assertTrue(sessionManager.isLoggedIn());
        assertEquals("mock-jwt-token-xyz", sessionManager.getToken());
        assertEquals("jsmith", sessionManager.getSession().getUsername());
        assertEquals(new BigDecimal("23.1"), sessionManager.getSession().getProfile().getBmi());
        assertTrue(listenerNotified.get());

        // Update profile
        profile.setCurrentWeightKg(new BigDecimal("78.0"));
        sessionManager.updateProfile(profile);
        assertEquals(new BigDecimal("78.0"), sessionManager.getSession().getProfile().getCurrentWeightKg());

        // Clear session on logout
        sessionManager.clearSession();
        assertFalse(sessionManager.isLoggedIn());
        assertNull(sessionManager.getToken());
        assertNull(sessionManager.getSession());
    }

    @Test
    @DisplayName("SessionManager removes listeners cleanly and supports self-deregistration during notification")
    @SuppressWarnings("unchecked")
    void testListenerDeregistrationAndSnapshotSafety() {
        AtomicInteger callCount = new AtomicInteger(0);
        Consumer<UserSession>[] holder = new Consumer[1];
        holder[0] = session -> {
            callCount.incrementAndGet();
            sessionManager.removeSessionListener(holder[0]);
        };
        registeredListeners.add(holder[0]);
        sessionManager.addSessionListener(holder[0]);

        UserSession userSession = new UserSession(
                2L, "Test User", "tuser", "t@flexfit.test", "ROLE_USER", "tok", null);

        sessionManager.startSession(userSession);
        sessionManager.clearSession();

        assertEquals(1, callCount.get(), "Removed listener must not be called again");
    }
}
