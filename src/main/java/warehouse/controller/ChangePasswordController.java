package warehouse.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import warehouse.service.AuthService;

// A logged-in user changes their own password
public class ChangePasswordController {

    private final AuthService authService;

    @FXML private PasswordField oldPasswordField;
    @FXML private PasswordField newPasswordField;
    @FXML private PasswordField repeatPasswordField;
    @FXML private Label messageLabel;

    public ChangePasswordController(AuthService authService) {
        this.authService = authService;
    }

    @FXML
    private void onSave() {
        FormHelper.run(messageLabel, () -> {
            if (!newPasswordField.getText().equals(repeatPasswordField.getText())) {
                throw new IllegalArgumentException("The new passwords are different.");
            }
            authService.changePassword(oldPasswordField.getText(), newPasswordField.getText());
            close();
        });
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void close() {
        messageLabel.getScene().getWindow().hide();
    }
}
