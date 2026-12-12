package io.github.gaiyinhuosite.rules.lex;

/**
 * Tokens produced by {@link Lexer}. Keywords are distinct from identifiers.
 */
public enum TokenType {
    IDENT,
    NUMBER,
    STRING,
    TRUE,
    FALSE,
    NULL,
    IN,
    CONTAINS,
    MATCHES,
    BANG,
    STAR,
    SLASH,
    PERCENT,
    PLUS,
    MINUS,
    LT,
    LE,
    GT,
    GE,
    EQ,
    NE,
    AND,
    OR,
    LPAREN,
    RPAREN,
    LBRACKET,
    RBRACKET,
    COMMA,
    DOT,
    EOF
}
