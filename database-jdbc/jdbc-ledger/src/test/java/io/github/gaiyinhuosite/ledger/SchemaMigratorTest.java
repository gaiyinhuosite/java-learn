package io.github.gaiyinhuosite.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

class SchemaMigratorTest {

    @Test
    void commentsAreDroppedAndTheSemicolonIsNotPartOfTheStatement() {
        List<String> statements = SchemaMigrator.statements("""
                -- header
                CREATE TABLE t (id INT);

                -- tail
                """);
        assertEquals(1, statements.size());
        assertEquals("CREATE TABLE t (id INT)", statements.get(0));
        assertFalse(statements.get(0).contains("--"));
    }

    @Test
    void migrationScriptCreatesTheLedgerTables() throws Exception {
        String sql;
        try (InputStream in = SchemaMigrator.class.getResourceAsStream(SchemaMigrator.RESOURCE)) {
            assertTrue(in != null);
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<String> statements = SchemaMigrator.statements(sql);
        String joined = String.join("\n", statements).toLowerCase(Locale.ROOT);
        assertTrue(joined.contains("create table if not exists accounts"));
        assertTrue(joined.contains("create table if not exists transfers"));
        assertTrue(joined.contains("create table if not exists ledger_entries"));
        assertTrue(joined.contains("create table if not exists idempotency_keys"));
        assertFalse(joined.contains("for update"));
        for (String statement : statements) {
            assertFalse(statement.endsWith(";"));
            assertFalse(statement.contains("--"));
        }
    }
}
