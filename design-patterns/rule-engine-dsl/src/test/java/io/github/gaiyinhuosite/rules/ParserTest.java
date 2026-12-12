package io.github.gaiyinhuosite.rules;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.rules.ast.Expr;
import io.github.gaiyinhuosite.rules.ast.ListExpr;
import io.github.gaiyinhuosite.rules.ast.PathExpr;
import io.github.gaiyinhuosite.rules.lex.Lexer;
import io.github.gaiyinhuosite.rules.lex.Token;
import io.github.gaiyinhuosite.rules.lex.TokenType;
import java.util.List;
import org.junit.jupiter.api.Test;

class ParserTest {

    @Test
    void lexerTracksLinesColumnsAndKeywords() {
        List<Token> tokens = new Lexer("a\n  b && true").tokenize();
        assertEquals(TokenType.IDENT, tokens.get(0).type());
        assertEquals("a", tokens.get(0).lexeme());
        assertEquals(1, tokens.get(0).line());
        assertEquals(1, tokens.get(0).column());
        assertEquals("b", tokens.get(1).lexeme());
        assertEquals(2, tokens.get(1).line());
        assertEquals(3, tokens.get(1).column());
        assertEquals(TokenType.AND, tokens.get(2).type());
        assertEquals("&&", tokens.get(2).lexeme());
        assertEquals(TokenType.TRUE, tokens.get(3).type());
        assertEquals(TokenType.EOF, tokens.get(4).type());

        List<Token> numbers = new Lexer("10.50 1e2").tokenize();
        assertEquals(TokenType.NUMBER, numbers.get(0).type());
        assertEquals("10.50", numbers.get(0).lexeme());
        assertEquals("1e2", numbers.get(1).lexeme());

        List<Token> words = new Lexer("in inside contains containsX matches true false null").tokenize();
        assertEquals(TokenType.IN, words.get(0).type());
        assertEquals(TokenType.IDENT, words.get(1).type());
        assertEquals("inside", words.get(1).lexeme());
        assertEquals(TokenType.CONTAINS, words.get(2).type());
        assertEquals(TokenType.IDENT, words.get(3).type());
        assertEquals("containsX", words.get(3).lexeme());
        assertEquals(TokenType.MATCHES, words.get(4).type());
        assertEquals(TokenType.TRUE, words.get(5).type());
        assertEquals(TokenType.FALSE, words.get(6).type());
        assertEquals(TokenType.NULL, words.get(7).type());
    }

    @Test
    void precedenceAndAssociativity() {
        assertShape("1 + 2 * 3", "(+ 1 (* 2 3))");
        assertShape("(1 + 2) * 3", "(* (+ 1 2) 3)");
        assertShape("10 - 3 - 2", "(- (- 10 3) 2)");
        assertShape("8 / 4 / 2", "(/ (/ 8 4) 2)");
        assertShape("2 + 3 * 4 % 5", "(+ 2 (% (* 3 4) 5))");
        assertShape("10 % 4 * 2", "(* (% 10 4) 2)");
        assertShape("1 < 2 == true", "(== (< 1 2) true)");
        assertShape("1 < 2 < 3", "(< (< 1 2) 3)");
        assertShape("1 == 1 in [true]", "(in (== 1 1) [true])");
        assertShape("a in b contains c", "(contains (in a b) c)");
        assertShape("\"ab\" matches \"a.\" || false", "(|| (matches \"ab\" \"a.\") false)");
        assertShape("false && false || true", "(|| (&& false false) true)");
        assertShape("true || false && false", "(|| true (&& false false))");
        assertShape("!false && true", "(&& (! false) true)");
        assertShape("!(false && false)", "(! (&& false false))");
        assertShape("2 * -3", "(* 2 (- 3))");
        assertShape("-3 + 5", "(+ (- 3) 5)");
        assertShape("user.vipLevel", "user.vipLevel");
        assertShape("order.amount >= 100", "(>= order.amount 100)");
        assertShape("[\"CN\", \"US\"]", "[\"CN\", \"US\"]");
        assertShape("1 /* two */ + 2 // tail", "(+ 1 2)");
    }

    @Test
    void pathsAndListsAreImmutable() {
        PathExpr path = assertInstanceOf(PathExpr.class, Expressions.compile("order.customer.city"));
        assertEquals(List.of("order", "customer", "city"), path.segments());
        assertEquals(1, path.line());
        assertEquals(1, path.column());
        assertThrows(UnsupportedOperationException.class, () -> path.segments().add("extra"));

        ListExpr list = assertInstanceOf(ListExpr.class, Expressions.compile("[1, 2]"));
        assertEquals(2, list.elements().size());
        assertThrows(UnsupportedOperationException.class, () -> list.elements().clear());

        Expr sum = Expressions.compile("1+2");
        assertEquals(1, sum.line());
        assertEquals(2, sum.column());
    }

    @Test
    void syntaxErrorsPointAtTheOffendingColumn() {
        assertDiagnostic("1 +", 1, 4, "expected expression, found end of input");
        assertDiagnostic("(1", 1, 3, "expected ')', found end of input");
        assertDiagnostic("1 $ 2", 1, 3, "unexpected character '$'");
        assertDiagnostic("\"abc", 1, 1, "unterminated string");
        assertDiagnostic("\"\\q\"", 1, 2, "invalid escape '\\q'");
        assertDiagnostic("1 = 2", 1, 3, "unexpected character '='");
        assertDiagnostic("user.", 1, 6, "expected identifier after '.', found end of input");
        assertDiagnostic("1 2", 1, 3, "unexpected token, found 2");
        assertDiagnostic("", 1, 1, "expected expression, found end of input");
        assertDiagnostic("1e", 1, 2, "invalid number");
        assertDiagnostic("/* hi", 1, 1, "unterminated comment");
        assertDiagnostic("/*\nx\n*/\n$", 4, 1, "unexpected character '$'");
        assertDiagnostic("1 +\n *", 2, 2, "expected expression, found *");
    }

    private static void assertShape(String source, String shape) {
        assertEquals(shape, Expressions.compile(source).format());
    }

    private static void assertDiagnostic(String source, int line, int column, String detail) {
        ExpressionException ex = assertThrows(ExpressionException.class, () -> Expressions.compile(source));
        assertEquals(line, ex.line());
        assertEquals(column, ex.column());
        String[] parts = ex.getMessage().split("\n", -1);
        assertTrue(parts.length >= 3, ex.getMessage());
        assertEquals("line " + line + ", column " + column + ": " + detail, parts[0]);
        assertEquals(column, parts[2].length(), ex.getMessage());
        assertTrue(parts[2].endsWith("^"));
    }
}
