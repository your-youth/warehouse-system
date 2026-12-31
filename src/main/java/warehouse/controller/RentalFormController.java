package warehouse.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import warehouse.model.RentalContract;
import warehouse.model.Tenant;
import warehouse.model.Warehouse;
import warehouse.service.RentalService;

import java.time.LocalDate;

import static warehouse.controller.FormHelper.money;

public class RentalFormController {

    private static final Logger log = LogManager.getLogger(RentalFormController.class);

    @FXML private Label warehouseLabel;
    @FXML private Label warehouseDetailsLabel;
    @FXML private TextField tenantSearchField;
    @FXML private ComboBox<Tenant> tenantCombo;
    @FXML private CheckBox newTenantCheck;
    @FXML private GridPane newTenantGrid;
    @FXML private TextField firstNameField;
    @FXML private TextField lastNameField;
    @FXML private TextField phoneField;
    @FXML private TextField emailField;
    @FXML private TextField companyField;
    @FXML private DatePicker startDatePicker;
    @FXML private DatePicker endDatePicker;
    @FXML private Label totalLabel;
    @FXML private Label totalDetailsLabel;
    @FXML private Label errorLabel;

    private final RentalService rentalService;
    private Warehouse warehouse;

    public RentalFormController(RentalService rentalService) {
        this.rentalService = rentalService;
    }

    // ViewManager calls this before the window is shown
    public void init(Warehouse warehouse) {
        this.warehouse = warehouse;

        warehouseLabel.setText(warehouse.getAddress());
        warehouseDetailsLabel.setText(warehouse.getArea() + " m²  ·  "
                + (warehouse.getClimateCondition() == null ? "-" : warehouse.getClimateCondition()) + "  ·  "
                + money(warehouse.getPricePerMonth()) + " per month  ·  owner: "
                + warehouse.getOwner().getFullName());

        startDatePicker.setValue(LocalDate.now());
        endDatePicker.setValue(LocalDate.now().plusMonths(1));
        startDatePicker.valueProperty().addListener((obs, old, value) -> updateTotal());
        endDatePicker.valueProperty().addListener((obs, old, value) -> updateTotal());
        tenantSearchField.textProperty().addListener((obs, old, value) -> loadTenants(value));

        loadTenants("");
        updateTotal();
    }

    @FXML
    private void handleNewTenantToggle() {
        boolean isNew = newTenantCheck.isSelected();
        newTenantGrid.setDisable(!isNew);
        tenantCombo.setDisable(isNew);
        tenantSearchField.setDisable(isNew);
    }

    @FXML
    private void handleSave() {
        hideError();

        Tenant tenant;
        if (newTenantCheck.isSelected()) {
            if (firstNameField.getText().isBlank() || lastNameField.getText().isBlank()
                    || phoneField.getText().isBlank()) {
                showError("Please fill in the tenant's first name, last name and phone.");
                return;
            }
            tenant = new Tenant(firstNameField.getText().trim(), lastNameField.getText().trim(),
                    phoneField.getText().trim());
            tenant.setEmail(blankToNull(emailField.getText()));
            tenant.setCompanyName(blankToNull(companyField.getText()));
        } else {
            tenant = tenantCombo.getValue();
            if (tenant == null) {
                showError("Please choose a tenant or tick \"New tenant\".");
                return;
            }
        }

        try {
            RentalContract contract = rentalService.createRequest(warehouse, tenant,
                    startDatePicker.getValue(), endDatePicker.getValue());

            Alert done = new Alert(Alert.AlertType.INFORMATION,
                    "Rental request created.\nTotal: " + money(contract.getTotalPrice())
                            + "\nYour commission: " + money(contract.getAgentCommission())
                            + "\n\nConfirm it in \"My contracts\" to rent the warehouse.");
            done.setHeaderText(null);
            done.showAndWait();
            close();
        } catch (IllegalArgumentException | IllegalStateException e) {
            showError(e.getMessage());
        } catch (RuntimeException e) {
            log.error("Could not save the rental request", e);
            showError("Could not save the contract.");
        }
    }

    @FXML
    private void handleCancel() {
        close();
    }

    private void loadTenants(String text) {
        try {
            tenantCombo.getItems().setAll(rentalService.searchTenants(text));
        } catch (RuntimeException e) {
            log.error("Could not load tenants", e);
            showError("Could not load tenants.");
        }
    }

    private void updateTotal() {
        LocalDate start = startDatePicker.getValue();
        LocalDate end = endDatePicker.getValue();
        if (start == null || end == null || !end.isAfter(start)) {
            totalLabel.setText("-");
            totalDetailsLabel.setText("Choose a valid period");
            return;
        }
        RentalContract preview = rentalService.preview(warehouse, start, end);
        totalLabel.setText(money(preview.getTotalPrice()));
        totalDetailsLabel.setText(preview.getMonths() + " month(s) × "
                + money(preview.getPricePerMonth())
                + "  ·  your commission: " + money(preview.getAgentCommission()));
    }

    private void close() {
        warehouseLabel.getScene().getWindow().hide();
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.trim();
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void hideError() {
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }
}
