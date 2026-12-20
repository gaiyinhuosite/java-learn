package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Composite call node. Built-in functions are resolved at interpretation time. */
public record CallExpr(String name, List<Expr> args, SourcePos pos) implements Expr {

    public CallExpr {
        args = List.copyOf(args);
    }

    @Override
    public Value interpret(Context context, String source) {
        String fn = name.toLowerCase(Locale.ROOT);
        List<Value> values = new ArrayList<>(args.size());
        for (Expr arg : args) {
            values.add(arg.interpret(context, source));
        }
        return switch (fn) {
            case "abs" -> abs(values, source);
            case "min" -> minMax(values, source, true);
            case "max" -> minMax(values, source, false);
            case "sqrt" -> sqrt(values, source);
            case "pow" -> pow(values, source);
            case "floor" -> unaryNumber(values, source, "floor", CallExpr::floor);
            case "ceil" -> unaryNumber(values, source, "ceil", CallExpr::ceil);
            case "round" -> unaryNumber(values, source, "round", CallExpr::round);
            default -> throw new ExprException("unknown function '" + name + "'", source, pos);
        };
    }

    private Value abs(List<Value> values, String source) {
        requireArity("abs", values, 1, source);
        BigDecimal n = requireNumber(values.get(0), "abs", source);
        return Value.of(n.abs());
    }

    private Value minMax(List<Value> values, String source, boolean min) {
        String fn = min ? "min" : "max";
        if (values.isEmpty()) {
            throw new ExprException(fn + " needs at least one argument", source, pos);
        }
        BigDecimal best = requireNumber(values.get(0), fn, source);
        for (int i = 1; i < values.size(); i++) {
            BigDecimal next = requireNumber(values.get(i), fn, source);
            int cmp = next.compareTo(best);
            if (min ? cmp < 0 : cmp > 0) {
                best = next;
            }
        }
        return Value.of(best);
    }

    private Value sqrt(List<Value> values, String source) {
        requireArity("sqrt", values, 1, source);
        BigDecimal n = requireNumber(values.get(0), "sqrt", source);
        if (n.signum() < 0) {
            throw new ExprException("sqrt of a negative number", source, pos);
        }
        return Value.of(n.sqrt(Value.MATH));
    }

    private Value pow(List<Value> values, String source) {
        requireArity("pow", values, 2, source);
        BigDecimal base = requireNumber(values.get(0), "pow", source);
        BigDecimal exp = requireNumber(values.get(1), "pow", source);
        try {
            int power = exp.intValueExact();
            if (power < 0) {
                throw new ExprException("pow exponent must be a non-negative integer", source, pos);
            }
            return Value.of(base.pow(power, Value.MATH));
        } catch (ArithmeticException ex) {
            throw new ExprException("pow exponent must be an integer", source, pos);
        }
    }

    private Value unaryNumber(List<Value> values, String source, String fn, NumberFn op) {
        requireArity(fn, values, 1, source);
        return Value.of(op.apply(requireNumber(values.get(0), fn, source)));
    }

    private void requireArity(String fn, List<Value> values, int expected, String source) {
        if (values.size() != expected) {
            throw new ExprException(
                    fn + " expects " + expected + " argument" + (expected == 1 ? "" : "s")
                            + ", got " + values.size(),
                    source,
                    pos);
        }
    }

    private BigDecimal requireNumber(Value value, String fn, String source) {
        if (!value.isNumber()) {
            throw new ExprException(fn + " needs numbers, found " + value.typeName(), source, pos);
        }
        return value.number();
    }

    private static BigDecimal floor(BigDecimal n) {
        return n.setScale(0, java.math.RoundingMode.FLOOR);
    }

    private static BigDecimal ceil(BigDecimal n) {
        return n.setScale(0, java.math.RoundingMode.CEILING);
    }

    private static BigDecimal round(BigDecimal n) {
        return n.setScale(0, java.math.RoundingMode.HALF_UP);
    }

    @Override
    public void printCanonical(StringBuilder out) {
        out.append(name).append('(');
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) {
                out.append(", ");
            }
            args.get(i).printCanonical(out);
        }
        out.append(')');
    }

    @FunctionalInterface
    private interface NumberFn {
        BigDecimal apply(BigDecimal value);
    }
}
