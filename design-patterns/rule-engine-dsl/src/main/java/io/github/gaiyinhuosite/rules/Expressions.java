package io.github.gaiyinhuosite.rules;

import io.github.gaiyinhuosite.rules.ast.Expr;
import io.github.gaiyinhuosite.rules.engine.Evaluator;
import io.github.gaiyinhuosite.rules.engine.FactContext;
import io.github.gaiyinhuosite.rules.lex.Lexer;
import io.github.gaiyinhuosite.rules.lex.Token;
import io.github.gaiyinhuosite.rules.parse.Parser;
import java.util.List;

/**
 * Compiles an expression string into an immutable tree and evaluates it.
 */
public final class Expressions {

    private Expressions() {
    }

    public static Expr compile(String source) {
        if (source == null) {
            throw new IllegalArgumentException("source");
        }
        List<Token> tokens = new Lexer(source).tokenize();
        return new Parser(source, tokens).parse();
    }

    public static Object eval(String source, FactContext context) {
        if (context == null) {
            throw new IllegalArgumentException("context");
        }
        return new Evaluator().eval(compile(source), context);
    }
}
