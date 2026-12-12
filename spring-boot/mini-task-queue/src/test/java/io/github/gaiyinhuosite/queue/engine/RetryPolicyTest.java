package io.github.gaiyinhuosite.queue.engine;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class RetryPolicyTest {

    @Test
    void doublesUntilTheCap() {
        assertEquals(10L, RetryPolicy.delayMillis(1, 10, 100));
        assertEquals(20L, RetryPolicy.delayMillis(2, 10, 100));
        assertEquals(40L, RetryPolicy.delayMillis(3, 10, 100));
        assertEquals(80L, RetryPolicy.delayMillis(4, 10, 100));
        assertEquals(100L, RetryPolicy.delayMillis(5, 10, 100));
        assertEquals(100L, RetryPolicy.delayMillis(40, 10, 100));
    }

    @Test
    void capsWhenTheUncappedProductWouldOverflow() {
        assertEquals(50L, RetryPolicy.delayMillis(4, 10, 50));
        assertEquals(10L, RetryPolicy.delayMillis(3, 3, 10));
        assertEquals(6L, RetryPolicy.delayMillis(2, 3, 10));
        assertEquals(5L, RetryPolicy.delayMillis(1, 8, 5));
    }

    @Test
    void zeroBaseOrCapIsZero() {
        assertEquals(0L, RetryPolicy.delayMillis(4, 0, 1_000));
        assertEquals(0L, RetryPolicy.delayMillis(1, 10, 0));
    }

    @Test
    void rejectsNegativeInputs() {
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.delayMillis(0, 10, 10));
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.delayMillis(1, -1, 10));
        assertThrows(IllegalArgumentException.class, () -> RetryPolicy.delayMillis(1, 10, -1));
    }
}
