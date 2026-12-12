package io.github.gaiyinhuosite.jsonq;

/** One lexical token. {@code line} and {@code column} point at its first character. */
record JsonToken(Kind kind, String text, int line, int column) {

    enum Kind {
        LBRACE,
        RBRACE,
        LBRACKET,
        RBRACKET,
        COLON,
        COMMA,
        STRING,
        NUMBER,
        TRUE,
        FALSE,
        NULL,
        EOF
    }
}
