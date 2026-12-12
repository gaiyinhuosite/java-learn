package io.github.gaiyinhuosite.cron;

import java.time.DateTimeException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Parses argv into a subcommand. {@code --help} and {@code -h} short-circuit other checks. */
public final class Cli {

    public static final int MAX_COUNT = 10_000;

    public static final String USAGE = """
            Usage: mini-cron <command> [args]

            解析 Cron 表达式，计算之后的触发时间，或用中文说明触发规则。
            表达式里的空格可以留在一个参数里，也可以拆成多个参数。

            Commands:
              validate <expr>                 检查表达式，合法则打印规范形式
              next <expr> [options]           打印接下来的触发时间
              explain <expr>                  用中文说明触发规则
              help                            打印本说明

            next options:
              --count <n>                     打印次数，1..10000，默认 1
              --from <ISO-8601>               从这个时间之后开始算，默认当前时间
                                              例：2024-02-29T00:00:00Z
                                                  2024-02-29T00:00:00+08:00
                                                  2024-02-29T00:00:00（系统默认时区）

            --help, -h                        打印本说明

            Exit codes: 0 成功，2 参数错误或表达式非法。
            """;

    private Cli() {}

    public static Parsed parse(String[] args) throws UsageException {
        Objects.requireNonNull(args, "args");
        if (wantsHelp(args)) {
            return new Parsed.Help();
        }
        if (args.length == 0) {
            throw new UsageException("缺少子命令");
        }
        String command = args[0];
        return switch (command) {
            case "help" -> new Parsed.Help();
            case "validate" -> new Parsed.Validate(expression(args));
            case "explain" -> new Parsed.Explain(expression(args));
            case "next" -> parseNext(args);
            default -> throw new UsageException("未知子命令: " + command);
        };
    }

    private static Parsed.Next parseNext(String[] args) throws UsageException {
        Integer count = null;
        String from = null;
        List<String> words = new ArrayList<>();
        boolean optionsDone = false;
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (!optionsDone && "--".equals(arg)) {
                optionsDone = true;
                continue;
            }
            if (!optionsDone && arg.startsWith("--")) {
                String name = arg;
                String inline = null;
                int eq = arg.indexOf('=');
                if (eq > 2) {
                    name = arg.substring(0, eq);
                    inline = arg.substring(eq + 1);
                }
                switch (name) {
                    case "--count" -> {
                        if (count != null) {
                            throw new UsageException("重复的选项: --count");
                        }
                        String raw = value(args, inline, i, "--count");
                        if (inline == null) {
                            i++;
                        }
                        count = parseCount(raw);
                    }
                    case "--from" -> {
                        if (from != null) {
                            throw new UsageException("重复的选项: --from");
                        }
                        from = value(args, inline, i, "--from");
                        if (inline == null) {
                            i++;
                        }
                    }
                    default -> throw new UsageException("未知选项: " + name);
                }
            } else if (!optionsDone && arg.startsWith("-") && !"-".equals(arg)) {
                throw new UsageException("未知选项: " + arg);
            } else {
                words.add(arg);
            }
        }
        if (words.isEmpty()) {
            throw new UsageException("缺少 Cron 表达式");
        }
        Optional<ZonedDateTime> start = from == null ? Optional.empty() : Optional.of(parseTime(from));
        return new Parsed.Next(String.join(" ", words), count == null ? 1 : count, start);
    }

    private static String expression(String[] args) throws UsageException {
        if (args.length < 2) {
            throw new UsageException("缺少 Cron 表达式");
        }
        List<String> words = new ArrayList<>();
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];
            if (arg.startsWith("-") && !"-".equals(arg)) {
                throw new UsageException("未知选项: " + arg);
            }
            words.add(arg);
        }
        String joined = String.join(" ", words).trim();
        if (joined.isEmpty()) {
            throw new UsageException("缺少 Cron 表达式");
        }
        return joined;
    }

    private static boolean wantsHelp(String[] args) {
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--".equals(arg)) {
                return false;
            }
            if ("--help".equals(arg) || "-h".equals(arg) || (i == 0 && "help".equals(arg))) {
                return true;
            }
        }
        return false;
    }

    private static String value(String[] args, String inline, int index, String name) throws UsageException {
        String raw = inline;
        if (raw == null) {
            int next = index + 1;
            if (next >= args.length || args[next].startsWith("--")) {
                throw new UsageException("缺少 " + name + " 的值");
            }
            raw = args[next];
        }
        if (raw.isEmpty()) {
            throw new UsageException("缺少 " + name + " 的值");
        }
        return raw;
    }

    private static int parseCount(String raw) throws UsageException {
        if (raw.isEmpty() || raw.chars().anyMatch(ch -> !Character.isDigit(ch))) {
            throw new UsageException("--count 必须是正整数: " + raw);
        }
        long parsed;
        try {
            parsed = Long.parseLong(raw);
        } catch (NumberFormatException ex) {
            throw new UsageException("--count 必须是正整数: " + raw);
        }
        if (parsed < 1 || parsed > MAX_COUNT) {
            throw new UsageException("--count 必须在 1 到 " + MAX_COUNT + " 之间: " + raw);
        }
        return (int) parsed;
    }

    static ZonedDateTime parseTime(String text) throws UsageException {
        try {
            return ZonedDateTime.parse(text);
        } catch (DateTimeParseException ignored) {
            // Offset and local forms are accepted below.
        }
        try {
            return OffsetDateTime.parse(text).toZonedDateTime();
        } catch (DateTimeParseException ignored) {
            // A zone-less local date-time uses the system default zone.
        }
        try {
            return LocalDateTime.parse(text).atZone(ZoneId.systemDefault());
        } catch (DateTimeException ex) {
            throw new UsageException("无法解析 --from: " + text);
        }
    }

    /** A help request, or one validated subcommand that still needs the expression parsed. */
    public sealed interface Parsed {
        record Help() implements Parsed {}

        record Validate(String expression) implements Parsed {
            public Validate {
                Objects.requireNonNull(expression, "expression");
            }
        }

        record Explain(String expression) implements Parsed {
            public Explain {
                Objects.requireNonNull(expression, "expression");
            }
        }

        record Next(String expression, int count, Optional<ZonedDateTime> from) implements Parsed {
            public Next {
                Objects.requireNonNull(expression, "expression");
                Objects.requireNonNull(from, "from");
                if (count < 1) {
                    throw new IllegalArgumentException("count");
                }
            }
        }
    }
}
