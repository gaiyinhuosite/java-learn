package io.github.gaiyinhuosite.rules.ast;

import java.util.List;

/**
 * A list literal such as {@code ["CN", "US"]}. Elements are expressions, not values.
 */
public record ListExpr(List<Expr> elements, int line, int column) implements Expr {

    public ListExpr {
        elements = List.copyOf(elements);
    }

    @Override
    public String format() {
        StringBuilder out = new StringBuilder();
        out.append('[');
        for (int i = 0; i < elements.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(elements.get(i).format());
        }
        out.append(']');
        return out.toString();
    }
}
