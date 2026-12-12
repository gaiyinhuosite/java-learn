package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class TokenBucketRateLimiterTest {

    @Test
    void coldBurstStopsAtCapacityAndReportsTheRefill() {
        ManualNanoClock clock = new ManualNanoClock();
        TokenBucketRateLimiter limiter = TokenBucketRateLimiter.create(10, 10, Duration.ofSeconds(1), clock);

        int allowed = 0;
        for (int i = 0; i < 10; i++) {
            RateLimitDecision decision = limiter.tryAcquire();
            assertTrue(decision.allowed());
            assertEquals(0L, decision.retryAfterNanos());
            assertEquals(9L - i, decision.remaining());
            assertEquals(10L, decision.limit());
            allowed++;
        }
        assertEquals(10, allowed);

        RateLimitDecision blocked = limiter.tryAcquire();
        assertFalse(blocked.allowed());
        assertEquals(0L, blocked.remaining());
        assertEquals(100_000_000L, blocked.retryAfterNanos());
        assertEquals(1_000_000_000L, blocked.resetAtNanos());
    }

    @Test
    void refillIsExactAtTheBoundary() {
        ManualNanoClock clock = new ManualNanoClock();
        TokenBucketRateLimiter limiter = TokenBucketRateLimiter.create(1, 1, Duration.ofSeconds(2), clock);
        assertTrue(limiter.tryAcquire().allowed());

        clock.advance(Duration.ofSeconds(1));
        RateLimitDecision early = limiter.tryAcquire();
        assertFalse(early.allowed());
        assertEquals(0L, early.remaining());
        assertEquals(Duration.ofSeconds(1).toNanos(), early.retryAfterNanos());

        clock.advanceNanos(early.retryAfterNanos() - 1L);
        assertFalse(limiter.tryAcquire().allowed());
        clock.advanceNanos(1L);
        RateLimitDecision ready = limiter.tryAcquire();
        assertTrue(ready.allowed());
        assertEquals(0L, ready.remaining());
    }

    @Test
    void multiPermitTakesAllOrNothing() {
        ManualNanoClock clock = new ManualNanoClock();
        TokenBucketRateLimiter limiter = TokenBucketRateLimiter.create(10, 10, Duration.ofSeconds(1), clock);

        assertTrue(limiter.tryAcquire(4).allowed());
        assertTrue(limiter.tryAcquire(4).allowed());
        RateLimitDecision tooBig = limiter.tryAcquire(4);
        assertFalse(tooBig.allowed());
        assertEquals(2L, tooBig.remaining());
        assertTrue(limiter.tryAcquire(2).allowed());
        assertFalse(limiter.tryAcquire(1).allowed());
    }

    @Test
    void partialRefillReturnsWholePermitsOnly() {
        ManualNanoClock clock = new ManualNanoClock();
        TokenBucketRateLimiter limiter = TokenBucketRateLimiter.create(5, 10, Duration.ofSeconds(1), clock);
        for (int i = 0; i < 5; i++) {
            assertTrue(limiter.tryAcquire().allowed());
        }
        clock.advance(Duration.ofMillis(250));
        RateLimitDecision decision = limiter.tryAcquire(2);
        assertTrue(decision.allowed());
        assertEquals(0L, decision.remaining());
        assertFalse(limiter.tryAcquire().allowed());
    }

    @Test
    void backwardClockDoesNotMintTokens() {
        SettableClock clock = new SettableClock();
        clock.set(1_000_000L);
        TokenBucketRateLimiter limiter = TokenBucketRateLimiter.create(1, 1, Duration.ofSeconds(1), clock);
        assertTrue(limiter.tryAcquire().allowed());

        clock.set(0L);
        assertFalse(limiter.tryAcquire().allowed());
        clock.set(1_000_000L);
        assertFalse(limiter.tryAcquire().allowed());
        clock.set(1_000_000L + Duration.ofSeconds(1).toNanos());
        assertTrue(limiter.tryAcquire().allowed());
    }

    @Test
    void rejectsInvalidConfigurationAndPermits() {
        ManualNanoClock clock = new ManualNanoClock();
        assertThrows(IllegalArgumentException.class,
                () -> TokenBucketRateLimiter.create(0, 1, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> TokenBucketRateLimiter.create(1, 0, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> TokenBucketRateLimiter.create(1, 1, Duration.ZERO, clock));
        assertThrows(NullPointerException.class,
                () -> TokenBucketRateLimiter.create(1, 1, Duration.ofSeconds(1), null));
        assertThrows(NullPointerException.class,
                () -> TokenBucketRateLimiter.create(1, 1, null, clock));

        TokenBucketRateLimiter limiter = TokenBucketRateLimiter.create(2, 1, Duration.ofSeconds(1), clock);
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(0));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(-3));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(3));
        assertEquals(2L, limiter.limit());
    }

    private static final class SettableClock implements NanoClock {
        private long now;

        void set(long now) {
            this.now = now;
        }

        @Override
        public long nanoTime() {
            return now;
        }
    }
}
