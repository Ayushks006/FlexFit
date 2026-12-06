package com.flexfit.desktop.service;

import com.flexfit.desktop.model.FitnessProfileModel;
import com.flexfit.desktop.model.UserSession;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

public class SessionManager {

    private static final SessionManager INSTANCE = new SessionManager();

    private UserSession currentSession;
    private final List<Consumer<UserSession>> sessionListeners = new ArrayList<>();

    private SessionManager() {
    }

    public static SessionManager getInstance() {
        return INSTANCE;
    }

    public void startSession(UserSession session) {
        synchronized (this) {
            this.currentSession = session;
        }
        notifyListeners();
    }

    public void updateProfile(FitnessProfileModel updatedProfile) {
        boolean updated = false;
        synchronized (this) {
            if (this.currentSession != null) {
                this.currentSession.setProfile(updatedProfile);
                updated = true;
            }
        }
        if (updated) {
            notifyListeners();
        }
    }

    public void clearSession() {
        synchronized (this) {
            this.currentSession = null;
        }
        notifyListeners();
    }

    public synchronized UserSession getSession() {
        return currentSession;
    }

    public synchronized boolean isLoggedIn() {
        return currentSession != null && currentSession.isAuthenticated();
    }

    public synchronized String getToken() {
        return currentSession != null ? currentSession.getToken() : null;
    }

    public synchronized void addSessionListener(Consumer<UserSession> listener) {
        if (listener != null && !sessionListeners.contains(listener)) {
            sessionListeners.add(listener);
        }
    }

    public synchronized void removeSessionListener(Consumer<UserSession> listener) {
        sessionListeners.remove(listener);
    }

    private void notifyListeners() {
        List<Consumer<UserSession>> snapshot;
        UserSession sessionSnapshot;
        synchronized (this) {
            snapshot = List.copyOf(sessionListeners);
            sessionSnapshot = currentSession;
        }
        for (Consumer<UserSession> listener : snapshot) {
            try {
                listener.accept(sessionSnapshot);
            } catch (Exception e) {
                e.printStackTrace();
            }
        }
    }
}
