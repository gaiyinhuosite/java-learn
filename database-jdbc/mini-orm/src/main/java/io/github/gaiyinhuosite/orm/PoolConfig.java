package io.github.gaiyinhuosite.orm;

import java.time.Duration;
import java.util.Objects;
import java.util.function.Function;

/**
 * JDBC coordinates and pool bounds. {@link #fromEnvironment()} reads {@code JDBC_URL},
 * {@code JDBC_USER}, and {@code JDBC_PASSWORD}. A missing or blank URL or user falls back to an
 * in-memory H2 database owned by {@code sa}. The password falls back to empty only when the
 * variable is unset; a blank password is kept.
 *
 * <p>The default URL sets {@code DB_CLOSE_DELAY=-1} so H2 does not drop the in-memory database
 * during a moment when the pool holds no open connection, and {@code LOCK_TIMEOUT=10000} so a
 * stuck row lock fails in 10 seconds instead of waiting forever.
 *
 * <p>A zero {@code leakDetectionThreshold} turns leak warnings off. A negative threshold is rejected.
 */
public record PoolConfig(
        String url,
        String user,
        String password,
        int minSize,
        int maxSize,
        Duration borrowTimeout,
        Duration validationTimeout,
        Duration leakDetectionThreshold) {

    public static final String URL_ENV = "JDBC_URL";
    public static final String USER_ENV = "JDBC_USER";
    public static final String PASSWORD_ENV = "JDBC_PASSWORD";

    public static final String DEFAULT_URL = "jdbc:h2:mem:miniorm;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000";
    public static final String DEFAULT_USER = "sa";
    public static final String DEFAULT_PASSWORD = "";

    public static final int DEFAULT_MIN_SIZE = 1;
    public static final int DEFAULT_MAX_SIZE = 8;
    public static final Duration DEFAULT_BORROW_TIMEOUT = Duration.ofSeconds(5);
    public static final Duration DEFAULT_VALIDATION_TIMEOUT = Duration.ofSeconds(1);
    public static final Duration DEFAULT_LEAK_THRESHOLD = Duration.ofSeconds(30);

    public PoolConfig {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(password, "password");
        Objects.requireNonNull(borrowTimeout, "borrowTimeout");
        Objects.requireNonNull(validationTimeout, "validationTimeout");
        Objects.requireNonNull(leakDetectionThreshold, "leakDetectionThreshold");
        if (url.isBlank()) {
            throw new IllegalArgumentException("url");
        }
        if (user.isBlank()) {
            throw new IllegalArgumentException("user");
        }
        if (minSize < 0) {
            throw new IllegalArgumentException("minSize");
        }
        if (maxSize < 1) {
            throw new IllegalArgumentException("maxSize");
        }
        if (minSize > maxSize) {
            throw new IllegalArgumentException("minSize");
        }
        if (borrowTimeout.isZero() || borrowTimeout.isNegative()) {
            throw new IllegalArgumentException("borrowTimeout");
        }
        if (validationTimeout.isZero() || validationTimeout.isNegative()) {
            throw new IllegalArgumentException("validationTimeout");
        }
        if (leakDetectionThreshold.isNegative()) {
            throw new IllegalArgumentException("leakDetectionThreshold");
        }
    }

    public static PoolConfig fromEnvironment() {
        return from(System::getenv);
    }

    /**
     * In-memory H2 database. {@code database} is checked as an identifier before it is placed in
     * the URL. Leak detection is off; pass a positive threshold on the record when a test or a
     * caller wants warnings.
     */
    public static PoolConfig inMemory(String database, int minSize, int maxSize, Duration borrowTimeout) {
        Identifiers.require(database);
        return new PoolConfig(
                "jdbc:h2:mem:" + database + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000",
                DEFAULT_USER,
                DEFAULT_PASSWORD,
                minSize,
                maxSize,
                borrowTimeout,
                DEFAULT_VALIDATION_TIMEOUT,
                Duration.ZERO);
    }

    static PoolConfig from(Function<String, String> env) {
        Objects.requireNonNull(env, "env");
        String url = env.apply(URL_ENV);
        String user = env.apply(USER_ENV);
        String password = env.apply(PASSWORD_ENV);
        return new PoolConfig(
                blankToDefault(url, DEFAULT_URL),
                blankToDefault(user, DEFAULT_USER),
                password == null ? DEFAULT_PASSWORD : password,
                DEFAULT_MIN_SIZE,
                DEFAULT_MAX_SIZE,
                DEFAULT_BORROW_TIMEOUT,
                DEFAULT_VALIDATION_TIMEOUT,
                DEFAULT_LEAK_THRESHOLD);
    }

    private static String blankToDefault(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value;
    }
}
