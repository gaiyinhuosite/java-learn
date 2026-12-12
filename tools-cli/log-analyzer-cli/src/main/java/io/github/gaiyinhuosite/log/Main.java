package io.github.gaiyinhuosite.log;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;

/**
 * Command-line entry. {@link #run} returns the status code. {@code main} exits with that code when
 * it is not zero, so a shell or {@code mvn exec:java} can see the failure.
 */
public final class Main {

    private Main() {}

    public static void main(String[] args) {
        int code = run(args, System.in, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    /**
     * Runs one invocation. Returns 0 on success, 1 on an I/O error, and 2 on bad arguments.
     * {@code --help} prints usage to {@code out} and returns 0. Argument errors print the message
     * and the usage to {@code err}.
     */
    public static int run(String[] args, InputStream in, PrintStream out, PrintStream err) {
        Cli.Parsed parsed;
        try {
            parsed = Cli.parse(args);
        } catch (UsageException failure) {
            err.println("error: " + failure.getMessage());
            err.println();
            err.print(Cli.USAGE);
            return 2;
        }
        if (!(parsed instanceof Cli.Parsed.Run run)) {
            out.print(Cli.USAGE);
            return 0;
        }
        Options options = run.options();
        Analyzer analyzer = new Analyzer(options.filter());
        try {
            LogSources.forEachLine(options.files(), in, analyzer::accept);
        } catch (IOException failure) {
            err.println("error: " + failure.getMessage());
            return 1;
        }
        Report report = analyzer.report(options.top());
        String text = switch (options.format()) {
            case TEXT -> TextReport.format(report);
            case JSON -> JsonReport.format(report);
        };
        out.print(text);
        return 0;
    }
}
