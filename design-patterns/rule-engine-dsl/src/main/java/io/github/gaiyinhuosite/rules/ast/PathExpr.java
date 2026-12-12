package io.github.gaiyinhuosite.rules.ast;

import java.util.List;

/**
 * A dotted property path such as {@code user.vipLevel} or {@code order.amount}.
 */
public record PathExpr(List<String> segments, int line, int column) implements Expr {

    public PathExpr {
        segments = List.copyOf(segments);
        if (segments.isEmpty()) {
            throw new IllegalArgumentException("path");
        }
        for (String segment : segments) {
            if (segment == null || segment.isEmpty()) {
                throw new IllegalArgumentException("path");
            }
        }
    }

    @Override
    public String format() {
        return String.join(".", segments);
    }
}
