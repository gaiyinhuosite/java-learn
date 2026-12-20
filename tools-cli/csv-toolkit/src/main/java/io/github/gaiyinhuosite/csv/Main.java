package io.github.gaiyinhuosite.csv;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class Main {

    static final String USAGE = """
            Usage: csv-toolkit [--format csv|table] <command> [options] [file]

            Commands:
              select --columns a,b
              where  --filter 'age >= 18 AND city = "NY"'
              sort   --by age[,name] [--numeric] [--desc]
              group  --by dept [--count] [--sum salary] [--avg salary] [--min age] [--max age]

            file omitted or '-' reads stdin. Default output is CSV with CRLF.
            --help, -h

            Exit codes: 0 success, 2 usage, parse, or command error.
            """;

    private Main() {
    }

    public static void main(String[] args) {
        int code = run(args, System.in, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        try {
            return runInner(args, in, out, err);
        } catch (CsvException ex) {
            err.println("error: " + ex.getMessage());
            return 2;
        } catch (IOException ex) {
            err.println("error: " + ex.getMessage());
            return 2;
        }
    }

    private static int runInner(String[] args, InputStream in, PrintStream out, PrintStream err) throws IOException {
        String format = "csv";
        List<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                out.print(USAGE);
                return 0;
            }
            if ("--format".equals(arg)) {
                if (i + 1 >= args.length) {
                    throw new CsvException("missing value for --format");
                }
                format = args[++i];
                if (!format.equals("csv") && !format.equals("table")) {
                    throw new CsvException("format must be csv or table");
                }
                continue;
            }
            rest.add(arg);
        }
        if (rest.isEmpty()) {
            err.print(USAGE);
            return 2;
        }
        String command = rest.get(0);
        List<String> options = rest.subList(1, rest.size());
        Parsed parsed = parseCommand(command, options);
        String text = readInput(parsed.file, in);
        Table table = Table.parse(text);
        Table result = switch (command) {
            case "select" -> Commands.select(table, parsed.columns);
            case "where" -> Commands.where(table, parsed.filter);
            case "sort" -> Commands.sort(table, parsed.columns, parsed.numeric, parsed.desc);
            case "group" -> Commands.group(table, parsed.by, parsed.count, parsed.sum, parsed.avg, parsed.min, parsed.max);
            default -> throw new CsvException("unknown command: " + command);
        };
        if ("table".equals(format)) {
            out.print(TableFormat.aligned(result));
        } else {
            out.print(TableFormat.csv(result));
        }
        return 0;
    }

    private static Parsed parseCommand(String command, List<String> options) {
        Parsed parsed = new Parsed();
        for (int i = 0; i < options.size(); i++) {
            String arg = options.get(i);
            if ("--columns".equals(arg) || "-c".equals(arg)) {
                parsed.columns = split(need(options, ++i, arg));
            } else if ("--filter".equals(arg) || "-f".equals(arg)) {
                parsed.filter = need(options, ++i, arg);
            } else if ("--by".equals(arg)) {
                List<String> cols = split(need(options, ++i, arg));
                parsed.columns = cols;
                parsed.by = cols;
            } else if ("--numeric".equals(arg)) {
                parsed.numeric = true;
            } else if ("--desc".equals(arg)) {
                parsed.desc = true;
            } else if ("--count".equals(arg)) {
                parsed.count = true;
            } else if ("--sum".equals(arg)) {
                parsed.sum.add(need(options, ++i, arg));
            } else if ("--avg".equals(arg)) {
                parsed.avg.add(need(options, ++i, arg));
            } else if ("--min".equals(arg)) {
                parsed.min.add(need(options, ++i, arg));
            } else if ("--max".equals(arg)) {
                parsed.max.add(need(options, ++i, arg));
            } else if (arg.startsWith("-")) {
                throw new CsvException("unknown option: " + arg);
            } else if (parsed.file == null) {
                parsed.file = arg;
            } else {
                throw new CsvException("too many files");
            }
        }
        if ("select".equals(command) && parsed.columns.isEmpty()) {
            throw new CsvException("select needs --columns");
        }
        if ("where".equals(command) && (parsed.filter == null || parsed.filter.isBlank())) {
            throw new CsvException("where needs --filter");
        }
        if ("sort".equals(command) && parsed.columns.isEmpty()) {
            throw new CsvException("sort needs --by");
        }
        if ("group".equals(command) && parsed.by.isEmpty()) {
            throw new CsvException("group needs --by");
        }
        return parsed;
    }

    private static String need(List<String> options, int index, String flag) {
        if (index >= options.size()) {
            throw new CsvException("missing value for " + flag);
        }
        return options.get(index);
    }

    private static List<String> split(String text) {
        List<String> parts = new ArrayList<>();
        for (String part : text.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                parts.add(trimmed);
            }
        }
        return parts;
    }

    private static String readInput(String file, InputStream in) throws IOException {
        if (file == null || "-".equals(file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        return Files.readString(Path.of(file), StandardCharsets.UTF_8);
    }

    private static final class Parsed {
        List<String> columns = new ArrayList<>();
        List<String> by = new ArrayList<>();
        List<String> sum = new ArrayList<>();
        List<String> avg = new ArrayList<>();
        List<String> min = new ArrayList<>();
        List<String> max = new ArrayList<>();
        String filter;
        String file;
        boolean numeric;
        boolean desc;
        boolean count;
    }
}
