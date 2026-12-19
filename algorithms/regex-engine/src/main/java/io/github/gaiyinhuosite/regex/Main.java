package io.github.gaiyinhuosite.regex;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Reads a pattern and lines, prints matches. {@link #run} is the testable entry.
 */
public final class Main {

    static final String USAGE = """
            usage: regex-engine [--full] <pattern> [file...]
              default: find the first match on each line and print the line
              --full: keep a line only when the whole line matches
              --groups: after each kept line, print capture groups
              files omitted or '-': read standard input
            """;

    private Main() {}

    public static void main(String[] args) {
        int code = run(args, System.in, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        boolean full = false;
        boolean groups = false;
        List<String> rest = new ArrayList<>();
        for (String arg : args) {
            if ("--help".equals(arg) || "-h".equals(arg)) {
                out.print(USAGE);
                return 0;
            } else if ("--full".equals(arg)) {
                full = true;
            } else if ("--groups".equals(arg)) {
                groups = true;
            } else if (arg.startsWith("-") && !"-".equals(arg)) {
                err.println("error: unknown option " + arg);
                err.print(USAGE);
                return 2;
            } else {
                rest.add(arg);
            }
        }
        if (rest.isEmpty()) {
            err.println("error: missing pattern");
            err.print(USAGE);
            return 2;
        }
        Regex regex;
        try {
            regex = Regex.compile(rest.get(0));
        } catch (RegexSyntaxException failure) {
            err.println(failure.getMessage());
            return 2;
        }
        List<String> files = rest.subList(1, rest.size());
        try {
            if (files.isEmpty()) {
                scan(regex, full, groups, new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out);
            } else {
                for (String file : files) {
                    if ("-".equals(file)) {
                        scan(regex, full, groups,
                                new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)), out);
                    } else {
                        try (BufferedReader reader = Files.newBufferedReader(Path.of(file), StandardCharsets.UTF_8)) {
                            scan(regex, full, groups, reader, out);
                        }
                    }
                }
            }
        } catch (IOException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        }
        return 0;
    }

    private static void scan(Regex regex, boolean full, boolean groups, BufferedReader reader, PrintStream out)
            throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            var match = full ? regex.matches(line) : regex.find(line);
            if (match.isEmpty()) {
                continue;
            }
            out.println(line);
            if (groups) {
                MatchResult result = match.get();
                for (int g = 0; g <= result.groupCount(); g++) {
                    String text = result.group(g);
                    out.println("  " + g + ": " + (text == null ? "<unset>" : text)
                            + " [" + result.start(g) + "," + result.end(g) + ")");
                }
            }
        }
    }
}
