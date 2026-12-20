package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;

/** Composite unary node. */
public record UnaryExpr(UnaryOp op, Expr operand, SourcePos pos) implements Expr {

    @Override
    public Value interpret(Context context, String source) {
        Value value = operand.interpret(context, source);
        if (op == UnaryOp.NEGATE) {
            if (!value.isNumber()) {
                throw new ExprException("unary '-' needs a number, found " + value.typeName(), source, pos);
            }
            return Value.of(value.number().negate());
        }
        if (!value.isBoolean()) {
            throw new ExprException("'!' needs a boolean, found " + value.typeName(), source, pos);
        }
        return Value.of(!value.bool());
    }

    @Override
    public void printCanonical(StringBuilder out) {
        out.append('(').append(op.symbol());
        operand.printCanonical(out);
        out.append(')');
    }
}
