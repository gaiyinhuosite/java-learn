package io.github.gaiyinhuosite.migrate;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a SQL script on semicolons that sit outside quotes and comments.
 * Single-quoted strings treat {@code ''} as an escaped quote. Double-quoted
 * identifiers treat {@code ""} as an escaped quote. {@code --} runs to the end
 * of the line. {@code /* ... *}{@code /} is a block comment.
 */
public final class SqlSplitter {

    private SqlSplitter() {}

    public static List<String> split(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        int n = script.length();
        while (i < n) {
            char c = script.charAt(i);
            if (c == '-' && i + 1 < n && script.charAt(i + 1) == '-') {
                i += 2;
                while (i < n && script.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && script.charAt(i + 1) == '*') {
                i += 2;
                boolean closed = false;
                while (i + 1 < n) {
                    if (script.charAt(i) == '*' && script.charAt(i + 1) == '/') {
                        i += 2;
                        closed = true;
                        break;
                    }
                    i++;
                }
                if (!closed) {
                    throw new MigrationException("unclosed block comment");
                }
                current.append(' ');
                continue;
            }
            if (c == '\'') {
                i = copyQuoted(script, i, '\'', current);
                continue;
            }
            if (c == '"') {
                i = copyQuoted(script, i, '"', current);
                continue;
            }
            if (c == ';') {
                add(statements, current);
                i++;
                continue;
            }
            current.append(c);
            i++;
        }
        add(statements, current);
        return List.copyOf(statements);
    }

    private static int copyQuoted(String script, int start, char quote, StringBuilder current) {
        current.append(quote);
        int i = start + 1;
        int n = script.length();
        while (i < n) {
            char c = script.charAt(i);
            current.append(c);
            i++;
            if (c == quote) {
                if (i < n && script.charAt(i) == quote) {
                    current.append(quote);
                    i++;
                    continue;
                }
                return i;
            }
        }
        throw new MigrationException("unclosed quoted string");
    }

    private static void add(List<String> statements, StringBuilder current) {
        String sql = current.toString().trim();
        current.setLength(0);
        if (!sql.isEmpty()) {
            statements.add(sql);
        }
    }
}
