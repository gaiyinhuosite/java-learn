package io.github.gaiyinhuosite.migrate;

import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;

/**
 * CLI: {@code info} lists applied and pending files, {@code migrate} applies
 * pending files. Source is {@code --dir} or {@code --classpath}.
 */
public final class Main {

    static final String USAGE = """
            usage: schema-migrator <info|migrate> (--dir <path> | --classpath <location>)
              info     print applied and pending migrations, do not change the schema
              migrate  apply each pending file in its own transaction
              JDBC_URL / JDBC_USER / JDBC_PASSWORD override the in-memory H2 defaults
            """;

    private Main() {}

    public static void main(String[] args) {
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 1 && ("--help".equals(args[0]) || "-h".equals(args[0]))) {
            out.print(USAGE);
            return 0;
        }
        if (args.length < 3) {
            err.print(USAGE);
            return 2;
        }
        String command = args[0];
        if (!"info".equals(command) && !"migrate".equals(command)) {
            err.println("error: unknown command " + command);
            err.print(USAGE);
            return 2;
        }
        List<Migration> migrations;
        try {
            migrations = load(args);
        } catch (RuntimeException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        }
        SchemaMigrator migrator = new SchemaMigrator(new DriverDataSource(JdbcSettings.fromEnvironment()), migrations);
        try {
            if ("info".equals(command)) {
                printInfo(migrator.info(), out);
            } else {
                List<Migration> applied = migrator.migrate();
                if (applied.isEmpty()) {
                    out.println("no pending migrations");
                } else {
                    for (Migration migration : applied) {
                        out.println("applied " + migration.script());
                    }
                }
            }
            return 0;
        } catch (MigrationException failure) {
            err.println("error: " + failure.getMessage());
            return 1;
        }
    }

    private static List<Migration> load(String[] args) {
        String dir = null;
        String classpath = null;
        for (int i = 1; i < args.length; i++) {
            if ("--dir".equals(args[i]) && i + 1 < args.length) {
                dir = args[++i];
            } else if ("--classpath".equals(args[i]) && i + 1 < args.length) {
                classpath = args[++i];
            } else {
                throw new MigrationException("unexpected argument " + args[i]);
            }
        }
        if ((dir == null) == (classpath == null)) {
            throw new MigrationException("specify exactly one of --dir or --classpath");
        }
        if (dir != null) {
            return MigrationScanner.fromDirectory(Path.of(dir));
        }
        return MigrationScanner.fromClasspath(Main.class.getClassLoader(), classpath);
    }

    static void printInfo(MigrationInfo info, PrintStream out) {
        out.println("applied " + info.applied().size());
        for (AppliedMigration row : info.applied()) {
            out.println("  A " + row.script() + " " + row.checksum());
        }
        out.println("pending " + info.pending().size());
        for (Migration migration : info.pending()) {
            out.println("  P " + migration.script() + " " + migration.checksum());
        }
    }
}
