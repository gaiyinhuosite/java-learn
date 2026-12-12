package io.github.gaiyinhuosite.jsonq;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.util.List;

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
     * Runs one invocation. Returns 0 when the document was read and printed, 1 when
     * {@code --exit-status} is set and the query matched nothing, and 2 on usage, syntax, or I/O
     * errors. {@code --help} prints usage to {@code out} and returns 0. Argument errors print the
     * message and the usage to {@code err}. Syntax and I/O errors print only the message.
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
        String text;
        try {
            text = Inputs.read(options.file(), in);
        } catch (IOException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        }
        JsonValue document;
        try {
            document = new JsonParser(options.maxDepth()).parse(text);
        } catch (JsonException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        }
        List<JsonValue> matches;
        try {
            matches = options.query() == null ? List.of(document) : JsonPath.query(document, options.query());
        } catch (JsonException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        }
        if (options.count()) {
            out.print(matches.size() + "\n");
        } else {
            JsonWriter writer = new JsonWriter(options.pretty(), options.indent(), options.sortKeys());
            StringBuilder printed = new StringBuilder();
            for (JsonValue match : matches) {
                if (options.raw() && match instanceof JsonString string) {
                    printed.append(string.value());
                } else {
                    printed.append(writer.write(match));
                }
                printed.append('\n');
            }
            out.print(printed);
        }
        out.flush();
        if (matches.isEmpty() && options.exitStatus()) {
            return 1;
        }
        return 0;
    }
}
