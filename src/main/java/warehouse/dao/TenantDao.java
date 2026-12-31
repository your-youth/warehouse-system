package warehouse.dao;

import org.hibernate.Session;
import org.hibernate.SessionFactory;
import warehouse.model.Tenant;

import java.util.List;

public class TenantDao extends GenericDao<Tenant> {

    public TenantDao(SessionFactory sessionFactory) {
        super(Tenant.class, sessionFactory);
    }

    public List<Tenant> search(String text) {
        try (Session session = sessionFactory.openSession()) {
            return session.createQuery(
                            "from Tenant t where lower(t.firstName) like :text or lower(t.lastName) like :text"
                                    + " or lower(t.companyName) like :text or t.phone like :text", Tenant.class)
                    .setParameter("text", "%" + text.toLowerCase() + "%")
                    .list();
        }
    }
}
