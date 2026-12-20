package io.github.gaiyinhuosite.expr.lex;

import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.SourcePos;
import java.util.ArrayList;
import java.util.List;

/** Hand-written scanner. Columns count Java {@code char} values, starting at 1. */
public final class Lexer {

    private final String source;
    private int index;
    private int line = 1;
    private int column = 1;

    public Lexer(String source) {
        this.source = source == null ? "" : source;
    }

    public List<Token> tokenize() {
        List<Token> tokens = new ArrayList<>();
        while (true) {
            skipTrivia();
            if (index >= source.length()) {
                tokens.add(new Token(TokenType.EOF, "", new SourcePos(line, column)));
                return tokens;
            }
            tokens.add(nextToken());
        }
    }

    private Token nextToken() {
        SourcePos start = new SourcePos(line, column);
        char c = source.charAt(index);
        if (isIdentStart(c)) {
            return ident(start);
        }
        if (isDigit(c) || (c == '.' && index + 1 < source.length() && isDigit(source.charAt(index + 1)))) {
            return number(start);
        }
        return switch (c) {
            case '+' -> one(TokenType.PLUS, start);
            case '-' -> one(TokenType.MINUS, start);
            case '*' -> one(TokenType.STAR, start);
            case '/' -> one(TokenType.SLASH, start);
            case '%' -> one(TokenType.PERCENT, start);
            case '(' -> one(TokenType.LPAREN, start);
            case ')' -> one(TokenType.RPAREN, start);
            case ',' -> one(TokenType.COMMA, start);
            case '!' -> bang(start);
            case '=' -> equals(start);
            case '<' -> less(start);
            case '>' -> greater(start);
            case '&' -> and(start);
            case '|' -> or(start);
            default -> throw error("unexpected character '" + c + "'", start);
        };
    }

    private Token ident(SourcePos start) {
        int begin = index;
        advance();
        while (index < source.length() && isIdentPart(source.charAt(index))) {
            advance();
        }
        String lexeme = source.substring(begin, index);
        TokenType type = switch (lexeme) {
            case "true" -> TokenType.TRUE;
            case "false" -> TokenType.FALSE;
            default -> TokenType.IDENT;
        };
        return new Token(type, lexeme, start);
    }

    private Token number(SourcePos start) {
        int begin = index;
        if (source.charAt(index) == '.') {
            advance();
            consumeDigits();
        } else {
            consumeDigits();
            if (index < source.length() && source.charAt(index) == '.') {
                advance();
                if (index >= source.length() || !isDigit(source.charAt(index))) {
                    throw error("digit expected after decimal point", new SourcePos(line, column));
                }
                consumeDigits();
            }
        }
        if (index < source.length() && (source.charAt(index) == 'e' || source.charAt(index) == 'E')) {
            advance();
            if (index < source.length() && (source.charAt(index) == '+' || source.charAt(index) == '-')) {
                advance();
            }
            if (index >= source.length() || !isDigit(source.charAt(index))) {
                throw error("digit expected in exponent", new SourcePos(line, column));
            }
            consumeDigits();
        }
        if (index < source.length() && isIdentStart(source.charAt(index))) {
            throw error("invalid number", start);
        }
        return new Token(TokenType.NUMBER, source.substring(begin, index), start);
    }

    private void consumeDigits() {
        while (index < source.length() && isDigit(source.charAt(index))) {
            advance();
        }
    }

    private Token bang(SourcePos start) {
        advance();
        if (index < source.length() && source.charAt(index) == '=') {
            advance();
            return new Token(TokenType.NEQ, "!=", start);
        }
        return new Token(TokenType.NOT, "!", start);
    }

    private Token equals(SourcePos start) {
        advance();
        if (index < source.length() && source.charAt(index) == '=') {
            advance();
            return new Token(TokenType.EQ, "==", start);
        }
        throw error("expected '=='", start);
    }

    private Token less(SourcePos start) {
        advance();
        if (index < source.length() && source.charAt(index) == '=') {
            advance();
            return new Token(TokenType.LE, "<=", start);
        }
        return new Token(TokenType.LT, "<", start);
    }

    private Token greater(SourcePos start) {
        advance();
        if (index < source.length() && source.charAt(index) == '=') {
            advance();
            return new Token(TokenType.GE, ">=", start);
        }
        return new Token(TokenType.GT, ">", start);
    }

    private Token and(SourcePos start) {
        advance();
        if (index < source.length() && source.charAt(index) == '&') {
            advance();
            return new Token(TokenType.AND, "&&", start);
        }
        throw error("expected '&&'", start);
    }

    private Token or(SourcePos start) {
        advance();
        if (index < source.length() && source.charAt(index) == '|') {
            advance();
            return new Token(TokenType.OR, "||", start);
        }
        throw error("expected '||'", start);
    }

    private Token one(TokenType type, SourcePos start) {
        String lexeme = String.valueOf(source.charAt(index));
        advance();
        return new Token(type, lexeme, start);
    }

    private void skipTrivia() {
        while (index < source.length()) {
            char c = source.charAt(index);
            if (c == ' ' || c == '\t' || c == '\r' || c == '\n') {
                advance();
            } else {
                return;
            }
        }
    }

    private void advance() {
        char c = source.charAt(index);
        index++;
        if (c == '\n') {
            line++;
            column = 1;
        } else {
            column++;
        }
    }

    private ExprException error(String detail, SourcePos pos) {
        return new ExprException(detail, source, pos);
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isIdentStart(char c) {
        return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == '_';
    }

    private static boolean isIdentPart(char c) {
        return isIdentStart(c) || isDigit(c);
    }
}
