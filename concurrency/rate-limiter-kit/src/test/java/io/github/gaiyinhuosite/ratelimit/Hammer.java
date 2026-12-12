package io.github.gaiyinhuosite.ratelimit;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.IntSupplier;

/** Starts every worker, then counts permits. Failures on a worker become the test failure. */
final class Hammer {

    private Hammer() {
    }

    static long granted(int threads, IntSupplier permitsForThread, Attempt attempt) throws InterruptedException {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        AtomicLong granted = new AtomicLong();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        CountDownLatch start = new CountDownLatch(1);
        try {
            for (int t = 0; t < threads; t++) {
                int permits = permitsForThread.getAsInt();
                pool.submit(() -> {
                    try {
                        start.await();
                        attempt.run(permits, granted);
                    } catch (Throwable error) {
                        failure.compareAndSet(null, error);
                    }
                });
            }
            start.countDown();
        } finally {
            pool.shutdown();
        }
        assertTrue(pool.awaitTermination(15, TimeUnit.SECONDS));
        if (failure.get() != null) {
            throw new AssertionError(failure.get());
        }
        return granted.get();
    }

    @FunctionalInterface
    interface Attempt {
        void run(int permits, AtomicLong granted) throws InterruptedException;
    }
}
