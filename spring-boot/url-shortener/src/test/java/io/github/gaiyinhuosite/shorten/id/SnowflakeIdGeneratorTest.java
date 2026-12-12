package io.github.gaiyinhuosite.shorten.id;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.shorten.time.MutableClock;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class SnowflakeIdGeneratorTest {

    private static final Instant START = Instant.parse("2026-06-01T00:00:00Z");

    @Test
    void rejectsWorkerIdsOutsideTheTenBitRange() {
        assertThrows(IllegalArgumentException.class, () -> generator(-1, new MutableClock(START), () -> { }));
        assertThrows(IllegalArgumentException.class, () -> generator(1024, new MutableClock(START), () -> { }));
        assertThrows(IllegalArgumentException.class, () -> generator(0, null, () -> { }));
        generator(0, new MutableClock(START), () -> { }).nextId();
        generator(1023, new MutableClock(START), () -> { }).nextId();
    }

    @Test
    void idsIncreaseInsideOneMillisecondAndCarryTheWorker() {
        MutableClock clock = new MutableClock(START);
        SnowflakeIdGenerator generator = generator(7, clock, () -> {
            throw new AssertionError("sleeper");
        });
        long previous = -1L;
        for (int i = 0; i < 100; i++) {
            long id = generator.nextId();
            assertTrue(id > previous);
            assertEquals(i, SnowflakeIdGenerator.sequence(id));
            assertEquals(7L, SnowflakeIdGenerator.workerId(id));
            assertEquals(clock.millis(), SnowflakeIdGenerator.timestampMillis(id));
            assertEquals(id, Base62.decode(Base62.encode(id)));
            previous = id;
        }
    }

    @Test
    void sequenceOverflowMovesToTheNextMillisecond() {
        MutableClock clock = new MutableClock(START);
        int[] sleeps = {0};
        SnowflakeIdGenerator generator = generator(3, clock, () -> {
            sleeps[0]++;
            clock.advance(Duration.ofMillis(1));
        });
        long previous = generator.nextId();
        assertEquals(0L, SnowflakeIdGenerator.sequence(previous));
        for (int i = 1; i < 4096; i++) {
            long id = generator.nextId();
            assertEquals(i, SnowflakeIdGenerator.sequence(id));
            assertTrue(id > previous);
            previous = id;
        }
        assertEquals(0, sleeps[0]);
        long overflow = generator.nextId();
        assertEquals(1, sleeps[0]);
        assertEquals(0L, SnowflakeIdGenerator.sequence(overflow));
        assertEquals(3L, SnowflakeIdGenerator.workerId(overflow));
        assertTrue(overflow > previous);
        assertTrue(SnowflakeIdGenerator.timestampMillis(overflow) > SnowflakeIdGenerator.timestampMillis(previous));
    }

    @Test
    void aBackwardsClockThatRecoversStillIncreases() {
        MutableClock clock = new MutableClock(START);
        SnowflakeIdGenerator generator = generator(1, clock, () -> clock.advance(Duration.ofMillis(1)));
        long first = generator.nextId();
        clock.set(clock.instant().minusMillis(3));
        long second = generator.nextId();
        assertTrue(second > first);
    }

    @Test
    void aClockThatStaysBehindFailsFast() {
        MutableClock clock = new MutableClock(START);
        SnowflakeIdGenerator generator = generator(1, clock, () -> { });
        generator.nextId();
        clock.set(clock.instant().minusSeconds(5));
        assertThrows(IllegalStateException.class, generator::nextId);
    }

    @Test
    void singleThreadedIdsAreStrictlyIncreasing() {
        SnowflakeIdGenerator generator = generator(2, Clock.systemUTC(), SnowflakeIdGenerator.systemSleeper());
        long previous = generator.nextId();
        for (int i = 0; i < 5_000; i++) {
            long id = generator.nextId();
            assertTrue(id > previous);
            assertEquals(id, Base62.decode(Base62.encode(id)));
            previous = id;
        }
    }

    @Test
    @Timeout(30)
    void concurrentIdsAreUnique() throws Exception {
        SnowflakeIdGenerator generator = generator(4, Clock.systemUTC(), SnowflakeIdGenerator.systemSleeper());
        int threads = 8;
        int perThread = 1_000;
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int thread = 0; thread < threads; thread++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    if (!go.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("timed out waiting to start");
                    }
                    int added = 0;
                    for (int i = 0; i < perThread; i++) {
                        if (ids.add(generator.nextId())) {
                            added++;
                        }
                    }
                    return added;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            go.countDown();
            int added = 0;
            for (Future<Integer> future : futures) {
                added += future.get(20, TimeUnit.SECONDS);
            }
            assertEquals(threads * perThread, added);
            assertEquals(threads * perThread, ids.size());
        } finally {
            pool.shutdownNow();
        }
    }

    private static SnowflakeIdGenerator generator(long workerId, Clock clock, SnowflakeIdGenerator.Sleeper sleeper) {
        return new SnowflakeIdGenerator(workerId, clock, sleeper);
    }
}
