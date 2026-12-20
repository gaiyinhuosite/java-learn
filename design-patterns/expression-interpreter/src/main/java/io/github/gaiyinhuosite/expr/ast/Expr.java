package io.github.gaiyinhuosite.expr.ast;

import io.github.gaiyinhuosite.expr.Context;
import io.github.gaiyinhuosite.expr.SourcePos;
import io.github.gaiyinhuosite.expr.Value;

/**
 * Interpreter and Composite: every node can evaluate itself and print a
 * parenthesized canonical form. Composite nodes hold child expressions.
 */
public interface Expr {

    SourcePos pos();

    Value interpret(Context context, String source);

    void printCanonical(StringBuilder out);

    default String canonical() {
        StringBuilder out = new StringBuilder();
        printCanonical(out);
        return out.toString();
    }
}
