package io.github.gaiyinhuosite.log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Status-code matcher. An empty filter matches every code. Specs are combined with OR.
 *
 * <p>A spec is {@code 5xx}, an exact code {@code 404}, or an inclusive range {@code 500-599}.
 * Several specs can sit in one string, separated by commas.
 */
public final class StatusFilter {

    private static final Pattern CLASS = Pattern.compile("([1-5])xx");
    private static final Pattern EXACT = Pattern.compile("[1-5][0-9]{2}");
    private static final Pattern RANGE = Pattern.compile("([1-5][0-9]{2})-([1-5][0-9]{2})");

    private final int[] lower;
    private final int[] upper;

    private StatusFilter(int[] lower, int[] upper) {
        this.lower = lower;
        this.upper = upper;
    }

    public static StatusFilter all() {
        return new StatusFilter(new int[0], new int[0]);
    }

    public static StatusFilter parse(List<String> specs) {
        if (specs == null || specs.isEmpty()) {
            return all();
        }
        List<Integer> lowerBounds = new ArrayList<>();
        List<Integer> upperBounds = new ArrayList<>();
        for (String spec : specs) {
            if (spec == null || spec.isBlank()) {
                throw new IllegalArgumentException("bad status spec: " + spec);
            }
            for (String part : spec.split(",", -1)) {
                String token = part.trim().toLowerCase(Locale.ROOT);
                if (token.isEmpty()) {
                    throw new IllegalArgumentException("bad status spec: " + spec);
                }
                add(token, lowerBounds, upperBounds);
            }
        }
        int[] lower = new int[lowerBounds.size()];
        int[] upper = new int[upperBounds.size()];
        for (int i = 0; i < lower.length; i++) {
            lower[i] = lowerBounds.get(i);
            upper[i] = upperBounds.get(i);
        }
        return new StatusFilter(lower, upper);
    }

    public boolean matches(int status) {
        if (lower.length == 0) {
            return true;
        }
        for (int i = 0; i < lower.length; i++) {
            if (status >= lower[i] && status <= upper[i]) {
                return true;
            }
        }
        return false;
    }

    private static void add(String token, List<Integer> lower, List<Integer> upper) {
        if (EXACT.matcher(token).matches()) {
            int code = Integer.parseInt(token);
            lower.add(code);
            upper.add(code);
            return;
        }
        Matcher clazz = CLASS.matcher(token);
        if (clazz.matches()) {
            int digit = clazz.group(1).charAt(0) - '0';
            lower.add(digit * 100);
            upper.add(digit * 100 + 99);
            return;
        }
        Matcher range = RANGE.matcher(token);
        if (range.matches()) {
            int start = Integer.parseInt(range.group(1));
            int end = Integer.parseInt(range.group(2));
            if (start > end) {
                throw new IllegalArgumentException("bad status spec: " + token);
            }
            lower.add(start);
            upper.add(end);
            return;
        }
        throw new IllegalArgumentException("bad status spec: " + token);
    }
}
