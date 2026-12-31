package warehouse.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import warehouse.dao.RentalContractDao;
import warehouse.dao.TenantDao;
import warehouse.model.Agent;
import warehouse.model.ContractStatus;
import warehouse.model.Notification;
import warehouse.model.NotificationType;
import warehouse.model.RentalContract;
import warehouse.model.Tenant;
import warehouse.model.Warehouse;
import warehouse.model.WarehouseStatus;

import java.time.LocalDate;
import java.util.List;

public class RentalService {

    private static final Logger log = LogManager.getLogger(RentalService.class);

    private final RentalContractDao contractDao;
    private final TenantDao tenantDao;
    private final AuthService authService;

    public RentalService(RentalContractDao contractDao, TenantDao tenantDao, AuthService authService) {
        this.contractDao = contractDao;
        this.tenantDao = tenantDao;
        this.authService = authService;
    }

    public RentalContract createRequest(Warehouse warehouse, Tenant tenant,
                                        LocalDate startDate, LocalDate endDate) {
        Agent agent = authService.requireAgent();
        if (startDate == null || endDate == null) {
            throw new IllegalArgumentException("Please choose the start and end dates.");
        }
        if (!endDate.isAfter(startDate)) {
            throw new IllegalArgumentException("End date must be after the start date.");
        }
        if (startDate.isBefore(LocalDate.now())) {
            throw new IllegalArgumentException("Start date cannot be in the past.");
        }
        if (warehouse.getStatus() != WarehouseStatus.FREE) {
            throw new IllegalStateException("This warehouse is already rented.");
        }
        if (!contractDao.isAgentAssigned(agent, warehouse)) {
            throw new IllegalStateException("You are not assigned to this warehouse.");
        }

        RentalContract contract = new RentalContract(warehouse, tenant, agent, startDate, endDate);
        String message = "New rental request for " + warehouse.getAddress() + " from " + tenant.getFullName()
                + " (" + startDate + " - " + endDate + "), created by " + agent.getFullName();
        List<Notification> notifications = contractDao.findAgentsAssignedTo(warehouse).stream()
                .map(a -> new Notification(a, NotificationType.NEW_RENTAL_REQUEST, message, contract))
                .toList();

        contractDao.saveRequest(contract, notifications);
        log.info("Rental request created: warehouse id={}, tenant {}, agent {}",
                warehouse.getId(), tenant.getFullName(), agent.getUsername());
        return contract;
    }

    public RentalContract confirm(RentalContract request) {
        Agent agent = authService.requireAgent();
        if (request.getStatus() != ContractStatus.PENDING) {
            throw new IllegalStateException("Only a pending request can be confirmed.");
        }
        if (!contractDao.isAgentAssigned(agent, request.getWarehouse())) {
            throw new IllegalStateException("You are not assigned to this warehouse.");
        }
        RentalContract contract = contractDao.confirm(request.getId(), c -> new Notification(
                c.getWarehouse().getOwner(), NotificationType.WAREHOUSE_RENTED,
                "Your warehouse at " + c.getWarehouse().getAddress() + " was rented to "
                        + c.getTenant().getFullName() + " by " + agent.getFullName()
                        + " (" + c.getStartDate() + " - " + c.getEndDate() + ")",
                c));
        log.info("Rental contract id={} confirmed by {}", contract.getId(), agent.getUsername());
        return contract;
    }

    public void cancel(RentalContract contract) {
        authService.requireAgent();
        if (contract.getStatus() != ContractStatus.PENDING && contract.getStatus() != ContractStatus.ACTIVE) {
            throw new IllegalStateException("Only pending requests and active contracts can be cancelled.");
        }
        contractDao.cancel(contract.getId(), contract.getStatus());
        log.info("Rental contract id={} cancelled", contract.getId());
    }

    // Contracts whose last day has passed: the contract becomes EXPIRED and the warehouse is free again
    public void expireFinishedContracts() {
        for (RentalContract contract : contractDao.findActiveEndingBefore(LocalDate.now().minusDays(1))) {
            if (contractDao.expire(contract.getId())) {
                log.info("Rental contract id={} expired", contract.getId());
            }
        }
    }

    // A contract that is not saved; the rental form uses it to show the price
    public RentalContract preview(Warehouse warehouse, LocalDate startDate, LocalDate endDate) {
        return new RentalContract(warehouse, null, authService.requireAgent(), startDate, endDate);
    }

    public List<RentalContract> getMyContracts() {
        return contractDao.findForAgent(authService.requireAgent());
    }

    public List<Warehouse> getMyFreeWarehouses() {
        return contractDao.findFreeWarehousesAssignedTo(authService.requireAgent());
    }

    public List<Tenant> searchTenants(String text) {
        authService.requireAgent();
        return text == null || text.isBlank() ? tenantDao.findAll() : tenantDao.search(text.trim());
    }
}
