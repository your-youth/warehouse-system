package warehouse;

import javafx.application.Application;
import javafx.scene.control.Alert;
import javafx.stage.Stage;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.hibernate.SessionFactory;
import warehouse.dao.AgentDao;
import warehouse.dao.NotificationDao;
import warehouse.dao.OwnerDao;
import warehouse.dao.RatingDao;
import warehouse.dao.RentalContractDao;
import warehouse.dao.TenantDao;
import warehouse.dao.UserDao;
import warehouse.dao.WarehouseDao;
import warehouse.service.AuthService;
import warehouse.service.NotificationService;
import warehouse.service.RatingService;
import warehouse.service.RentalService;
import warehouse.service.ReportService;
import warehouse.service.UserService;
import warehouse.service.WarehouseService;
import warehouse.util.DataInitializer;
import warehouse.util.HibernateUtil;
import warehouse.util.ViewManager;

public class MainApp extends Application {

    private static final Logger log = LogManager.getLogger(MainApp.class);

    @Override
    public void start(Stage stage) {
        try {
            createViewManager(stage).showLogin();
        } catch (RuntimeException e) {
            log.error("The application could not start", e);
            Alert alert = new Alert(Alert.AlertType.ERROR,
                    "The application could not start. Check that PostgreSQL is running and db.properties is correct.");
            alert.setHeaderText(null);
            alert.showAndWait();
        }
    }

    // The only place where DAOs and services are created: one object of each, passed through constructors
    private ViewManager createViewManager(Stage stage) {
        SessionFactory sessionFactory = HibernateUtil.getSessionFactory();

        UserDao userDao = new UserDao(sessionFactory);
        OwnerDao ownerDao = new OwnerDao(sessionFactory);
        AgentDao agentDao = new AgentDao(sessionFactory);
        WarehouseDao warehouseDao = new WarehouseDao(sessionFactory);
        RatingDao ratingDao = new RatingDao(sessionFactory);
        TenantDao tenantDao = new TenantDao(sessionFactory);
        RentalContractDao contractDao = new RentalContractDao(sessionFactory);
        NotificationDao notificationDao = new NotificationDao(sessionFactory);

        new DataInitializer(userDao).ensureAdminExists();

        AuthService authService = new AuthService(userDao);
        UserService userService = new UserService(userDao, ownerDao, agentDao, authService);
        WarehouseService warehouseService = new WarehouseService(warehouseDao, agentDao, authService);
        RatingService ratingService = new RatingService(ratingDao, authService);
        RentalService rentalService = new RentalService(contractDao, tenantDao, authService);
        NotificationService notificationService = new NotificationService(notificationDao, contractDao, authService);
        ReportService reportService = new ReportService(contractDao, warehouseDao, ownerDao, tenantDao,
                ratingService, authService);

        return new ViewManager(stage, authService, userService, warehouseService, ratingService,
                rentalService, notificationService, reportService);
    }

    @Override
    public void stop() {
        HibernateUtil.shutdown();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
