package io.github.gaiyinhuosite.cache;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CacheBenchmarkTest {

    @Test
    void bothBackendsFinishAShortBurst() throws Exception {
        int capacity = 128;
        int keySpace = 512;
        try (ExpiringLruCache<Integer, Integer> cache = ExpiringLruCache.<Integer, Integer>builder()
                .capacity(capacity)
                .build()) {
            CacheBenchmark.burst(CacheBenchmark.expiring(cache), 4, 1_500, keySpace);
            assertTrue(cache.size() <= capacity);
        }
        CacheBenchmark.burst(CacheBenchmark.linkedHashMap(capacity), 4, 1_500, keySpace);
        CacheBenchmark.sink();
    }
}
