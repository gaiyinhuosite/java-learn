package io.github.gaiyinhuosite.shorten.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.shorten.time.MutableClock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class SlidingWindowRateLimiterTest {

    private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void rejectsBadConstructionAndBlankKeys() {
        MutableClock clock = new MutableClock(START);
        assertThrows(IllegalArgumentException.class, () -> new SlidingWindowRateLimiter(0, Duration.ofSeconds(1), clock));
        assertThrows(
                IllegalArgumentException.class, () -> new SlidingWindowRateLimiter(1, Duration.ZERO, clock));
        assertThrows(
                IllegalArgumentException.class, () -> new SlidingWindowRateLimiter(1, Duration.ofSeconds(1), null));
        SlidingWindowRateLimiter limiter = limiter(1, Duration.ofSeconds(1), clock);
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire("  "));
        assertThrows(IllegalArgumentException.class, () -> limiter.tryAcquire(null));
    }

    @Test
    void blocksAtTheLimitAndReportsWhenTheOldestHitLeaves() {
        MutableClock clock = new MutableClock(START);
        SlidingWindowRateLimiter limiter = limiter(2, Duration.ofSeconds(10), clock);
        assertTrue(limiter.tryAcquire("203.0.113.1").allowed());
        assertTrue(limiter.tryAcquire("203.0.113.1").allowed());
        RateLimitDecision denied = limiter.tryAcquire("203.0.113.1");
        assertFalse(denied.allowed());
        assertEquals(10_000L, denied.retryAfterMillis());
        assertTrue(limiter.tryAcquire("203.0.113.2").allowed());
    }

    @Test
    void slidesByDroppingHitsThatAreAFullWindowOld() {
        MutableClock clock = new MutableClock(START);
        SlidingWindowRateLimiter limiter = limiter(2, Duration.ofMillis(10_000), clock);
        assertTrue(limiter.tryAcquire("k").allowed());
        clock.advance(Duration.ofMillis(6_000));
        assertTrue(limiter.tryAcquire("k").allowed());
        clock.advance(Duration.ofMillis(3_999));
        RateLimitDecision denied = limiter.tryAcquire("k");
        assertFalse(denied.allowed());
        assertEquals(1L, denied.retryAfterMillis());
        clock.advance(Duration.ofMillis(1));
        assertTrue(limiter.tryAcquire("k").allowed());
        clock.advance(Duration.ofMillis(6_000));
        assertTrue(limiter.tryAcquire("k").allowed());
    }

    @Test
    void clearDropsTheWindow() {
        MutableClock clock = new MutableClock(START);
        SlidingWindowRateLimiter limiter = limiter(1, Duration.ofMinutes(1), clock);
        assertTrue(limiter.tryAcquire("k").allowed());
        assertFalse(limiter.tryAcquire("k").allowed());
        limiter.clear();
        assertTrue(limiter.tryAcquire("k").allowed());
    }

    @Test
    @Timeout(30)
    void concurrentAcquiresStopAtTheLimit() throws Exception {
        MutableClock clock = new MutableClock(START);
        int max = 100;
        SlidingWindowRateLimiter limiter = limiter(max, Duration.ofMinutes(1), clock);
        int threads = 10;
        int each = 40;
        AtomicInteger allowed = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Void>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!go.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to start");
                    }
                    for (int i = 0; i < each; i++) {
                        if (limiter.tryAcquire("198.51.100.10").allowed()) {
                            allowed.incrementAndGet();
                        }
                    }
                    return null;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            for (Future<Void> future : futures) {
                future.get(20, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(max, allowed.get());
    }

    private static SlidingWindowRateLimiter limiter(int maxRequests, Duration window, MutableClock clock) {
        return new SlidingWindowRateLimiter(maxRequests, window, clock);
    }
}
