package warehouse.service;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import warehouse.dao.UserDao;
import warehouse.model.Agent;
import warehouse.model.Owner;
import warehouse.model.Role;
import warehouse.model.User;
import warehouse.util.PasswordUtil;

// Login, logout and the logged-in user. The other services ask it who is working now.
public class AuthService {

    public static final int MIN_PASSWORD_LENGTH = 4;

    private static final Logger log = LogManager.getLogger(AuthService.class);

    private final UserDao userDao;
    private User currentUser;

    public AuthService(UserDao userDao) {
        this.userDao = userDao;
    }

    public User login(String username, String password) {
        User user = userDao.findByUsername(username).orElse(null);
        if (user == null || !PasswordUtil.matches(password, user.getPassword())) {
            log.warn("Failed login for username: {}", username);
            throw new IllegalArgumentException("Invalid username or password.");
        }
        currentUser = user;
        log.info("User logged in: {} ({})", username, user.getRole());
        return user;
    }

    public void logout() {
        if (currentUser != null) {
            log.info("User logged out: {}", currentUser.getUsername());
        }
        currentUser = null;
    }

    public User getCurrentUser() {
        return currentUser;
    }

    public User requireUser() {
        User user = getCurrentUser();
        if (user == null) {
            throw new IllegalStateException("Please log in first.");
        }
        return user;
    }

    public User requireAdmin() {
        User user = requireUser();
        if (user.getRole() != Role.ADMIN) {
            throw new IllegalStateException("Only an administrator can do this.");
        }
        return user;
    }

    public Owner requireOwner() {
        if (requireUser() instanceof Owner owner) {
            return owner;
        }
        throw new IllegalStateException("Only a warehouse owner can do this.");
    }

    public Agent requireAgent() {
        if (requireUser() instanceof Agent agent) {
            return agent;
        }
        throw new IllegalStateException("Only a warehouse agent can do this.");
    }

    public void changePassword(String oldPassword, String newPassword) {
        User user = requireUser();
        if (!PasswordUtil.matches(oldPassword, user.getPassword())) {
            throw new IllegalArgumentException("The current password is wrong.");
        }
        checkNewPassword(newPassword);
        userDao.updatePassword(user.getId(), PasswordUtil.hash(newPassword));
        currentUser = userDao.findById(user.getId()).orElseThrow();
        log.info("Password changed by {}", user.getUsername());
    }

    static void checkNewPassword(String password) {
        if (password == null || password.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalArgumentException(
                    "Password must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }
    }
}
