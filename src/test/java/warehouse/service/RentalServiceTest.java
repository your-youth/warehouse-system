package warehouse.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import warehouse.dao.RentalContractDao;
import warehouse.model.Agent;
import warehouse.model.ContractStatus;
import warehouse.model.Notification;
import warehouse.model.NotificationType;
import warehouse.model.Owner;
import warehouse.model.RentalContract;
import warehouse.model.Tenant;
import warehouse.model.Warehouse;
import warehouse.model.WarehouseStatus;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RentalServiceTest {

    private FakeContractDao contractDao;
    private RentalService service;

    private Owner owner;
    private Agent agent;
    private Agent otherAgent;
    private Warehouse warehouse;
    private Tenant tenant;
    private LocalDate start;

    @BeforeEach
    void setUp() {
        owner = TestData.owner(1, "Ivanov");
        agent = TestData.agent(2, "Petrova", 10);
        otherAgent = TestData.agent(3, "Georgieva", 5);
        warehouse = TestData.warehouse(10, owner, 2000);
        tenant = new Tenant("Dimitar", "Stoyanov", "0877");
        start = LocalDate.now().plusDays(1);

        contractDao = new FakeContractDao();
        contractDao.assignedAgents = List.of(agent, otherAgent);
        service = serviceOf(agent);
    }

    @Test
    void rejectsMissingDates() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createRequest(warehouse, tenant, null, start.plusMonths(1)));
    }

    @Test
    void rejectsEndDateBeforeStartDate() {
        assertThrows(IllegalArgumentException.class,
                () -> service.createRequest(warehouse, tenant, start, start.minusDays(1)));
    }

    @Test
    void rejectsStartDateInThePast() {
        LocalDate yesterday = LocalDate.now().minusDays(1);
        assertThrows(IllegalArgumentException.class,
                () -> service.createRequest(warehouse, tenant, yesterday, yesterday.plusMonths(1)));
    }

    @Test
    void rejectsWarehouseThatIsAlreadyRented() {
        warehouse.setStatus(WarehouseStatus.RENTED);
        assertThrows(IllegalStateException.class,
                () -> service.createRequest(warehouse, tenant, start, start.plusMonths(1)));
    }

    @Test
    void rejectsAgentNotAssignedToWarehouse() {
        contractDao.agentAssigned = false;
        assertThrows(IllegalStateException.class,
                () -> service.createRequest(warehouse, tenant, start, start.plusMonths(1)));
    }

    @Test
    void newRequestIsPendingAndNotifiesEveryAssignedAgent() {
        RentalContract request = service.createRequest(warehouse, tenant, start, start.plusMonths(3));

        assertEquals(ContractStatus.PENDING, request.getStatus());
        assertSame(request, contractDao.savedRequest);
        assertEquals(2, contractDao.savedNotifications.size());
        assertTrue(contractDao.savedNotifications.stream()
                .allMatch(n -> n.getType() == NotificationType.NEW_RENTAL_REQUEST && n.getContract() == request));
        assertEquals(List.of(agent, otherAgent),
                contractDao.savedNotifications.stream().map(Notification::getRecipient).toList());
        assertEquals(WarehouseStatus.FREE, warehouse.getStatus());
    }

    @Test
    void confirmingRequestRentsWarehouseAndNotifiesOwner() {
        RentalContract request = service.createRequest(warehouse, tenant, start, start.plusMonths(3));

        RentalContract contract = serviceOf(otherAgent).confirm(request);

        assertEquals(ContractStatus.ACTIVE, contract.getStatus());
        assertEquals(WarehouseStatus.RENTED, warehouse.getStatus());
        assertEquals(owner, contractDao.confirmNotification.getRecipient());
        assertEquals(NotificationType.WAREHOUSE_RENTED, contractDao.confirmNotification.getType());
    }

    @Test
    void onlyPendingRequestsCanBeConfirmed() {
        RentalContract request = service.createRequest(warehouse, tenant, start, start.plusMonths(3));
        request.setStatus(ContractStatus.ACTIVE);

        assertThrows(IllegalStateException.class, () -> service.confirm(request));
    }

    @Test
    void cancelPassesTheStatusSeenByTheAgent() {
        RentalContract contract = new RentalContract(warehouse, tenant, agent, start, start.plusMonths(1));
        service.cancel(contract);
        assertEquals(ContractStatus.PENDING, contractDao.cancelExpectedStatus);

        contract.setStatus(ContractStatus.ACTIVE);
        service.cancel(contract);
        assertEquals(ContractStatus.ACTIVE, contractDao.cancelExpectedStatus);
    }

    @Test
    void finishedContractsCannotBeCancelled() {
        RentalContract contract = new RentalContract(warehouse, tenant, agent, start, start.plusMonths(1));

        for (ContractStatus status : List.of(ContractStatus.EXPIRED, ContractStatus.CANCELLED)) {
            contract.setStatus(status);
            assertThrows(IllegalStateException.class, () -> service.cancel(contract));
        }
        assertEquals(null, contractDao.cancelExpectedStatus);
    }

    @Test
    void ownerCannotCreateRequests() {
        RentalService asOwner = new RentalService(contractDao, null, TestData.loggedIn(owner));

        assertThrows(IllegalStateException.class,
                () -> asOwner.createRequest(warehouse, tenant, start, start.plusMonths(1)));
    }

    @Test
    void everyFinishedContractIsExpired() {
        RentalContract contract = new RentalContract(warehouse, tenant, agent, start.minusMonths(2), start.minusDays(5));
        contractDao.finished = List.of(TestData.withId(contract, 100));

        service.expireFinishedContracts();

        assertEquals(List.of(100L), contractDao.expiredIds);
    }

    private RentalService serviceOf(Agent user) {
        return new RentalService(contractDao, null, TestData.loggedIn(user));
    }

    private static class FakeContractDao extends RentalContractDao {
        FakeContractDao() {
            super(null);
        }

        boolean agentAssigned = true;
        List<Agent> assignedAgents = new ArrayList<>();
        RentalContract savedRequest;
        List<Notification> savedNotifications = new ArrayList<>();
        Notification confirmNotification;
        ContractStatus cancelExpectedStatus;
        List<RentalContract> finished = List.of();
        List<Long> expiredIds = new ArrayList<>();

        @Override
        public List<RentalContract> findActiveEndingBefore(LocalDate date) {
            return finished;
        }

        @Override
        public boolean expire(Long contractId) {
            return expiredIds.add(contractId);
        }

        @Override
        public boolean isAgentAssigned(Agent agent, Warehouse warehouse) {
            return agentAssigned;
        }

        @Override
        public List<Agent> findAgentsAssignedTo(Warehouse warehouse) {
            return assignedAgents;
        }

        @Override
        public RentalContract saveRequest(RentalContract contract, List<Notification> notifications) {
            savedRequest = contract;
            savedNotifications = notifications;
            return contract;
        }

        @Override
        public RentalContract confirm(Long contractId, Function<RentalContract, Notification> notification) {
            savedRequest.setStatus(ContractStatus.ACTIVE);
            savedRequest.getWarehouse().setStatus(WarehouseStatus.RENTED);
            confirmNotification = notification.apply(savedRequest);
            return savedRequest;
        }

        @Override
        public RentalContract cancel(Long contractId, ContractStatus expectedStatus) {
            cancelExpectedStatus = expectedStatus;
            return null;
        }
    }
}
