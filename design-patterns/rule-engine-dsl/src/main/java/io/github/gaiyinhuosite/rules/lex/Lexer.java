package io.github.gaiyinhuosite.rules.lex;

import io.github.gaiyinhuosite.rules.ExpressionException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Hand-written scanner. Whitespace and comments are trivia. Strings keep decoded contents.
 */
public final class Lexer {

    private static final Map<String, TokenType> KEYWORDS = Map.of(
            "true", TokenType.TRUE,
            "false", TokenType.FALSE,
            "null", TokenType.NULL,
            "in", TokenType.IN,
            "contains", TokenType.CONTAINS,
            "matches", TokenType.MATCHES);

    private final String source;
    private final List<Token> tokens = new ArrayList<>();
    private int index;
    private int line = 1;
    private int column = 1;

    public Lexer(String source) {
        if (source == null) {
            throw new IllegalArgumentException("source");
        }
        this.source = source;
    }

    public List<Token> tokenize() {
        while (!isAtEnd()) {
            skipTrivia();
            if (isAtEnd()) {
                break;
            }
            scanToken();
        }
        tokens.add(new Token(TokenType.EOF, "", line, column));
        return List.copyOf(tokens);
    }

    private void scanToken() {
        int startLine = line;
        int startColumn = column;
        int start = index;
        char c = advance();
        switch (c) {
            case '(' -> add(TokenType.LPAREN, "(", startLine, startColumn);
            case ')' -> add(TokenType.RPAREN, ")", startLine, startColumn);
            case '[' -> add(TokenType.LBRACKET, "[", startLine, startColumn);
            case ']' -> add(TokenType.RBRACKET, "]", startLine, startColumn);
            case ',' -> add(TokenType.COMMA, ",", startLine, startColumn);
            case '.' -> add(TokenType.DOT, ".", startLine, startColumn);
            case '*' -> add(TokenType.STAR, "*", startLine, startColumn);
            case '%' -> add(TokenType.PERCENT, "%", startLine, startColumn);
            case '+' -> add(TokenType.PLUS, "+", startLine, startColumn);
            case '-' -> add(TokenType.MINUS, "-", startLine, startColumn);
            case '/' -> add(TokenType.SLASH, "/", startLine, startColumn);
            case '!' -> {
                if (match('=')) {
                    add(TokenType.NE, "!=", startLine, startColumn);
                } else {
                    add(TokenType.BANG, "!", startLine, startColumn);
                }
            }
            case '<' -> {
                if (match('=')) {
                    add(TokenType.LE, "<=", startLine, startColumn);
                } else {
                    add(TokenType.LT, "<", startLine, startColumn);
                }
            }
            case '>' -> {
                if (match('=')) {
                    add(TokenType.GE, ">=", startLine, startColumn);
                } else {
                    add(TokenType.GT, ">", startLine, startColumn);
                }
            }
            case '=' -> {
                if (!match('=')) {
                    throw error("unexpected character '='", startLine, startColumn);
                }
                add(TokenType.EQ, "==", startLine, startColumn);
            }
            case '&' -> {
                if (!match('&')) {
                    throw error("unexpected character '&'", startLine, startColumn);
                }
                add(TokenType.AND, "&&", startLine, startColumn);
            }
            case '|' -> {
                if (!match('|')) {
                    throw error("unexpected character '|'", startLine, startColumn);
                }
                add(TokenType.OR, "||", startLine, startColumn);
            }
            case '"' -> string(startLine, startColumn);
            default -> {
                if (isDigit(c)) {
                    number(startLine, startColumn, start);
                } else if (isIdentStart(c)) {
                    ident(startLine, startColumn, start);
                } else {
                    throw error("unexpected character '" + c + "'", startLine, startColumn);
                }
            }
        }
    }

    private void number(int startLine, int startColumn, int start) {
        while (isDigit(peek())) {
            advance();
        }
        if (peek() == '.' && isDigit(peekNext())) {
            advance();
            while (isDigit(peek())) {
                advance();
            }
        }
        if (peek() == 'e' || peek() == 'E') {
            int expLine = line;
            int expColumn = column;
            advance();
            if (peek() == '+' || peek() == '-') {
                advance();
            }
            if (!isDigit(peek())) {
                throw error("invalid number", expLine, expColumn);
            }
            while (isDigit(peek())) {
                advance();
            }
        }
        add(TokenType.NUMBER, source.substring(start, index), startLine, startColumn);
    }

