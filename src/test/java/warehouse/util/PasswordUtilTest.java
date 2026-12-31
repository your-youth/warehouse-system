package warehouse.util;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PasswordUtilTest {

    @Test
    void correctPasswordMatches() {
        String hash = PasswordUtil.hash("secret");
        assertTrue(PasswordUtil.matches("secret", hash));
    }

    @Test
    void wrongPasswordDoesNotMatch() {
        String hash = PasswordUtil.hash("secret");
        assertFalse(PasswordUtil.matches("Secret", hash));
    }

    @Test
    void hashIsNotPlainText() {
        assertNotEquals("secret", PasswordUtil.hash("secret"));
    }

    @Test
    void samePasswordGetsDifferentHashes() {
        assertNotEquals(PasswordUtil.hash("1234"), PasswordUtil.hash("1234"));
    }

    @Test
    void oldSha256HashStillWorks() {
        String sha256Of1234 = "03ac674216f3e15c761ee1a5e255f067953623c8b388b4459e13f978d7c846f4";
        assertTrue(PasswordUtil.matches("1234", sha256Of1234));
        assertFalse(PasswordUtil.matches("4321", sha256Of1234));
    }
}
