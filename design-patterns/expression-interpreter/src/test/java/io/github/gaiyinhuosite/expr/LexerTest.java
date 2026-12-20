package io.github.gaiyinhuosite.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.expr.lex.Lexer;
import io.github.gaiyinhuosite.expr.lex.Token;
import io.github.gaiyinhuosite.expr.lex.TokenType;
import java.util.List;
import org.junit.jupiter.api.Test;

class LexerTest {

    @Test
    void tracksLineAndColumnAcrossNewlines() {
        List<Token> tokens = new Lexer("a\n  b && true").tokenize();
        assertEquals(TokenType.IDENT, tokens.get(0).type());
        assertEquals(1, tokens.get(0).line());
        assertEquals(1, tokens.get(0).column());
        assertEquals("b", tokens.get(1).lexeme());
        assertEquals(2, tokens.get(1).line());
        assertEquals(3, tokens.get(1).column());
        assertEquals(TokenType.AND, tokens.get(2).type());
        assertEquals(TokenType.TRUE, tokens.get(3).type());
        assertEquals(TokenType.EOF, tokens.get(4).type());
    }

    @Test
    void scansNumbersAndTwoCharOperators() {
        List<Token> tokens = new Lexer("10.50 1e2 .5 != <= >= ==").tokenize();
        assertEquals("10.50", tokens.get(0).lexeme());
        assertEquals("1e2", tokens.get(1).lexeme());
        assertEquals(".5", tokens.get(2).lexeme());
        assertEquals(TokenType.NEQ, tokens.get(3).type());
        assertEquals(TokenType.LE, tokens.get(4).type());
        assertEquals(TokenType.GE, tokens.get(5).type());
        assertEquals(TokenType.EQ, tokens.get(6).type());
    }

    @Test
    void keywordsAreNotIdentifiers() {
        List<Token> tokens = new Lexer("true false truthy").tokenize();
        assertEquals(TokenType.TRUE, tokens.get(0).type());
        assertEquals(TokenType.FALSE, tokens.get(1).type());
        assertEquals(TokenType.IDENT, tokens.get(2).type());
    }

    @Test
    void rejectsBareEqualsAndSingleAmpersand() {
        ExprException eq = assertThrows(ExprException.class, () -> new Lexer("a = 1").tokenize());
        assertEquals(1, eq.line());
        assertEquals(3, eq.column());
        assertTrue(eq.detail().contains("=="));

        ExprException and = assertThrows(ExprException.class, () -> new Lexer("a & b").tokenize());
        assertTrue(and.detail().contains("&&"));
        assertTrue(and.getMessage().contains("^"));
    }

    @Test
    void rejectsBrokenExponentAndTrailingDot() {
        ExprException exp = assertThrows(ExprException.class, () -> new Lexer("1e").tokenize());
        assertTrue(exp.detail().contains("exponent"));

        ExprException dot = assertThrows(ExprException.class, () -> new Lexer("1.").tokenize());
        assertTrue(dot.detail().contains("decimal"));
    }
}
