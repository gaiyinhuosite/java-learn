package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;
import java.math.BigDecimal;

public record NumberExpr(BigDecimal value, SourcePos pos) implements Expr {

    @Override
    public Value interpret(Context context, String source) {
        return Value.of(value);
    }

    @Override
    public void printCanonical(StringBuilder out) {
        out.append(Value.of(value).canonical());
    }

    public static NumberExpr parse(String lexeme, SourcePos pos, String source) {
        try {
            return new NumberExpr(new BigDecimal(lexeme), pos);
        } catch (NumberFormatException ex) {
            throw new ExprException("invalid number", source, pos);
        }
    }
}
