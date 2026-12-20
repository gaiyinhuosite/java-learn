package io.github.gaiyinhuosite.expr;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Objects;

/** A number or a boolean. Numbers keep decimal precision with {@link BigDecimal}. */
public final class Value {

    public static final MathContext MATH = new MathContext(16, RoundingMode.HALF_UP);

    private final BigDecimal number;
    private final Boolean bool;

    private Value(BigDecimal number, Boolean bool) {
        this.number = number;
        this.bool = bool;
    }

    public static Value of(BigDecimal number) {
        return new Value(Objects.requireNonNull(number), null);
    }

    public static Value of(long number) {
        return of(BigDecimal.valueOf(number));
    }

    public static Value of(boolean bool) {
        return new Value(null, bool);
    }

    public boolean isNumber() {
        return number != null;
    }

    public boolean isBoolean() {
        return bool != null;
    }

    public BigDecimal number() {
        if (number == null) {
            throw new IllegalStateException("not a number");
        }
        return number;
    }

    public boolean bool() {
        if (bool == null) {
            throw new IllegalStateException("not a boolean");
        }
        return bool;
    }

    public String typeName() {
        return isNumber() ? "number" : "boolean";
    }

    /** Canonical text: booleans as {@code true}/{@code false}, numbers without trailing zeros. */
    public String canonical() {
        if (isBoolean()) {
            return bool ? "true" : "false";
        }
        BigDecimal stripped = number.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped.toPlainString();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof Value value)) {
            return false;
        }
        if (isNumber() && value.isNumber()) {
            return number.compareTo(value.number) == 0;
        }
        if (isBoolean() && value.isBoolean()) {
            return bool.equals(value.bool);
        }
        return false;
    }

    @Override
    public int hashCode() {
        if (isNumber()) {
            return number.stripTrailingZeros().hashCode();
        }
        return bool.hashCode();
    }

    @Override
    public String toString() {
        return canonical();
    }
}
