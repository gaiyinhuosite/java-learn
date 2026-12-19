package io.github.gaiyinhuosite.regex;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class CaptureTest {

    @Test
    void capturesNestedGroups() {
        Regex regex = Regex.compile("((ab)+)(c)?");
        MatchResult match = regex.matches("ababc").orElseThrow();
        assertEquals(3, regex.groupCount());
        assertEquals("ababc", match.group(0));
        assertEquals("abab", match.group(1));
        assertEquals("ab", match.group(2));
        assertEquals("c", match.group(3));
        assertEquals(0, match.start(1));
        assertEquals(4, match.end(1));
        assertEquals(2, match.start(2));
        assertEquals(4, match.end(2));
    }

    @Test
    void optionalGroupCanBeUnset() {
        MatchResult match = Regex.compile("(ab)?c").matches("c").orElseThrow();
        assertEquals("c", match.group(0));
        assertEquals(-1, match.start(1));
        assertEquals(-1, match.end(1));
        assertNull(match.group(1));
    }

    @Test
    void findKeepsCaptureSpansRelativeToInput() {
        MatchResult match = Regex.compile("x(ab+)y").find("zzxabbyq").orElseThrow();
        assertEquals(2, match.start());
        assertEquals(7, match.end());
        assertEquals("abb", match.group(1));
        assertEquals(3, match.start(1));
        assertEquals(6, match.end(1));
    }

    @Test
    void unknownGroupIsRejected() {
        MatchResult match = Regex.compile("(a)").matches("a").orElseThrow();
        assertThrows(IndexOutOfBoundsException.class, () -> match.group(2));
    }
}
