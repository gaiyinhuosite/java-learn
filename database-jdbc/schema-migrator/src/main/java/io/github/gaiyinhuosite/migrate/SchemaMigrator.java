package io.github.gaiyinhuosite.migrate;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

/**
 * Applies pending migrations in version order. Each file runs in its own
 * transaction together with the history insert. A checksum change, a missing
 * applied file, or a hole in the version sequence stops the run.
 */
public final class SchemaMigrator {

    public static final String HISTORY_TABLE = "schema_history";

    private final DataSource dataSource;
    private final List<Migration> migrations;

    public SchemaMigrator(DataSource dataSource, List<Migration> migrations) {
        this.dataSource = dataSource;
        this.migrations = List.copyOf(migrations);
    }

    public MigrationInfo info() {
        try (Connection conn = dataSource.getConnection()) {
            ensureHistory(conn);
            return plan(conn);
        } catch (SQLException failure) {
            throw new MigrationException("cannot read migration history", failure);
        }
    }

    public List<Migration> migrate() {
        try (Connection conn = dataSource.getConnection()) {
            ensureHistory(conn);
            MigrationInfo info = plan(conn);
            List<Migration> applied = new ArrayList<>();
            for (Migration pending : info.pending()) {
                applyOne(conn, pending);
                applied.add(pending);
            }
            return List.copyOf(applied);
        } catch (SQLException failure) {
            throw new MigrationException("migration failed", failure);
        }
    }

    private MigrationInfo plan(Connection conn) throws SQLException {
        List<AppliedMigration> history = readHistory(conn);
        Map<Integer, AppliedMigration> byVersion = new HashMap<>();
        for (AppliedMigration row : history) {
            if (!row.success()) {
                throw new MigrationException("version " + row.version() + " previously failed");
            }
            byVersion.put(row.version(), row);
        }
        Map<Integer, Migration> files = new HashMap<>();
        for (Migration migration : migrations) {
            files.put(migration.version(), migration);
        }
        for (AppliedMigration row : history) {
            Migration file = files.get(row.version());
            if (file == null) {
                throw new MigrationException("applied migration V" + row.version() + " is missing from the scan");
            }
            if (!file.checksum().equals(row.checksum())) {
                throw new MigrationException(
                        "checksum mismatch for " + file.script() + ": history " + row.checksum()
                                + " file " + file.checksum());
            }
        }
        int appliedMax = 0;
        for (AppliedMigration row : history) {
            appliedMax = Math.max(appliedMax, row.version());
        }
        List<Migration> pending = new ArrayList<>();
        for (Migration migration : migrations) {
            AppliedMigration row = byVersion.get(migration.version());
            if (row != null) {
                continue;
            }
            if (migration.version() < appliedMax) {
                throw new MigrationException(
                        "out of order: " + migration.script() + " is older than applied version " + appliedMax);
            }
            pending.add(migration);
        }
        if (appliedMax > 0) {
            for (int version = 1; version <= appliedMax; version++) {
                if (!byVersion.containsKey(version)) {
                    throw new MigrationException("applied history is missing version " + version);
                }
            }
        }
        return new MigrationInfo(history, pending);
    }

    private void applyOne(Connection conn, Migration migration) throws SQLException {
        boolean previous = conn.getAutoCommit();
        conn.setAutoCommit(false);
        long started = System.nanoTime();
        try {
            List<String> statements = SqlSplitter.split(migration.sql());
            try (Statement statement = conn.createStatement()) {
                for (String sql : statements) {
                    statement.execute(sql);
                }
            }
            insertHistory(conn, migration, started, true);
            conn.commit();
        } catch (SQLException | RuntimeException failure) {
            conn.rollback();
            throw new MigrationException("failed " + migration.script() + ": " + failure.getMessage(), failure);
        } finally {
            conn.setAutoCommit(previous);
        }
    }

    private void ensureHistory(Connection conn) throws SQLException {
        try (Statement statement = conn.createStatement()) {
            statement.execute(
                    """
                    CREATE TABLE IF NOT EXISTS schema_history (
                      installed_rank INT PRIMARY KEY,
                      version INT NOT NULL UNIQUE,
                      description VARCHAR(200) NOT NULL,
                      script VARCHAR(200) NOT NULL,
                      checksum CHAR(64) NOT NULL,
                      installed_on TIMESTAMP NOT NULL,
                      execution_ms INT NOT NULL,
                      success BOOLEAN NOT NULL
                    )
                    """);
        }
    }

    private List<AppliedMigration> readHistory(Connection conn) throws SQLException {
        List<AppliedMigration> rows = new ArrayList<>();
        try (Statement statement = conn.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT version, description, script, checksum, success FROM schema_history ORDER BY version")) {
            while (rs.next()) {
                rows.add(new AppliedMigration(
                        rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getBoolean(5)));
            }
        }
        return rows;
    }

    private void insertHistory(Connection conn, Migration migration, long startedNanos, boolean success)
            throws SQLException {
        int rank;
        try (Statement statement = conn.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COALESCE(MAX(installed_rank), 0) FROM schema_history")) {
            rs.next();
            rank = rs.getInt(1) + 1;
        }
        int elapsed = (int) Math.min(Integer.MAX_VALUE, (System.nanoTime() - startedNanos) / 1_000_000L);
        try (PreparedStatement insert = conn.prepareStatement(
                """
                INSERT INTO schema_history
                  (installed_rank, version, description, script, checksum, installed_on, execution_ms, success)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            insert.setInt(1, rank);
            insert.setInt(2, migration.version());
            insert.setString(3, migration.description());
            insert.setString(4, migration.script());
            insert.setString(5, migration.checksum());
            insert.setTimestamp(6, Timestamp.from(Instant.now()));
            insert.setInt(7, elapsed);
            insert.setBoolean(8, success);
            insert.executeUpdate();
        }
    }
}
