package io.github.gaiyinhuosite.cron;

import java.io.PrintStream;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;

/**
 * Command-line entry. {@link #run} returns the status code. {@code main} exits with that code when
 * it is not zero, so a shell or {@code mvn exec:java} can see the failure.
 */
public final class Main {

    private Main() {}

    public static void main(String[] args) {
        int code = run(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    /**
     * Runs one invocation. Returns 0 on success and 2 on usage or cron errors. {@code --help}
     * prints usage to {@code out} and returns 0. Argument errors print the message and the usage
     * to {@code err}. An illegal expression prints only the message.
     */
    public static int run(String[] args, PrintStream out, PrintStream err) {
        Objects.requireNonNull(args, "args");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(err, "err");
        Cli.Parsed parsed;
        try {
            parsed = Cli.parse(args);
        } catch (UsageException failure) {
            err.println("error: " + failure.getMessage());
            err.println();
            err.print(Cli.USAGE);
            return 2;
        }
        try {
            if (parsed instanceof Cli.Parsed.Help) {
                out.print(Cli.USAGE);
                return 0;
            }
            if (parsed instanceof Cli.Parsed.Validate validate) {
                CronExpression cron = CronExpression.parse(validate.expression());
                out.println("合法");
                out.println("规范形式: " + cron);
                return 0;
            }
            if (parsed instanceof Cli.Parsed.Explain explain) {
                out.print(CronExpression.parse(explain.expression()).explain());
                return 0;
            }
            if (parsed instanceof Cli.Parsed.Next next) {
                CronExpression cron = CronExpression.parse(next.expression());
                ZonedDateTime from = next.from().orElseGet(ZonedDateTime::now);
                List<ZonedDateTime> times = cron.nextN(from, next.count());
                for (ZonedDateTime time : times) {
                    out.println(time.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
                }
                return 0;
            }
        } catch (CronException failure) {
            err.println("error: " + failure.getMessage());
            return 2;
        }
        err.println("error: 未知子命令");
        err.println();
        err.print(Cli.USAGE);
        return 2;
    }
}
