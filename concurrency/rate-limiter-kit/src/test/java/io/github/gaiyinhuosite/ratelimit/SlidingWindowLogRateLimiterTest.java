package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class SlidingWindowLogRateLimiterTest {

    @Test
    void eventExpiresOnTheWindowBoundaryAndNotBefore() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowLogRateLimiter limiter = SlidingWindowLogRateLimiter.create(2, Duration.ofNanos(100), clock);
        assertTrue(limiter.tryAcquire().allowed());
        assertTrue(limiter.tryAcquire().allowed());

        clock.advanceNanos(99);
        RateLimitDecision inside = limiter.tryAcquire();
        assertFalse(inside.allowed());
        assertEquals(1L, inside.retryAfterNanos());
        assertEquals(100L, inside.resetAtNanos());

        clock.advanceNanos(1);
        RateLimitDecision expired = limiter.tryAcquire();
        assertTrue(expired.allowed());
        assertEquals(1L, expired.remaining());
    }

    @Test
    void multiPermitFreesOnlyThePrefixThatHasAgedOut() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowLogRateLimiter limiter = SlidingWindowLogRateLimiter.create(5, Duration.ofNanos(100), clock);
        assertTrue(limiter.tryAcquire(3).allowed());
        clock.advanceNanos(10);
        assertTrue(limiter.tryAcquire(2).allowed());

        RateLimitDecision blocked = limiter.tryAcquire(4);
        assertFalse(blocked.allowed());
        assertEquals(0L, blocked.remaining());
        assertEquals(100L, blocked.retryAfterNanos());

        clock.advanceNanos(90);
        RateLimitDecision afterFirst = limiter.tryAcquire(4);
        assertFalse(afterFirst.allowed());
        assertEquals(3L, afterFirst.remaining());
        assertTrue(limiter.tryAcquire(3).allowed());
        assertFalse(limiter.tryAcquire().allowed());
    }

    @Test
    void sameTimestampCountsSeparatelyUntilTheWindowSlides() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowLogRateLimiter limiter = SlidingWindowLogRateLimiter.create(3, Duration.ofSeconds(1), clock);
        assertTrue(limiter.tryAcquire().allowed());
        assertTrue(limiter.tryAcquire().allowed());
        assertTrue(limiter.tryAcquire().allowed());
        assertFalse(limiter.tryAcquire().allowed());
        clock.advance(Duration.ofSeconds(1));
        assertEquals(3, admit(limiter, 3));
    }

    @Test
    void reportedRemainingCanAllBeTaken() {
        ManualNanoClock clock = new ManualNanoClock();
        SlidingWindowLogRateLimiter limiter = SlidingWindowLogRateLimiter.create(6, Duration.ofSeconds(1), clock);
        RateLimitDecision first = limiter.tryAcquire(2);
        assertTrue(first.allowed());
        assertEquals(first.remaining(), admit(limiter, (int) first.remaining()));
        assertFalse(limiter.tryAcquire().allowed());
    }

    @Test
    void rejectsInvalidConfigurationAndPermits() {
        ManualNanoClock clock = new ManualNanoClock();
        assertThrows(IllegalArgumentException.class,
                () -> SlidingWindowLogRateLimiter.create(0, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> SlidingWindowLogRateLimiter.create(1, Duration.ZERO, clock));
        assertThrows(NullPointerException.class,
                () -> SlidingWindowLogRateLimiter.create(1, Duration.ofSeconds(1), null));
        assertThrows(IllegalArgumentException.class,
                () -> SlidingWindowLogRateLimiter.create(Integer.MAX_VALUE + 1L, Duration.ofNanos(1), clock));

        SlidingWindowLogRateLimiter limiter = SlidingWindowLogRateLimiter.create(2, Duration.ofSeconds(1), clock);
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(-1));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(3));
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
