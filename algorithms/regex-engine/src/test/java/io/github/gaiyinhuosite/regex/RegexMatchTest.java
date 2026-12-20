package io.github.gaiyinhuosite.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class RegexMatchTest {

    @ParameterizedTest
    @CsvSource({
        "abc, abc, true",
        "abc, ab, false",
        "abc, abcd, false",
        "a.c, abc, true",
        "a.c, ac, false",
        "ab*c, ac, true",
        "ab*c, abbbc, true",
        "ab+c, ac, false",
        "ab+c, abc, true",
        "ab?c, ac, true",
        "ab?c, abc, true",
        "ab?c, abbc, false",
        "a|b, a, true",
        "a|b, b, true",
        "a|b, c, false",
        "cat|dog, dog, true",
        "(ab)+c, ababc, true",
        "(ab)+c, abc, true",
        "a(b|c)d, abd, true",
        "a(b|c)d, acd, true",
        "a(b|c)d, aed, false"
    })
    void fullMatchBasics(String pattern, String input, boolean expected) {
        assertEquals(expected, Regex.compile(pattern).matchesFully(input));
    }

    @Test
    void concatenationBindsTighterThanAlternation() {
        Regex regex = Regex.compile("ab|cd");
        assertTrue(regex.matchesFully("ab"));
        assertTrue(regex.matchesFully("cd"));
        assertFalse(regex.matchesFully("abcd"));
        assertFalse(regex.matchesFully("ad"));
    }

    @Test
    void quantifiersBindTighterThanConcatenation() {
        Regex regex = Regex.compile("ab*");
        assertTrue(regex.matchesFully("a"));
        assertTrue(regex.matchesFully("abbb"));
        assertFalse(regex.matchesFully("aa"));
    }

    @Test
    void groupingOverridesPrecedence() {
        Regex regex = Regex.compile("(ab)*");
        assertTrue(regex.matchesFully(""));
        assertTrue(regex.matchesFully("abab"));
        assertFalse(regex.matchesFully("aba"));
    }

    @Test
    void characterClassAndRange() {
        Regex regex = Regex.compile("[a-c0-9]+");
        assertTrue(regex.matchesFully("a0c9"));
        assertFalse(regex.matchesFully("d"));
        assertFalse(regex.matchesFully(""));
    }

    @Test
    void negatedClass() {
        Regex regex = Regex.compile("[^0-9]+");
        assertTrue(regex.matchesFully("abc"));
        assertFalse(regex.matchesFully("ab3"));
    }

    @Test
    void classCanContainClosingBracketAndDash() {
        assertTrue(Regex.compile("[]a]").matchesFully("]"));
        assertTrue(Regex.compile("[a-]").matchesFully("-"));
        assertTrue(Regex.compile("[-a]").matchesFully("a"));
    }

    @Test
    void anchors() {
        assertTrue(Regex.compile("^abc$").matchesFully("abc"));
        assertTrue(Regex.compile("^abc").matchesFully("abc"));
        assertFalse(Regex.compile("^abc").find("xabc").isPresent());
        assertTrue(Regex.compile("abc$").find("xxabc").isPresent());
        assertFalse(Regex.compile("abc$").find("abcx").isPresent());
        assertEquals(2, Regex.compile("bc$").find("xxbc").orElseThrow().start());
    }

    @Test
    void findReturnsLeftmostSpan() {
        MatchResult match = Regex.compile("ab+").find("zzabbbc").orElseThrow();
        assertEquals(2, match.start());
        assertEquals(6, match.end());
        assertEquals("abbb", match.group());
    }

    @Test
    void findPrefersLeftmostAlternativeStart() {
        MatchResult match = Regex.compile("cat|dog").find("hotdogcat").orElseThrow();
        assertEquals("dog", match.group());
        assertEquals(3, match.start());
    }

    @Test
    void greedyStarTakesAsMuchAsPossible() {
        MatchResult match = Regex.compile("a*").find("aaab").orElseThrow();
        assertEquals("aaa", match.group());
    }

    @Test
    void escapesAndDot() {
        assertTrue(Regex.compile("a\\.c").matchesFully("a.c"));
        assertFalse(Regex.compile("a\\.c").matchesFully("abc"));
        assertTrue(Regex.compile("\\n").matchesFully("\n"));
        assertFalse(Regex.compile(".").matchesFully("\n"));
        assertTrue(Regex.compile("\\*").matchesFully("*"));
    }

    @Test
    void emptyPatternMatchesEmptyInput() {
        assertTrue(Regex.compile("").matchesFully(""));
        assertFalse(Regex.compile("").matchesFully("a"));
        MatchResult found = Regex.compile("").find("a").orElseThrow();
        assertEquals(0, found.start());
        assertEquals(0, found.end());
    }
}
