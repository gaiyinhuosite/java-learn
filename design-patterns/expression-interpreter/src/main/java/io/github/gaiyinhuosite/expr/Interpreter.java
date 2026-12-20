package io.github.gaiyinhuosite.expr;

import io.github.gaiyinhuosite.expr.ast.Expr;
import io.github.gaiyinhuosite.expr.parse.Parser;

/** Parses once, then evaluates or reprints the AST. */
public final class Interpreter {

    private Interpreter() {
    }

    public static Expr parse(String source) {
        return new Parser(source).parse();
    }

    public static Value eval(String source) {
        return eval(source, Context.empty());
    }

    public static Value eval(String source, Context context) {
        return parse(source).interpret(context, source);
    }

    public static String canonical(String source) {
        return parse(source).canonical();
    }
}
