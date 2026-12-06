package com.flexfit.desktop.controller;

import com.flexfit.desktop.model.UserSession;
import com.flexfit.desktop.service.BackendClient;
import com.flexfit.desktop.service.ScreenManager;
import com.flexfit.desktop.service.SessionManager;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;

public class LoginController {

    @FXML
    private TextField usernameOrEmailField;

    @FXML
    private PasswordField passwordField;

    @FXML
    private TextField passwordVisibleField;

    @FXML
    private CheckBox passwordToggleCheckbox;

    @FXML
    private Button signInButton;

    @FXML
    private ProgressIndicator loadingIndicator;

    @FXML
    private VBox errorBox;

    @FXML
    private Label errorLabel;

    private final BackendClient backendClient = BackendClient.getSharedInstance();
    private java.util.concurrent.CompletableFuture<UserSession> activeLoginFuture;

    @FXML
    public void initialize() {
        // Sync password field and visible text field
        passwordVisibleField.managedProperty().bind(passwordToggleCheckbox.selectedProperty());
        passwordVisibleField.visibleProperty().bind(passwordToggleCheckbox.selectedProperty());

        passwordField.managedProperty().bind(passwordToggleCheckbox.selectedProperty().not());
        passwordField.visibleProperty().bind(passwordToggleCheckbox.selectedProperty().not());

        passwordVisibleField.textProperty().bindBidirectional(passwordField.textProperty());
    }

    @FXML
    private void handleLogin() {
        String usernameOrEmail = usernameOrEmailField.getText() != null ? usernameOrEmailField.getText().trim() : "";
        String password = passwordField.getText() != null ? passwordField.getText() : "";

        if (usernameOrEmail.isBlank()) {
            showError("Please enter your username or email address.");
            return;
        }

        if (password.isBlank()) {
            showError("Please enter your password.");
            return;
        }

        hideError();
        setLoading(true);
        cancelPendingRequest();

        java.util.concurrent.CompletableFuture<UserSession> future = backendClient.loginAsync(usernameOrEmail, password);
        activeLoginFuture = future;
        future.thenAccept(userSession -> Platform.runLater(() -> {
                    if (future.isCancelled() || signInButton.getScene() == null || activeLoginFuture != future) {
                        return;
                    }
                    setLoading(false);
                    SessionManager.getInstance().startSession(userSession);
                    ScreenManager.getInstance().showDashboard();
                }))
                .exceptionally(throwable -> {
                    Platform.runLater(() -> {
                        if (future.isCancelled() || signInButton.getScene() == null || activeLoginFuture != future) {
                            return;
                        }
                        setLoading(false);
                        Throwable cause = throwable.getCause() != null ? throwable.getCause() : throwable;
                        String msg = cause.getMessage();
                        showError(msg != null && !msg.isBlank() ? msg : "Login failed. Please verify credentials and backend connectivity.");
                    });
                    return null;
                });
    }

    @FXML
    private void handleNavigateRegister() {
        cancelPendingRequest();
        ScreenManager.getInstance().showRegistration();
    }

    @FXML
    private void handleNavigateBack() {
        cancelPendingRequest();
        ScreenManager.getInstance().showWelcome();
    }

    private void cancelPendingRequest() {
        if (activeLoginFuture != null && !activeLoginFuture.isDone()) {
            activeLoginFuture.cancel(true);
        }
        activeLoginFuture = null;
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorBox.setVisible(true);
        errorBox.setManaged(true);
    }

    private void hideError() {
        errorBox.setVisible(false);
        errorBox.setManaged(false);
    }

    private void setLoading(boolean loading) {
        signInButton.setDisable(loading);
        loadingIndicator.setVisible(loading);
        loadingIndicator.setManaged(loading);
    }
}
