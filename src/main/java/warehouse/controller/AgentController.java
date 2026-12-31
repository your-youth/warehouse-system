package warehouse.controller;

import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Tab;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import warehouse.model.ContractStatus;
import warehouse.model.Notification;
import warehouse.model.RentalContract;
import warehouse.model.Warehouse;
import warehouse.service.AuthService;
import warehouse.service.NotificationService;
import warehouse.service.RentalService;
import warehouse.util.ViewManager;

import java.time.format.DateTimeFormatter;

import static warehouse.controller.FormHelper.column;
import static warehouse.controller.FormHelper.money;
import static warehouse.controller.FormHelper.run;

public class AgentController {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    @FXML private Label welcomeLabel;

    @FXML private TableView<Warehouse> warehouseTable;
    @FXML private TableColumn<Warehouse, String> whAddressColumn;
    @FXML private TableColumn<Warehouse, String> whAreaColumn;
    @FXML private TableColumn<Warehouse, String> whHeightColumn;
    @FXML private TableColumn<Warehouse, String> whClimateColumn;
    @FXML private TableColumn<Warehouse, String> whCategoryColumn;
    @FXML private TableColumn<Warehouse, String> whPriceColumn;
    @FXML private TableColumn<Warehouse, String> whOwnerColumn;
    @FXML private Label warehouseMessage;

    @FXML private TableView<RentalContract> contractTable;
    @FXML private TableColumn<RentalContract, String> cWarehouseColumn;
    @FXML private TableColumn<RentalContract, String> cTenantColumn;
    @FXML private TableColumn<RentalContract, String> cStartColumn;
    @FXML private TableColumn<RentalContract, String> cEndColumn;
    @FXML private TableColumn<RentalContract, String> cTotalColumn;
    @FXML private TableColumn<RentalContract, String> cCommissionColumn;
    @FXML private TableColumn<RentalContract, String> cStatusColumn;
    @FXML private Label contractMessage;

    @FXML private Tab notificationsTab;
    @FXML private ListView<Notification> notificationList;

    private final ViewManager viewManager;
    private final AuthService authService;
    private final RentalService rentalService;
    private final NotificationService notificationService;

    public AgentController(ViewManager viewManager, AuthService authService,
                           RentalService rentalService, NotificationService notificationService) {
        this.viewManager = viewManager;
        this.authService = authService;
        this.rentalService = rentalService;
        this.notificationService = notificationService;
    }

    @FXML
    private void initialize() {
        welcomeLabel.setText("Welcome, " + authService.requireAgent().getFullName());

        column(whAddressColumn, Warehouse::getAddress);
        column(whAreaColumn, w -> w.getArea());
        column(whHeightColumn, w -> w.getHeight());
        column(whClimateColumn, Warehouse::getClimateCondition);
        column(whCategoryColumn, Warehouse::getCategory);
        column(whPriceColumn, w -> money(w.getPricePerMonth()));
        column(whOwnerColumn, w -> w.getOwner().getFullName());

        column(cWarehouseColumn, c -> c.getWarehouse().getAddress());
        column(cTenantColumn, c -> c.getTenant().getFullName());
        column(cStartColumn, RentalContract::getStartDate);
        column(cEndColumn, RentalContract::getEndDate);
        column(cTotalColumn, c -> money(c.getTotalPrice()));
        column(cCommissionColumn, c -> money(c.getAgentCommission()));
        column(cStatusColumn, RentalContract::getStatus);

        notificationList.setCellFactory(list -> new ListCell<>() {
            @Override
            protected void updateItem(Notification n, boolean empty) {
                super.updateItem(n, empty);
                getStyleClass().remove("unread");
                if (empty || n == null) {
                    setText(null);
                    return;
                }
                setText(n.getCreatedAt().format(DATE_TIME) + "   " + n.getMessage());
                setWrapText(true);
                if (!n.isRead()) {
                    getStyleClass().add("unread");
                }
            }
        });

        refresh();
    }

    @FXML
    private void handleRefresh() {
        refresh();
    }

    @FXML
    private void handleRent() {
        warehouseMessage.setText("");
        run(warehouseMessage, () -> {
            Warehouse warehouse = warehouseTable.getSelectionModel().getSelectedItem();
            if (warehouse == null) {
                throw new IllegalArgumentException("Please select a warehouse first.");
            }
            viewManager.showRentalForm(warehouse);
        });
        refresh();
    }

    @FXML
    private void handleConfirmRequest() {
        contractMessage.setText("");
        run(contractMessage, () -> {
            RentalContract request = selectedContract();
            rentalService.confirm(request);
            showInfo("Contract confirmed. The warehouse at " + request.getWarehouse().getAddress()
                    + " is now rented and the owner has been notified.");
        });
        refresh();
    }

    @FXML
    private void handleCancelContract() {
        contractMessage.setText("");
        run(contractMessage, () -> {
            RentalContract contract = selectedContract();
            String what = contract.getStatus() == ContractStatus.PENDING ? "request" : "contract";
            if (askYesNo("Cancel the " + what + " for " + contract.getWarehouse().getAddress() + "?")) {
                rentalService.cancel(contract);
            }
        });
        refresh();
    }

    @FXML
    private void handleMarkAllRead() {
        run(contractMessage, notificationService::markAllRead);
        refresh();
    }

    @FXML
    private void handleChangePassword() {
        viewManager.showChangePassword();
    }

    @FXML
    private void handleLogout() {
        authService.logout();
        viewManager.showLogin();
    }

    private void refresh() {
        run(warehouseMessage, () -> {
            warehouseTable.getItems().setAll(rentalService.getMyFreeWarehouses());
            contractTable.getItems().setAll(rentalService.getMyContracts());
            notificationList.getItems().setAll(notificationService.getMyNotifications());
            long unread = notificationService.countUnread();
            notificationsTab.setText(unread > 0 ? "Notifications (" + unread + ")" : "Notifications");
        });
    }

    private RentalContract selectedContract() {
        RentalContract contract = contractTable.getSelectionModel().getSelectedItem();
        if (contract == null) {
            throw new IllegalArgumentException("Please select a contract first.");
        }
        return contract;
    }

    private boolean askYesNo(String question) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, question, ButtonType.YES, ButtonType.NO);
        alert.setHeaderText(null);
        return alert.showAndWait().orElse(ButtonType.NO) == ButtonType.YES;
    }

    private void showInfo(String text) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION, text);
        alert.setHeaderText(null);
        alert.showAndWait();
    }
}
