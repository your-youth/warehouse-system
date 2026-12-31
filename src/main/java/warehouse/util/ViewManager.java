package warehouse.util;

import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Modality;
import javafx.stage.Stage;
import warehouse.controller.AdminController;
import warehouse.controller.AgentController;
import warehouse.controller.ChangePasswordController;
import warehouse.controller.LoginController;
import warehouse.controller.OwnerController;
import warehouse.controller.RentalFormController;
import warehouse.controller.ReportController;
import warehouse.controller.ResetPasswordController;
import warehouse.model.Role;
import warehouse.model.User;
import warehouse.model.Warehouse;
import warehouse.service.AuthService;
import warehouse.service.NotificationService;
import warehouse.service.RatingService;
import warehouse.service.RentalService;
import warehouse.service.ReportService;
import warehouse.service.UserService;
import warehouse.service.WarehouseService;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Supplier;

// Opens all windows and gives every controller the services it needs
public class ViewManager {

    private static final String VIEW_PATH = "/warehouse/view/";
    private static final String TITLE = "Warehouse Management System - ";

    private final Stage stage;

    // For each controller class: how to create it
    private final Map<Class<?>, Supplier<Object>> controllers = new HashMap<>();

    public ViewManager(Stage stage, AuthService authService, UserService userService,
                       WarehouseService warehouseService, RatingService ratingService,
                       RentalService rentalService, NotificationService notificationService,
                       ReportService reportService) {
        this.stage = stage;

        controllers.put(LoginController.class,
                () -> new LoginController(this, authService, rentalService, notificationService));
        controllers.put(AdminController.class,
                () -> new AdminController(this, authService, userService));
        controllers.put(OwnerController.class,
                () -> new OwnerController(this, authService, warehouseService, ratingService, notificationService));
        controllers.put(AgentController.class,
                () -> new AgentController(this, authService, rentalService, notificationService));
        controllers.put(RentalFormController.class, () -> new RentalFormController(rentalService));
        controllers.put(ReportController.class, () -> new ReportController(authService, reportService));
        controllers.put(ChangePasswordController.class, () -> new ChangePasswordController(authService));
        controllers.put(ResetPasswordController.class, () -> new ResetPasswordController(userService));
    }

    public void showLogin() {
        show("login.fxml", "Login", false);
    }

    public void showDashboard(Role role) {
        String fxmlFile = switch (role) {
            case ADMIN -> "admin.fxml";
            case OWNER -> "owner.fxml";
            case AGENT -> "agent.fxml";
        };
        show(fxmlFile, role.toString(), true);
    }

    public void showChangePassword() {
        FXMLLoader loader = loader("change_password.fxml");
        showDialog(load(loader), "Change password");
    }

    public void showResetPassword(User user) {
        FXMLLoader loader = loader("reset_password.fxml");
        Parent root = load(loader);
        ResetPasswordController controller = loader.getController();
        controller.init(user);
        showDialog(root, "Reset password");
    }

    public void showRentalForm(Warehouse warehouse) {
        FXMLLoader loader = loader("rental_form.fxml");
        Parent root = load(loader);
        RentalFormController controller = loader.getController();
        controller.init(warehouse);
        showDialog(root, "Rent warehouse");
    }

    private void show(String fxmlFile, String title, boolean resizable) {
        Parent root = load(loader(fxmlFile));
        stage.setScene(new Scene(root));
        stage.setTitle(TITLE + title);
        stage.setResizable(resizable);
        stage.sizeToScene();
        stage.show();
        stage.centerOnScreen();
    }

    private void showDialog(Parent root, String title) {
        Stage dialog = new Stage();
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.initOwner(stage);
        dialog.setTitle(title);
        dialog.setScene(new Scene(root));
        dialog.setResizable(false);
        dialog.showAndWait();
    }

    private FXMLLoader loader(String fxmlFile) {
        FXMLLoader loader = new FXMLLoader(getClass().getResource(VIEW_PATH + fxmlFile));
        // FXMLLoader asks here for a controller instead of calling an empty constructor
        loader.setControllerFactory(this::createController);
        return loader;
    }

    private Object createController(Class<?> type) {
        Supplier<Object> creator = controllers.get(type);
        if (creator == null) {
            throw new IllegalStateException("No controller registered for " + type.getName());
        }
        return creator.get();
    }

    private Parent load(FXMLLoader loader) {
        try {
            return loader.load();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load " + loader.getLocation(), e);
        }
    }
}
