package io.github.gaiyinhuosite.expr;

import java.io.PrintStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class Main {

    static final String USAGE = """
            Usage: expression-interpreter [options] <expression>

              --var name=value   bind a number or true/false (repeatable)
              --print            print the parenthesized canonical form
              --both             print canonical form, then the value
              --help, -h

            Exit codes: 0 success, 2 usage, parse, or evaluation error.
            """;

    private Main() {
    }

    public static void main(String[] args) {
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int run(String[] args, PrintStream out, PrintStream err) {
        boolean print = false;
        boolean both = false;
        Context context = Context.empty();
        List<String> rest = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            if ("--help".equals(arg) || "-h".equals(arg)) {
                out.print(USAGE);
                return 0;
            }
            if ("--print".equals(arg)) {
                print = true;
                continue;
            }
            if ("--both".equals(arg)) {
                both = true;
                continue;
            }
            if ("--var".equals(arg)) {
                if (i + 1 >= args.length) {
                    err.println("error: missing value for --var");
                    err.print(USAGE);
                    return 2;
                }
                try {
                    bind(context, args[++i]);
                } catch (IllegalArgumentException ex) {
                    err.println("error: " + ex.getMessage());
                    return 2;
                }
                continue;
            }
            if (arg.startsWith("--")) {
                err.println("error: unknown option: " + arg);
                err.print(USAGE);
                return 2;
            }
            rest.add(arg);
        }
        if (rest.isEmpty()) {
            return demo(out, err);
        }
        String source = String.join(" ", rest);
        try {
            var expr = Interpreter.parse(source);
            if (print || both) {
                out.println(expr.canonical());
            }
            if (!print || both) {
                out.println(expr.interpret(context, source).canonical());
            }
            return 0;
        } catch (ExprException ex) {
            err.println(ex.getMessage());
            return 2;
        }
    }

    private static int demo(PrintStream out, PrintStream err) {
        String source = "min(a, b) + abs(-3) * 2 >= 10 && ready";
        Context context = Context.empty().set("a", 4).set("b", 9).set("ready", true);
        try {
            var expr = Interpreter.parse(source);
            out.println("expr  " + source);
            out.println("canon " + expr.canonical());
            out.println("value " + expr.interpret(context, source).canonical());
            return 0;
        } catch (ExprException ex) {
            err.println(ex.getMessage());
            return 2;
        }
    }

    private static void bind(Context context, String assignment) {
        int eq = assignment.indexOf('=');
        if (eq <= 0 || eq == assignment.length() - 1) {
            throw new IllegalArgumentException("expected name=value, got: " + assignment);
        }
        String name = assignment.substring(0, eq);
        String raw = assignment.substring(eq + 1);
        if ("true".equals(raw)) {
            context.set(name, true);
            return;
        }
        if ("false".equals(raw)) {
            context.set(name, false);
            return;
        }
        try {
            context.set(name, new BigDecimal(raw));
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("variable value must be a number or true/false: " + raw);
        }
    }
}
