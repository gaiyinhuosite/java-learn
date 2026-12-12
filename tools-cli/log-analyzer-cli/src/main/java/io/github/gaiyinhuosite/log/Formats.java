package io.github.gaiyinhuosite.log;

import java.util.Locale;

/** Fixed-decimal rendering. Always {@link Locale#ROOT}, so a comma never appears as a separator. */
final class Formats {

    private Formats() {}

    static String fixed(double value, int digits) {
        return String.format(Locale.ROOT, "%." + digits + "f", value);
    }
}
