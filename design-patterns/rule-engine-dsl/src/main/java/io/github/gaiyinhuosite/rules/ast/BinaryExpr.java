package io.github.gaiyinhuosite.rules.ast;

/**
 * An infix operator. {@code &&} and {@code ||} evaluate the right side only when needed.
 */
public record BinaryExpr(BinaryOp op, Expr left, Expr right, int line, int column) implements Expr {

    public BinaryExpr {
        if (op == null || left == null || right == null) {
            throw new IllegalArgumentException("binary");
        }
    }

    @Override
    public String format() {
        return "(" + op.symbol() + " " + left.format() + " " + right.format() + ")";
    }
}
