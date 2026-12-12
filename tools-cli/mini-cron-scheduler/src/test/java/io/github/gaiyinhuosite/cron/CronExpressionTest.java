package io.github.gaiyinhuosite.cron;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CronExpressionTest {

    private static final ZoneOffset UTC = ZoneOffset.UTC;

    @Test
    void parsesFiveAndSixFieldsAndAliases() {
        CronExpression five = CronExpression.parse("*/15 9-17 * * MON-FRI");
        assertEquals(5, five.fieldCount());
        assertEquals("0 0,15,30,45 9-17 * * 1-5", five.toString());

        CronExpression six = CronExpression.parse("30 * * * * *");
        assertEquals(6, six.fieldCount());
        assertEquals("30 * * * * *", six.toString());

        CronExpression everyMinute = CronExpression.parse("* * * * *");
        assertEquals(CronExpression.parse("0 * * * * *"), everyMinute);
        assertNotEquals(everyMinute, CronExpression.parse("* * * * * *"));
        assertFalse(everyMinute.matches(utc(2024, 5, 6, 10, 15, 30)));
        assertTrue(everyMinute.matches(utc(2024, 5, 6, 10, 15, 0)));
        assertTrue(CronExpression.parse("* * * * * *").matches(utc(2024, 5, 6, 10, 15, 30)));

        assertEquals(CronExpression.parse("0 * * * *"), CronExpression.parse("@hourly"));
        assertEquals(CronExpression.parse("@hourly"), CronExpression.parse("  @Hourly  "));
        assertEquals(CronExpression.parse("@daily"), CronExpression.parse("@midnight"));
        assertEquals(CronExpression.parse("@daily"), CronExpression.parse("0 0 * * *"));
        assertEquals(CronExpression.parse("@daily"), CronExpression.parse("0 0 0 * * *"));
        assertEquals(5, CronExpression.parse("@DAILY").fieldCount());
        assertEquals("@DAILY", CronExpression.parse("@DAILY").source());
        assertEquals(CronExpression.parse("@weekly"), CronExpression.parse("0 0 * * 0"));
        assertEquals(CronExpression.parse("@monthly"), CronExpression.parse("0 0 1 * *"));
        assertEquals(CronExpression.parse("@yearly"), CronExpression.parse("@annually"));
        assertEquals(CronExpression.parse("@yearly"), CronExpression.parse("0 0 1 1 *"));

        assertEquals(CronExpression.parse("0 0 * * SUN"), CronExpression.parse("0 0 * * 0"));
        assertEquals(CronExpression.parse("0 0 * * 7"), CronExpression.parse("0 0 * * SUN"));
        assertEquals(CronExpression.parse("0 0 * * sun"), CronExpression.parse("0 0 * JANUARY-DECEMBER SUNDAY"));
        assertEquals("0 0 0 * * 0", CronExpression.parse("0 0 * * 7").toString());
    }

    @Test
    void namesStepsListsAndWrappedWeekdays() {
        CronExpression steps = CronExpression.parse("1-10/3,20 6 * JAN-MAR MON,WED,FRI");
        assertEquals("0 1,4,7,10,20 6 * 1-3 1,3,5", steps.toString());
        assertTrue(steps.matches(utc(2024, 2, 5, 6, 4, 0)));
        assertFalse(steps.matches(utc(2024, 2, 5, 6, 5, 0)));
        assertFalse(steps.matches(utc(2024, 4, 5, 6, 4, 0)));

        CronExpression fromFive = CronExpression.parse("5/10 * * * *");
        assertTrue(fromFive.matches(utc(2024, 1, 1, 0, 5, 0)));
        assertTrue(fromFive.matches(utc(2024, 1, 1, 0, 55, 0)));
        assertFalse(fromFive.matches(utc(2024, 1, 1, 0, 0, 0)));

        CronExpression weekend = CronExpression.parse("0 0 * * FRI-SUN");
        assertEquals("0 0 0 * * 0,5-6", weekend.toString());
        assertTrue(weekend.matches(utc(2024, 1, 5, 0, 0, 0)));
        assertTrue(weekend.matches(utc(2024, 1, 6, 0, 0, 0)));
        assertTrue(weekend.matches(utc(2024, 1, 7, 0, 0, 0)));
        assertFalse(weekend.matches(utc(2024, 1, 4, 0, 0, 0)));
        assertFalse(weekend.matches(utc(2024, 1, 8, 0, 0, 0)));
        assertTrue(CronExpression.parse("0 0 * * 6-7").matches(utc(2024, 1, 7, 0, 0, 0)));
        assertTrue(CronExpression.parse("0 0 * * 6-7").matches(utc(2024, 1, 6, 0, 0, 0)));
        assertFalse(CronExpression.parse("0 0 * * 6-7").matches(utc(2024, 1, 5, 0, 0, 0)));

        CronExpression oddDays = CronExpression.parse("0 0 */2 * MON");
        assertFalse(oddDays.matches(utc(2024, 1, 8, 0, 0, 0)));
        assertTrue(oddDays.matches(utc(2024, 1, 15, 0, 0, 0)));
        assertTrue(oddDays.matches(utc(2024, 1, 1, 0, 0, 0)));
    }

    @Test
    void dayAndWeekUseOrOnlyWhenBothAreRestricted() {
        CronExpression either = CronExpression.parse("0 0 1,15 * FRI");
        assertTrue(either.matches(utc(2024, 1, 1, 0, 0, 0)));
        assertTrue(either.matches(utc(2024, 1, 5, 0, 0, 0)));
        assertTrue(either.matches(utc(2024, 1, 15, 0, 0, 0)));
        assertFalse(either.matches(utc(2024, 1, 2, 0, 0, 0)));
        assertEquals(utc(2024, 1, 5, 0, 0, 0), either.next(utc(2024, 1, 1, 0, 0, 0)));

        CronExpression fridays = CronExpression.parse("0 0 * * FRI");
        assertFalse(fridays.matches(utc(2024, 1, 1, 0, 0, 0)));
        assertTrue(fridays.matches(utc(2024, 1, 5, 0, 0, 0)));
        assertEquals(utc(2024, 1, 5, 0, 0, 0), fridays.next(utc(2024, 1, 1, 0, 0, 0)));

        CronExpression writtenEveryDay = CronExpression.parse("0 0 1-31 * MON-FRI");
        CronExpression weekdays = CronExpression.parse("0 0 * * MON-FRI");
        ZonedDateTime saturday = utc(2024, 1, 6, 0, 0, 0);
        assertTrue(writtenEveryDay.matches(saturday));
        assertFalse(weekdays.matches(saturday));
        assertNotEquals(writtenEveryDay, weekdays);

        CronExpression januaryMondays = CronExpression.parse("0 0 * JAN MON");
        assertTrue(januaryMondays.matches(utc(2024, 1, 1, 0, 0, 0)));
        assertTrue(januaryMondays.matches(utc(2024, 1, 8, 0, 0, 0)));
        assertFalse(januaryMondays.matches(utc(2024, 1, 2, 0, 0, 0)));
        assertFalse(januaryMondays.matches(utc(2024, 2, 5, 0, 0, 0)));

        CronExpression januaryOrFriday = CronExpression.parse("0 0 15 JAN FRI");
        assertTrue(januaryOrFriday.matches(utc(2024, 1, 5, 0, 0, 0)));
        assertTrue(januaryOrFriday.matches(utc(2024, 1, 15, 0, 0, 0)));
        assertFalse(januaryOrFriday.matches(utc(2024, 1, 2, 0, 0, 0)));
        assertFalse(januaryOrFriday.matches(utc(2024, 2, 2, 0, 0, 0)));
        assertFalse(januaryOrFriday.matches(utc(2024, 2, 15, 0, 0, 0)));

        assertTrue(CronExpression.parse("0 0 29 2 FRI").matches(utc(2024, 2, 29, 0, 0, 0)));
        assertFalse(CronExpression.parse("0 0 * 2 FRI").matches(utc(2024, 2, 29, 0, 0, 0)));
    }

    @Test
    void leapDaySkipsNonLeapYearsIncludingCenturyRules() {
        CronExpression leap = CronExpression.parse("0 0 29 2 *");
        assertEquals(utc(2024, 2, 29, 0, 0, 0), leap.next(utc(2023, 1, 1, 0, 0, 0)));
        assertEquals(utc(2028, 2, 29, 0, 0, 0), leap.next(utc(2024, 2, 29, 0, 0, 0)));
        assertEquals(utc(1904, 2, 29, 0, 0, 0), leap.next(utc(1896, 2, 29, 0, 0, 0)));
        assertEquals(utc(1904, 2, 29, 0, 0, 0), leap.next(utc(1896, 3, 1, 0, 0, 0)));
        assertEquals(utc(2000, 2, 29, 0, 0, 0), leap.next(utc(1996, 2, 29, 0, 0, 0)));
        assertTrue(leap.matches(utc(2024, 2, 29, 0, 0, 0)));
        assertFalse(leap.matches(utc(2023, 2, 28, 0, 0, 0)));
        assertFalse(leap.matches(utc(2024, 2, 29, 0, 0, 1)));

        assertEquals(
                List.of(utc(2024, 2, 29, 0, 0, 0), utc(2028, 2, 29, 0, 0, 0), utc(2032, 2, 29, 0, 0, 0)),
                leap.nextN(utc(2023, 1, 1, 0, 0, 0), 3));
    }

    @Test
    void thirtyFirstSkipsShortMonthsAndRollsAcrossYears() {
        CronExpression monthEnd = CronExpression.parse("0 0 31 * *");
        assertEquals(
                List.of(
                        utc(2023, 1, 31, 0, 0, 0),
                        utc(2023, 3, 31, 0, 0, 0),
                        utc(2023, 5, 31, 0, 0, 0),
                        utc(2023, 7, 31, 0, 0, 0),
                        utc(2023, 8, 31, 0, 0, 0),
                        utc(2023, 10, 31, 0, 0, 0),
                        utc(2023, 12, 31, 0, 0, 0),
                        utc(2024, 1, 31, 0, 0, 0)),
                monthEnd.nextN(utc(2023, 1, 30, 0, 0, 0), 8));
        assertFalse(monthEnd.matches(utc(2024, 4, 30, 0, 0, 0)));
        assertTrue(monthEnd.matches(utc(2024, 5, 31, 0, 0, 0)));
        assertEquals(utc(2024, 3, 31, 0, 0, 0), monthEnd.next(utc(2024, 1, 31, 0, 0, 0)));

        CronExpression yearEnd = CronExpression.parse("15 23 31 12 *");
        assertEquals(utc(2024, 12, 31, 23, 15, 0), yearEnd.next(utc(2024, 1, 1, 0, 0, 0)));
        assertEquals(utc(2025, 12, 31, 23, 15, 0), yearEnd.next(utc(2024, 12, 31, 23, 15, 0)));

        CronExpression lastSecond = CronExpression.parse("59 59 23 31 12 *");
        assertEquals(utc(2025, 12, 31, 23, 59, 59), lastSecond.next(utc(2025, 1, 1, 0, 0, 0)));
        assertEquals(utc(2026, 12, 31, 23, 59, 59), lastSecond.next(utc(2025, 12, 31, 23, 59, 59)));

        CronExpression newYear = CronExpression.parse("@yearly");
        assertEquals(
                List.of(utc(2023, 1, 1, 0, 0, 0), utc(2024, 1, 1, 0, 0, 0), utc(2025, 1, 1, 0, 0, 0)),
                newYear.nextN(utc(2022, 6, 1, 0, 0, 0), 3));

        assertEquals(utc(2025, 1, 1, 0, 0, 0), CronExpression.parse("* * * * * *").next(utc(2024, 12, 31, 23, 59, 59)));
        assertEquals(
                List.of(utc(2025, 1, 1, 0, 0, 0), utc(2025, 1, 1, 0, 0, 1), utc(2025, 1, 1, 0, 0, 2)),
                CronExpression.parse("* * * * * *").nextN(utc(2024, 12, 31, 23, 59, 59), 3));
        assertEquals(utc(2025, 1, 1, 0, 0, 0), CronExpression.parse("* * * * *").next(utc(2024, 12, 31, 23, 59, 30)));
    }

    @Test
    void nextIsStrictlyAfterAndUsesTheZoneOfTheArgument() {
        CronExpression daily = CronExpression.parse("@daily");
        ZonedDateTime midnight = utc(2024, 1, 1, 0, 0, 0);
        assertTrue(daily.matches(midnight));
        assertTrue(daily.matches(midnight.withNano(500_000_000)));
        assertEquals(utc(2024, 1, 2, 0, 0, 0), daily.next(midnight));
        assertEquals(utc(2024, 1, 2, 0, 0, 0), daily.next(midnight.withNano(1)));

        CronExpression eight = CronExpression.parse("0 0 8 * * *");
        ZonedDateTime shanghai = ZonedDateTime.parse("2024-01-01T08:00:00+08:00");
        ZonedDateTime utcSameInstant = ZonedDateTime.parse("2024-01-01T00:00:00Z");
        assertEquals(shanghai.toInstant(), utcSameInstant.toInstant());
        assertTrue(eight.matches(shanghai));
        assertFalse(eight.matches(utcSameInstant));

        CronExpression window = CronExpression.parse("0 9-17 * * *");
        assertEquals(utc(2024, 5, 1, 9, 0, 0), window.next(utc(2024, 5, 1, 8, 30, 0)));
        assertEquals(utc(2024, 5, 1, 17, 0, 0), window.next(utc(2024, 5, 1, 16, 30, 0)));
        assertEquals(utc(2024, 5, 2, 9, 0, 0), window.next(utc(2024, 5, 1, 17, 0, 0)));

        assertEquals(List.of(), daily.nextN(midnight, 0));
        assertThrows(IllegalArgumentException.class, () -> daily.nextN(midnight, -1));
        assertThrows(NullPointerException.class, () -> CronExpression.parse(null));
        assertThrows(NullPointerException.class, () -> daily.matches(null));
        assertThrows(NullPointerException.class, () -> daily.next(null));
    }

    @Test
    void daylightSavingGapIsSkippedAndOverlapFiresOnce() {
        ZoneId newYork = ZoneId.of("America/New_York");
        CronExpression halfPastTwo = CronExpression.parse("0 30 2 * * *");
        ZonedDateTime marchMorning = ZonedDateTime.of(2024, 3, 9, 3, 0, 0, 0, newYork);
        ZonedDateTime afterGap = halfPastTwo.next(marchMorning);
        assertEquals(LocalDate.of(2024, 3, 11), afterGap.toLocalDate());
        assertEquals(LocalTime.of(2, 30), afterGap.toLocalTime());
        assertTrue(halfPastTwo.matches(ZonedDateTime.of(2024, 3, 9, 2, 30, 0, 0, newYork)));

        CronExpression halfPastOne = CronExpression.parse("0 30 1 * * *");
        ZonedDateTime first = halfPastOne.next(ZonedDateTime.of(2024, 11, 3, 0, 30, 0, 0, newYork));
        assertEquals(LocalDate.of(2024, 11, 3), first.toLocalDate());
        assertEquals(LocalTime.of(1, 30), first.toLocalTime());
        assertEquals(ZoneOffset.ofHours(-4), first.getOffset());
        ZonedDateTime second = halfPastOne.next(first);
        assertEquals(LocalDate.of(2024, 11, 4), second.toLocalDate());
        assertEquals(LocalTime.of(1, 30), second.toLocalTime());
    }

    @Test
    void impossibleDatesFailInsideTheHorizon() {
        CronException february = assertThrows(CronException.class, () -> CronExpression.parse("0 0 31 2 *").next(utc(2024, 1, 1, 0, 0, 0)));
        assertTrue(february.getMessage().contains("8"));
        CronException april = assertThrows(CronException.class, () -> CronExpression.parse("0 0 31 4 *").next(utc(2024, 1, 1, 0, 0, 0)));
        assertTrue(april.getMessage().contains("8"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "   ",
        "*",
        "* * *",
        "* * * * * * *",
        "60 * * * *",
        "0 24 * * *",
        "0 0 0 * *",
        "0 0 32 * *",
        "0 0 * 0 *",
        "0 0 * 13 *",
        "0 0 * * 8",
        "60 * * * * *",
        "* 60 * * * *",
        "@reboot",
        "@daily extra",
        "1, * * * *",
        "*/0 * * * *",
        "10-5 * * * *",
        "MON- * * * *",
        "-1 * * * *",
        "1-2-3 * * * *",
        "1/2/3 * * * *",
        "0 0 * * MONDAY-FUNDAY",
        "0 0 ? * *",
        "0 0 * * 5#3",
        "0 0 L * *",
        "0 0 15W * *",
        "JAN * * * *"
    })
    void rejectsIllegalExpressions(String expression) {
        assertThrows(CronException.class, () -> CronExpression.parse(expression));
    }

    @Test
    void illegalExpressionsNameTheField() {
        CronException minute = assertThrows(CronException.class, () -> CronExpression.parse("60 * * * *"));
        assertTrue(minute.getMessage().contains("分"));
        assertTrue(minute.getMessage().contains("60"));

        CronException fields = assertThrows(CronException.class, () -> CronExpression.parse("* * *"));
        assertTrue(fields.getMessage().contains("5"));
        assertTrue(fields.getMessage().contains("6"));
        assertTrue(fields.getMessage().contains("3"));

        CronException alias = assertThrows(CronException.class, () -> CronExpression.parse("@reboot"));
        assertTrue(alias.getMessage().contains("@reboot"));

        CronException quartz = assertThrows(CronException.class, () -> CronExpression.parse("0 0 L * *"));
        assertTrue(quartz.getMessage().contains("L"));
    }

    @Test
    void explainDescribesPresetsAndCombinations() {
        assertEquals("""
                秒：0
                分：0
                时：0
                日：任意
                月：任意
                周：任意
                组合：日和周都含通配符，两字段同时满足；通配覆盖的取值全部算匹配
                概述：每天 00:00:00 触发
                """, CronExpression.parse("@daily").explain());
        assertEquals("每小时整点（0 分 0 秒）触发\n", lastLine(CronExpression.parse("@hourly").explain()));
        assertEquals("每周日 00:00:00 触发\n", lastLine(CronExpression.parse("@weekly").explain()));
        assertEquals("每月 1 日 00:00:00 触发\n", lastLine(CronExpression.parse("@monthly").explain()));
        assertEquals("每年 1 月 1 日 00:00:00 触发\n", lastLine(CronExpression.parse("@yearly").explain()));
        assertEquals("每秒触发\n", lastLine(CronExpression.parse("* * * * * *").explain()));
        assertEquals("每分钟的第 0 秒触发\n", lastLine(CronExpression.parse("* * * * *").explain()));
        assertEquals("每周五到周日 00:00:00 触发\n", lastLine(CronExpression.parse("0 0 * * FRI-SUN").explain()));
        assertEquals("在 1 月到 3 月，每周一到周五 09:30:00 触发\n", lastLine(CronExpression.parse("30 9 * JAN-MAR MON-FRI").explain()));
        assertEquals("00:00:00 触发（日期 1 日、15 日，或星期 周五）\n", lastLine(CronExpression.parse("0 0 1,15 * FRI").explain()));

        assertEquals("""
                秒：0
                分：0、15、30、45
                时：9 到 17
                日：任意
                月：任意
                周：周一到周五
                组合：日含通配符、周未含通配符，两字段同时满足，实际只由星期决定
                概述：月 任意，日 任意，周 周一到周五，时 9 到 17，分 0、15、30、45，秒 0
                """, CronExpression.parse("*/15 9-17 * * 1-5").explain());
    }

    private static String lastLine(String explain) {
        int mark = explain.lastIndexOf("概述：");
        return explain.substring(mark + "概述：".length());
    }

    private static ZonedDateTime utc(int year, int month, int day, int hour, int minute, int second) {
        return ZonedDateTime.of(year, month, day, hour, minute, second, 0, UTC);
    }
}
