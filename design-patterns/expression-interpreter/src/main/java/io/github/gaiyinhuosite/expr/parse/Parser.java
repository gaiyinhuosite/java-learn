package io.github.gaiyinhuosite.expr.parse;

import io.github.gaiyinhuosite.expr.ExprException;
import io.github.gaiyinhuosite.expr.ast.BinaryExpr;
import io.github.gaiyinhuosite.expr.ast.BinaryOp;
import io.github.gaiyinhuosite.expr.ast.BooleanExpr;
import io.github.gaiyinhuosite.expr.ast.CallExpr;
import io.github.gaiyinhuosite.expr.ast.Expr;
import io.github.gaiyinhuosite.expr.ast.NumberExpr;
import io.github.gaiyinhuosite.expr.ast.UnaryExpr;
import io.github.gaiyinhuosite.expr.ast.UnaryOp;
import io.github.gaiyinhuosite.expr.ast.VariableExpr;
import io.github.gaiyinhuosite.expr.lex.Lexer;
import io.github.gaiyinhuosite.expr.lex.Token;
import io.github.gaiyinhuosite.expr.lex.TokenType;
import java.util.ArrayList;
import java.util.List;

/**
 * Recursive-descent parser. Precedence, low to high:
 * {@code ||}, {@code &&}, equality, comparison, {@code + -}, {@code * / %}, unary.
 * Binary operators at the same level associate to the left. Unary operators associate to the right.
 */
public final class Parser {

    private final String source;
    private final List<Token> tokens;
    private int index;

    public Parser(String source) {
        this.source = source == null ? "" : source;
        this.tokens = new Lexer(this.source).tokenize();
    }

    public Expr parse() {
        if (peek().type() == TokenType.EOF) {
            throw error("expected expression, found end of input", peek());
        }
        Expr expr = parseOr();
        if (peek().type() != TokenType.EOF) {
            throw error("unexpected token '" + peek().lexeme() + "'", peek());
        }
        return expr;
    }

    private Expr parseOr() {
        Expr left = parseAnd();
        while (match(TokenType.OR)) {
            Token op = previous();
            left = new BinaryExpr(left, BinaryOp.OR, parseAnd(), op.pos());
        }
        return left;
    }

    private Expr parseAnd() {
        Expr left = parseEquality();
        while (match(TokenType.AND)) {
            Token op = previous();
            left = new BinaryExpr(left, BinaryOp.AND, parseEquality(), op.pos());
        }
        return left;
    }

    private Expr parseEquality() {
        Expr left = parseComparison();
        while (true) {
            if (match(TokenType.EQ)) {
                left = new BinaryExpr(left, BinaryOp.EQ, parseComparison(), previous().pos());
            } else if (match(TokenType.NEQ)) {
                left = new BinaryExpr(left, BinaryOp.NEQ, parseComparison(), previous().pos());
            } else {
                return left;
            }
        }
    }

    private Expr parseComparison() {
        Expr left = parseTerm();
        while (true) {
            if (match(TokenType.LT)) {
                left = new BinaryExpr(left, BinaryOp.LT, parseTerm(), previous().pos());
            } else if (match(TokenType.LE)) {
                left = new BinaryExpr(left, BinaryOp.LE, parseTerm(), previous().pos());
            } else if (match(TokenType.GT)) {
                left = new BinaryExpr(left, BinaryOp.GT, parseTerm(), previous().pos());
            } else if (match(TokenType.GE)) {
                left = new BinaryExpr(left, BinaryOp.GE, parseTerm(), previous().pos());
            } else {
                return left;
            }
        }
    }

    private Expr parseTerm() {
        Expr left = parseFactor();
        while (true) {
            if (match(TokenType.PLUS)) {
                left = new BinaryExpr(left, BinaryOp.ADD, parseFactor(), previous().pos());
            } else if (match(TokenType.MINUS)) {
                left = new BinaryExpr(left, BinaryOp.SUB, parseFactor(), previous().pos());
            } else {
                return left;
            }
        }
    }

    private Expr parseFactor() {
        Expr left = parseUnary();
        while (true) {
            if (match(TokenType.STAR)) {
                left = new BinaryExpr(left, BinaryOp.MUL, parseUnary(), previous().pos());
            } else if (match(TokenType.SLASH)) {
                left = new BinaryExpr(left, BinaryOp.DIV, parseUnary(), previous().pos());
            } else if (match(TokenType.PERCENT)) {
                left = new BinaryExpr(left, BinaryOp.MOD, parseUnary(), previous().pos());
            } else {
                return left;
            }
        }
    }

    private Expr parseUnary() {
        if (match(TokenType.MINUS)) {
            Token op = previous();
            return new UnaryExpr(UnaryOp.NEGATE, parseUnary(), op.pos());
        }
        if (match(TokenType.NOT)) {
            Token op = previous();
            return new UnaryExpr(UnaryOp.NOT, parseUnary(), op.pos());
        }
        return parsePrimary();
    }

    private Expr parsePrimary() {
        Token token = peek();
        if (match(TokenType.NUMBER)) {
            return NumberExpr.parse(token.lexeme(), token.pos(), source);
        }
        if (match(TokenType.TRUE)) {
            return new BooleanExpr(true, token.pos());
        }
        if (match(TokenType.FALSE)) {
            return new BooleanExpr(false, token.pos());
        }
        if (match(TokenType.IDENT)) {
            if (match(TokenType.LPAREN)) {
                return parseCall(token);
            }
            return new VariableExpr(token.lexeme(), token.pos());
        }
        if (match(TokenType.LPAREN)) {
            Expr inner = parseOr();
            consume(TokenType.RPAREN, "expected ')'");
            return inner;
        }
        if (token.type() == TokenType.EOF) {
            throw error("expected expression, found end of input", token);
        }
        throw error("expected expression, found '" + token.lexeme() + "'", token);
    }

    private Expr parseCall(Token name) {
        List<Expr> args = new ArrayList<>();
        if (!check(TokenType.RPAREN)) {
            args.add(parseOr());
            while (match(TokenType.COMMA)) {
                args.add(parseOr());
            }
        }
        consume(TokenType.RPAREN, "expected ')' after arguments");
        return new CallExpr(name.lexeme(), args, name.pos());
    }

    private boolean match(TokenType type) {
        if (check(type)) {
            index++;
            return true;
        }
        return false;
    }

    private Token consume(TokenType type, String message) {
        if (check(type)) {
            return tokens.get(index++);
        }
        throw error(message, peek());
    }

    private boolean check(TokenType type) {
        return peek().type() == type;
    }

    private Token peek() {
        return tokens.get(index);
    }

    private Token previous() {
        return tokens.get(index - 1);
    }

    private ExprException error(String detail, Token token) {
        return new ExprException(detail, source, token.pos());
    }
}
