package io.github.gaiyinhuosite.migrate;

import java.util.Objects;
import java.util.function.Function;

/** JDBC coordinates. {@code JDBC_URL}, {@code JDBC_USER}, and {@code JDBC_PASSWORD} override the defaults. */
public record JdbcSettings(String url, String user, String password) {

    public static final String DEFAULT_URL = "jdbc:h2:mem:schema_migrator;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000";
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
        String url = env.apply("JDBC_URL");
        String user = env.apply("JDBC_USER");
        String password = env.apply("JDBC_PASSWORD");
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
