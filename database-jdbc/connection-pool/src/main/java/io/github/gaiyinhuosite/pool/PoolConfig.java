package io.github.gaiyinhuosite.pool;

import java.util.Objects;
import java.util.concurrent.TimeUnit;

/**
 * Knobs for {@link MiniDataSource}. Build one with {@link #builder(String)}.
 *
 * <p>A zero {@code idleTimeoutMs}, {@code maxLifetimeMs}, or {@code leakDetectionThresholdMs}
 * turns that check off. A blank {@code validationQuery} means borrow checks
 * {@link java.sql.Connection#isValid(int)} instead of running a query. A zero
 * {@code housekeepingPeriodMs} picks a period from the timeouts that are turned on, otherwise
 * 30 seconds.
 */
public record PoolConfig(
        String jdbcUrl,
        String username,
        String password,
        int minIdle,
        int maxPoolSize,
        long connectionTimeoutMs,
        long idleTimeoutMs,
        long maxLifetimeMs,
        long leakDetectionThresholdMs,
        String validationQuery,
        long housekeepingPeriodMs,
        LeakListener leakListener) {

    public static final String DEFAULT_USERNAME = "sa";
    public static final String DEFAULT_PASSWORD = "";
    public static final int DEFAULT_MIN_IDLE = 0;
    public static final int DEFAULT_MAX_POOL_SIZE = 8;
    public static final long DEFAULT_CONNECTION_TIMEOUT_MS = 30_000L;
    public static final long DEFAULT_IDLE_TIMEOUT_MS = 600_000L;
    public static final long DEFAULT_MAX_LIFETIME_MS = 1_800_000L;
    public static final long DEFAULT_HOUSEKEEPING_PERIOD_MS = 30_000L;

    public PoolConfig {
        Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        Objects.requireNonNull(username, "username");
        Objects.requireNonNull(password, "password");
        if (jdbcUrl.isBlank()) {
            throw new IllegalArgumentException("jdbcUrl");
        }
        if (username.isBlank()) {
            throw new IllegalArgumentException("username");
        }
        if (minIdle < 0) {
            throw new IllegalArgumentException("minIdle");
        }
        if (maxPoolSize < 1) {
            throw new IllegalArgumentException("maxPoolSize");
        }
        if (minIdle > maxPoolSize) {
            throw new IllegalArgumentException("minIdle");
        }
        checkMillis("connectionTimeoutMs", connectionTimeoutMs, false);
        checkMillis("idleTimeoutMs", idleTimeoutMs, true);
        checkMillis("maxLifetimeMs", maxLifetimeMs, true);
        checkMillis("leakDetectionThresholdMs", leakDetectionThresholdMs, true);
        if (housekeepingPeriodMs < 0L || (housekeepingPeriodMs > 0L && housekeepingPeriodMs < 10L)) {
            throw new IllegalArgumentException("housekeepingPeriodMs");
        }
        if (housekeepingPeriodMs > 0L) {
            checkMillis("housekeepingPeriodMs", housekeepingPeriodMs, false);
        }
        if (validationQuery != null && validationQuery.isBlank()) {
            validationQuery = null;
        }
    }

    public static Builder builder(String jdbcUrl) {
        return new Builder(jdbcUrl);
    }

    /**
     * How often the housekeeper wakes. Explicit periods are kept. Otherwise the period tracks the
     * shortest enabled timeout, and never sleeps less than 50 ms or more than 30 s.
     */
    public long housekeepingEveryMs() {
        if (housekeepingPeriodMs > 0L) {
            return housekeepingPeriodMs;
        }
        long period = DEFAULT_HOUSEKEEPING_PERIOD_MS;
        period = sooner(period, idleTimeoutMs);
        period = sooner(period, maxLifetimeMs);
        period = sooner(period, leakDetectionThresholdMs);
        return period;
    }

    private static long sooner(long period, long timeoutMs) {
        if (timeoutMs <= 0L) {
            return period;
        }
        return Math.min(period, Math.max(50L, timeoutMs / 2L));
    }

    private static void checkMillis(String name, long value, boolean allowZero) {
        if (allowZero && value == 0L) {
            return;
        }
        if (value <= 0L) {
            throw new IllegalArgumentException(name);
        }
        try {
            if (TimeUnit.MILLISECONDS.toNanos(value) <= 0L) {
                throw new IllegalArgumentException(name);
            }
        } catch (ArithmeticException tooLarge) {
            throw new IllegalArgumentException(name, tooLarge);
        }
    }

    /** Defaults match an in-memory H2 database owned by {@code sa} with an empty password. */
    public static final class Builder {

        private final String jdbcUrl;
        private String username = DEFAULT_USERNAME;
        private String password = DEFAULT_PASSWORD;
        private int minIdle = DEFAULT_MIN_IDLE;
        private int maxPoolSize = DEFAULT_MAX_POOL_SIZE;
        private long connectionTimeoutMs = DEFAULT_CONNECTION_TIMEOUT_MS;
        private long idleTimeoutMs = DEFAULT_IDLE_TIMEOUT_MS;
        private long maxLifetimeMs = DEFAULT_MAX_LIFETIME_MS;
        private long leakDetectionThresholdMs;
        private String validationQuery;
        private long housekeepingPeriodMs;
        private LeakListener leakListener;

        private Builder(String jdbcUrl) {
            this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl");
        }

        public Builder username(String username) {
            this.username = username;
            return this;
        }

        public Builder password(String password) {
            this.password = password;
            return this;
        }

        public Builder minIdle(int minIdle) {
            this.minIdle = minIdle;
            return this;
        }

        public Builder maxPoolSize(int maxPoolSize) {
            this.maxPoolSize = maxPoolSize;
            return this;
        }

        public Builder connectionTimeoutMs(long connectionTimeoutMs) {
            this.connectionTimeoutMs = connectionTimeoutMs;
            return this;
        }

        public Builder idleTimeoutMs(long idleTimeoutMs) {
            this.idleTimeoutMs = idleTimeoutMs;
            return this;
        }

        public Builder maxLifetimeMs(long maxLifetimeMs) {
            this.maxLifetimeMs = maxLifetimeMs;
            return this;
        }

        public Builder leakDetectionThresholdMs(long leakDetectionThresholdMs) {
            this.leakDetectionThresholdMs = leakDetectionThresholdMs;
            return this;
        }

        /** Blank means {@link java.sql.Connection#isValid(int)}. A query such as {@code SELECT 1} is run as-is. */
        public Builder validationQuery(String validationQuery) {
            this.validationQuery = validationQuery;
            return this;
        }

        /** Zero asks the pool to choose a period. A positive value is milliseconds and must be at least 10. */
        public Builder housekeepingPeriodMs(long housekeepingPeriodMs) {
            this.housekeepingPeriodMs = housekeepingPeriodMs;
            return this;
        }

        public Builder leakListener(LeakListener leakListener) {
            this.leakListener = leakListener;
            return this;
        }

        public PoolConfig build() {
            return new PoolConfig(
                    jdbcUrl,
                    username,
                    password,
                    minIdle,
                    maxPoolSize,
                    connectionTimeoutMs,
                    idleTimeoutMs,
                    maxLifetimeMs,
                    leakDetectionThresholdMs,
                    validationQuery,
                    housekeepingPeriodMs,
                    leakListener);
        }
    }
}
