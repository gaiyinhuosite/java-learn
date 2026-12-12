package io.github.gaiyinhuosite.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class PoolConfigTest {

    @Test
    void missingValuesFallBackToInMemoryH2() {
        PoolConfig config = PoolConfig.from(name -> null);
        assertEquals(PoolConfig.DEFAULT_URL, config.url());
        assertEquals("sa", config.user());
        assertEquals("", config.password());
        assertEquals(1, config.minSize());
        assertEquals(8, config.maxSize());
        assertEquals(Duration.ofSeconds(5), config.borrowTimeout());
        assertEquals(Duration.ofSeconds(30), config.leakDetectionThreshold());
    }

    @Test
    void blankUrlAndUserFallBackButABlankPasswordIsKept() {
        Map<String, String> env = new HashMap<>();
        env.put(PoolConfig.URL_ENV, " ");
        env.put(PoolConfig.USER_ENV, "");
        env.put(PoolConfig.PASSWORD_ENV, "");
        PoolConfig config = PoolConfig.from(env::get);
        assertEquals(PoolConfig.DEFAULT_URL, config.url());
        assertEquals(PoolConfig.DEFAULT_USER, config.user());
        assertEquals("", config.password());
    }

    @Test
    void environmentOverridesTheDefaults() {
        Map<String, String> env = new HashMap<>();
        env.put(PoolConfig.URL_ENV, "jdbc:h2:file:./mini-orm-data;LOCK_TIMEOUT=10000");
        env.put(PoolConfig.USER_ENV, "orm");
        env.put(PoolConfig.PASSWORD_ENV, "secret");
        PoolConfig config = PoolConfig.from(env::get);
        assertEquals("jdbc:h2:file:./mini-orm-data;LOCK_TIMEOUT=10000", config.url());
        assertEquals("orm", config.user());
        assertEquals("secret", config.password());
    }

    @Test
    void fromEnvironmentAgreesWithTheProcessEnvironment() {
        assertEquals(PoolConfig.from(System::getenv), PoolConfig.fromEnvironment());
    }

    @Test
    void blankUrlIsRejected() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PoolConfig(" ", "sa", "", 0, 1, Duration.ofMillis(1), Duration.ofMillis(1), Duration.ZERO));
    }

    @Test
    void minSizeCannotExceedMaxSize() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PoolConfig(
                        "jdbc:h2:mem:x", "sa", "", 3, 2, Duration.ofMillis(1), Duration.ofMillis(1), Duration.ZERO));
    }

    @Test
    void negativeLeakThresholdIsRejectedAndZeroDisablesIt() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new PoolConfig(
                        "jdbc:h2:mem:x",
                        "sa",
                        "",
                        0,
                        1,
                        Duration.ofMillis(1),
                        Duration.ofMillis(1),
                        Duration.ofMillis(-1)));
        PoolConfig disabled = PoolConfig.inMemory("catalog", 0, 1, Duration.ofMillis(50));
        assertEquals(Duration.ZERO, disabled.leakDetectionThreshold());
        assertEquals("jdbc:h2:mem:catalog;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000", disabled.url());
    }

    @Test
    void inMemoryRejectsAnUnsafeDatabaseName() {
        assertThrows(IllegalArgumentException.class, () -> PoolConfig.inMemory("a;drop", 0, 1, Duration.ofMillis(1)));
    }
}
