package io.github.gaiyinhuosite.rules.engine;

import io.github.gaiyinhuosite.rules.ast.BinaryExpr;
import io.github.gaiyinhuosite.rules.ast.BinaryOp;
import io.github.gaiyinhuosite.rules.ast.Expr;
import io.github.gaiyinhuosite.rules.ast.ListExpr;
import io.github.gaiyinhuosite.rules.ast.LiteralExpr;
import io.github.gaiyinhuosite.rules.ast.PathExpr;
import io.github.gaiyinhuosite.rules.ast.UnaryExpr;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Interprets an immutable expression tree. {@code &&} and {@code ||} do not evaluate the right
 * operand when the left operand already decides the result. A missing value is {@code null}:
 * arithmetic yields {@code null}, comparisons and membership are false, and a boolean position
 * treats {@code null} as false.
 */
public final class Evaluator {

    private static final int DIV_SCALE = 16;

    public Object eval(Expr expr, FactContext context) {
        if (expr == null || context == null) {
            throw new IllegalArgumentException("eval");
        }
        if (expr instanceof LiteralExpr literal) {
            return literal.value();
        }
        if (expr instanceof ListExpr list) {
            List<Object> values = new ArrayList<>(list.elements().size());
            for (Expr element : list.elements()) {
                values.add(eval(element, context));
            }
            return Collections.unmodifiableList(values);
        }
        if (expr instanceof PathExpr path) {
            return context.resolve(path.segments());
        }
        if (expr instanceof UnaryExpr unary) {
            return evalUnary(unary, context);
        }
        if (expr instanceof BinaryExpr binary) {
            return evalBinary(binary, context);
        }
        throw new IllegalStateException(expr.getClass().getName());
    }

    public boolean asBoolean(Object value, Expr at) {
        return truth(value, at);
    }

    private Object evalUnary(UnaryExpr expr, FactContext context) {
        return switch (expr.op()) {
            case NOT -> Boolean.valueOf(!truth(eval(expr.operand(), context), expr.operand()));
            case NEGATE -> negate(expr, eval(expr.operand(), context));
            case PLUS -> plus(expr, eval(expr.operand(), context));
        };
    }

    private Object evalBinary(BinaryExpr expr, FactContext context) {
        return switch (expr.op()) {
            case MULTIPLY, DIVIDE, MODULO, ADD, SUBTRACT -> arithmetic(expr, context);
            case LESS, LESS_EQ, GREATER, GREATER_EQ -> compare(expr, context);
            case EQUAL, NOT_EQUAL -> equality(expr, context);
            case IN -> in(expr, context);
            case CONTAINS -> contains(expr, context);
            case MATCHES -> matches(expr, context);
            case AND -> and(expr, context);
            case OR -> or(expr, context);
        };
    }

    private Object and(BinaryExpr expr, FactContext context) {
        if (!truth(eval(expr.left(), context), expr.left())) {
            return Boolean.FALSE;
        }
        return Boolean.valueOf(truth(eval(expr.right(), context), expr.right()));
    }

    private Object or(BinaryExpr expr, FactContext context) {
        if (truth(eval(expr.left(), context), expr.left())) {
            return Boolean.TRUE;
        }
        return Boolean.valueOf(truth(eval(expr.right(), context), expr.right()));
    }

    private Object arithmetic(BinaryExpr expr, FactContext context) {
        Object left = eval(expr.left(), context);
        Object right = eval(expr.right(), context);
        if (left == null || right == null) {
            return null;
        }
        BigDecimal ln = number(left);
        BigDecimal rn = number(right);
        if (ln == null || rn == null) {
            throw error(expr, "'" + expr.op().symbol() + "' expects numbers");
        }
        return switch (expr.op()) {
            case ADD -> ln.add(rn);
            case SUBTRACT -> ln.subtract(rn);
            case MULTIPLY -> ln.multiply(rn);
            case DIVIDE -> divide(expr, ln, rn);
            case MODULO -> modulo(expr, ln, rn);
            default -> throw new IllegalStateException(expr.op().name());
        };
    }

    private BigDecimal divide(BinaryExpr expr, BigDecimal left, BigDecimal right) {
        if (right.signum() == 0) {
            throw error(expr, "division by zero");
        }
        return normalize(left.divide(right, DIV_SCALE, RoundingMode.HALF_UP));
    }

    private BigDecimal modulo(BinaryExpr expr, BigDecimal left, BigDecimal right) {
        if (right.signum() == 0) {
            throw error(expr, "modulo by zero");
        }
        return normalize(left.remainder(right));
    }

