package io.github.gaiyinhuosite.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class ExpiringLruCacheConcurrencyTest {

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void concurrentPutsAreVisibleWhenNothingIsEvicted() throws Exception {
        int perThread = 100;
        ExpiringLruCache<Integer, Integer> cache = ExpiringLruCache.<Integer, Integer>builder()
                .capacity(perThread * 2)
                .build();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<?> left = pool.submit(() -> {
                for (int i = 0; i < perThread; i++) {
                    cache.put(i, i);
                }
            });
            Future<?> right = pool.submit(() -> {
                for (int i = perThread; i < perThread * 2; i++) {
                    cache.put(i, i);
                }
            });
            left.get(10, TimeUnit.SECONDS);
            right.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        for (int i = 0; i < perThread * 2; i++) {
            assertEquals(i, cache.get(i));
        }
        assertEquals(perThread * 2, cache.size());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void stressStaysWithinCapacityAndReturnsWrittenValues() throws Exception {
        int threads = 8;
        int capacity = 32;
        int keySpace = 128;
        int opsPerThread = 4_000;
        ExpiringLruCache<Integer, Integer> cache = ExpiringLruCache.<Integer, Integer>builder()
                .capacity(capacity)
                .build();
        ConcurrentHashMap<Integer, ConcurrentHashMap.KeySetView<Integer, Boolean>> written = new ConcurrentHashMap<>();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch start = new CountDownLatch(1);
        try {
            for (int t = 0; t < threads; t++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        ThreadLocalRandom random = ThreadLocalRandom.current();
                        for (int i = 0; i < opsPerThread; i++) {
                            int key = random.nextInt(keySpace);
                            int roll = random.nextInt(10);
                            if (roll < 6) {
                                Integer value = cache.get(key);
                                if (value != null) {
                                    var seen = written.get(key);
                                    assertTrue(seen != null && seen.contains(value), "unknown value " + value);
                                }
                            } else if (roll < 9) {
                                int value = random.nextInt();
                                written.computeIfAbsent(key, ignored -> ConcurrentHashMap.newKeySet()).add(value);
                                cache.put(key, value);
                            } else {
                                cache.remove(key);
                            }
                            assertTrue(cache.size() <= capacity, "size exceeded capacity");
                            cache.containsKey(key);
                            cache.stats();
                        }
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                });
            }
            start.countDown();
        } finally {
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(20, TimeUnit.SECONDS));
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        assertTrue(cache.size() <= capacity);
        assertTrue(cache.stats().putCount() > 0);
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void readersObserveExpiry() throws Exception {
        FakeTicker ticker = new FakeTicker();
        int keys = 64;
        ExpiringLruCache<Integer, Integer> cache = ExpiringLruCache.<Integer, Integer>builder()
                .capacity(keys)
                .ticker(ticker)
                .defaultTtl(Duration.ofSeconds(1))
                .build();
        for (int i = 0; i < keys; i++) {
            cache.put(i, i);
        }
        int threads = 4;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch started = new CountDownLatch(threads);
        AtomicBoolean stop = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        try {
            for (int t = 0; t < threads; t++) {
                int start = t;
                pool.submit(() -> {
                    int cursor = start;
                    try {
                        started.countDown();
                        while (!stop.get()) {
                            int key = cursor;
                            cursor = (cursor + 1) % keys;
                            Integer value = cache.get(key);
                            if (value != null && value != key) {
                                throw new AssertionError("saw " + value + " for " + key);
                            }
                        }
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                });
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            Thread.sleep(20);
            ticker.advance(Duration.ofSeconds(1));
            stop.set(true);
        } finally {
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        for (int i = 0; i < keys; i++) {
            assertNull(cache.get(i));
        }
        assertEquals(0, cache.size());
    }

    @Test
    @Timeout(value = 15, unit = TimeUnit.SECONDS)
    void backgroundCleanerExpiresIdleEntries() throws Exception {
        ExpiringLruCache<String, String> cache = ExpiringLruCache.<String, String>builder()
                .capacity(8)
                .defaultTtl(Duration.ofMillis(40))
                .cleanerInterval(Duration.ofMillis(10))
                .build();
        try {
            cache.put("a", "1");
            long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
            while (cache.stats().expirationCount() == 0 && System.nanoTime() < deadline) {
                Thread.sleep(10);
            }
            assertTrue(cache.stats().expirationCount() >= 1, "cleaner did not expire the idle entry");
            assertNull(cache.get("a"));
        } finally {
            cache.close();
        }
        assertThrowsClosed(cache);
    }

    private static void assertThrowsClosed(ExpiringLruCache<String, String> cache) {
        org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> cache.put("b", "2"));
    }
}
