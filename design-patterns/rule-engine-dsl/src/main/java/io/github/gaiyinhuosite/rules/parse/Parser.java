package io.github.gaiyinhuosite.rules.parse;

import io.github.gaiyinhuosite.rules.ExpressionException;
import io.github.gaiyinhuosite.rules.ast.BinaryExpr;
import io.github.gaiyinhuosite.rules.ast.BinaryOp;
import io.github.gaiyinhuosite.rules.ast.Expr;
import io.github.gaiyinhuosite.rules.ast.ListExpr;
import io.github.gaiyinhuosite.rules.ast.LiteralExpr;
import io.github.gaiyinhuosite.rules.ast.PathExpr;
import io.github.gaiyinhuosite.rules.ast.UnaryExpr;
import io.github.gaiyinhuosite.rules.ast.UnaryOp;
import io.github.gaiyinhuosite.rules.lex.Token;
import io.github.gaiyinhuosite.rules.lex.TokenType;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Recursive-descent parser. Precedence from high to low is {@code !} and unary {@code + -},
 * {@code * / %}, {@code + -}, comparisons, {@code == !=}, {@code in contains matches},
 * {@code &&}, {@code ||}. Every infix level is left-associative.
 */
public final class Parser {

    private final String source;
    private final List<Token> tokens;
    private int current;

    public Parser(String source, List<Token> tokens) {
        if (source == null || tokens == null || tokens.isEmpty()) {
            throw new IllegalArgumentException("tokens");
        }
        if (tokens.get(tokens.size() - 1).type() != TokenType.EOF) {
            throw new IllegalArgumentException("token stream must end with EOF");
        }
        this.source = source;
        this.tokens = tokens;
    }

    public Expr parse() {
        Expr expr = parseOr();
        if (!check(TokenType.EOF)) {
            throw error(peek(), "unexpected token");
        }
        return expr;
    }

    private Expr parseOr() {
        return parseInfix(this::parseAnd, TokenType.OR);
    }

    private Expr parseAnd() {
        return parseInfix(this::parseMembership, TokenType.AND);
    }

    private Expr parseMembership() {
        return parseInfix(this::parseEquality, TokenType.IN, TokenType.CONTAINS, TokenType.MATCHES);
    }

    private Expr parseEquality() {
        return parseInfix(this::parseComparison, TokenType.EQ, TokenType.NE);
    }

    private Expr parseComparison() {
        return parseInfix(this::parseAdditive, TokenType.LT, TokenType.LE, TokenType.GT, TokenType.GE);
    }

    private Expr parseAdditive() {
        return parseInfix(this::parseMultiplicative, TokenType.PLUS, TokenType.MINUS);
    }

    private Expr parseMultiplicative() {
        return parseInfix(this::parseUnary, TokenType.STAR, TokenType.SLASH, TokenType.PERCENT);
    }

    private Expr parseInfix(Supplier<Expr> higher, TokenType... operators) {
        Expr left = higher.get();
        while (match(operators)) {
            Token operator = previous();
            Expr right = higher.get();
            left = new BinaryExpr(BinaryOp.from(operator.type()), left, right, operator.line(), operator.column());
        }
        return left;
    }

    private Expr parseUnary() {
        if (match(TokenType.BANG, TokenType.MINUS, TokenType.PLUS)) {
            Token operator = previous();
            Expr operand = parseUnary();
            UnaryOp op = switch (operator.type()) {
                case BANG -> UnaryOp.NOT;
                case MINUS -> UnaryOp.NEGATE;
                case PLUS -> UnaryOp.PLUS;
                default -> throw new IllegalStateException(operator.type().name());
            };
            return new UnaryExpr(op, operand, operator.line(), operator.column());
        }
        return parsePrimary();
    }

    private Expr parsePrimary() {
        if (match(TokenType.NUMBER)) {
            Token token = previous();
            return new LiteralExpr(new BigDecimal(token.lexeme()), token.line(), token.column());
        }
        if (match(TokenType.STRING)) {
            Token token = previous();
            return new LiteralExpr(token.lexeme(), token.line(), token.column());
        }
        if (match(TokenType.TRUE)) {
            Token token = previous();
            return new LiteralExpr(Boolean.TRUE, token.line(), token.column());
        }
        if (match(TokenType.FALSE)) {
            Token token = previous();
            return new LiteralExpr(Boolean.FALSE, token.line(), token.column());
        }
        if (match(TokenType.NULL)) {
            Token token = previous();
            return new LiteralExpr(null, token.line(), token.column());
        }
        if (match(TokenType.IDENT)) {
            return parsePath();
        }
        if (match(TokenType.LPAREN)) {
            Expr inner = parseOr();
            consume(TokenType.RPAREN, "expected ')'");
            return inner;
        }
        if (match(TokenType.LBRACKET)) {
            return parseList();
        }
        throw error(peek(), "expected expression");
    }

    private Expr parsePath() {
        Token first = previous();
        List<String> segments = new ArrayList<>();
        segments.add(first.lexeme());
        while (match(TokenType.DOT)) {
            Token segment = consume(TokenType.IDENT, "expected identifier after '.'");
            segments.add(segment.lexeme());
        }
        return new PathExpr(segments, first.line(), first.column());
    }

    private Expr parseList() {
        Token bracket = previous();
        List<Expr> elements = new ArrayList<>();
        if (!check(TokenType.RBRACKET)) {
            do {
                elements.add(parseOr());
            } while (match(TokenType.COMMA));
        }
        consume(TokenType.RBRACKET, "expected ']'");
        return new ListExpr(elements, bracket.line(), bracket.column());
    }

    private boolean match(TokenType... types) {
        for (TokenType type : types) {
            if (check(type)) {
                advance();
                return true;
            }
        }
        return false;
    }

    private Token consume(TokenType type, String message) {
        if (check(type)) {
            return advance();
        }
        throw error(peek(), message);
    }

    private boolean check(TokenType type) {
        return peek().type() == type;
    }

    private Token advance() {
        if (!check(TokenType.EOF)) {
            current++;
        }
        return previous();
    }

    private Token peek() {
        return tokens.get(current);
    }

    private Token previous() {
        return tokens.get(current - 1);
    }

    private ExpressionException error(Token token, String message) {
        return new ExpressionException(message + ", found " + token.display(), source, token.line(), token.column());
    }
}
