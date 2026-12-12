package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class RateLimiterConcurrencyTest {

    @FunctionalInterface
    private interface Factory {
        RateLimiter create(ManualNanoClock clock);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void frozenClockNeverAdmitsMoreThanTheLimit() throws Exception {
        assertExactCapacity(clock -> TokenBucketRateLimiter.create(100, 50, Duration.ofSeconds(1), clock));
        assertExactCapacity(clock -> LeakyBucketRateLimiter.create(100, 50, Duration.ofSeconds(1), clock));
        assertExactCapacity(clock -> SlidingWindowLogRateLimiter.create(100, Duration.ofSeconds(1), clock));
        assertExactCapacity(clock -> SlidingWindowCounterRateLimiter.create(100, Duration.ofSeconds(1), clock));
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void mixedPermitSizesStillSumToCapacity() throws Exception {
        assertMixedSumsToCapacity(clock -> TokenBucketRateLimiter.create(100, 10, Duration.ofSeconds(1), clock));
        assertMixedSumsToCapacity(clock -> LeakyBucketRateLimiter.create(100, 10, Duration.ofSeconds(1), clock));
        assertMixedSumsToCapacity(clock -> SlidingWindowLogRateLimiter.create(100, Duration.ofSeconds(1), clock));
        assertMixedSumsToCapacity(clock -> SlidingWindowCounterRateLimiter.create(100, Duration.ofSeconds(1), clock));
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void movingClockDoesNotExceedBurstPlusRefill() throws Exception {
        assertMovingBound(clock -> TokenBucketRateLimiter.create(100, 100, Duration.ofSeconds(1), clock));
        assertMovingBound(clock -> LeakyBucketRateLimiter.create(100, 100, Duration.ofSeconds(1), clock));
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void registryKeepsPerKeyCapsAndMatchesGlobalMetrics() throws Exception {
        ManualNanoClock clock = new ManualNanoClock();
        int keys = 4;
        long capacity = 32;
        KeyedRateLimiterRegistry<Integer> registry = KeyedRateLimiterRegistry.create(
                () -> TokenBucketRateLimiter.create(capacity, 1, Duration.ofHours(1), clock),
                Duration.ofMinutes(5),
                clock);
        int threads = 8;
        int attempts = 200;
        AtomicLong calls = new AtomicLong();
        Hammer.granted(threads, () -> 1, (permits, granted) -> {
            for (int i = 0; i < attempts; i++) {
                int key = i % keys;
                if (registry.tryAcquire(key).allowed()) {
                    granted.incrementAndGet();
                }
                calls.incrementAndGet();
            }
        });
        assertEquals(keys * capacity, registry.metrics().allowed());
        assertEquals(calls.get(), registry.metrics().allowed() + registry.metrics().rejected());
        assertEquals(keys, registry.size());
        for (int key = 0; key < keys; key++) {
            assertEquals(capacity, registry.metrics(key).allowed());
        }
        assertTrue(registry.metrics().rejectionRate() > 0.0d);
        assertTrue(registry.metrics().rejectionRate() < 1.0d);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void cleanUpDuringTrafficDoesNotLoseGlobalCounts() throws Exception {
        ManualNanoClock clock = new ManualNanoClock();
        KeyedRateLimiterRegistry<Integer> registry = KeyedRateLimiterRegistry.create(
                () -> TokenBucketRateLimiter.create(8, 8, Duration.ofSeconds(1), clock),
                Duration.ofNanos(1),
                clock);
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicBoolean run = new AtomicBoolean(true);
        AtomicLong calls = new AtomicLong();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch started = new CountDownLatch(threads);
        try {
            for (int t = 0; t < threads; t++) {
                int id = t;
                pool.submit(() -> {
                    try {
                        started.countDown();
                        int n = 0;
                        while (run.get()) {
                            registry.tryAcquire(id);
                            registry.tryAcquire(n % 16);
                            calls.addAndGet(2);
                            n++;
                        }
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                });
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            for (int i = 0; i < 50; i++) {
                clock.advanceNanos(1);
                registry.cleanUp();
            }
            run.set(false);
        } finally {
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        MetricsSnapshot metrics = registry.metrics();
        assertEquals(calls.get(), metrics.allowed() + metrics.rejected());
        assertTrue(metrics.allowed() > 0L);
    }

    private static void assertExactCapacity(Factory factory) throws InterruptedException {
        ManualNanoClock clock = new ManualNanoClock();
        RateLimiter limiter = factory.create(clock);
        long granted = Hammer.granted(8, () -> 1, (permits, sink) -> {
            for (int i = 0; i < 1_000; i++) {
                RateLimitDecision decision = limiter.tryAcquire();
                if (decision.remaining() > decision.limit()) {
                    throw new AssertionError("remaining " + decision.remaining());
                }
                if (decision.allowed()) {
                    sink.incrementAndGet();
                }
            }
        });
        assertEquals(100L, granted);
        assertFalse(limiter.tryAcquire().allowed());
    }

    private static void assertMixedSumsToCapacity(Factory factory) throws InterruptedException {
        ManualNanoClock clock = new ManualNanoClock();
        RateLimiter limiter = factory.create(clock);
        AtomicInteger ids = new AtomicInteger();
        long granted = Hammer.granted(8, ids::getAndIncrement, (permits, sink) -> {
            int take = permits % 2 == 0 ? 1 : 3;
            for (int i = 0; i < 400; i++) {
                if (limiter.tryAcquire(take).allowed()) {
                    sink.addAndGet(take);
                }
            }
        });
        while (limiter.tryAcquire().allowed()) {
            granted++;
        }
        assertEquals(100L, granted);
        assertFalse(limiter.tryAcquire().allowed());
    }

    private static void assertMovingBound(Factory factory) throws InterruptedException {
        ManualNanoClock clock = new ManualNanoClock();
        RateLimiter limiter = factory.create(clock);
        AtomicBoolean run = new AtomicBoolean(true);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        AtomicLong granted = new AtomicLong();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch started = new CountDownLatch(8);
        try {
            for (int t = 0; t < 8; t++) {
                pool.submit(() -> {
                    try {
                        started.countDown();
                        while (run.get()) {
                            if (limiter.tryAcquire().allowed()) {
                                granted.incrementAndGet();
                            }
                        }
                        while (limiter.tryAcquire().allowed()) {
                            granted.incrementAndGet();
                        }
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                });
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            clock.advance(Duration.ofMillis(200));
            run.set(false);
        } finally {
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        long total = granted.get();
        assertTrue(total >= 100L, "granted " + total);
        assertTrue(total <= 120L, "granted " + total);
    }
}
