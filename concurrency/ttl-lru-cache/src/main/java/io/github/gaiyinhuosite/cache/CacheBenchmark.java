package io.github.gaiyinhuosite.cache;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Short throughput comparison against a synchronized access-order {@link LinkedHashMap}.
 *
 * <p>Usage: {@code java -cp target/classes io.github.gaiyinhuosite.cache.CacheBenchmark [seconds] [threads]}
 */
public final class CacheBenchmark {

    private static final AtomicLong SINK = new AtomicLong();

    /** Read by tests so the per-op checksum cannot be optimized out. */
    static long sink() {
        return SINK.get();
    }

    private CacheBenchmark() {
    }

    public static void main(String[] args) throws InterruptedException {
        int seconds = args.length > 0 ? Integer.parseInt(args[0]) : 3;
        int threads = args.length > 1 ? Integer.parseInt(args[1]) : Runtime.getRuntime().availableProcessors();
        if (seconds <= 0 || threads <= 0) {
            throw new IllegalArgumentException("seconds and threads must be positive");
        }
        int capacity = 8_192;
        int keySpace = 32_768;
        long warmupNanos = TimeUnit.SECONDS.toNanos(1);
        long measureNanos = TimeUnit.SECONDS.toNanos(seconds);

        System.out.println("80% get / 20% put, 80% of ops use the hot fifth of the key space");
        System.out.println("capacity=" + capacity + " keySpace=" + keySpace);

        try (ExpiringLruCache<Integer, Integer> cache = ExpiringLruCache.<Integer, Integer>builder()
                .capacity(capacity)
                .build()) {
            run(expiring(cache), threads, 0, warmupNanos, keySpace);
            cache.resetStats();
            long ops = run(expiring(cache), threads, 0, measureNanos, keySpace);
            CacheStats stats = cache.stats();
            report("ExpiringLruCache", threads, ops, measureNanos);
            System.out.printf("  hits=%d misses=%d hitRate=%.3f%n",
                    stats.hitCount(), stats.missCount(), stats.hitRate());
        }

        long baseline = run(linkedHashMap(capacity), threads, 0, measureNanos, keySpace);
        report("synchronized LinkedHashMap", threads, baseline, measureNanos);
    }

    static void burst(Op op, int threads, int opsPerThread, int keySpace) throws InterruptedException {
        if (opsPerThread <= 0) {
            throw new IllegalArgumentException("opsPerThread must be positive");
        }
        run(op, threads, opsPerThread, 0L, keySpace);
    }

    static Op expiring(ExpiringLruCache<Integer, Integer> cache) {
        return new Op() {
            @Override
            public void put(int key, int value) {
                cache.put(key, value);
            }

            @Override
            public Integer get(int key) {
                return cache.get(key);
            }
        };
    }

    static Op linkedHashMap(int capacity) {
        Map<Integer, Integer> map = Collections.synchronizedMap(new AccessOrderLru(capacity));
        return new Op() {
            @Override
            public void put(int key, int value) {
                map.put(key, value);
            }

            @Override
            public Integer get(int key) {
                return map.get(key);
            }
        };
    }

    private static long run(Op op, int threads, int opsPerThread, long durationNanos, int keySpace)
            throws InterruptedException {
        if (threads <= 0 || keySpace <= 0) {
            throw new IllegalArgumentException("threads and keySpace must be positive");
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicLong total = new AtomicLong();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CyclicBarrier start = new CyclicBarrier(threads);
        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> worker(op, start, opsPerThread, durationNanos, keySpace, total, failure));
            }
        } finally {
            pool.shutdown();
        }
        long waitSeconds = durationNanos == 0L ? 60L : TimeUnit.NANOSECONDS.toSeconds(durationNanos) + 30L;
        if (!pool.awaitTermination(Math.max(waitSeconds, 5L), TimeUnit.SECONDS)) {
            pool.shutdownNow();
            throw new IllegalStateException("benchmark workers timed out");
        }
        Throwable error = failure.get();
        if (error != null) {
            throw new IllegalStateException("benchmark worker failed", error);
        }
        return total.get();
    }

    private static void worker(Op op, CyclicBarrier start, int opsPerThread, long durationNanos, int keySpace,
            AtomicLong total, AtomicReference<Throwable> failure) {
        try {
            start.await();
            ThreadLocalRandom random = ThreadLocalRandom.current();
            long checksum = 0L;
            int done = 0;
            long deadline = durationNanos == 0L ? 0L : System.nanoTime() + durationNanos;
            while (opsPerThread > 0 ? done < opsPerThread : System.nanoTime() < deadline) {
                checksum += oneOp(op, random, keySpace);
                done++;
            }
            total.addAndGet(done);
            SINK.addAndGet(checksum);
        } catch (Throwable error) {
            failure.compareAndSet(null, error);
        }
    }

    private static long oneOp(Op op, ThreadLocalRandom random, int keySpace) {
        int hot = Math.max(1, keySpace / 5);
        int key = random.nextInt(100) < 80 ? random.nextInt(hot) : random.nextInt(keySpace);
        if (random.nextInt(100) < 80) {
            Integer value = op.get(key);
            return value == null ? 0L : value.longValue();
        }
        op.put(key, key);
        return 0L;
    }

    private static void report(String name, int threads, long ops, long nanos) {
        double seconds = nanos / 1_000_000_000.0d;
        System.out.printf("%-28s threads=%d ops=%d ops/s=%.0f%n", name, threads, ops, ops / seconds);
    }

    interface Op {
        void put(int key, int value);

        Integer get(int key);
    }

    private static final class AccessOrderLru extends LinkedHashMap<Integer, Integer> {
        private static final long serialVersionUID = 1L;
        private final int maxEntries;

        AccessOrderLru(int maxEntries) {
            super(maxEntries, 0.75f, true);
            this.maxEntries = maxEntries;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, Integer> eldest) {
            return size() > maxEntries;
        }
    }
}
