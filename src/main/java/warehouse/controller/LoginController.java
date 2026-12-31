package warehouse.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import warehouse.model.User;
import warehouse.service.AuthService;
import warehouse.service.NotificationService;
import warehouse.service.RentalService;
import warehouse.util.ViewManager;

public class LoginController {

    private static final Logger log = LogManager.getLogger(LoginController.class);

    private final ViewManager viewManager;
    private final AuthService authService;
    private final RentalService rentalService;
    private final NotificationService notificationService;

    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Label errorLabel;

    public LoginController(ViewManager viewManager, AuthService authService,
                           RentalService rentalService, NotificationService notificationService) {
        this.viewManager = viewManager;
        this.authService = authService;
        this.rentalService = rentalService;
        this.notificationService = notificationService;
    }

    @FXML
    private void handleLogin() {
        String username = usernameField.getText().trim();
        String password = passwordField.getText();
        if (username.isEmpty() || password.isEmpty()) {
            showError("Please enter your username and password.");
            return;
        }

        try {
            User user = authService.login(username, password);
            checkContracts();
            viewManager.showDashboard(user.getRole());
        } catch (IllegalArgumentException e) {
            showError(e.getMessage());
            passwordField.clear();
        } catch (RuntimeException e) {
            log.error("Login failed", e);
            authService.logout();
            showError("Could not log in. Check the database connection.");
        }
    }

    // Done after every login, whatever the role: finish old contracts and warn about ending ones.
    // An error here must not stop the login.
    private void checkContracts() {
        try {
            rentalService.expireFinishedContracts();
            notificationService.checkExpiringContracts();
        } catch (RuntimeException e) {
            log.error("Could not check the contracts", e);
        }
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }
}
