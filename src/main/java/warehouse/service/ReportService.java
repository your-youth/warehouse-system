package warehouse.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import warehouse.dao.OwnerDao;
import warehouse.dao.RentalContractDao;
import warehouse.dao.TenantDao;
import warehouse.dao.WarehouseDao;
import warehouse.model.Agent;
import warehouse.model.Owner;
import warehouse.model.RentalContract;
import warehouse.model.Tenant;
import warehouse.model.User;
import warehouse.model.Warehouse;
import warehouse.model.WarehouseStatus;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

public class ReportService {

    private static final Logger log = LogManager.getLogger(ReportService.class);

    public record AgentReport(String agentName, String phone, String email, double fee, double rating,
                              int contracts, BigDecimal revenue, BigDecimal commission) {
    }

    public record WarehouseReport(String address, String owner, int contracts, BigDecimal revenue) {
    }

    public record Summary(int contracts, BigDecimal revenue, BigDecimal commission,
                          long totalWarehouses, long rentedWarehouses) {

        public double occupancyPercent() {
            return totalWarehouses == 0 ? 0 : rentedWarehouses * 100.0 / totalWarehouses;
        }
    }

    private final RentalContractDao contractDao;
    private final WarehouseDao warehouseDao;
    private final OwnerDao ownerDao;
    private final TenantDao tenantDao;
    private final RatingService ratingService;
    private final AuthService authService;

    public ReportService(RentalContractDao contractDao, WarehouseDao warehouseDao,
                         OwnerDao ownerDao, TenantDao tenantDao, RatingService ratingService,
                         AuthService authService) {
        this.contractDao = contractDao;
        this.warehouseDao = warehouseDao;
        this.ownerDao = ownerDao;
        this.tenantDao = tenantDao;
        this.ratingService = ratingService;
        this.authService = authService;
    }

    public List<RentalContract> getContracts(LocalDate from, LocalDate to) {
        User viewer = authService.requireUser();
        List<RentalContract> contracts = contractDao.findStartedBetween(from, to);
        if (viewer instanceof Owner owner) {
            contracts.removeIf(c -> !c.getWarehouse().getOwner().getId().equals(owner.getId()));
        } else if (viewer instanceof Agent agent) {
            contracts.removeIf(c -> !c.getAgent().getId().equals(agent.getId()));
        }
        return contracts;
    }

    public Summary getSummary(LocalDate from, LocalDate to) {
        User viewer = authService.requireUser();
        List<RentalContract> contracts = getContracts(from, to);
        BigDecimal revenue = sum(contracts, RentalContract::getTotalPrice);
        BigDecimal commission = sum(contracts, RentalContract::getAgentCommission);

        List<Warehouse> warehouses = viewer instanceof Owner owner
                ? warehouseDao.findByOwner(owner)
                : warehouseDao.findAll();
        long rented = warehouses.stream().filter(w -> w.getStatus() == WarehouseStatus.RENTED).count();

        log.info("Report summary {} to {} for {}", from, to, viewer.getUsername());
        return new Summary(contracts.size(), revenue, commission, warehouses.size(), rented);
    }

    public List<AgentReport> getAgentReport(LocalDate from, LocalDate to) {
        Map<Long, List<RentalContract>> byAgent = new LinkedHashMap<>();
        for (RentalContract c : getContracts(from, to)) {
            byAgent.computeIfAbsent(c.getAgent().getId(), id -> new ArrayList<>()).add(c);
        }

        List<AgentReport> result = new ArrayList<>();
        for (List<RentalContract> list : byAgent.values()) {
            Agent agent = list.get(0).getAgent();
            result.add(new AgentReport(
                    agent.getFullName(),
                    agent.getPhone(),
                    agent.getEmail(),
                    agent.getFee(),
                    ratingService.getAverageRating(agent),
                    list.size(),
                    sum(list, RentalContract::getTotalPrice),
                    sum(list, RentalContract::getAgentCommission)));
        }
        result.sort(Comparator.comparing(AgentReport::revenue).reversed());
        return result;
    }

    public List<WarehouseReport> getWarehouseReport(LocalDate from, LocalDate to) {
        Map<Long, List<RentalContract>> byWarehouse = new LinkedHashMap<>();
        for (RentalContract c : getContracts(from, to)) {
            byWarehouse.computeIfAbsent(c.getWarehouse().getId(), id -> new ArrayList<>()).add(c);
        }

        List<WarehouseReport> result = new ArrayList<>();
        for (List<RentalContract> list : byWarehouse.values()) {
            Warehouse w = list.get(0).getWarehouse();
            result.add(new WarehouseReport(
                    w.getAddress(),
                    w.getOwner().getFullName(),
                    list.size(),
                    sum(list, RentalContract::getTotalPrice)));
        }
        result.sort(Comparator.comparing(WarehouseReport::revenue).reversed());
        return result;
    }

    public List<Warehouse> getAvailableWarehouses() {
        User viewer = authService.requireUser();
        List<Warehouse> warehouses;
        if (viewer instanceof Owner owner) {
            warehouses = new ArrayList<>(warehouseDao.findByOwner(owner));
            warehouses.removeIf(w -> w.getStatus() != WarehouseStatus.FREE);
        } else {
            warehouses = new ArrayList<>(warehouseDao.findFree());
        }
        warehouses.sort(Comparator.comparing(Warehouse::getAddress));
        return warehouses;
    }

    public List<Tenant> getTenants() {
        User viewer = authService.requireUser();
        List<Tenant> tenants = new ArrayList<>(viewer instanceof Owner owner
                ? contractDao.findTenantsOfOwner(owner)
                : tenantDao.findAll());
        tenants.sort(Comparator.comparing(Tenant::getFullName));
        return tenants;
    }

    public List<RentalContract> getTenantHistory(Tenant tenant) {
        User viewer = authService.requireUser();
        List<RentalContract> history = new ArrayList<>(contractDao.findByTenant(tenant));
        if (viewer instanceof Owner owner) {
            history.removeIf(c -> !c.getWarehouse().getOwner().getId().equals(owner.getId()));
        }
        log.info("Tenant history for {} requested by {}", tenant.getFullName(),
                viewer.getUsername());
        return history;
    }

    public List<Warehouse> getWarehousesOf(Owner owner) {
        if (authService.requireUser() instanceof Owner viewer && !viewer.getId().equals(owner.getId())) {
            throw new IllegalStateException("Owners can see only their own warehouses.");
        }
        List<Warehouse> warehouses = new ArrayList<>(warehouseDao.findByOwner(owner));
        warehouses.sort(Comparator.comparing(Warehouse::getAddress));
        return warehouses;
    }

    public List<Owner> getOwners() {
        User viewer = authService.requireUser();
        if (viewer instanceof Owner owner) {
            return List.of(owner);
        }
        List<Owner> owners = new ArrayList<>(ownerDao.findAll());
        owners.sort(Comparator.comparing(Owner::getFullName));
        return owners;
    }

    private BigDecimal sum(List<RentalContract> contracts, Function<RentalContract, BigDecimal> amount) {
        BigDecimal total = BigDecimal.ZERO;
        for (RentalContract contract : contracts) {
            total = total.add(amount.apply(contract));
        }
        return total;
    }
}
