package io.github.gaiyinhuosite.rules.lex;

/**
 * One lexeme. {@code line} and {@code column} are 1-based and point at the first character.
 */
public record Token(TokenType type, String lexeme, int line, int column) {

    public Token {
        if (type == null || lexeme == null) {
            throw new IllegalArgumentException("token");
        }
        if (line < 1 || column < 1) {
            throw new IllegalArgumentException("position");
        }
    }

    public String display() {
        return switch (type) {
            case EOF -> "end of input";
            case STRING -> "\"" + lexeme + "\"";
            default -> lexeme.isEmpty() ? type.name() : lexeme;
        };
    }
}
