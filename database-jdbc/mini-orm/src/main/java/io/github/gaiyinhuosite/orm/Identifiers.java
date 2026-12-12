package io.github.gaiyinhuosite.orm;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Identifier whitelist. User text never becomes part of a SQL identifier: it has to match this
 * pattern, and it is still double-quoted afterwards. Values travel as {@code ?} parameters.
 */
final class Identifiers {

    private static final Pattern PATTERN = Pattern.compile("[A-Za-z_][A-Za-z0-9_]{0,62}");

    private Identifiers() {}

    static String require(String name) {
        Objects.requireNonNull(name, "name");
        if (!PATTERN.matcher(name).matches()) {
            throw new IllegalArgumentException("illegal identifier: " + name);
        }
        return name;
    }

    static String quote(String name) {
        return "\"" + require(name) + "\"";
    }
}
