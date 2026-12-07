package io.github.gaiyinhuosite.ledger;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Applies {@code /db/migration/V1__ledger.sql} with a {@link Statement}. The script is a classpath
 * resource, not user input. Queries that take user values go through {@link AccountRepository} and
 * {@link TransferRepository}, which use {@link java.sql.PreparedStatement} only.
 */
public final class SchemaMigrator {

    static final String RESOURCE = "/db/migration/V1__ledger.sql";

    public void apply(Connection conn) {
        String script = read(RESOURCE);
        try (Statement statement = conn.createStatement()) {
            for (String sql : statements(script)) {
                statement.execute(sql);
            }
        } catch (SQLException failure) {
            throw new LedgerException(LedgerError.DATA_ACCESS, "schema migration failed", failure);
        }
    }

    static List<String> statements(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        for (String line : script.split("\n", -1)) {
            String trimmed = line.trim();
            if (trimmed.startsWith("--")) {
                continue;
            }
            current.append(line).append('\n');
            if (trimmed.endsWith(";")) {
                addStatement(statements, current);
                current.setLength(0);
            }
        }
        addStatement(statements, current);
        return List.copyOf(statements);
    }

    private static void addStatement(List<String> statements, StringBuilder current) {
        String sql = current.toString().trim();
        if (sql.endsWith(";")) {
            sql = sql.substring(0, sql.length() - 1).trim();
        }
        if (!sql.isEmpty()) {
            statements.add(sql);
        }
    }

    private static String read(String resource) {
        try (InputStream in = SchemaMigrator.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IllegalStateException("missing " + resource);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException failure) {
            throw new IllegalStateException("cannot read " + resource, failure);
        }
    }
}
