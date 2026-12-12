package io.github.gaiyinhuosite.di;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.di.annotation.Prototype;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class ConcurrencyTest {

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void singletonIsConstructedOnceWhileOtherThreadsWait() throws Exception {
        Gate.constructions.set(0);
        Gate.entered = new CountDownLatch(1);
        Gate.release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try (MiniContainer container = new MiniContainer()) {
            container.register(Gate.class);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<Gate>> futures = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return container.get(Gate.class);
                }));
            }
            start.countDown();
            assertTrue(Gate.entered.await(5, TimeUnit.SECONDS));
            Thread.sleep(200);
            assertEquals(1, Gate.constructions.get());
            for (Future<Gate> future : futures) {
                assertFalse(future.isDone());
            }
            Gate.release.countDown();
            Gate first = futures.get(0).get(5, TimeUnit.SECONDS);
            for (Future<Gate> future : futures) {
                assertSame(first, future.get(5, TimeUnit.SECONDS));
            }
            assertEquals(1, Gate.constructions.get());
        } finally {
            Gate.release.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void cachedSingletonStaysUniqueUnderContention() throws Exception {
        Once.constructions.set(0);
        try (MiniContainer container = new MiniContainer()) {
            container.register(Once.class);
            Once created = container.get(Once.class);
            ExecutorService pool = Executors.newFixedThreadPool(16);
            try {
                List<Future<Once>> futures = new ArrayList<>();
                for (int i = 0; i < 16; i++) {
                    futures.add(pool.submit(() -> container.get(Once.class)));
                }
                for (Future<Once> future : futures) {
                    assertSame(created, future.get(5, TimeUnit.SECONDS));
                }
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            }
            assertEquals(1, Once.constructions.get());
        }
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    void prototypesStayDistinctUnderContention() throws Exception {
        Burst.constructions.set(0);
        int threads = 32;
        try (MiniContainer container = new MiniContainer()) {
            container.register(Burst.class);
            ExecutorService pool = Executors.newFixedThreadPool(8);
            try {
                List<Future<Burst>> futures = new ArrayList<>();
                for (int i = 0; i < threads; i++) {
                    futures.add(pool.submit(() -> container.get(Burst.class)));
                }
                Set<Burst> seen = new HashSet<>();
                for (Future<Burst> future : futures) {
                    assertTrue(seen.add(future.get(5, TimeUnit.SECONDS)));
                }
                assertEquals(threads, seen.size());
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            }
            assertEquals(threads, Burst.constructions.get());
        }
    }

    static final class Gate {
        static final AtomicInteger constructions = new AtomicInteger();
        static volatile CountDownLatch entered;
        static volatile CountDownLatch release;

        Gate() {
            constructions.incrementAndGet();
            entered.countDown();
            try {
                if (!release.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("release timed out");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        }
    }

    @Singleton
    static final class Once {
        static final AtomicInteger constructions = new AtomicInteger();

        Once() {
            constructions.incrementAndGet();
        }
    }

    @Prototype
    static final class Burst {
        static final AtomicInteger constructions = new AtomicInteger();

        Burst() {
            constructions.incrementAndGet();
        }
    }
}
