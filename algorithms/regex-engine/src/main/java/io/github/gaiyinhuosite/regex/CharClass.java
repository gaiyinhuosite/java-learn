package io.github.gaiyinhuosite.regex;

/** Membership test for a parsed character class. Matching is on UTF-16 code units. */
final class CharClass {

    private final boolean[] bits;
    private final boolean negated;

    CharClass(boolean[] bits, boolean negated) {
        this.bits = bits;
        this.negated = negated;
    }

    boolean matches(char c) {
        boolean in = bits[c];
        return negated != in;
    }
}
