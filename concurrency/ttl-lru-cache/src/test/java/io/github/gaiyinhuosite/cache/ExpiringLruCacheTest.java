package io.github.gaiyinhuosite.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class ExpiringLruCacheTest {

    @Test
    void evictsLeastRecentlyUsed() {
        List<String> evicted = new ArrayList<>();
        ExpiringLruCache<String, String> cache = cache(2, new FakeTicker(), (n) -> {
            if (n.cause() == RemovalCause.EVICTED) {
                evicted.add(n.key());
            }
        });

        cache.put("a", "1");
        cache.put("b", "2");
        assertEquals("1", cache.get("a"));
        cache.put("c", "3");

        assertEquals(List.of("b"), evicted);
        assertNull(cache.get("b"));
        assertEquals("1", cache.get("a"));
        assertEquals("3", cache.get("c"));
        assertEquals(2, cache.size());
    }

    @Test
    void updateRefreshesRecencyAndReturnsPrevious() {
        List<RemovalCause> causes = new ArrayList<>();
        ExpiringLruCache<String, String> cache = cache(2, new FakeTicker(), n -> causes.add(n.cause()));

        assertNull(cache.put("a", "1"));
        cache.put("b", "3");
        assertEquals("1", cache.put("a", "2"));
        cache.put("c", "4");

        assertEquals(List.of(RemovalCause.REPLACED, RemovalCause.EVICTED), causes);
        assertEquals("2", cache.get("a"));
        assertNull(cache.get("b"));
        assertEquals("4", cache.get("c"));
        assertEquals(2, cache.size());
    }

    @Test
    void containsKeyDoesNotRefreshRecency() {
        ExpiringLruCache<String, String> cache = cache(2, new FakeTicker(), null);
        cache.put("a", "1");
        cache.put("b", "2");
        assertTrue(cache.containsKey("a"));
        cache.put("c", "3");
        assertFalse(cache.containsKey("a"));
        assertTrue(cache.containsKey("b"));
        assertTrue(cache.containsKey("c"));
    }

    @Test
    void expiresAtTheDeadlineAndNotBefore() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = cache(4, ticker, null);
        cache.put("a", "1", Duration.ofNanos(100));

        ticker.advance(Duration.ofNanos(99));
        assertEquals("1", cache.get("a"));

        ticker.advance(Duration.ofNanos(1));
        assertNull(cache.get("a"));
        assertEquals(0, cache.size());
        assertEquals(1, cache.stats().expirationCount());
        assertEquals(1, cache.stats().missCount());
    }

    @Test
    void negativeClockStillExpiresOnTheDeadline() {
        FakeTicker ticker = new FakeTicker(-1_000_000L);
        ExpiringLruCache<String, String> cache = cache(2, ticker, null);
        cache.put("a", "1", Duration.ofNanos(500));
        ticker.advance(Duration.ofNanos(499));
        assertEquals("1", cache.get("a"));
        ticker.advance(Duration.ofNanos(1));
        assertNull(cache.get("a"));
    }

    @Test
    void readDoesNotExtendWriteTtl() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = cache(2, ticker, null);
        cache.put("a", "1", Duration.ofNanos(100));
        ticker.advance(Duration.ofNanos(60));
        assertEquals("1", cache.get("a"));
        ticker.advance(Duration.ofNanos(40));
        assertNull(cache.get("a"));
    }

    @Test
    void defaultTtlAppliesAndPerEntryTtlOverridesIt() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = ExpiringLruCache.<String, String>builder()
                .capacity(4)
                .ticker(ticker)
                .defaultTtl(Duration.ofNanos(100))
                .build();
        cache.put("a", "1");
        cache.put("b", "2", Duration.ofNanos(500));

        ticker.advance(Duration.ofNanos(100));
        assertNull(cache.get("a"));
        assertEquals("2", cache.get("b"));

        ticker.advance(Duration.ofNanos(400));
        assertNull(cache.get("b"));
    }

    @Test
    void expiredEntryFreesCapacity() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = cache(2, ticker, null);
        cache.put("a", "1", Duration.ofNanos(10));
        cache.put("b", "2", Duration.ofNanos(1_000));
        ticker.advance(Duration.ofNanos(10));
        cache.put("c", "3", Duration.ofNanos(1_000));

        assertNull(cache.get("a"));
        assertEquals("2", cache.get("b"));
        assertEquals("3", cache.get("c"));
        assertEquals(2, cache.size());
        assertEquals(0, cache.stats().evictionCount());
        assertEquals(1, cache.stats().expirationCount());
    }

    @Test
    void refreshingOneKeyExpiresOnce() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = cache(4, ticker, null);
        for (int i = 0; i < 10_000; i++) {
            cache.put("k", "v" + i, Duration.ofSeconds(5));
        }
        assertEquals("v9999", cache.get("k"));
        ticker.advance(Duration.ofSeconds(5));
        cache.cleanUp();
        assertNull(cache.get("k"));
        assertEquals(0, cache.size());
        assertEquals(1, cache.stats().expirationCount());
    }

    @Test
    void independentDeadlinesExpireInOrder() {
        FakeTicker ticker = new FakeTicker();
        List<String> expired = new ArrayList<>();
        ExpiringLruCache<String, String> cache = cache(4, ticker, n -> {
            if (n.cause() == RemovalCause.EXPIRED) {
                expired.add(n.key());
            }
        });
        cache.put("a", "1", Duration.ofNanos(10));
        cache.put("b", "2", Duration.ofNanos(20));
        cache.put("c", "3", Duration.ofNanos(40));

        ticker.advance(Duration.ofNanos(20));
        cache.cleanUp();

        assertEquals(List.of("a", "b"), expired);
        assertEquals("3", cache.get("c"));
        assertEquals(1, cache.size());
    }

    @Test
    void removeAndClearReportExplicit() {
        List<RemovalNotification<String, String>> notes = new ArrayList<>();
        ExpiringLruCache<String, String> cache = cache(4, new FakeTicker(), notes::add);
        cache.put("a", "1");
        cache.put("b", "2");

        assertEquals("1", cache.remove("a"));
        assertNull(cache.remove("a"));
        assertNull(cache.remove("missing"));
        cache.clear();

        assertEquals(Set.of("a", "b"), Set.of(notes.get(0).key(), notes.get(1).key()));
        assertEquals(RemovalCause.EXPLICIT, notes.get(0).cause());
        assertEquals(RemovalCause.EXPLICIT, notes.get(1).cause());
        assertEquals(0, cache.size());
        assertEquals(2, cache.stats().removalCount());
    }

    @Test
    void containsKeyPurgesExpiredEntries() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = cache(4, ticker, null);
        cache.put("a", "1", Duration.ofNanos(5));
        cache.put("b", "2", Duration.ofNanos(100));
        ticker.advance(Duration.ofNanos(5));

        assertFalse(cache.containsKey("a"));
        assertEquals(1, cache.stats().expirationCount());
        assertEquals(1, cache.size());
        assertTrue(cache.containsKey("b"));
    }

    @Test
    void statsMatchTheOperations() {
        FakeTicker ticker = new FakeTicker();
        ExpiringLruCache<String, String> cache = cache(2, ticker, null);
        cache.put("a", "1");
        cache.put("b", "2");
        cache.put("c", "3");
        assertEquals("2", cache.get("b"));
        assertNull(cache.get("a"));
        assertNull(cache.get("missing"));
        assertEquals("2", cache.remove("b"));
        cache.put("d", "4", Duration.ofNanos(10));
        ticker.advance(Duration.ofNanos(10));
        assertNull(cache.get("d"));

        CacheStats stats = cache.stats();
        assertEquals(1, stats.hitCount());
        assertEquals(3, stats.missCount());
        assertEquals(4, stats.putCount());
        assertEquals(1, stats.evictionCount());
        assertEquals(1, stats.expirationCount());
        assertEquals(1, stats.removalCount());
        assertEquals(0.25d, stats.hitRate());
        assertEquals("3", cache.get("c"));

        cache.resetStats();
        CacheStats reset = cache.stats();
        assertEquals(0, reset.hitCount());
        assertEquals(0, reset.missCount());
        assertEquals(0, reset.putCount());
        assertEquals(0.0d, reset.hitRate());
    }

    @Test
    void rejectsNullAndNonPositiveArguments() {
        assertThrows(IllegalArgumentException.class, () -> ExpiringLruCache.<String, String>builder().build());
        assertThrows(IllegalArgumentException.class,
                () -> ExpiringLruCache.<String, String>builder().capacity(0).build());
        assertThrows(IllegalArgumentException.class, () -> ExpiringLruCache.<String, String>builder()
                .capacity(1)
                .defaultTtl(Duration.ZERO)
                .build());
        assertThrows(IllegalArgumentException.class, () -> ExpiringLruCache.<String, String>builder()
                .capacity(1)
                .cleanerInterval(Duration.ofSeconds(-1))
                .build());
        assertThrows(NullPointerException.class, () -> ExpiringLruCache.<String, String>builder()
                .capacity(1)
                .ticker(null));

        ExpiringLruCache<String, String> cache = cache(1, new FakeTicker(), null);
        assertThrows(NullPointerException.class, () -> cache.put(null, "v"));
        assertThrows(NullPointerException.class, () -> cache.put("k", null));
        assertThrows(NullPointerException.class, () -> cache.get(null));
        assertThrows(IllegalArgumentException.class, () -> cache.put("k", "v", Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> cache.put("k", "v", Duration.ofSeconds(-1)));
        assertThrows(IllegalArgumentException.class, () -> cache.put("k", "v", Duration.ofSeconds(Long.MAX_VALUE)));
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void listenerRunsWithoutHoldingTheLock() throws Exception {
        AtomicBoolean entered = new AtomicBoolean();
        ExpiringLruCache<String, String>[] ref = newCacheRef();
        ref[0] = ExpiringLruCache.<String, String>builder()
                .capacity(1)
                .removalListener(n -> {
                    if (n.cause() != RemovalCause.EVICTED) {
                        return;
                    }
                    Thread probe = new Thread(() -> {
                        ref[0].size();
                        entered.set(true);
                    });
                    probe.setDaemon(true);
                    probe.start();
                    try {
                        probe.join(1_000);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(e);
                    }
                    assertFalse(probe.isAlive(), "lock was still held in the listener");
                })
                .build();

        ref[0].put("a", "1");
        ref[0].put("b", "2");
        assertTrue(entered.get());
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void listenerFailureReleasesTheLock() throws Exception {
        ExpiringLruCache<String, String> cache = ExpiringLruCache.<String, String>builder()
                .capacity(1)
                .removalListener(n -> {
                    throw new IllegalStateException("boom");
                })
                .build();
        cache.put("a", "1");
        assertThrows(IllegalStateException.class, () -> cache.put("b", "2"));

        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<String> value = executor.submit(() -> cache.get("b"));
            assertEquals("2", value.get(2, TimeUnit.SECONDS));
            assertNull(cache.get("a"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void closeIsIdempotentAndRejectsLaterUse() {
        ExpiringLruCache<String, String> cache = cache(2, new FakeTicker(), null);
        cache.put("a", "1");
        cache.close();
        cache.close();
        assertThrows(IllegalStateException.class, () -> cache.get("a"));
        assertThrows(IllegalStateException.class, () -> cache.put("b", "2"));
        cache.cleanUp();
    }

    @Test
    void replacingAnExpiredKeyDoesNotReportTheOldValue() {
        FakeTicker ticker = new FakeTicker();
        List<RemovalCause> causes = new ArrayList<>();
        ExpiringLruCache<String, String> cache = cache(2, ticker, n -> causes.add(n.cause()));
        cache.put("a", "1", Duration.ofNanos(5));
        ticker.advance(Duration.ofNanos(5));
        assertNull(cache.put("a", "2", Duration.ofNanos(5)));
        assertEquals(List.of(RemovalCause.EXPIRED), causes);
        assertEquals("2", cache.get("a"));
    }

    private static ExpiringLruCache<String, String> cache(int capacity, Ticker ticker, RemovalListener<String, String> listener) {
        ExpiringLruCache.Builder<String, String> builder = ExpiringLruCache.<String, String>builder()
                .capacity(capacity)
                .ticker(ticker);
        if (listener != null) {
            builder.removalListener(listener);
        }
        return builder.build();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static ExpiringLruCache<String, String>[] newCacheRef() {
        return new ExpiringLruCache[1];
    }
}
