package io.github.gaiyinhuosite.shorten.id;

import java.util.Arrays;

/** Unsigned Base62. Alphabet is {@code 0-9}, then {@code A-Z}, then {@code a-z}. */
public final class Base62 {

    public static final String ALPHABET = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";
    private static final int BASE = ALPHABET.length();
    private static final int[] DIGITS = new int[128];

    static {
        Arrays.fill(DIGITS, -1);
        for (int i = 0; i < ALPHABET.length(); i++) {
            DIGITS[ALPHABET.charAt(i)] = i;
        }
    }

    private Base62() {
    }

    public static String encode(long value) {
        if (value < 0) {
            throw new IllegalArgumentException("value must be non-negative");
        }
        if (value == 0) {
            return "0";
        }
        char[] buffer = new char[11];
        int position = buffer.length;
        long remaining = value;
        while (remaining > 0) {
            buffer[--position] = ALPHABET.charAt((int) (remaining % BASE));
            remaining /= BASE;
        }
        return new String(buffer, position, buffer.length - position);
    }

    public static long decode(String code) {
        if (code == null || code.isEmpty()) {
            throw new IllegalArgumentException("code is empty");
        }
        long value = 0;
        for (int i = 0; i < code.length(); i++) {
            char character = code.charAt(i);
            int digit = character < DIGITS.length ? DIGITS[character] : -1;
            if (digit < 0) {
                throw new IllegalArgumentException("invalid base62 code");
            }
            if (value > (Long.MAX_VALUE - digit) / BASE) {
                throw new IllegalArgumentException("code overflows");
            }
            value = value * BASE + digit;
        }
        return value;
    }
}
