package io.github.gaiyinhuosite.redis;

/**
 * Redis integer codec: optional leading {@code +} or {@code -}, then digits, no spaces.
 * {@link Long#MIN_VALUE} is accepted. Overflow and trailing junk are rejected.
 */
final class RedisNumbers {

    private RedisNumbers() {}

    static long parse(byte[] raw) {
        return parse(raw, 0, raw.length);
    }

    static long parse(byte[] raw, int from, int to) {
        if (from >= to) {
            throw new NumberFormatException("empty");
        }
        int i = from;
        boolean negative = false;
        byte first = raw[i];
        if (first == '+' || first == '-') {
            negative = first == '-';
            i++;
            if (i == to) {
                throw new NumberFormatException("sign");
            }
        }
        long acc = 0;
        if (negative) {
            for (; i < to; i++) {
                int digit = digit(raw[i]);
                if (acc < Long.MIN_VALUE / 10 || (acc == Long.MIN_VALUE / 10 && digit > 8)) {
                    throw new NumberFormatException("range");
                }
                acc = acc * 10 - digit;
            }
            return acc;
        }
        for (; i < to; i++) {
            int digit = digit(raw[i]);
            if (acc > Long.MAX_VALUE / 10 || (acc == Long.MAX_VALUE / 10 && digit > 7)) {
                throw new NumberFormatException("range");
            }
            acc = acc * 10 + digit;
        }
        return acc;
    }

    private static int digit(byte value) {
        int digit = value - '0';
        if (digit < 0 || digit > 9) {
            throw new NumberFormatException("digit");
        }
        return digit;
    }
}
