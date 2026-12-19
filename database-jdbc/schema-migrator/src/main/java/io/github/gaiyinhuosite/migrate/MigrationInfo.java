package io.github.gaiyinhuosite.migrate;

import java.util.List;

public record MigrationInfo(List<AppliedMigration> applied, List<Migration> pending) {

    public MigrationInfo {
        applied = List.copyOf(applied);
        pending = List.copyOf(pending);
    }
}
