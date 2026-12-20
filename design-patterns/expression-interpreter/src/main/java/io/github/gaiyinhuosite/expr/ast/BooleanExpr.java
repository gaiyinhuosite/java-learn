package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;

public record BooleanExpr(boolean value, SourcePos pos) implements Expr {

    @Override
    public Value interpret(Context context, String source) {
        return Value.of(value);
    }

    @Override
    public void printCanonical(StringBuilder out) {
        out.append(value ? "true" : "false");
    }
}
