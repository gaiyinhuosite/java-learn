package io.github.gaiyinhuosite.log;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** Parses argv into {@link Options}. {@code --help} and {@code -h} short-circuit other checks. */
public final class Cli {

    public static final String USAGE = """
            Usage: log-analyzer [options] [file...]

            Stream JSONL and HTTP access logs from files or stdin and print request stats.
            A file whose name ends in .gz is read as gzip. With no files, read stdin.
            "-" is also stdin. "--" ends options.

            Options:
              --since <iso8601>       keep records at or after this instant
              --until <iso8601>       keep records before this instant
              --status <spec>         status filter, repeatable: 5xx, 404, 500-599, 404,500
              --path-prefix <prefix>  path prefix, repeatable; a record may match any prefix
              --path-regex <regex>    path must contain a match of this regex
              --min-latency <ms>      keep latencies greater than or equal to this
              --top <k>               how many slowest endpoints to print (default 5)
              --format <text|json>    output format (default text)
              --help, -h              print this help

            Exit codes: 0 success, 1 I/O error, 2 bad arguments.
            """;

    private Cli() {}

    public static Parsed parse(String[] args) throws UsageException {
        Objects.requireNonNull(args, "args");
        if (wantsHelp(args)) {
            return new Parsed.Help();
        }
        Instant since = null;
        Instant until = null;
        List<String> status = new ArrayList<>();
        List<String> prefixes = new ArrayList<>();
        Pattern pathRegex = null;
        Long minLatency = null;
        int top = 5;
        Options.Format format = Options.Format.TEXT;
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
                    case "--since" -> {
                        once(once, name);
                        since = timestamp(value(args, inline, i, name), name);
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--until" -> {
                        once(once, name);
                        until = timestamp(value(args, inline, i, name), name);
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--status" -> {
                        status.add(value(args, inline, i, name));
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--path-prefix" -> {
                        prefixes.add(value(args, inline, i, name));
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--path-regex" -> {
                        once(once, name);
                        pathRegex = regex(value(args, inline, i, name));
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--min-latency" -> {
                        once(once, name);
                        minLatency = nonNegative(value(args, inline, i, name), name);
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--top" -> {
                        once(once, name);
                        top = positiveInt(value(args, inline, i, name), name);
                        if (inline == null) {
                            i++;
                        }
                    }
                    case "--format" -> {
                        once(once, name);
                        format = format(value(args, inline, i, name));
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
        if (since != null && until != null && !since.isBefore(until)) {
            throw new UsageException("--since must be before --until");
        }
        StatusFilter statusFilter;
        try {
            statusFilter = StatusFilter.parse(status);
        } catch (IllegalArgumentException failure) {
            throw new UsageException(failure.getMessage());
        }
        return new Parsed.Run(new Options(since, until, statusFilter, prefixes, pathRegex, minLatency, top, format, files));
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

    private static Instant timestamp(String value, String name) throws UsageException {
        try {
            return Timestamps.parseIso(value);
        } catch (IllegalArgumentException failure) {
            throw new UsageException("bad timestamp for " + name + ": " + value);
        }
    }

    private static Pattern regex(String value) throws UsageException {
        try {
            return Pattern.compile(value);
        } catch (PatternSyntaxException failure) {
            throw new UsageException("bad regex: " + value + " (" + failure.getDescription() + ")");
        }
    }

    private static long nonNegative(String value, String name) throws UsageException {
        if (!value.matches("[0-9]+")) {
            throw new UsageException("bad " + name + ": " + value);
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException failure) {
            throw new UsageException("bad " + name + ": " + value);
        }
    }

    private static int positiveInt(String value, String name) throws UsageException {
        long parsed = nonNegative(value, name);
        if (parsed < 1 || parsed > Integer.MAX_VALUE) {
            throw new UsageException("bad " + name + ": " + value);
        }
        return (int) parsed;
    }

    private static Options.Format format(String value) throws UsageException {
        try {
            return Options.Format.parse(value);
        } catch (IllegalArgumentException failure) {
            throw new UsageException(failure.getMessage());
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
