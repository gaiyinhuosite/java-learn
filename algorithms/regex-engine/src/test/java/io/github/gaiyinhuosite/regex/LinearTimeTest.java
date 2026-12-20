package io.github.gaiyinhuosite.regex;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class LinearTimeTest {

    @Test
    @Timeout(2)
    void nestedStarDoesNotExplodeOnLongInput() {
        String input = "a".repeat(20_000);
        Regex regex = Regex.compile("(a*)*b");
        long started = System.nanoTime();
        assertFalse(regex.matchesFully(input));
        assertFalse(regex.found(input));
        assertTrue(regex.matchesFully(input + "b"));
        Duration elapsed = Duration.ofNanos(System.nanoTime() - started);
        assertTrue(elapsed.toMillis() < 1_500, "took " + elapsed.toMillis() + " ms");
    }
}
