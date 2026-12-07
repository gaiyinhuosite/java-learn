package io.github.gaiyinhuosite.ledger;

import java.util.Objects;
import java.util.function.Function;

/**
 * JDBC coordinates. {@link #fromEnvironment()} reads {@code JDBC_URL}, {@code JDBC_USER}, and
 * {@code JDBC_PASSWORD}. A missing or blank URL or user falls back to an in-memory H2 database
 * owned by {@code sa}. The password falls back to empty only when the variable is unset; a blank
 * password is kept.
 *
 * <p>The default URL sets {@code DB_CLOSE_DELAY=-1} so H2 does not drop the in-memory database
 * during a moment when the pool holds no open connection, and {@code LOCK_TIMEOUT=10000} so a
 * stuck row lock fails in 10 seconds instead of waiting forever.
 */
public record JdbcSettings(String url, String user, String password) {

    public static final String URL_ENV = "JDBC_URL";
    public static final String USER_ENV = "JDBC_USER";
    public static final String PASSWORD_ENV = "JDBC_PASSWORD";

    public static final String DEFAULT_URL = "jdbc:h2:mem:ledger;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000";
    public static final String DEFAULT_USER = "sa";
    public static final String DEFAULT_PASSWORD = "";

    public JdbcSettings {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(password, "password");
        if (url.isBlank()) {
            throw new IllegalArgumentException("url");
        }
        if (user.isBlank()) {
            throw new IllegalArgumentException("user");
        }
    }

    public static JdbcSettings fromEnvironment() {
        return from(System::getenv);
    }

    static JdbcSettings from(Function<String, String> env) {
        Objects.requireNonNull(env, "env");
        String url = env.apply(URL_ENV);
        String user = env.apply(USER_ENV);
        String password = env.apply(PASSWORD_ENV);
        return new JdbcSettings(
                blankToDefault(url, DEFAULT_URL),
                blankToDefault(user, DEFAULT_USER),
                password == null ? DEFAULT_PASSWORD : password);
    }

    private static String blankToDefault(String value, String fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }
        return value;
    }
}
