package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;
import java.math.BigDecimal;

/** Composite binary node. {@code &&} and {@code ||} short-circuit. */
public record BinaryExpr(Expr left, BinaryOp op, Expr right, SourcePos pos) implements Expr {

    @Override
    public Value interpret(Context context, String source) {
        if (op.logical()) {
            return interpretLogical(context, source);
        }
        Value lhs = left.interpret(context, source);
        Value rhs = right.interpret(context, source);
        if (op.arithmetic()) {
            return interpretArithmetic(lhs, rhs, source);
        }
        return interpretComparison(lhs, rhs, source);
    }

    private Value interpretLogical(Context context, String source) {
        Value lhs = left.interpret(context, source);
        if (!lhs.isBoolean()) {
            throw new ExprException("'" + op.symbol() + "' needs booleans, left side is " + lhs.typeName(), source, pos);
        }
        if (op == BinaryOp.AND && !lhs.bool()) {
            return Value.of(false);
        }
        if (op == BinaryOp.OR && lhs.bool()) {
            return Value.of(true);
        }
        Value rhs = right.interpret(context, source);
        if (!rhs.isBoolean()) {
            throw new ExprException("'" + op.symbol() + "' needs booleans, right side is " + rhs.typeName(), source, pos);
        }
        return rhs;
    }

    private Value interpretArithmetic(Value lhs, Value rhs, String source) {
        requireNumber(lhs, "left", source);
        requireNumber(rhs, "right", source);
        BigDecimal a = lhs.number();
        BigDecimal b = rhs.number();
        return switch (op) {
            case ADD -> Value.of(a.add(b));
            case SUB -> Value.of(a.subtract(b));
            case MUL -> Value.of(a.multiply(b));
            case DIV -> {
                if (b.compareTo(BigDecimal.ZERO) == 0) {
                    throw new ExprException("division by zero", source, pos);
                }
                yield Value.of(a.divide(b, Value.MATH));
            }
            case MOD -> {
                if (b.compareTo(BigDecimal.ZERO) == 0) {
                    throw new ExprException("modulo by zero", source, pos);
                }
                yield Value.of(a.remainder(b));
            }
            default -> throw new IllegalStateException(op.name());
        };
    }

    private Value interpretComparison(Value lhs, Value rhs, String source) {
        if (op == BinaryOp.EQ || op == BinaryOp.NEQ) {
            boolean equal = lhs.equals(rhs);
            return Value.of(op == BinaryOp.EQ ? equal : !equal);
        }
        requireNumber(lhs, "left", source);
        requireNumber(rhs, "right", source);
        int cmp = lhs.number().compareTo(rhs.number());
        boolean result = switch (op) {
            case LT -> cmp < 0;
            case LE -> cmp <= 0;
            case GT -> cmp > 0;
            case GE -> cmp >= 0;
            default -> throw new IllegalStateException(op.name());
        };
        return Value.of(result);
    }

    private void requireNumber(Value value, String side, String source) {
        if (!value.isNumber()) {
            throw new ExprException(
                    "'" + op.symbol() + "' needs numbers, " + side + " side is " + value.typeName(),
                    source,
                    pos);
        }
    }

    @Override
    public void printCanonical(StringBuilder out) {
        out.append('(');
        left.printCanonical(out);
        out.append(' ').append(op.symbol()).append(' ');
        right.printCanonical(out);
        out.append(')');
    }
}
