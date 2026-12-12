package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import org.junit.jupiter.api.Test;

class LeakyBucketRateLimiterTest {

    @Test
    void emptyBucketAcceptsAFullBurstThenWaitsForTheDrain() {
        ManualNanoClock clock = new ManualNanoClock();
        LeakyBucketRateLimiter limiter = LeakyBucketRateLimiter.create(10, 10, Duration.ofSeconds(1), clock);

        for (int i = 0; i < 10; i++) {
            RateLimitDecision decision = limiter.tryAcquire();
            assertTrue(decision.allowed());
            assertEquals(9L - i, decision.remaining());
        }
        RateLimitDecision blocked = limiter.tryAcquire();
        assertFalse(blocked.allowed());
        assertEquals(0L, blocked.remaining());
        assertEquals(100_000_000L, blocked.retryAfterNanos());
        assertEquals(1_000_000_000L, blocked.resetAtNanos());
    }

    @Test
    void drainBoundaryFreesOnePermitAndNotEarlier() {
        ManualNanoClock clock = new ManualNanoClock();
        LeakyBucketRateLimiter limiter = LeakyBucketRateLimiter.create(1, 1, Duration.ofSeconds(1), clock);
        assertTrue(limiter.tryAcquire().allowed());

        RateLimitDecision blocked = limiter.tryAcquire();
        assertEquals(Duration.ofSeconds(1).toNanos(), blocked.retryAfterNanos());
        clock.advanceNanos(blocked.retryAfterNanos() - 1L);
        assertFalse(limiter.tryAcquire().allowed());
        clock.advanceNanos(1L);
        RateLimitDecision drained = limiter.tryAcquire();
        assertTrue(drained.allowed());
        assertEquals(0L, drained.remaining());
        assertEquals(clock.nanoTime() + Duration.ofSeconds(1).toNanos(), drained.resetAtNanos());
    }

    @Test
    void multiPermitCannotOverflowTheWaterline() {
        ManualNanoClock clock = new ManualNanoClock();
        LeakyBucketRateLimiter limiter = LeakyBucketRateLimiter.create(10, 5, Duration.ofSeconds(1), clock);
        RateLimitDecision first = limiter.tryAcquire(6);
        assertTrue(first.allowed());
        assertEquals(4L, first.remaining());
        assertFalse(limiter.tryAcquire(5).allowed());
        assertTrue(limiter.tryAcquire(4).allowed());
        assertFalse(limiter.tryAcquire().allowed());
    }

    @Test
    void oneQuantumOfDrainFreesOnePermit() {
        ManualNanoClock clock = new ManualNanoClock();
        LeakyBucketRateLimiter limiter = LeakyBucketRateLimiter.create(4, 10, Duration.ofSeconds(1), clock);
        assertTrue(limiter.tryAcquire(4).allowed());
        clock.advance(Duration.ofMillis(99));
        assertFalse(limiter.tryAcquire().allowed());
        clock.advance(Duration.ofMillis(1));
        RateLimitDecision decision = limiter.tryAcquire();
        assertTrue(decision.allowed());
        assertEquals(0L, decision.remaining());
    }

    @Test
    void rejectsInvalidConfigurationAndPermits() {
        ManualNanoClock clock = new ManualNanoClock();
        assertThrows(IllegalArgumentException.class,
                () -> LeakyBucketRateLimiter.create(-1, 1, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> LeakyBucketRateLimiter.create(1, 1, Duration.ofNanos(-1), clock));
        assertThrows(NullPointerException.class,
                () -> LeakyBucketRateLimiter.create(1, 1, Duration.ofSeconds(1), null));

        LeakyBucketRateLimiter limiter = LeakyBucketRateLimiter.create(3, 1, Duration.ofSeconds(1));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(0));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(4));
        assertEquals(3L, limiter.limit());
        assertTrue(limiter.tryAcquire().allowed());
    }
}
