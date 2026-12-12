package io.github.gaiyinhuosite.cron;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.Test;

class MainTest {

    @Test
    void helpGoesToStdout() {
        Result help = run("--help", "validate", "not cron");
        assertEquals(0, help.code);
        assertEquals("", help.err);
        assertTrue(help.out.startsWith("Usage: mini-cron"));
        assertTrue(help.out.contains("validate"));
        assertTrue(help.out.contains("explain"));
        assertTrue(help.out.contains("--count"));
        assertTrue(help.out.contains("--from"));
        assertTrue(help.out.contains("Exit codes:"));

        Result dash = run("-h");
        assertEquals(0, dash.code);
        assertEquals(help.out, dash.out);

        Result command = run("help", "--count");
        assertEquals(0, command.code);
        assertEquals(help.out, command.out);
    }

    @Test
    void usageErrorsExit2AndPrintUsage() {
        Result missing = run();
        assertEquals(2, missing.code);
        assertEquals("", missing.out);
        assertTrue(missing.err.contains("error: 缺少子命令"));
        assertTrue(missing.err.contains("Usage:"));

        Result unknown = run("forecast", "* * * * *");
        assertEquals(2, unknown.code);
        assertTrue(unknown.err.contains("error: 未知子命令: forecast"));

        Result noExpr = run("validate");
        assertEquals(2, noExpr.code);
        assertTrue(noExpr.err.contains("error: 缺少 Cron 表达式"));

        Result badCount = run("next", "--count", "0", "@daily");
        assertEquals(2, badCount.code);
        assertTrue(badCount.err.contains("error: --count 必须在 1 到 10000 之间: 0"));

        Result badFrom = run("next", "--from", "tomorrow", "@daily");
        assertEquals(2, badFrom.code);
        assertTrue(badFrom.err.contains("error: 无法解析 --from: tomorrow"));

        Result duplicate = run("next", "--count", "1", "--count", "2", "@daily");
        assertEquals(2, duplicate.code);
        assertTrue(duplicate.err.contains("error: 重复的选项: --count"));

        Result missingValue = run("next", "--from");
        assertEquals(2, missingValue.code);
        assertTrue(missingValue.err.contains("error: 缺少 --from 的值"));
    }

    @Test
    void illegalExpressionExits2WithoutUsage() {
        Result invalid = run("validate", "60", "*", "*", "*", "*");
        assertEquals(2, invalid.code);
        assertEquals("", invalid.out);
        assertTrue(invalid.err.contains("error:"));
        assertTrue(invalid.err.contains("分"));
        assertTrue(!invalid.err.contains("Usage:"));

        Result never = run("next", "--from", "2024-01-01T00:00:00Z", "0", "0", "31", "2", "*");
        assertEquals(2, never.code);
        assertTrue(never.err.contains("未来 8 年"));
        assertTrue(!never.err.contains("Usage:"));
    }

    @Test
    void validateExplainAndNext() {
        Result valid = run("validate", "@hourly");
        assertEquals(0, valid.code);
        assertEquals("", valid.err);
        assertEquals("""
                合法
                规范形式: 0 0 * * * *
                """, valid.out);

        Result alias = run("validate", "0", "0", "*", "*", "SUN");
        assertEquals(0, alias.code);
        assertEquals("""
                合法
                规范形式: 0 0 0 * * 0
                """, alias.out);

        Result explained = run("explain", "0", "0", "1,15", "*", "FRI");
        assertEquals(0, explained.code);
        assertTrue(explained.out.contains("或星期 周五"));
        assertTrue(explained.out.contains("日期或星期满足任意一个即触发"));
        assertTrue(explained.out.endsWith("00:00:00 触发（日期 1 日、15 日，或星期 周五）\n"));

        Result leap = run("next", "--count", "3", "--from", "2023-01-01T00:00:00Z", "0", "0", "29", "2", "*");
        assertEquals(0, leap.code);
        assertEquals("", leap.err);
        assertEquals("""
                2024-02-29T00:00:00Z
                2028-02-29T00:00:00Z
                2032-02-29T00:00:00Z
                """, leap.out);

        Result inline = run("next", "--count=2", "--from=2024-01-31T00:00:00Z", "0", "0", "31", "*", "*");
        assertEquals("""
                2024-03-31T00:00:00Z
                2024-05-31T00:00:00Z
                """, inline.out);

        Result offset = run("next", "--from", "2024-01-01T08:00:00+08:00", "0", "0", "8", "*", "*", "*");
        assertEquals(0, offset.code);
        assertEquals("2024-01-02T08:00:00+08:00\n", offset.out);

        LocalDateTime local = LocalDateTime.parse("2024-06-01T12:00:00");
        ZonedDateTime zoned = local.atZone(ZoneId.systemDefault());
        ZonedDateTime expected = CronExpression.parse("@daily").next(zoned);
        Result zonedFrom = run("next", "--from", "2024-06-01T12:00:00", "@daily");
        assertEquals(0, zonedFrom.code);
        assertEquals(expected.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME) + "\n", zonedFrom.out);

        Result now = run("next", "@yearly");
        assertEquals(0, now.code);
        assertEquals("", now.err);
        assertTrue(now.out.endsWith("\n"));
        assertEquals(1, now.out.trim().lines().count());
        ZonedDateTime.parse(now.out.trim());
    }

    private static Result run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        PrintStream stdout = new PrintStream(out, true, StandardCharsets.UTF_8);
        PrintStream stderr = new PrintStream(err, true, StandardCharsets.UTF_8);
        int code = Main.run(args, stdout, stderr);
        stdout.flush();
        stderr.flush();
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    private record Result(int code, String out, String err) {}
}
