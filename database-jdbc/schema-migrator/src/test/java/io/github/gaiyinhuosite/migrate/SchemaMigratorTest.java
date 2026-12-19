package io.github.gaiyinhuosite.migrate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SchemaMigratorTest {

    @TempDir
    Path dir;

    @Test
    void freshApplyRunsEveryFile() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY, name VARCHAR(40));");
        write("V2__seed.sql", "INSERT INTO items (id, name) VALUES (1, 'alpha;beta');");
        SchemaMigrator migrator = migrator();
        List<Migration> applied = migrator.migrate();
        assertEquals(2, applied.size());
        assertEquals(1, count("SELECT COUNT(*) FROM items"));
        assertEquals("alpha;beta", query("SELECT name FROM items WHERE id = 1"));
        MigrationInfo info = migrator.info();
        assertEquals(2, info.applied().size());
        assertTrue(info.pending().isEmpty());
    }

    @Test
    void incrementalApplyRunsOnlyNewFiles() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY);");
        SchemaMigrator first = migrator();
        assertEquals(1, first.migrate().size());
        write("V2__more.sql", "INSERT INTO items (id) VALUES (1);");
        SchemaMigrator second = migrator();
        List<Migration> applied = second.migrate();
        assertEquals(1, applied.size());
        assertEquals(2, applied.get(0).version());
        assertEquals(1, count("SELECT COUNT(*) FROM items"));
    }

    @Test
    void checksumMismatchIsRejected() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY);");
        SchemaMigrator migrator = migrator();
        migrator.migrate();
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY, extra INT);");
        MigrationException error = assertThrows(MigrationException.class, migrator()::migrate);
        assertTrue(error.getMessage().contains("checksum mismatch"), error.getMessage());
    }

    @Test
    void failedMigrationRollsBack() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY, name VARCHAR(40));");
        write(
                "V2__bad.sql",
                """
                INSERT INTO items (id, name) VALUES (1, 'kept-out');
                INSERT INTO missing_table (id) VALUES (1);
                """);
        SchemaMigrator migrator = migrator();
        MigrationException error = assertThrows(MigrationException.class, migrator::migrate);
        assertTrue(error.getMessage().contains("V2__bad.sql"), error.getMessage());
        assertEquals(0, count("SELECT COUNT(*) FROM items"));
        assertEquals(1, count("SELECT COUNT(*) FROM schema_history"));
        write("V2__bad.sql", "INSERT INTO items (id, name) VALUES (1, 'ok');");
        assertEquals(1, migrator().migrate().size());
        assertEquals("ok", query("SELECT name FROM items WHERE id = 1"));
    }

    @Test
    void repeatRunIsANoOp() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY);");
        SchemaMigrator migrator = migrator();
        assertEquals(1, migrator.migrate().size());
        assertTrue(migrator.migrate().isEmpty());
        assertEquals(1, count("SELECT COUNT(*) FROM schema_history"));
    }

    @Test
    void missingAppliedFileIsRejected() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY);");
        write("V2__seed.sql", "INSERT INTO items (id) VALUES (1);");
        migrator().migrate();
        Files.delete(dir.resolve("V1__init.sql"));
        MigrationException error = assertThrows(MigrationException.class, () -> migrator());
        assertTrue(error.getMessage().contains("missing version"), error.getMessage());
    }

    @Test
    void outOfOrderPendingVersionIsRejected() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY);");
        write("V2__seed.sql", "INSERT INTO items (id) VALUES (1);");
        JdbcDataSource dataSource = dataSource();
        new SchemaMigrator(dataSource, MigrationScanner.fromDirectory(dir)).migrate();
        try (Connection conn = dataSource.getConnection();
                Statement statement = conn.createStatement()) {
            statement.executeUpdate("DELETE FROM schema_history WHERE version = 1");
        }
        SchemaMigrator migrator = new SchemaMigrator(dataSource, MigrationScanner.fromDirectory(dir));
        MigrationException error = assertThrows(MigrationException.class, migrator::migrate);
        assertTrue(error.getMessage().contains("out of order"), error.getMessage());
    }

    @Test
    void classpathScanFindsPackagedMigrations() {
        List<Migration> migrations =
                MigrationScanner.fromClasspath(getClass().getClassLoader(), "db/migration");
        assertEquals(3, migrations.size());
        assertEquals("V1__init.sql", migrations.get(0).script());
        assertEquals("V3__add_author.sql", migrations.get(2).script());
    }

    @Test
    void infoDoesNotApplyPendingFiles() throws Exception {
        write("V1__init.sql", "CREATE TABLE items (id INT PRIMARY KEY);");
        MigrationInfo info = migrator().info();
        assertTrue(info.applied().isEmpty());
        assertEquals(1, info.pending().size());
        assertEquals(0, count(
                "SELECT COUNT(*) FROM information_schema.tables WHERE table_name = 'ITEMS'"));
    }

    private SchemaMigrator migrator() {
        return new SchemaMigrator(shared, MigrationScanner.fromDirectory(dir));
    }

    private JdbcDataSource shared;

    private JdbcDataSource dataSource() {
        if (shared == null) {
            shared = new JdbcDataSource();
            shared.setURL("jdbc:h2:mem:mig_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
            shared.setUser("sa");
            shared.setPassword("");
        }
        return shared;
    }

    private void write(String name, String sql) throws Exception {
        dataSource();
        Files.writeString(dir.resolve(name), sql, StandardCharsets.UTF_8);
    }

    private int count(String sql) throws Exception {
        try (Connection conn = dataSource().getConnection();
                Statement statement = conn.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private String query(String sql) throws Exception {
        try (Connection conn = dataSource().getConnection();
                Statement statement = conn.createStatement();
                ResultSet rs = statement.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }
}
