package io.github.gaiyinhuosite.rules.ast;

/**
 * Immutable expression tree produced by the parser.
 */
public sealed interface Expr permits LiteralExpr, ListExpr, PathExpr, UnaryExpr, BinaryExpr {

    int line();

    int column();

    /**
     * S-expression used by tests to lock precedence, for example {@code (+ 1 (* 2 3))}.
     */
    String format();
}
