package io.github.gaiyinhuosite.rules.ast;

import io.github.gaiyinhuosite.rules.lex.TokenType;

/**
 * Infix operators, ordered elsewhere by the parser so precedence is not stored here.
 */
public enum BinaryOp {
    MULTIPLY("*"),
    DIVIDE("/"),
    MODULO("%"),
    ADD("+"),
    SUBTRACT("-"),
    LESS("<"),
    LESS_EQ("<="),
    GREATER(">"),
    GREATER_EQ(">="),
    EQUAL("=="),
    NOT_EQUAL("!="),
    IN("in"),
    CONTAINS("contains"),
    MATCHES("matches"),
    AND("&&"),
    OR("||");

    private final String symbol;

    BinaryOp(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }

    public static BinaryOp from(TokenType type) {
        return switch (type) {
            case STAR -> MULTIPLY;
            case SLASH -> DIVIDE;
            case PERCENT -> MODULO;
            case PLUS -> ADD;
            case MINUS -> SUBTRACT;
            case LT -> LESS;
            case LE -> LESS_EQ;
            case GT -> GREATER;
            case GE -> GREATER_EQ;
            case EQ -> EQUAL;
            case NE -> NOT_EQUAL;
            case IN -> BinaryOp.IN;
            case CONTAINS -> BinaryOp.CONTAINS;
            case MATCHES -> BinaryOp.MATCHES;
            case AND -> BinaryOp.AND;
            case OR -> BinaryOp.OR;
            default -> throw new IllegalArgumentException(type.name());
        };
    }
}
