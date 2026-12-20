package io.github.gaiyinhuosite.expr.lex;

import io.github.gaiyinhuosite.expr.SourcePos;

public record Token(TokenType type, String lexeme, SourcePos pos) {

    public int line() {
        return pos.line();
    }

    public int column() {
        return pos.column();
    }
}
