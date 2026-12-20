package io.github.gaiyinhuosite.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ParserTest {

    @Test
    void multiplicationBindsTighterThanAddition() {
        assertEquals("(1 + (2 * 3))", Interpreter.canonical("1 + 2 * 3"));
        assertEquals("((1 + 2) * 3)", Interpreter.canonical("(1 + 2) * 3"));
    }

    @Test
    void comparisonBindsTighterThanLogicAndLooserThanArithmetic() {
        assertEquals("((1 + 2) < (4 * 2))", Interpreter.canonical("1 + 2 < 4 * 2"));
        assertEquals("(((a > 1) && (b < 2)) || c)", Interpreter.canonical("a > 1 && b < 2 || c"));
    }

    @Test
    void subtractionAndDivisionAssociateLeft() {
        assertEquals("((10 - 3) - 2)", Interpreter.canonical("10 - 3 - 2"));
        assertEquals("((8 / 4) / 2)", Interpreter.canonical("8 / 4 / 2"));
        assertEquals("((20 % 6) % 4)", Interpreter.canonical("20 % 6 % 4"));
    }

    @Test
    void unaryAssociatesRightAndBindsTighterThanMultiply() {
        assertEquals("(-(-1))", Interpreter.canonical("--1"));
        assertEquals("((-2) * 3)", Interpreter.canonical("-2 * 3"));
        assertEquals("(!true)", Interpreter.canonical("!true"));
        assertEquals("(!(!true))", Interpreter.canonical("!!true"));
    }

    @Test
    void functionCallsKeepArgumentOrder() {
        assertEquals("min(1, (2 + 3), abs((-4)))", Interpreter.canonical("min(1, 2+3, abs(-4))"));
    }

    @Test
    void equalitySitsBetweenComparisonAndAnd() {
        assertEquals("(((1 < 2) == true) && false)", Interpreter.canonical("1 < 2 == true && false"));
    }

    @Test
    void missingOperandReportsPosition() {
        ExprException ex = assertThrows(ExprException.class, () -> Interpreter.parse("1 +"));
        assertEquals(1, ex.line());
        assertEquals(4, ex.column());
        assertTrue(ex.getMessage().contains("end of input"));
        assertTrue(ex.getMessage().contains("^"));
    }

    @Test
    void unclosedParenAndTrailingJunkAreErrors() {
        ExprException paren = assertThrows(ExprException.class, () -> Interpreter.parse("(1 + 2"));
        assertTrue(paren.detail().contains(")"));

        ExprException junk = assertThrows(ExprException.class, () -> Interpreter.parse("1 2"));
        assertEquals(3, junk.column());
        assertTrue(junk.detail().contains("unexpected"));
    }

    @Test
    void emptyInputIsAnError() {
        ExprException ex = assertThrows(ExprException.class, () -> Interpreter.parse("   "));
        assertTrue(ex.detail().contains("end of input"));
    }
}
