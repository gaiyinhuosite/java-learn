package io.github.gaiyinhuosite.jsonq;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/** Parses argv into {@link Options}. {@code --help} and {@code -h} short-circuit other checks. */
public final class Cli {

    public static final String USAGE = """
            Usage: json-query [options] [file|-]

            Read one JSON document from a file or stdin and print it, or the values
            selected by a JSONPath subset. With no file, or with "-", read stdin.
            "--" ends options.

            Options:
              --query, -q <expr>     JSONPath expression (default: the whole document)
              --raw, -r              print strings without quotes
              --pretty               pretty-print with newlines and indentation
              --compact              print compact JSON (this is the default)
              --indent <n>           spaces per level, 0..128; implies --pretty (default 2)
              --sort-keys            sort object keys when printing
              --count                print how many values matched
              --exit-status, -e      exit 1 when nothing matched
              --max-depth <n>        maximum nesting depth, 1..4096 (default 512)
              --help, -h             print this help

            Exit codes: 0 success, 1 no match with --exit-status, 2 usage, syntax, or I/O error.
            """;

    private Cli() {}

    public static Parsed parse(String[] args) throws UsageException {
        Objects.requireNonNull(args, "args");
        if (wantsHelp(args)) {
            return new Parsed.Help();
        }
        String query = null;
        boolean raw = false;
        boolean pretty = false;
        boolean compact = false;
        boolean indentSet = false;
        int indent = Options.DEFAULT_INDENT;
        boolean sortKeys = false;
        boolean count = false;
        boolean exitStatus = false;
        int maxDepth = Options.DEFAULT_MAX_DEPTH;
        List<String> files = new ArrayList<>();
        Set<String> once = new HashSet<>();
        boolean optionsDone = false;
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if (!optionsDone && "--".equals(arg)) {
                optionsDone = true;
                continue;
            }
            if (!optionsDone && arg.startsWith("-") && !"-".equals(arg)) {
                String name = arg;
                String inline = null;
                int eq = arg.indexOf('=');
                if (arg.startsWith("--") && eq > 2) {
                    name = arg.substring(0, eq);
                    inline = arg.substring(eq + 1);
                }
                switch (name) {
                    case "--query", "-q" -> {
                        once(once, "--query");
                        query = value(args, inline, i, "--query");
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--raw", "-r" -> {
                        once(once, "--raw");
                        flag(inline, "--raw");
                        raw = true;
                    }
                    case "--pretty" -> {
                        once(once, "--pretty");
                        flag(inline, "--pretty");
                        pretty = true;
                    }
                    case "--compact" -> {
                        once(once, "--compact");
                        flag(inline, "--compact");
                        compact = true;
                    }
                    case "--indent" -> {
                        once(once, "--indent");
                        indent = indent(value(args, inline, i, "--indent"));
                        indentSet = true;
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--sort-keys" -> {
                        once(once, "--sort-keys");
                        flag(inline, "--sort-keys");
                        sortKeys = true;
                    }
                    case "--count" -> {
                        once(once, "--count");
                        flag(inline, "--count");
                        count = true;
                    }
                    case "--exit-status", "-e" -> {
                        once(once, "--exit-status");
                        flag(inline, "--exit-status");
                        exitStatus = true;
                    }
                    case "--max-depth" -> {
                        once(once, "--max-depth");
                        maxDepth = depth(value(args, inline, i, "--max-depth"));
                        if (inline == null) {
                            i++;
                        }
                    }
                    default -> throw new UsageException("unknown option: " + name);
                }
            } else {
                files.add(arg);
            }
        }
        if (pretty && compact) {
            throw new UsageException("--pretty and --compact are mutually exclusive");
        }
        if (compact && indentSet) {
            throw new UsageException("--indent cannot be combined with --compact");
        }
        if (files.size() > 1) {
            throw new UsageException("too many files");
        }
        boolean usePretty = pretty || indentSet;
        String file = files.isEmpty() ? "-" : files.get(0);
        return new Parsed.Run(new Options(query, raw, usePretty, indent, sortKeys, count, exitStatus, maxDepth, file));
    }

    private static boolean wantsHelp(String[] args) {
        for (String arg : args) {
            if ("--".equals(arg)) {
                return false;
            }
            if ("--help".equals(arg) || "-h".equals(arg)) {
                return true;
            }
        }
        return false;
    }

    private static void once(Set<String> seen, String name) throws UsageException {
        if (!seen.add(name)) {
            throw new UsageException("duplicate option: " + name);
        }
    }

    private static void flag(String inline, String name) throws UsageException {
        if (inline != null) {
            throw new UsageException(name + " does not take a value");
        }
    }

    private static String value(String[] args, String inline, int index, String name) throws UsageException {
        String raw = inline;
        if (raw == null) {
            int next = index + 1;
            if (next >= args.length || args[next].startsWith("--")) {
                throw new UsageException("missing value for " + name);
            }
            raw = args[next];
        }
        if (raw.isEmpty()) {
            throw new UsageException("missing value for " + name);
        }
        return raw;
    }

    private static int indent(String raw) throws UsageException {
        int parsed = nonNegative(raw, "--indent");
        if (parsed > Options.MAX_INDENT) {
            throw new UsageException("bad --indent: " + raw);
        }
        return parsed;
    }

    private static int depth(String raw) throws UsageException {
        int parsed = nonNegative(raw, "--max-depth");
        if (parsed < 1 || parsed > Options.MAX_DEPTH_LIMIT) {
            throw new UsageException("bad --max-depth: " + raw);
        }
        return parsed;
    }

    private static int nonNegative(String raw, String name) throws UsageException {
        if (!raw.matches("[0-9]+")) {
            throw new UsageException("bad " + name + ": " + raw);
        }
        try {
            long parsed = Long.parseLong(raw);
            if (parsed > Integer.MAX_VALUE) {
                throw new UsageException("bad " + name + ": " + raw);
            }
            return (int) parsed;
        } catch (NumberFormatException failure) {
            throw new UsageException("bad " + name + ": " + raw);
        }
    }

    /** Either a help request or a validated run. */
    public sealed interface Parsed {
        record Help() implements Parsed {}

        record Run(Options options) implements Parsed {
            public Run {
                Objects.requireNonNull(options, "options");
            }
        }
    }
}
