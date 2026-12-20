package io.github.gaiyinhuosite.expr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EvalTest {

    @Test
    void arithmeticPrecedenceAndParentheses() {
        assertEquals("7", Interpreter.eval("1 + 2 * 3").canonical());
        assertEquals("9", Interpreter.eval("(1 + 2) * 3").canonical());
        assertEquals("5", Interpreter.eval("10 - 3 - 2").canonical());
        assertEquals("1", Interpreter.eval("8 / 4 / 2").canonical());
        assertEquals("2", Interpreter.eval("20 % 6 % 4").canonical());
    }

    @Test
    void unaryMinusAndNot() {
        assertEquals("-3", Interpreter.eval("-3").canonical());
        assertEquals("3", Interpreter.eval("--3").canonical());
        assertEquals("-6", Interpreter.eval("-2 * 3").canonical());
        assertEquals("false", Interpreter.eval("!true").canonical());
        assertEquals("true", Interpreter.eval("!!true").canonical());
    }

    @Test
    void comparisonsAndLogic() {
        assertEquals("true", Interpreter.eval("1 + 2 < 4 * 2").canonical());
        assertEquals("true", Interpreter.eval("3 == 3 && 4 != 5").canonical());
        assertEquals("false", Interpreter.eval("3 == 4 || 1 > 2").canonical());
        assertEquals("true", Interpreter.eval("!(1 > 2) && 2 >= 2").canonical());
    }

    @Test
    void andOrShortCircuit() {
        Context context = Context.empty();
        assertEquals("false", Interpreter.eval("false && missing", context).canonical());
        assertEquals("true", Interpreter.eval("true || missing", context).canonical());
        ExprException missing = assertThrows(ExprException.class, () -> Interpreter.eval("true && missing", context));
        assertTrue(missing.detail().contains("undefined variable"));
    }

    @Test
    void variablesComeFromContext() {
        Context context = Context.empty().set("x", 2).set("y", 5).set("ok", true);
        assertEquals("10", Interpreter.eval("x * y", context).canonical());
        assertEquals("true", Interpreter.eval("ok && x < y", context).canonical());
    }

    @Test
    void builtinFunctions() {
        assertEquals("3", Interpreter.eval("abs(-3)").canonical());
        assertEquals("1", Interpreter.eval("min(4, 1, 9)").canonical());
        assertEquals("9", Interpreter.eval("max(4, 1, 9)").canonical());
        assertEquals("3", Interpreter.eval("sqrt(9)").canonical());
        assertEquals("8", Interpreter.eval("pow(2, 3)").canonical());
        assertEquals("2", Interpreter.eval("floor(2.9)").canonical());
        assertEquals("3", Interpreter.eval("ceil(2.1)").canonical());
        assertEquals("3", Interpreter.eval("round(2.5)").canonical());
        assertEquals("2", Interpreter.eval("round(2.4)").canonical());
    }

    @Test
    void nestedFunctionsAndMixedExpression() {
        Context context = Context.empty().set("a", 4).set("b", 9).set("ready", true);
        assertEquals("true", Interpreter.eval("min(a, b) + abs(-3) * 2 >= 10 && ready", context).canonical());
        assertEquals("10", Interpreter.eval("min(a, b) + abs(-3) * 2", context).canonical());
    }

    @Test
    void decimalArithmeticKeepsPrecision() {
        assertEquals("0.3", Interpreter.eval("0.1 + 0.2").canonical());
        assertEquals("1.5", Interpreter.eval("3 / 2").canonical());
    }

    @Test
    void typeErrorsAndDivisionByZero() {
        ExprException add = assertThrows(ExprException.class, () -> Interpreter.eval("1 + true"));
        assertTrue(add.detail().contains("numbers"));

        ExprException not = assertThrows(ExprException.class, () -> Interpreter.eval("!1"));
        assertTrue(not.detail().contains("boolean"));

        ExprException div = assertThrows(ExprException.class, () -> Interpreter.eval("1 / 0"));
        assertTrue(div.detail().contains("division by zero"));

        ExprException unknown = assertThrows(ExprException.class, () -> Interpreter.eval("foo(1)"));
        assertTrue(unknown.detail().contains("unknown function"));

        ExprException arity = assertThrows(ExprException.class, () -> Interpreter.eval("abs(1, 2)"));
        assertTrue(arity.detail().contains("expects 1"));

        ExprException sqrt = assertThrows(ExprException.class, () -> Interpreter.eval("sqrt(-1)"));
        assertTrue(sqrt.detail().contains("negative"));
    }

    @Test
    void equalityDoesNotMixTypes() {
        assertFalse(Interpreter.eval("1 == true").bool());
        assertTrue(Interpreter.eval("1 != true").bool());
        assertTrue(Interpreter.eval("true == true").bool());
    }
}