    private Object compare(BinaryExpr expr, FactContext context) {
        Object left = eval(expr.left(), context);
        Object right = eval(expr.right(), context);
        if (left == null || right == null) {
            return Boolean.FALSE;
        }
        BigDecimal ln = number(left);
        BigDecimal rn = number(right);
        if (ln == null || rn == null) {
            throw error(expr, "'" + expr.op().symbol() + "' expects numbers");
        }
        int cmp = ln.compareTo(rn);
        boolean result = switch (expr.op()) {
            case LESS -> cmp < 0;
            case LESS_EQ -> cmp <= 0;
            case GREATER -> cmp > 0;
            case GREATER_EQ -> cmp >= 0;
            default -> throw new IllegalStateException(expr.op().name());
        };
        return Boolean.valueOf(result);
    }

    private Object equality(BinaryExpr expr, FactContext context) {
        boolean same = same(eval(expr.left(), context), eval(expr.right(), context));
        boolean result = expr.op() == BinaryOp.EQUAL ? same : !same;
        return Boolean.valueOf(result);
    }

    private Object in(BinaryExpr expr, FactContext context) {
        Object element = eval(expr.left(), context);
        Object collection = eval(expr.right(), context);
        if (collection == null) {
            return Boolean.FALSE;
        }
        if (!(collection instanceof List<?> list)) {
            throw error(expr, "'in' expects a list on the right");
        }
        for (Object item : list) {
            if (same(element, item)) {
                return Boolean.TRUE;
            }
        }
        return Boolean.FALSE;
    }

    private Object contains(BinaryExpr expr, FactContext context) {
        Object left = eval(expr.left(), context);
        Object right = eval(expr.right(), context);
        if (left == null) {
            return Boolean.FALSE;
        }
        if (left instanceof List<?> list) {
            for (Object item : list) {
                if (same(item, right)) {
                    return Boolean.TRUE;
                }
            }
            return Boolean.FALSE;
        }
        if (left instanceof String text) {
            if (right == null) {
                return Boolean.FALSE;
            }
            if (!(right instanceof String needle)) {
                throw error(expr, "'contains' expects a string on the right");
            }
            return Boolean.valueOf(text.contains(needle));
        }
        throw error(expr, "'contains' expects a list or a string on the left");
    }

    private Object matches(BinaryExpr expr, FactContext context) {
        Object left = eval(expr.left(), context);
        Object right = eval(expr.right(), context);
        if (left == null || right == null) {
            return Boolean.FALSE;
        }
        if (!(left instanceof String text) || !(right instanceof String regex)) {
            throw error(expr, "'matches' expects strings");
        }
        try {
            return Boolean.valueOf(Pattern.compile(regex).matcher(text).matches());
        } catch (PatternSyntaxException ex) {
            throw error(expr, "invalid regex: " + ex.getDescription());
        }
    }

    private Object negate(UnaryExpr expr, Object value) {
        if (value == null) {
            return null;
        }
        BigDecimal n = number(value);
        if (n == null) {
            throw error(expr, "'-' expects a number");
        }
        return n.negate();
    }

    private Object plus(UnaryExpr expr, Object value) {
        if (value == null) {
            return null;
        }
        BigDecimal n = number(value);
        if (n == null) {
            throw error(expr, "'+' expects a number");
        }
        return n;
    }

    private static boolean truth(Object value, Expr at) {
        if (value == null) {
            return false;
        }
        if (value instanceof Boolean bool) {
            return bool.booleanValue();
        }
        throw new EvaluationException("expected a boolean", at.line(), at.column());
    }

    private static boolean same(Object left, Object right) {
        if (left == right) {
            return true;
        }
        if (left == null || right == null) {
            return false;
        }
        BigDecimal ln = number(left);
        BigDecimal rn = number(right);
        if (ln != null && rn != null) {
            return ln.compareTo(rn) == 0;
        }
        if (left instanceof List<?> ls && right instanceof List<?> rs) {
            if (ls.size() != rs.size()) {
                return false;
            }
            for (int i = 0; i < ls.size(); i++) {
                if (!same(ls.get(i), rs.get(i))) {
                    return false;
                }
            }
            return true;
        }
        return left.equals(right);
    }

    static BigDecimal number(Object value) {
        if (value instanceof BigDecimal decimal) {
            return decimal;
        }
        if (value instanceof BigInteger integer) {
            return new BigDecimal(integer);
        }
        if (value instanceof Byte || value instanceof Short || value instanceof Integer || value instanceof Long) {
            return BigDecimal.valueOf(((Number) value).longValue());
        }
        if (value instanceof Float || value instanceof Double) {
            return BigDecimal.valueOf(((Number) value).doubleValue());
        }
        return null;
    }

    private static BigDecimal normalize(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            return stripped.setScale(0);
        }
        return stripped;
    }

    private static EvaluationException error(Expr expr, String detail) {
        return new EvaluationException(detail, expr.line(), expr.column());
    }
}
