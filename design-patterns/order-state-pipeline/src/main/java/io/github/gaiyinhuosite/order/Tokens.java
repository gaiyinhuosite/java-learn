package io.github.gaiyinhuosite.order;

/** Identifiers: non-blank, no surrounding whitespace, bounded length. */
final class Tokens {

    private Tokens() {}

    static boolean ok(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max && value.equals(value.trim());
    }
}
