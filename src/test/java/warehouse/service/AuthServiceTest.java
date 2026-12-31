package warehouse.service;

import org.junit.jupiter.api.Test;
import warehouse.dao.UserDao;
import warehouse.model.Role;
import warehouse.model.User;
import warehouse.util.PasswordUtil;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthServiceTest {

    private final AuthService service = new AuthService(new FakeUserDao());

    @Test
    void correctPasswordLogsIn() {
        User user = service.login("admin", "admin");

        assertEquals(Role.ADMIN, user.getRole());
        assertSame(user, service.getCurrentUser());
    }

    @Test
    void wrongPasswordIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.login("admin", "wrong"));
        assertNull(service.getCurrentUser());
    }

    @Test
    void unknownUserIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> service.login("nobody", "admin"));
    }

    @Test
    void logoutForgetsTheUser() {
        service.login("admin", "admin");
        service.logout();

        assertThrows(IllegalStateException.class, service::requireUser);
    }

    @Test
    void rolesAreChecked() {
        service.login("admin", "admin");

        assertEquals("admin", service.requireAdmin().getUsername());
        assertThrows(IllegalStateException.class, service::requireOwner);
        assertThrows(IllegalStateException.class, service::requireAgent);
    }

    @Test
    void changedPasswordWorksAtTheNextLogin() {
        service.login("admin", "admin");
        service.changePassword("admin", "new password");
        service.logout();

        assertThrows(IllegalArgumentException.class, () -> service.login("admin", "admin"));
        assertEquals("admin", service.login("admin", "new password").getUsername());
    }

    @Test
    void passwordIsNotChangedWithoutTheOldOne() {
        service.login("admin", "admin");

        assertThrows(IllegalArgumentException.class, () -> service.changePassword("wrong", "new password"));
        assertThrows(IllegalArgumentException.class, () -> service.changePassword("admin", "123"));
    }

    private static class FakeUserDao extends UserDao {
        private final User admin = TestData.withId(new User("admin", PasswordUtil.hash("admin"), Role.ADMIN), 1);

        FakeUserDao() {
            super(null);
        }

        @Override
        public Optional<User> findByUsername(String username) {
            return "admin".equals(username) ? Optional.of(admin) : Optional.empty();
        }

        @Override
        public Optional<User> findById(Long id) {
            return Optional.of(admin);
        }

        @Override
        public void updatePassword(Long userId, String passwordHash) {
            admin.setPassword(passwordHash);
        }
    }
}
