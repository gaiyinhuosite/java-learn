package io.github.gaiyinhuosite.rules.ast;

/**
 * A prefix operator applied to one operand. The operand is itself an expression.
 */
public record UnaryExpr(UnaryOp op, Expr operand, int line, int column) implements Expr {

    public UnaryExpr {
        if (op == null || operand == null) {
            throw new IllegalArgumentException("unary");
        }
    }

    @Override
    public String format() {
        return "(" + op.symbol() + " " + operand.format() + ")";
    }
}
