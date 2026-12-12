package io.github.gaiyinhuosite.pool;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.TimeUnit;

/**
 * Compares opening a fresh H2 connection on every checkout with borrowing one from the pool.
 * The pool keeps a single physical connection and hands the same one out again.
 */
public final class Main {

    private static final int ITERATIONS = 200;

    private Main() {}

    public static void main(String[] args) throws Exception {
        String url = "jdbc:h2:mem:pool-demo;DB_CLOSE_DELAY=-1";
        long rawMs = timeRaw(url, ITERATIONS);
        PoolConfig config = PoolConfig.builder(url)
                .username("sa")
                .password("")
                .minIdle(0)
                .maxPoolSize(4)
                .connectionTimeoutMs(5_000)
                .idleTimeoutMs(60_000)
                .maxLifetimeMs(1_800_000)
                .leakDetectionThresholdMs(0)
                .build();
        try (MiniDataSource pool = MiniDataSource.open(config)) {
            long pooledMs = timePooled(pool, ITERATIONS);
            PoolStats stats = pool.stats();
            System.out.println("raw  checkouts=" + ITERATIONS + " elapsedMs=" + rawMs);
            System.out.println("pool checkouts=" + ITERATIONS
                    + " elapsedMs=" + pooledMs
                    + " created=" + stats.totalCreated()
                    + " borrowed=" + stats.totalBorrowed()
                    + " idle=" + stats.idle()
                    + " active=" + stats.active()
                    + " total=" + stats.total());
        }
    }

    private static long timeRaw(String url, int iterations) throws SQLException {
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
                ping(connection);
            }
        }
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static long timePooled(MiniDataSource pool, int iterations) throws SQLException {
        long start = System.nanoTime();
        for (int i = 0; i < iterations; i++) {
            try (Connection connection = pool.getConnection()) {
                ping(connection);
            }
        }
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    private static void ping(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rows = statement.executeQuery("SELECT 1")) {
            if (!rows.next() || rows.getInt(1) != 1) {
                throw new SQLException("unexpected ping result");
            }
        }
    }
}
