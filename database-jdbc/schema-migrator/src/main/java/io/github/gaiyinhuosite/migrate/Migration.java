package io.github.gaiyinhuosite.migrate;

import java.util.Objects;

/** One versioned SQL file. {@code version} is the integer in {@code V12__name.sql}. */
public record Migration(int version, String description, String script, String sql, String checksum) {

    public Migration {
        Objects.requireNonNull(description, "description");
        Objects.requireNonNull(script, "script");
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(checksum, "checksum");
        if (version < 1) {
            throw new IllegalArgumentException("version");
        }
    }
}
