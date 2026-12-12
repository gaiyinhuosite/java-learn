package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class KeyedRateLimiterRegistryTest {

    @Test
    void keysHaveIndependentBudgetsAndAggregateMetrics() {
        ManualNanoClock clock = new ManualNanoClock();
        KeyedRateLimiterRegistry<String> registry = registry(clock, 1);
        assertTrue(registry.tryAcquire("a").allowed());
        assertFalse(registry.tryAcquire("a").allowed());
        assertTrue(registry.tryAcquire("b").allowed());

        assertEquals(2L, registry.metrics().allowed());
        assertEquals(1L, registry.metrics().rejected());
        assertEquals(1.0d / 3.0d, registry.metrics().rejectionRate());
        assertEquals(1L, registry.metrics("a").allowed());
        assertEquals(1L, registry.metrics("a").rejected());
        assertEquals(0.5d, registry.metrics("a").rejectionRate());
        assertEquals(MetricsSnapshot.EMPTY, registry.metrics("missing"));
        assertEquals(2, registry.size());
    }

    @Test
    void idleKeyIsRebuiltSoItDoesNotKeepASpentBudget() {
        ManualNanoClock clock = new ManualNanoClock();
        KeyedRateLimiterRegistry<String> registry = registry(clock, 1);
        assertTrue(registry.tryAcquire("a").allowed());
        assertFalse(registry.tryAcquire("a").allowed());

        clock.advanceNanos(1_000_000_000L - 1L);
        assertFalse(registry.tryAcquire("a").allowed());

        clock.advance(Duration.ofSeconds(1));
        assertTrue(registry.tryAcquire("a").allowed());
        assertEquals(2L, registry.metrics().allowed());
        assertEquals(2L, registry.metrics().rejected());
        assertEquals(1L, registry.metrics("a").allowed());
        assertEquals(0L, registry.metrics("a").rejected());
    }

    @Test
    void cleanUpDropsIdleKeysAndKeepsHotOnes() {
        ManualNanoClock clock = new ManualNanoClock();
        KeyedRateLimiterRegistry<String> registry = registry(clock, 1);
        assertTrue(registry.tryAcquire("hot").allowed());
        assertTrue(registry.tryAcquire("cold").allowed());

        clock.advanceNanos(1_000_000_000L - 1L);
        assertEquals(0, registry.cleanUp());
        assertEquals(2, registry.size());

        clock.advanceNanos(1L);
        assertTrue(registry.tryAcquire("hot").allowed());
        assertEquals(1, registry.cleanUp());
        assertEquals(1, registry.size());
        assertEquals(MetricsSnapshot.EMPTY, registry.metrics("cold"));
        assertEquals(1L, registry.metrics("hot").allowed());
        assertEquals(3L, registry.metrics().allowed());
        assertEquals(0, registry.cleanUp());
    }

    @Test
    void cleanUpRemovesEveryIdleKeyAndGlobalMetricsRemain() {
        ManualNanoClock clock = new ManualNanoClock();
        KeyedRateLimiterRegistry<String> registry = registry(clock, 1);
        assertTrue(registry.tryAcquire("a", 1).allowed());
        clock.advance(Duration.ofSeconds(1));
        assertEquals(1, registry.cleanUp());
        assertEquals(0, registry.size());
        assertEquals(1L, registry.metrics().allowed());
        assertEquals(0.0d, registry.metrics().rejectionRate());
        assertEquals(MetricsSnapshot.EMPTY, registry.metrics("a"));
    }

    @Test
    void factoryIsCalledOncePerLiveKey() {
        ManualNanoClock clock = new ManualNanoClock();
        AtomicInteger created = new AtomicInteger();
        KeyedRateLimiterRegistry<String> registry = KeyedRateLimiterRegistry.create(
                () -> {
                    created.incrementAndGet();
                    return TokenBucketRateLimiter.create(5, 1, Duration.ofHours(1), clock);
                },
                Duration.ofMinutes(1),
                clock);
        registry.tryAcquire("k");
        registry.tryAcquire("k");
        registry.tryAcquire("other");
        assertEquals(2, created.get());
    }

    @Test
    void rejectsInvalidRegistryUse() {
        ManualNanoClock clock = new ManualNanoClock();
        assertThrows(NullPointerException.class,
                () -> KeyedRateLimiterRegistry.create(null, Duration.ofSeconds(1), clock));
        assertThrows(IllegalArgumentException.class,
                () -> KeyedRateLimiterRegistry.create(() -> limiter(clock), Duration.ZERO, clock));
        assertThrows(NullPointerException.class,
                () -> KeyedRateLimiterRegistry.create(() -> limiter(clock), Duration.ofSeconds(1), null));
        assertThrows(IllegalArgumentException.class, () -> KeyedRateLimiterRegistry.create(
                () -> null,
                Duration.ofSeconds(1),
                clock).tryAcquire("a"));

        KeyedRateLimiterRegistry<String> registry = registry(clock, 1);
        assertThrows(NullPointerException.class, () -> registry.tryAcquire(null));
        assertThrows(IllegalArgumentException.class, () -> registry.tryAcquire("a", 0));
        assertEquals(0, registry.size());
    }

    private static KeyedRateLimiterRegistry<String> registry(ManualNanoClock clock, long capacity) {
        return KeyedRateLimiterRegistry.create(
                () -> TokenBucketRateLimiter.create(capacity, 1, Duration.ofHours(1), clock),
                Duration.ofSeconds(1),
                clock);
    }

    private static RateLimiter limiter(ManualNanoClock clock) {
        return TokenBucketRateLimiter.create(1, 1, Duration.ofSeconds(1), clock);
    }
}
