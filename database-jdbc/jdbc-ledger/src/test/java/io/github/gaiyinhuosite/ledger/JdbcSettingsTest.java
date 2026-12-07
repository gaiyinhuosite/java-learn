package io.github.gaiyinhuosite.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JdbcSettingsTest {

    @Test
    void missingValuesFallBackToInMemoryH2() {
        JdbcSettings settings = JdbcSettings.from(name -> null);
        assertEquals(JdbcSettings.DEFAULT_URL, settings.url());
        assertEquals("sa", settings.user());
        assertEquals("", settings.password());
        assertEquals("jdbc:h2:mem:ledger;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", settings.url());
    }

    @Test
    void blankUrlAndUserFallBackButABlankPasswordIsKept() {
        Map<String, String> env = new HashMap<>();
        env.put(JdbcSettings.URL_ENV, " ");
        env.put(JdbcSettings.USER_ENV, "");
        env.put(JdbcSettings.PASSWORD_ENV, "");
        JdbcSettings settings = JdbcSettings.from(env::get);
        assertEquals(JdbcSettings.DEFAULT_URL, settings.url());
        assertEquals(JdbcSettings.DEFAULT_USER, settings.user());
        assertEquals("", settings.password());
    }

    @Test
    void environmentOverridesTheDefaults() {
        Map<String, String> env = new HashMap<>();
        env.put(JdbcSettings.URL_ENV, "jdbc:h2:file:./ledger-data;LOCK_TIMEOUT=10000");
        env.put(JdbcSettings.USER_ENV, "ledger");
        env.put(JdbcSettings.PASSWORD_ENV, "secret");
        JdbcSettings settings = JdbcSettings.from(env::get);
        assertEquals("jdbc:h2:file:./ledger-data;LOCK_TIMEOUT=10000", settings.url());
        assertEquals("ledger", settings.user());
        assertEquals("secret", settings.password());
    }

    @Test
    void fromEnvironmentAgreesWithTheProcessEnvironment() {
        JdbcSettings settings = JdbcSettings.fromEnvironment();
        assertEquals(JdbcSettings.from(System::getenv), settings);
    }

    @Test
    void blankUrlIsRejectedOnTheRecord() {
        assertThrows(IllegalArgumentException.class, () -> new JdbcSettings(" ", "sa", ""));
    }
}