    private void ident(int startLine, int startColumn, int start) {
        while (isIdentPart(peek())) {
            advance();
        }
        String lexeme = source.substring(start, index);
        add(KEYWORDS.getOrDefault(lexeme, TokenType.IDENT), lexeme, startLine, startColumn);
    }

    private void string(int startLine, int startColumn) {
        StringBuilder text = new StringBuilder();
        while (!isAtEnd() && peek() != '"' && peek() != '\n' && peek() != '\r') {
            if (peek() == '\\') {
                int escLine = line;
                int escColumn = column;
                advance();
                if (isAtEnd() || peek() == '\n' || peek() == '\r') {
                    throw error("unterminated string", startLine, startColumn);
                }
                char escaped = advance();
                switch (escaped) {
                    case '\\', '"', '\'' -> text.append(escaped);
                    case 'n' -> text.append('\n');
                    case 'r' -> text.append('\r');
                    case 't' -> text.append('\t');
                    case 'u' -> text.append(unicode(escLine, escColumn));
                    default -> throw error("invalid escape '\\" + escaped + "'", escLine, escColumn);
                }
            } else {
                text.append(advance());
            }
        }
        if (peek() != '"') {
            throw error("unterminated string", startLine, startColumn);
        }
        advance();
        add(TokenType.STRING, text.toString(), startLine, startColumn);
    }

    private char unicode(int lineNo, int columnNo) {
        int value = 0;
        for (int i = 0; i < 4; i++) {
            char c = peek();
            if (!isHex(c)) {
                throw error("invalid unicode escape", lineNo, columnNo);
            }
            value = (value << 4) + hex(advance());
        }
        return (char) value;
    }

    private void skipTrivia() {
        while (!isAtEnd()) {
            char c = peek();
            if (c == ' ' || c == '\t' || c == '\f' || c == '\n' || c == '\r') {
                advance();
                continue;
            }
            if (c == '/' && peekNext() == '/') {
                while (!isAtEnd() && peek() != '\n' && peek() != '\r') {
                    advance();
                }
                continue;
            }
            if (c == '/' && peekNext() == '*') {
                int startLine = line;
                int startColumn = column;
                advance();
                advance();
                while (!isAtEnd() && !(peek() == '*' && peekNext() == '/')) {
                    advance();
                }
                if (isAtEnd()) {
                    throw error("unterminated comment", startLine, startColumn);
                }
                advance();
                advance();
                continue;
            }
            return;
        }
    }

    private void add(TokenType type, String lexeme, int startLine, int startColumn) {
        tokens.add(new Token(type, lexeme, startLine, startColumn));
    }

    private boolean match(char expected) {
        if (peek() != expected) {
            return false;
        }
        advance();
        return true;
    }

    private char advance() {
        char c = source.charAt(index++);
        if (c == '\r') {
            if (index < source.length() && source.charAt(index) == '\n') {
                index++;
            }
            line++;
            column = 1;
        } else if (c == '\n') {
            line++;
            column = 1;
        } else {
            column++;
        }
        return c;
    }

    private char peek() {
        return isAtEnd() ? '\0' : source.charAt(index);
    }

    private char peekNext() {
        return index + 1 >= source.length() ? '\0' : source.charAt(index + 1);
    }

    private boolean isAtEnd() {
        return index >= source.length();
    }

    private ExpressionException error(String detail, int lineNo, int columnNo) {
        return new ExpressionException(detail, source, lineNo, columnNo);
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isIdentStart(char c) {
        return c == '_' || Character.isLetter(c);
    }

    private static boolean isIdentPart(char c) {
        return c == '_' || Character.isLetterOrDigit(c);
    }

    private static boolean isHex(char c) {
        return isDigit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    private static int hex(char c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        return c - 'A' + 10;
    }
}
