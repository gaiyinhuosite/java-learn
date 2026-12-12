package io.github.gaiyinhuosite.rules.ast;

import java.math.BigDecimal;

/**
 * A number ({@link BigDecimal}), string, boolean, or {@code null}.
 */
public record LiteralExpr(Object value, int line, int column) implements Expr {

    public LiteralExpr {
        if (value != null
                && !(value instanceof BigDecimal)
                && !(value instanceof String)
                && !(value instanceof Boolean)) {
            throw new IllegalArgumentException("literal must be a number, string, boolean, or null");
        }
    }

    @Override
    public String format() {
        if (value == null) {
            return "null";
        }
        if (value instanceof String text) {
            return "\"" + escape(text) + "\"";
        }
        if (value instanceof BigDecimal number) {
            return plain(number);
        }
        return value.toString();
    }

    static String plain(BigDecimal number) {
        BigDecimal stripped = number.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped.toPlainString();
    }

    private static String escape(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> out.append("\\\\");
                case '"' -> out.append("\\\"");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
