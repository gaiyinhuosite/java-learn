package io.github.gaiyinhuosite.cron;

import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.zone.ZoneOffsetTransition;
import java.time.zone.ZoneRules;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * A cron schedule of five fields ({@code 分 时 日 月 周}) or six fields ({@code 秒 分 时 日 月 周}).
 *
 * <p>Five-field expressions fire at second 0. Names are case-insensitive abbreviations or full
 * English words ({@code JAN}-{@code DEC}, {@code SUN}-{@code SAT}). {@code 0} and {@code 7} are
 * both Sunday. A day-of-week range may wrap ({@code FRI-SUN}). Other fields reject an inverted
 * range. {@code ?}, {@code L}, {@code W} and {@code #} are rejected.
 *
 * <p>Day-of-month and day-of-week follow vixie cron. A field that contains {@code *} or {@code *}/n
 * is a wildcard. When either field is a wildcard, both must match (the wildcard matches every
 * value it covers, so the other field decides). When neither is a wildcard, a date matches if the
 * day-of-month matches or the day-of-week matches. A written-out full range such as {@code 1-31}
 * is not a wildcard. The month must match either way.
 *
 * <p>{@link #next} returns the soonest match strictly after the argument, in that date-time's
 * zone. Local times that fall in a DST gap are skipped. During an overlap the earlier instant is
 * chosen and the later one is not fired again. The search gives up after eight years, which covers
 * the longest Gregorian gap between leap days.
 */
public final class CronExpression {

    private static final int HORIZON_YEARS = 8;

    private static final Map<String, String> ALIASES = Map.of(
            "@yearly", "0 0 1 1 *",
            "@annually", "0 0 1 1 *",
            "@monthly", "0 0 1 * *",
            "@weekly", "0 0 * * 0",
            "@daily", "0 0 * * *",
            "@midnight", "0 0 * * *",
            "@hourly", "0 * * * *");

    private static final Map<String, Integer> MONTHS = Map.ofEntries(
            Map.entry("JAN", 1),
            Map.entry("JANUARY", 1),
            Map.entry("FEB", 2),
            Map.entry("FEBRUARY", 2),
            Map.entry("MAR", 3),
            Map.entry("MARCH", 3),
            Map.entry("APR", 4),
            Map.entry("APRIL", 4),
            Map.entry("MAY", 5),
            Map.entry("JUN", 6),
            Map.entry("JUNE", 6),
            Map.entry("JUL", 7),
            Map.entry("JULY", 7),
            Map.entry("AUG", 8),
            Map.entry("AUGUST", 8),
            Map.entry("SEP", 9),
            Map.entry("SEPTEMBER", 9),
            Map.entry("OCT", 10),
            Map.entry("OCTOBER", 10),
            Map.entry("NOV", 11),
            Map.entry("NOVEMBER", 11),
            Map.entry("DEC", 12),
            Map.entry("DECEMBER", 12));

    private static final Map<String, Integer> WEEKDAYS = Map.ofEntries(
            Map.entry("SUN", 0),
            Map.entry("SUNDAY", 0),
            Map.entry("MON", 1),
            Map.entry("MONDAY", 1),
            Map.entry("TUE", 2),
            Map.entry("TUESDAY", 2),
            Map.entry("WED", 3),
            Map.entry("WEDNESDAY", 3),
            Map.entry("THU", 4),
            Map.entry("THURSDAY", 4),
            Map.entry("FRI", 5),
            Map.entry("FRIDAY", 5),
            Map.entry("SAT", 6),
            Map.entry("SATURDAY", 6));

    private static final String[] WEEKDAY_LABELS = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};

    private final String source;
    private final int fieldCount;
    private final BitSet seconds;
    private final BitSet minutes;
    private final BitSet hours;
    private final BitSet daysOfMonth;
    private final BitSet months;
    private final BitSet daysOfWeek;
    private final boolean domStar;
    private final boolean dowStar;

    private CronExpression(
            String source,
            int fieldCount,
            BitSet seconds,
            BitSet minutes,
            BitSet hours,
            BitSet daysOfMonth,
            BitSet months,
            BitSet daysOfWeek,
            boolean domStar,
            boolean dowStar) {
        this.source = source;
        this.fieldCount = fieldCount;
        this.seconds = seconds;
        this.minutes = minutes;
        this.hours = hours;
        this.daysOfMonth = daysOfMonth;
        this.months = months;
        this.daysOfWeek = daysOfWeek;
        this.domStar = domStar;
        this.dowStar = dowStar;
    }

    /**
     * Parses a cron expression or a preset alias ({@code @yearly}, {@code @annually},
     * {@code @monthly}, {@code @weekly}, {@code @daily}, {@code @midnight}, {@code @hourly}).
     */
    public static CronExpression parse(String expression) {
        Objects.requireNonNull(expression, "expression");
        String trimmed = expression.trim();
        if (trimmed.isEmpty()) {
            throw new CronException("Cron 表达式不能为空");
        }
        String body = trimmed;
        String alias = ALIASES.get(trimmed.toLowerCase(Locale.ROOT));
        if (trimmed.startsWith("@")) {
            if (alias == null) {
                throw new CronException("未知的预设别名: " + trimmed);
            }
            body = alias;
        }
        String[] parts = body.split("\\s+");
        int count;
        String secondText;
        String minuteText;
        String hourText;
        String domText;
        String monthText;
        String dowText;
        if (parts.length == 5) {
            count = 5;
            secondText = "0";
            minuteText = parts[0];
            hourText = parts[1];
            domText = parts[2];
            monthText = parts[3];
            dowText = parts[4];
        } else if (parts.length == 6) {
            count = 6;
            secondText = parts[0];
            minuteText = parts[1];
            hourText = parts[2];
            domText = parts[3];
            monthText = parts[4];
            dowText = parts[5];
        } else {
            throw new CronException("需要 5 个字段（分 时 日 月 周）或 6 个字段（秒 分 时 日 月 周），实际 "
                    + parts.length + " 个");
        }
        FieldBits seconds = parseField(secondText, 0, 59, null, "秒", false);
        FieldBits minutes = parseField(minuteText, 0, 59, null, "分", false);
        FieldBits hours = parseField(hourText, 0, 23, null, "时", false);
        FieldBits days = parseField(domText, 1, 31, null, "日", false);
        FieldBits months = parseField(monthText, 1, 12, MONTHS, "月", false);
        FieldBits weekdays = parseField(dowText, 0, 7, WEEKDAYS, "周", true);
        return new CronExpression(
                trimmed,
                count,
                seconds.bits(),
                minutes.bits(),
                hours.bits(),
                days.bits(),
                months.bits(),
                weekdays.bits(),
                days.star(),
                weekdays.star());
    }

    /** Original text, with surrounding whitespace removed. Aliases are not expanded. */
    public String source() {
        return source;
    }

    /** {@code 5} or {@code 6}. Preset aliases count as five fields. */
    public int fieldCount() {
        return fieldCount;
    }

    /**
     * Whether this local second matches. The fractional second is ignored. Fields are read in
     * {@code when}'s zone, not in UTC.
     */
    public boolean matches(ZonedDateTime when) {
        Objects.requireNonNull(when, "when");
        return seconds.get(when.getSecond())
                && minutes.get(when.getMinute())
                && hours.get(when.getHour())
                && months.get(when.getMonthValue())
                && dayMatches(when.toLocalDate());
    }

    /**
     * The soonest firing time strictly after {@code after}, in the same zone. Throws when nothing
     * matches within eight years (for example day 31 of February).
     */
    public ZonedDateTime next(ZonedDateTime after) {
        Objects.requireNonNull(after, "after");
        ZoneId zone = after.getZone();
        LocalDateTime cursor = LocalDateTime.ofInstant(after.toInstant(), zone)
                .truncatedTo(ChronoUnit.SECONDS)
                .plusSeconds(1);
        int limitYear = cursor.getYear() + HORIZON_YEARS;
        LocalDateTime previous = null;
        try {
            for (int guard = 0; guard < 500_000; guard++) {
                if (cursor.getYear() > limitYear) {
                    throw horizon();
                }
                if (previous != null && !cursor.isAfter(previous)) {
                    cursor = previous.plusSeconds(1);
                    continue;
                }
                previous = cursor;
                if (!months.get(cursor.getMonthValue())) {
                    cursor = nextMonth(cursor);
                    continue;
                }
                if (!dayMatches(cursor.toLocalDate())) {
                    cursor = firstMoment(cursor.toLocalDate().plusDays(1));
                    continue;
                }
                if (!hours.get(cursor.getHour())) {
                    int hour = nextBit(hours, cursor.getHour() + 1, 23);
                    if (hour < 0) {
                        cursor = firstMoment(cursor.toLocalDate().plusDays(1));
                    } else {
                        cursor = at(cursor.toLocalDate(), hour, first(minutes), first(seconds));
                    }
                    continue;
                }
                if (!minutes.get(cursor.getMinute())) {
                    int minute = nextBit(minutes, cursor.getMinute() + 1, 59);
                    if (minute < 0) {
                        cursor = cursor.withMinute(0).withSecond(0).withNano(0).plusHours(1);
                    } else {
                        cursor = at(cursor.toLocalDate(), cursor.getHour(), minute, first(seconds));
                    }
                    continue;
                }
                if (!seconds.get(cursor.getSecond())) {
                    int second = nextBit(seconds, cursor.getSecond() + 1, 59);
                    if (second < 0) {
                        cursor = cursor.withSecond(0).withNano(0).plusMinutes(1);
                    } else {
                        cursor = cursor.withSecond(second).withNano(0);
                    }
                    continue;
                }
                ZonedDateTime resolved = resolve(cursor, zone);
                if (resolved == null) {
                    cursor = afterGap(cursor, zone);
                    continue;
                }
                return resolved;
            }
        } catch (DateTimeException ex) {
            throw horizon();
        }
        throw horizon();
    }

    /**
     * The next {@code count} firing times strictly after {@code after}, in order. {@code count}
     * zero returns an empty list. A negative count is rejected.
     */
    public List<ZonedDateTime> nextN(ZonedDateTime after, int count) {
        Objects.requireNonNull(after, "after");
        if (count < 0) {
            throw new IllegalArgumentException("count 不能为负: " + count);
        }
        if (count == 0) {
            return List.of();
        }
        ArrayList<ZonedDateTime> times = new ArrayList<>(Math.min(count, 10_000));
        ZonedDateTime cursor = after;
        for (int i = 0; i < count; i++) {
            cursor = next(cursor);
            times.add(cursor);
        }
        return List.copyOf(times);
    }

    /**
     * Chinese description of each field, how day-of-month and day-of-week combine, and a one-line
     * summary. The result ends with a newline.
     */
    public String explain() {
        return "秒：" + numberPhrase(seconds, 0, 59) + "\n"
                + "分：" + numberPhrase(minutes, 0, 59) + "\n"
                + "时：" + numberPhrase(hours, 0, 23) + "\n"
                + "日：" + unitPhrase(daysOfMonth, 1, 31, "日") + "\n"
                + "月：" + unitPhrase(months, 1, 12, "月") + "\n"
                + "周：" + weekdayPhrase() + "\n"
                + "组合：" + combinationPhrase() + "\n"
                + "概述：" + overview() + "\n";
    }

    /** Six numeric fields, with full ranges written as {@code *}. */
    @Override
    public String toString() {
        return format(seconds, 0, 59) + " "
                + format(minutes, 0, 59) + " "
                + format(hours, 0, 23) + " "
                + format(daysOfMonth, 1, 31) + " "
                + format(months, 1, 12) + " "
                + format(daysOfWeek, 0, 6);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof CronExpression cron)) {
            return false;
        }
        return domStar == cron.domStar
                && dowStar == cron.dowStar
                && seconds.equals(cron.seconds)
                && minutes.equals(cron.minutes)
                && hours.equals(cron.hours)
                && daysOfMonth.equals(cron.daysOfMonth)
                && months.equals(cron.months)
                && daysOfWeek.equals(cron.daysOfWeek);
    }

    @Override
    public int hashCode() {
        return Objects.hash(domStar, dowStar, seconds, minutes, hours, daysOfMonth, months, daysOfWeek);
    }

    private boolean dayMatches(LocalDate date) {
        boolean dom = daysOfMonth.get(date.getDayOfMonth());
        boolean dow = daysOfWeek.get(date.getDayOfWeek().getValue() % 7);
        if (domStar || dowStar) {
            return dom && dow;
        }
        return dom || dow;
    }

    private LocalDateTime firstMoment(LocalDate date) {
        return at(date, first(hours), first(minutes), first(seconds));
    }

    private LocalDateTime nextMonth(LocalDateTime cursor) {
        LocalDate probe = cursor.toLocalDate().withDayOfMonth(1);
        for (int i = 0; i < 12; i++) {
            probe = probe.plusMonths(1);
            if (months.get(probe.getMonthValue())) {
                return firstMoment(probe);
            }
        }
        return firstMoment(probe.plusMonths(1));
    }

    private static LocalDateTime at(LocalDate date, int hour, int minute, int second) {
        return LocalDateTime.of(date, LocalTime.of(hour, minute, second));
    }

    private static ZonedDateTime resolve(LocalDateTime cursor, ZoneId zone) {
        ZoneRules rules = zone.getRules();
        List<ZoneOffset> offsets = rules.getValidOffsets(cursor);
        if (offsets.isEmpty()) {
            return null;
        }
        ZoneOffset selected = offsets.get(0);
        Instant earliest = cursor.atOffset(selected).toInstant();
        for (int i = 1; i < offsets.size(); i++) {
            ZoneOffset candidate = offsets.get(i);
            Instant instant = cursor.atOffset(candidate).toInstant();
            if (instant.isBefore(earliest)) {
                earliest = instant;
                selected = candidate;
            }
        }
        return ZonedDateTime.ofStrict(cursor, selected, zone);
    }

    private static LocalDateTime afterGap(LocalDateTime cursor, ZoneId zone) {
        ZoneOffsetTransition transition = zone.getRules().getTransition(cursor);
        LocalDateTime resume = transition == null ? cursor.plusHours(1) : transition.getDateTimeAfter();
        if (!resume.isAfter(cursor)) {
            return cursor.plusHours(1);
        }
        return resume;
    }

    private static CronException horizon() {
        return new CronException("未来 " + HORIZON_YEARS + " 年内没有匹配的触发时间");
    }

    private static int first(BitSet bits) {
        int value = bits.nextSetBit(0);
        if (value < 0) {
            throw new IllegalStateException("empty cron field");
        }
        return value;
    }

    private static int nextBit(BitSet bits, int from, int max) {
        int value = bits.nextSetBit(from);
        if (value < 0 || value > max) {
            return -1;
        }
        return value;
    }

    private String overview() {
        String time = clockTime();
        boolean allMonths = covers(months, 1, 12);
        boolean allDays = covers(daysOfMonth, 1, 31);
        boolean allWeekdays = covers(daysOfWeek, 0, 6);
        if (everySecond()) {
            return "每秒触发";
        }
        if (everyMinute()) {
            return "每分钟的第 0 秒触发";
        }
        if (hourly()) {
            return "每小时整点（0 分 0 秒）触发";
        }
        if (time != null && allMonths && allDays && allWeekdays && (domStar || dowStar)) {
            return "每天 " + time + " 触发";
        }
        if (time != null && allMonths && domStar && allDays && single(daysOfWeek) >= 0) {
            return "每" + WEEKDAY_LABELS[single(daysOfWeek)] + " " + time + " 触发";
        }
        if (time != null && allMonths && dowStar && allWeekdays && single(daysOfMonth) >= 0) {
            return "每月 " + single(daysOfMonth) + " 日 " + time + " 触发";
        }
        if (time != null && dowStar && allWeekdays && single(months) >= 0 && single(daysOfMonth) >= 0) {
            return "每年 " + single(months) + " 月 " + single(daysOfMonth) + " 日 " + time + " 触发";
        }
        if (time != null && domStar && allDays && !allWeekdays) {
            String prefix = allMonths ? "" : "在 " + unitPhrase(months, 1, 12, "月") + "，";
            return prefix + "每" + weekdayPhrase() + " " + time + " 触发";
        }
        if (time != null && dowStar && allWeekdays && !allDays) {
            String prefix = allMonths ? "" : "在 " + unitPhrase(months, 1, 12, "月") + "，";
            return prefix + "每月 " + unitPhrase(daysOfMonth, 1, 31, "日") + " " + time + " 触发";
        }
        if (time != null && !domStar && !dowStar && (allDays || allWeekdays)) {
            if (allMonths) {
                return "每天 " + time + " 触发";
            }
            return "在 " + unitPhrase(months, 1, 12, "月") + " 的每一天 " + time + " 触发";
        }
        if (time != null && !domStar && !dowStar) {
            String monthPart = allMonths ? "" : "月份 " + unitPhrase(months, 1, 12, "月") + "，";
            return time + " 触发（" + monthPart + "日期 " + unitPhrase(daysOfMonth, 1, 31, "日")
                    + "，或星期 " + weekdayPhrase() + "）";
        }
        return "月 " + unitPhrase(months, 1, 12, "月")
                + "，日 " + unitPhrase(daysOfMonth, 1, 31, "日")
                + "，周 " + weekdayPhrase()
                + "，时 " + numberPhrase(hours, 0, 23)
                + "，分 " + numberPhrase(minutes, 0, 59)
                + "，秒 " + numberPhrase(seconds, 0, 59);
    }

    private boolean everySecond() {
        return covers(seconds, 0, 59)
                && covers(minutes, 0, 59)
                && covers(hours, 0, 23)
                && covers(months, 1, 12)
                && everyCalendarDay();
    }

    private boolean everyMinute() {
        return single(seconds) == 0
                && covers(minutes, 0, 59)
                && covers(hours, 0, 23)
                && covers(months, 1, 12)
                && everyCalendarDay();
    }

    private boolean hourly() {
        return single(seconds) == 0
                && single(minutes) == 0
                && covers(hours, 0, 23)
                && covers(months, 1, 12)
                && everyCalendarDay();
    }

    private boolean everyCalendarDay() {
        boolean allDays = covers(daysOfMonth, 1, 31);
        boolean allWeekdays = covers(daysOfWeek, 0, 6);
        if (domStar || dowStar) {
            return allDays && allWeekdays;
        }
        return allDays || allWeekdays;
    }

    private String clockTime() {
        int hour = single(hours);
        int minute = single(minutes);
        int second = single(seconds);
        if (hour < 0 || minute < 0 || second < 0) {
            return null;
        }
        return String.format("%02d:%02d:%02d", hour, minute, second);
    }

    private String combinationPhrase() {
        if (domStar && dowStar) {
            return "日和周都含通配符，两字段同时满足；通配覆盖的取值全部算匹配";
        }
        if (domStar) {
            return "日含通配符、周未含通配符，两字段同时满足，实际只由星期决定";
        }
        if (dowStar) {
            return "周含通配符、日未含通配符，两字段同时满足，实际只由日期决定";
        }
        return "日和周都没有通配符，日期或星期满足任意一个即触发";
    }

    private String weekdayPhrase() {
        if (covers(daysOfWeek, 0, 6)) {
            return "任意";
        }
        int gaps = 0;
        int gapStart = -1;
        int gapEnd = -1;
        for (int day = 0; day <= 6; ) {
            if (daysOfWeek.get(day)) {
                day++;
                continue;
            }
            gaps++;
            int start = day;
            while (day <= 6 && !daysOfWeek.get(day)) {
                day++;
            }
            gapStart = start;
            gapEnd = day - 1;
        }
        if (gaps == 1 && gapStart > 0 && gapEnd < 6) {
            return WEEKDAY_LABELS[gapEnd + 1] + "到" + WEEKDAY_LABELS[gapStart - 1];
        }
        List<String> parts = new ArrayList<>();
        int start = daysOfWeek.nextSetBit(0);
        while (start >= 0 && start <= 6) {
            int end = start;
            while (end < 6 && daysOfWeek.get(end + 1)) {
                end++;
            }
            if (start == end) {
                parts.add(WEEKDAY_LABELS[start]);
            } else {
                parts.add(WEEKDAY_LABELS[start] + "到" + WEEKDAY_LABELS[end]);
            }
            start = daysOfWeek.nextSetBit(end + 1);
        }
        return String.join("、", parts);
    }

    private static String numberPhrase(BitSet bits, int min, int max) {
        if (covers(bits, min, max)) {
            return "任意";
        }
        return joinRanges(bits, min, max, "");
    }

    private static String unitPhrase(BitSet bits, int min, int max, String unit) {
        if (covers(bits, min, max)) {
            return "任意";
        }
        return joinRanges(bits, min, max, unit);
    }

    private static String joinRanges(BitSet bits, int min, int max, String unit) {
        String suffix = unit.isEmpty() ? "" : " " + unit;
        List<String> parts = new ArrayList<>();
        int start = bits.nextSetBit(min);
        while (start >= 0 && start <= max) {
            int end = start;
            while (end < max && bits.get(end + 1)) {
                end++;
            }
        if (start == end) {
            parts.add(start + suffix);
        } else if (suffix.isEmpty()) {
            parts.add(start + " 到 " + end);
        } else {
            parts.add(start + suffix + "到 " + end + suffix);
        }
            start = bits.nextSetBit(end + 1);
        }
        return String.join("、", parts);
    }

    private static String format(BitSet bits, int min, int max) {
        if (covers(bits, min, max)) {
            return "*";
        }
        StringBuilder text = new StringBuilder();
        int start = bits.nextSetBit(min);
        while (start >= 0 && start <= max) {
            int end = start;
            while (end < max && bits.get(end + 1)) {
                end++;
            }
            if (!text.isEmpty()) {
                text.append(',');
            }
            text.append(start);
            if (end != start) {
                text.append('-').append(end);
            }
            start = bits.nextSetBit(end + 1);
        }
        return text.toString();
    }

    private static boolean covers(BitSet bits, int min, int max) {
        for (int value = min; value <= max; value++) {
            if (!bits.get(value)) {
                return false;
            }
        }
        return true;
    }

    private static int single(BitSet bits) {
        int value = bits.nextSetBit(0);
        if (value < 0 || bits.nextSetBit(value + 1) >= 0) {
            return -1;
        }
        return value;
    }

    private static FieldBits parseField(
            String text, int min, int max, Map<String, Integer> names, String fieldName, boolean weekday) {
        if (text.isEmpty()) {
            throw new CronException(fieldName + "字段不能为空");
        }
        if (text.indexOf('?') >= 0 || text.indexOf('#') >= 0) {
            throw new CronException(fieldName + "字段不支持 '?' 或 '#': " + text);
        }
        BitSet bits = new BitSet(max + 1);
        boolean star = false;
        String[] items = text.split(",", -1);
        for (String item : items) {
            if (item.isEmpty()) {
                throw new CronException(fieldName + "字段含有空项: " + text);
            }
            if (parseItem(item, min, max, names, fieldName, weekday, bits)) {
                star = true;
            }
        }
        if (bits.isEmpty()) {
            throw new CronException(fieldName + "字段没有有效取值: " + text);
        }
        return new FieldBits(bits, star);
    }

    private static boolean parseItem(
            String item,
            int min,
            int max,
            Map<String, Integer> names,
            String fieldName,
            boolean weekday,
            BitSet bits) {
        int slash = item.indexOf('/');
        if (slash == 0 || (slash >= 0 && item.indexOf('/', slash + 1) >= 0)) {
            throw new CronException(fieldName + "字段的步长写法无效: " + item);
        }
        String base = slash < 0 ? item : item.substring(0, slash);
        int step = slash < 0 ? 1 : parseStep(item.substring(slash + 1), fieldName);
        if (base.isEmpty() || base.indexOf('*') > 0 || (base.indexOf('*') == 0 && base.length() > 1)) {
            throw new CronException(fieldName + "字段无法解析: " + item);
        }
        if ("*".equals(base)) {
            fill(bits, min, max, step, weekday);
            return true;
        }
        int dash = base.indexOf('-');
        if (dash == 0 || dash == base.length() - 1 || (dash > 0 && base.indexOf('-', dash + 1) >= 0)) {
            throw new CronException(fieldName + "字段的范围无效: " + item);
        }
        if (dash > 0) {
            int start = parseToken(base.substring(0, dash), min, max, names, fieldName);
            int end = parseToken(base.substring(dash + 1), min, max, names, fieldName);
            addSpan(bits, start, end, step, weekday, fieldName);
            return false;
        }
        int value = parseToken(base, min, max, names, fieldName);
        if (slash >= 0) {
            addSpan(bits, value, max, step, weekday, fieldName);
        } else {
            bits.set(weekday && value == 7 ? 0 : value);
        }
        return false;
    }

    private static void addSpan(BitSet bits, int start, int end, int step, boolean weekday, String fieldName) {
        if (start <= end) {
            fill(bits, start, end, step, weekday);
            return;
        }
        if (!weekday) {
            throw new CronException(fieldName + "字段的范围颠倒了: " + start + "-" + end);
        }
        int from = start == 7 ? 0 : start;
        int to = end == 7 ? 0 : end;
        if (from <= to) {
            fill(bits, from, to, step, true);
            return;
        }
        int span = (6 - from + 1) + to + 1;
        for (int offset = 0; offset < span; offset += step) {
            bits.set((from + offset) % 7);
        }
    }

    private static void fill(BitSet bits, int start, int end, int step, boolean weekday) {
        int value = start;
        while (value <= end) {
            bits.set(weekday && value == 7 ? 0 : value);
            if (value > end - step) {
                break;
            }
            value += step;
        }
    }

    private static int parseStep(String raw, String fieldName) {
        if (raw.isEmpty() || raw.chars().anyMatch(ch -> !Character.isDigit(ch))) {
            throw new CronException(fieldName + "字段的步长无效: " + raw);
        }
        try {
            int step = Integer.parseInt(raw);
            if (step <= 0) {
                throw new CronException(fieldName + "字段的步长必须大于 0");
            }
            return step;
        } catch (NumberFormatException ex) {
            throw new CronException(fieldName + "字段的步长无效: " + raw);
        }
    }

    private static int parseToken(String token, int min, int max, Map<String, Integer> names, String fieldName) {
        if (token.isEmpty()) {
            throw new CronException(fieldName + "字段无法解析: " + token);
        }
        String upper = token.toUpperCase(Locale.ROOT);
        if ("L".equals(upper) || "W".equals(upper) || "LW".equals(upper)) {
            throw new CronException(fieldName + "字段不支持 Quartz 扩展 '" + token + "'");
        }
        if (names != null && token.chars().allMatch(Character::isLetter)) {
            Integer named = names.get(upper);
            if (named == null) {
                throw new CronException(fieldName + "字段无法识别的名称: " + token);
            }
            return named;
        }
        if (token.chars().anyMatch(ch -> !Character.isDigit(ch))) {
            throw new CronException(fieldName + "字段无法解析: " + token);
        }
        int value;
        try {
            value = Integer.parseInt(token);
        } catch (NumberFormatException ex) {
            throw new CronException(fieldName + "字段数字超出范围: " + token);
        }
        if (value < min || value > max) {
            throw new CronException(fieldName + "字段超出范围: " + value + "，允许 " + min + "-" + max);
        }
        return value;
    }

    private record FieldBits(BitSet bits, boolean star) {}
}
