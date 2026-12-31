package warehouse.integration;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import warehouse.dao.AgentDao;
import warehouse.dao.NotificationDao;
import warehouse.dao.OwnerDao;
import warehouse.dao.RatingDao;
import warehouse.dao.RentalContractDao;
import warehouse.dao.TenantDao;
import warehouse.dao.UserDao;
import warehouse.dao.WarehouseDao;
import warehouse.model.Agent;
import warehouse.model.ClimateCondition;
import warehouse.model.ContractStatus;
import warehouse.model.NotificationType;
import warehouse.model.Owner;
import warehouse.model.RentalContract;
import warehouse.model.Role;
import warehouse.model.Tenant;
import warehouse.model.User;
import warehouse.model.Warehouse;
import warehouse.model.WarehouseCategory;
import warehouse.model.WarehouseStatus;
import warehouse.service.AuthService;
import warehouse.service.NotificationService;
import warehouse.service.RatingService;
import warehouse.service.RentalService;
import warehouse.service.ReportService;
import warehouse.service.UserService;
import warehouse.service.WarehouseService;
import warehouse.util.HibernateUtil;
import warehouse.util.PasswordUtil;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class RentalIntegrationTest {

    private static final String PASSWORD = "test1234";

    private static SessionFactory sessionFactory;

    private final Set<Long> userIds = new LinkedHashSet<>();
    private final Set<Long> warehouseIds = new LinkedHashSet<>();

    private UserService userService;
    private String suffix;

    @BeforeAll
    static void connect() {
        try {
            sessionFactory = HibernateUtil.getSessionFactory();
        } catch (RuntimeException e) {
            sessionFactory = null;
        }
    }

    @BeforeEach
    void setUp() {
        assumeTrue(sessionFactory != null, "PostgreSQL is not reachable, integration tests skipped");
        suffix = "it" + System.nanoTime();

        UserDao userDao = new UserDao(sessionFactory);
        User admin = new User("admin" + suffix, PasswordUtil.hash(PASSWORD), Role.ADMIN);
        userDao.save(admin);
        userIds.add(admin.getId());
        userService = new UserService(userDao, new OwnerDao(sessionFactory), new AgentDao(sessionFactory), loginAs(admin));
    }

    @AfterEach
    void cleanUp() {
        if (sessionFactory == null || userIds.isEmpty()) {
            return;
        }
        String users = join(userIds);
        String warehouses = warehouseIds.isEmpty() ? "-1" : join(warehouseIds);
        try (Session session = sessionFactory.openSession()) {
            var tx = session.beginTransaction();
            for (String sql : List.of(
                    "delete from notifications where recipient_id in (" + users + ")",
                    "delete from ratings where agent_id in (" + users + ")",
                    "create temp table it_tenants on commit drop as"
                            + " select tenant_id from rental_contracts where warehouse_id in (" + warehouses + ")",
                    "delete from rental_contracts where warehouse_id in (" + warehouses + ")",
                    "delete from tenants where id in (select tenant_id from it_tenants)",
                    "delete from warehouse_agents where warehouse_id in (" + warehouses + ")",
                    "delete from warehouses where id in (" + warehouses + ")",
                    "delete from agents where id in (" + users + ")",
                    "delete from owners where id in (" + users + ")",
                    "delete from users where id in (" + users + ")")) {
                session.createNativeMutationQuery(sql).executeUpdate();
            }
            tx.commit();
        }
    }

    @Test
    void createdUsersCanLogInWithTheirRole() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent agent = agent("Maria", "Petrova");
        AuthService auth = new AuthService(new UserDao(sessionFactory));

        assertTrue(auth.login(owner.getUsername(), PASSWORD) instanceof Owner);
        assertTrue(auth.login(agent.getUsername(), PASSWORD) instanceof Agent);
        assertThrows(IllegalArgumentException.class, () -> auth.login(owner.getUsername(), "wrong"));
    }

    @Test
    void fullRentalFlowFromRequestToReport() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent agent = agent("Maria", "Petrova");
        Warehouse warehouse = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(warehouse, agent);

        RentalContract request = rental(agent).createRequest(freeWarehouseOf(agent), new Tenant("Dimitar", "Stoyanov", "0877"),
                LocalDate.now(), LocalDate.now().plusMonths(3));
        assertEquals(ContractStatus.PENDING, request.getStatus());
        assertEquals(1, count(agent, NotificationType.NEW_RENTAL_REQUEST));

        RentalContract contract = rental(agent).confirm(request);
        assertEquals(ContractStatus.ACTIVE, contract.getStatus());
        assertEquals(WarehouseStatus.RENTED, new WarehouseDao(sessionFactory).findById(warehouse.getId()).orElseThrow().getStatus());
        assertEquals(1, count(owner, NotificationType.WAREHOUSE_RENTED));

        List<RentalContract> ownerReport = reports(owner).getContracts(LocalDate.now().withDayOfMonth(1),
                LocalDate.now().plusDays(1));
        assertEquals(1, ownerReport.size());
        assertEquals(new BigDecimal("6000.00"), ownerReport.get(0).getTotalPrice());
    }

    @Test
    void unassignedAgentCannotRequestWarehouse() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent assigned = agent("Maria", "Petrova");
        Agent other = agent("Ivan", "Georgiev");
        Warehouse warehouse = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(warehouse, assigned);
        Warehouse free = freeWarehouseOf(assigned);

        assertThrows(IllegalStateException.class, () -> rental(other).createRequest(free,
                new Tenant("X", "Y", "1"),
                LocalDate.now(), LocalDate.now().plusMonths(1)));
    }

    @Test
    void parallelRequestsCreateOnlyOneContract() throws InterruptedException {
        Owner owner = owner("Georgi", "Ivanov");
        Agent first = agent("Maria", "Petrova");
        Agent second = agent("Ivan", "Georgiev");
        Warehouse warehouse = warehouse(owner, "bul. Slivnitsa 8, Varna", 3000);
        warehouses(owner).assignAgent(warehouse, first);
        warehouses(owner).assignAgent(warehouse, second);
        Warehouse free = freeWarehouseOf(first);

        AtomicInteger created = new AtomicInteger();
        AtomicInteger blocked = new AtomicInteger();
        runInParallel(8, i -> {
            Agent agent = i % 2 == 0 ? first : second;
            try {
                rental(agent).createRequest(free, new Tenant("Parallel", "Tenant" + i, "1"),
                LocalDate.now().plusDays(1), LocalDate.now().plusMonths(2));
                created.incrementAndGet();
            } catch (IllegalStateException e) {
                blocked.incrementAndGet();
            }
        });

        assertEquals(1, created.get());
        assertEquals(7, blocked.get());
    }

    @Test
    void parallelConfirmationsSucceedOnlyOnce() throws InterruptedException {
        Owner owner = owner("Georgi", "Ivanov");
        Agent first = agent("Maria", "Petrova");
        Agent second = agent("Ivan", "Georgiev");
        Warehouse warehouse = warehouse(owner, "bul. Slivnitsa 8, Varna", 3000);
        warehouses(owner).assignAgent(warehouse, first);
        warehouses(owner).assignAgent(warehouse, second);
        RentalContract request = rental(first).createRequest(freeWarehouseOf(first), new Tenant("Dimitar", "Stoyanov", "0877"),
                LocalDate.now(), LocalDate.now().plusMonths(1));

        AtomicInteger confirmed = new AtomicInteger();
        AtomicInteger blocked = new AtomicInteger();
        runInParallel(2, i -> {
            try {
                rental(i == 0 ? first : second).confirm(request);
                confirmed.incrementAndGet();
            } catch (IllegalStateException e) {
                blocked.incrementAndGet();
            }
        });

        assertEquals(1, confirmed.get());
        assertEquals(1, blocked.get());
    }

    @Test
    void cancellingFromOutdatedScreenIsRefused() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent first = agent("Maria", "Petrova");
        Agent second = agent("Ivan", "Georgiev");
        Warehouse warehouse = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(warehouse, first);
        warehouses(owner).assignAgent(warehouse, second);
        RentalContract request = rental(first).createRequest(freeWarehouseOf(first), new Tenant("Dimitar", "Stoyanov", "0877"),
                LocalDate.now(), LocalDate.now().plusMonths(1));
        RentalContract outdated = rental(first).getMyContracts().get(0);
        rental(second).confirm(request);

        assertThrows(IllegalStateException.class, () -> rental(first).cancel(outdated));

        assertEquals(ContractStatus.ACTIVE, statusOf(request));
        assertEquals(WarehouseStatus.RENTED, new WarehouseDao(sessionFactory).findById(warehouse.getId()).orElseThrow().getStatus());
    }

    @Test
    void cancellingActiveContractFreesWarehouse() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent agent = agent("Maria", "Petrova");
        Warehouse warehouse = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(warehouse, agent);
        RentalContract request = rental(agent).createRequest(freeWarehouseOf(agent), new Tenant("Dimitar", "Stoyanov", "0877"),
                LocalDate.now(), LocalDate.now().plusMonths(1));
        rental(agent).confirm(request);

        rental(agent).cancel(rental(agent).getMyContracts().get(0));

        assertEquals(ContractStatus.CANCELLED, statusOf(request));
        assertEquals(WarehouseStatus.FREE, new WarehouseDao(sessionFactory).findById(warehouse.getId()).orElseThrow().getStatus());
    }

    @Test
    void cancellingPendingRequestKeepsWarehouseFree() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent agent = agent("Maria", "Petrova");
        Warehouse warehouse = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(warehouse, agent);
        RentalContract request = rental(agent).createRequest(freeWarehouseOf(agent), new Tenant("Dimitar", "Stoyanov", "0877"),
                LocalDate.now(), LocalDate.now().plusMonths(1));

        rental(agent).cancel(request);

        assertEquals(ContractStatus.CANCELLED, statusOf(request));
        assertEquals(WarehouseStatus.FREE, new WarehouseDao(sessionFactory).findById(warehouse.getId()).orElseThrow().getStatus());
    }

    @Test
    void finishedContractExpiresAndFreesWarehouse() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent agent = agent("Maria", "Petrova");
        Warehouse warehouse = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(warehouse, agent);
        RentalContract request = rental(agent).createRequest(freeWarehouseOf(agent),
                new Tenant("Dimitar", "Stoyanov", "0877"), LocalDate.now(), LocalDate.now().plusMonths(1));
        rental(agent).confirm(request);

        RentalContractDao contractDao = new RentalContractDao(sessionFactory);
        assertTrue(contractDao.expire(request.getId()));

        assertEquals(ContractStatus.EXPIRED, statusOf(request));
        assertEquals(1, rental(agent).getMyFreeWarehouses().size());
        assertTrue(!contractDao.expire(request.getId()));
    }

    @Test
    void editingRentedWarehouseKeepsItsStatus() {
        Owner owner = owner("Georgi", "Ivanov");
        Agent agent = agent("Maria", "Petrova");
        Warehouse outdated = warehouse(owner, "bul. Vitosha 45, Sofia", 2000);
        warehouses(owner).assignAgent(outdated, agent);
        rental(agent).confirm(rental(agent).createRequest(freeWarehouseOf(agent),
                new Tenant("Dimitar", "Stoyanov", "0877"), LocalDate.now(), LocalDate.now().plusMonths(1)));

        warehouses(owner).updateWarehouse(outdated, "New address", 300, 7, null, null, null, BigDecimal.TEN);

        Warehouse saved = new WarehouseDao(sessionFactory).findById(outdated.getId()).orElseThrow();
        assertEquals("New address", saved.getAddress());
        assertEquals(WarehouseStatus.RENTED, saved.getStatus());
    }

    @Test
    void resetPasswordWorksAtTheNextLogin() {
        Owner owner = owner("Georgi", "Ivanov");

        userService.resetPassword(owner, "other1234");

        AuthService auth = new AuthService(new UserDao(sessionFactory));
        assertThrows(IllegalArgumentException.class, () -> auth.login(owner.getUsername(), PASSWORD));
        assertTrue(auth.login(owner.getUsername(), "other1234") instanceof Owner);
    }

    @Test
    void ownersAndAgentsSeeOnlyTheirOwnData() {
        Owner ownerA = owner("Georgi", "Ivanov");
        Owner ownerB = owner("Elena", "Dimitrova");
        Agent agentA = agent("Maria", "Petrova");
        Agent agentB = agent("Ivan", "Georgiev");
        Warehouse sofia = warehouse(ownerA, "bul. Vitosha 45, Sofia", 2000);
        Warehouse varna = warehouse(ownerB, "bul. Slivnitsa 8, Varna", 3000);
        warehouses(ownerA).assignAgent(sofia, agentA);
        warehouses(ownerB).assignAgent(varna, agentB);

        RentalContract request = rental(agentA).createRequest(freeWarehouseOf(agentA), new Tenant("Dimitar", "Stoyanov", "0877"),
                LocalDate.now(), LocalDate.now().plusMonths(2));
        rental(agentA).confirm(request);

        assertEquals(List.of(sofia.getId()), ids(warehouses(ownerA).getMyWarehouses()));
        assertEquals(List.of(varna.getId()), ids(warehouses(ownerB).getMyWarehouses()));
        assertEquals(0, count(agentB, NotificationType.NEW_RENTAL_REQUEST));
        assertEquals(0, notifications(ownerB).getMyNotifications().size());
        assertTrue(rental(agentB).getMyContracts().isEmpty());
        assertTrue(reports(ownerB).getContracts(LocalDate.now().withDayOfMonth(1), LocalDate.now().plusDays(1)).isEmpty());
    }

    @Test
    void tenantHistoryIsFilteredForOwners() {
        Owner ownerA = owner("Georgi", "Ivanov");
        Owner ownerB = owner("Elena", "Dimitrova");
        Agent agentA = agent("Maria", "Petrova");
        Agent agentB = agent("Ivan", "Georgiev");
        warehouses(ownerA).assignAgent(warehouse(ownerA, "bul. Vitosha 45, Sofia", 2000), agentA);
        warehouses(ownerB).assignAgent(warehouse(ownerB, "bul. Slivnitsa 8, Varna", 3000), agentB);

        Tenant tenant = new Tenant("Dimitar", "Stoyanov", "0877");
        rental(agentA).confirm(rental(agentA).createRequest(freeWarehouseOf(agentA), tenant,
                LocalDate.now(), LocalDate.now().plusMonths(1)));
        Tenant saved = new TenantDao(sessionFactory).findById(tenant.getId()).orElseThrow();
        rental(agentB).confirm(rental(agentB).createRequest(freeWarehouseOf(agentB), saved,
                LocalDate.now(), LocalDate.now().plusMonths(1)));

        assertEquals(2, reports(agentA).getTenantHistory(saved).size());
        assertEquals(1, reports(ownerA).getTenantHistory(saved).size());
    }

    // Every user has their own AuthService, as if each one worked on a separate computer
    private AuthService loginAs(User user) {
        AuthService auth = new AuthService(new UserDao(sessionFactory));
        auth.login(user.getUsername(), PASSWORD);
        return auth;
    }

    private RentalService rental(Agent agent) {
        return new RentalService(new RentalContractDao(sessionFactory), new TenantDao(sessionFactory), loginAs(agent));
    }

    private WarehouseService warehouses(Owner owner) {
        return new WarehouseService(new WarehouseDao(sessionFactory), new AgentDao(sessionFactory), loginAs(owner));
    }

    private NotificationService notifications(User user) {
        return new NotificationService(new NotificationDao(sessionFactory), new RentalContractDao(sessionFactory),
                loginAs(user));
    }

    private ReportService reports(User user) {
        AuthService auth = loginAs(user);
        return new ReportService(new RentalContractDao(sessionFactory), new WarehouseDao(sessionFactory),
                new OwnerDao(sessionFactory), new TenantDao(sessionFactory),
                new RatingService(new RatingDao(sessionFactory), auth), auth);
    }

    private Owner owner(String firstName, String lastName) {
        Owner owner = userService.createOwner("owner" + suffix + userIds.size(), PASSWORD, firstName, lastName, "", "");
        userIds.add(owner.getId());
        return owner;
    }

    private Agent agent(String firstName, String lastName) {
        Agent agent = userService.createAgent("agent" + suffix + userIds.size(), PASSWORD, firstName, lastName, "", "", 10);
        userIds.add(agent.getId());
        return agent;
    }

    private Warehouse warehouse(Owner owner, String address, double price) {
        Warehouse warehouse = warehouses(owner).addWarehouse(address, 250, 8, ClimateCondition.NORMAL,
                "General", WarehouseCategory.A, BigDecimal.valueOf(price));
        warehouseIds.add(warehouse.getId());
        return warehouse;
    }

    private Warehouse freeWarehouseOf(Agent agent) {
        return rental(agent).getMyFreeWarehouses().stream()
                .filter(w -> warehouseIds.contains(w.getId()))
                .findFirst()
                .orElseThrow();
    }

    private long count(User user, NotificationType type) {
        return notifications(user).getMyNotifications().stream().filter(n -> n.getType() == type).count();
    }

    private static ContractStatus statusOf(RentalContract contract) {
        return new RentalContractDao(sessionFactory).findById(contract.getId()).orElseThrow().getStatus();
    }

    private static List<Long> ids(List<Warehouse> warehouses) {
        return warehouses.stream().map(Warehouse::getId).toList();
    }

    private static String join(Set<Long> ids) {
        return String.join(",", ids.stream().map(String::valueOf).toList());
    }

    private interface Task {
        void run(int index);
    }

    private static void runInParallel(int threads, Task task) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Throwable> errors = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            int index = i;
            pool.submit(() -> {
                try {
                    start.await();
                    task.run(index);
                } catch (Throwable e) {
                    synchronized (errors) {
                        errors.add(e);
                    }
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(60, TimeUnit.SECONDS));
        assertTrue(errors.isEmpty(), "Unexpected errors: " + errors);
    }
}
