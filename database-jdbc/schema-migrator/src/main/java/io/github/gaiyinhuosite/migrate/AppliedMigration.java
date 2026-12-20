package io.github.gaiyinhuosite.migrate;

public record AppliedMigration(
        int version, String description, String script, String checksum, boolean success) {}
