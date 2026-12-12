package io.github.gaiyinhuosite.rules.ast;

/**
 * Prefix operators. {@code !} is boolean; {@code +} and {@code -} are numeric.
 */
public enum UnaryOp {
    NOT("!"),
    NEGATE("-"),
    PLUS("+");

    private final String symbol;

    UnaryOp(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }
}
