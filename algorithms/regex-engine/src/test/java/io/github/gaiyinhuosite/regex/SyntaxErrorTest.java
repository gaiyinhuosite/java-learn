package io.github.gaiyinhuosite.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class SyntaxErrorTest {

    @Test
    void unclosedGroupReportsOpenParen() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("(ab"));
        assertEquals(0, error.position());
        assertTrue(error.getMessage().contains("unclosed group"));
        assertTrue(error.getMessage().contains("^"));
    }

    @Test
    void unexpectedCloseParen() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("ab)"));
        assertEquals(2, error.position());
        assertTrue(error.getMessage().contains("unexpected"));
    }

    @Test
    void unclosedClass() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("[abc"));
        assertEquals(0, error.position());
        assertTrue(error.getMessage().contains("unclosed character class"));
    }

    @Test
    void trailingBackslash() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("ab\\"));
        assertEquals(2, error.position());
        assertTrue(error.getMessage().contains("trailing backslash"));
    }

    @Test
    void nothingToRepeat() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("*abc"));
        assertEquals(0, error.position());
        assertTrue(error.getMessage().contains("nothing to repeat"));
    }

    @Test
    void invertedRange() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("[z-a]"));
        assertTrue(error.getMessage().contains("inverted"));
    }

    @Test
    void unknownEscape() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("\\q"));
        assertEquals(0, error.position());
        assertTrue(error.getMessage().contains("unknown escape"));
    }

    @Test
    void emptyClass() {
        RegexSyntaxException error = assertThrows(RegexSyntaxException.class, () -> Regex.compile("[]"));
        assertTrue(error.getMessage().contains("unclosed") || error.getMessage().contains("empty"));
    }
}
