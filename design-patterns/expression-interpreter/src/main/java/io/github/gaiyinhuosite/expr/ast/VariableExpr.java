package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;

public record VariableExpr(String name, SourcePos pos) implements Expr {

    @Override
    public Value interpret(Context context, String source) {
        if (!context.has(name)) {
            throw new ExprException("undefined variable '" + name + "'", source, pos);
        }
        return context.get(name);
    }

    @Override
    public void printCanonical(StringBuilder out) {
        out.append(name);
    }
}
