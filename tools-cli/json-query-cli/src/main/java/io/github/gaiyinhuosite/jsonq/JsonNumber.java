package io.github.gaiyinhuosite.jsonq;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Objects;

/**
 * A JSON number. {@link #literal()} is the exact text from the document, so {@code 1.50} and
 * {@code 1e2} survive a round trip. {@link #equals} uses {@link BigDecimal#compareTo}, so
 * {@code 1.0} and {@code 1} are the same value.
 */
public final class JsonNumber implements JsonValue {

    private final String literal;
    private final BigDecimal decimal;
    private final int hash;

    private JsonNumber(String literal, BigDecimal decimal) {
        this.literal = literal;
        this.decimal = decimal;
        this.hash = canonical(decimal).hashCode();
    }

    static JsonNumber of(String literal) {
        Objects.requireNonNull(literal, "literal");
        try {
            return new JsonNumber(literal, new BigDecimal(literal));
        } catch (NumberFormatException failure) {
            throw new IllegalArgumentException("invalid number literal: " + literal, failure);
        }
    }

    public String literal() {
        return literal;
    }

    public BigDecimal decimal() {
        return decimal;
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof JsonNumber other && decimal.compareTo(other.decimal) == 0;
    }

    @Override
    public int hashCode() {
        return hash;
    }

    @Override
    public String toString() {
        return JsonWriter.compact(this);
    }

    /**
     * A {@link BigDecimal} whose {@code equals} and {@code hashCode} agree with {@code compareTo}.
     * Zero collapses to {@link BigDecimal#ZERO}. A negative scale ({@code 1E+2}) becomes an integer
     * scale ({@code 100}).
     */
    private static BigDecimal canonical(BigDecimal value) {
        if (value.unscaledValue().equals(BigInteger.ZERO)) {
            return BigDecimal.ZERO;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            return stripped.setScale(0);
        }
        return stripped;
    }
}
