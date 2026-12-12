package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class SlidingWindowCounterRateLimiterTest {

    @Test
    void frozenWindowAdmitsTheLimitAndThenWaitsOutBothWindows() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowCounterRateLimiter limiter =
                SlidingWindowCounterRateLimiter.create(10, Duration.ofSeconds(1), clock);
        for (int i = 0; i < 10; i++) {
            RateLimitDecision decision = limiter.tryAcquire();
            assertTrue(decision.allowed());
            assertEquals(9L - i, decision.remaining());
            assertEquals(2_000_000_000L, decision.resetAtNanos());
        }
        RateLimitDecision blocked = limiter.tryAcquire();
        assertFalse(blocked.allowed());
        assertEquals(0L, blocked.remaining());
        assertEquals(1_100_000_000L, blocked.retryAfterNanos());

        clock.advanceNanos(blocked.retryAfterNanos() - 1L);
        assertFalse(limiter.tryAcquire().allowed());
        clock.advanceNanos(1L);
        assertTrue(limiter.tryAcquire().allowed());
    }

    @Test
    void fullBudgetReturnsWhenTheCurrentCountHasAgedOut() {
        ManualNanoClock clock = new ManualNanoClock();
        long window = 1_000L;
        SlidingWindowCounterRateLimiter limiter =
                SlidingWindowCounterRateLimiter.create(10, Duration.ofNanos(window), clock);
        assertTrue(limiter.tryAcquire().allowed());
        clock.advanceNanos(2 * window - 1);
        assertFalse(limiter.tryAcquire(10).allowed());
        clock.advanceNanos(1);
        RateLimitDecision full = limiter.tryAcquire(10);
        assertTrue(full.allowed());
        assertEquals(0L, full.remaining());
    }

    @Test
    void weightDecaysInsideTheNextWindow() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowCounterRateLimiter limiter =
                SlidingWindowCounterRateLimiter.create(10, Duration.ofNanos(1_000), clock);
        assertEquals(10, admit(limiter, 10));
        clock.advanceNanos(1_000);
        RateLimitDecision atBoundary = limiter.tryAcquire();
        assertFalse(atBoundary.allowed());
        assertEquals(100L, atBoundary.retryAfterNanos());
        clock.advanceNanos(99);
        assertFalse(limiter.tryAcquire().allowed());
        clock.advanceNanos(1);
        assertTrue(limiter.tryAcquire().allowed());
    }

    @Test
    void skewedBoundaryAdmitsMoreThanTheExactLog() {
        ManualNanoClock clock = new ManualNanoClock();
        Duration window = Duration.ofSeconds(1);
        SlidingWindowLogRateLimiter log = SlidingWindowLogRateLimiter.create(10, window, clock);
        SlidingWindowCounterRateLimiter counter = SlidingWindowCounterRateLimiter.create(10, window, clock);
        clock.advance(Duration.ofMillis(900));
        assertEquals(10, admit(log, 10));
        assertEquals(10, admit(counter, 10));
        clock.advance(Duration.ofMillis(600));
        assertEquals(0, admit(log, 10));
        assertEquals(5, admit(counter, 10));
    }

    @Test
    void steadyRateDropsTheRequestThatLandsOnTheWindowEdge() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowCounterRateLimiter limiter =
                SlidingWindowCounterRateLimiter.create(10, Duration.ofSeconds(1), clock);
        int allowed = 0;
        for (int i = 0; i < 20; i++) {
            if (i > 0) {
                clock.advance(Duration.ofMillis(100));
            }
            if (limiter.tryAcquire().allowed()) {
                allowed++;
            }
        }
        assertEquals(19, allowed);
    }

    @Test
    void multiPermitRespectsTheWeightedEstimate() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowCounterRateLimiter limiter =
                SlidingWindowCounterRateLimiter.create(10, Duration.ofSeconds(1), clock);
        assertTrue(limiter.tryAcquire(6).allowed());
        assertTrue(limiter.tryAcquire(4).allowed());
        RateLimitDecision blocked = limiter.tryAcquire(1);
        assertFalse(blocked.allowed());
        assertEquals(0L, blocked.remaining());
    }

    @Test
    void rejectsInvalidConfigurationAndPermits() {
        ManualNanoClock clock = new ManualNanoClock();
        assertThrows(IllegalArgumentException.class,
                () -> SlidingWindowCounterRateLimiter.create(0, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> SlidingWindowCounterRateLimiter.create(-5, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> SlidingWindowCounterRateLimiter.create(1, Duration.ofNanos(0), clock));
        assertThrows(NullPointerException.class,
                () -> SlidingWindowCounterRateLimiter.create(1, null, clock));

        SlidingWindowCounterRateLimiter limiter =
                SlidingWindowCounterRateLimiter.create(4, Duration.ofSeconds(1), clock);
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(5));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(0));
        assertEquals(4L, limiter.limit());
    }

    private static int admit(RateLimiter limiter, int times) {
        int allowed = 0;
        for (int i = 0; i < times; i++) {
            if (limiter.tryAcquire().allowed()) {
                allowed++;
            }
        }
        return allowed;
    }
}
