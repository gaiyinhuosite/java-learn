package io.github.gaiyinhuosite.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicIntegerArray;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class WorkStealingDequeTest {

    @Test
    void ownerPopsLifoAndResizeKeepsEveryElement() {
        WorkStealingDeque<Integer> deque = new WorkStealingDeque<>(2);
        int count = 128;
        for (int i = 0; i < count; i++) {
            deque.pushBottom(i);
        }
        assertFalse(deque.isEmpty());
        assertEquals(count, deque.size());
        for (int i = count - 1; i >= 0; i--) {
            assertEquals(i, deque.popBottom());
        }
        assertNull(deque.popBottom());
        assertNull(deque.stealTop());
        assertTrue(deque.isEmpty());
        assertEquals(0, deque.size());
    }

    @Test
    void stealIsFifoAndPopIsLifoOnOneThread() {
        WorkStealingDeque<Integer> deque = new WorkStealingDeque<>();
        deque.pushBottom(1);
        deque.pushBottom(2);
        deque.pushBottom(3);

        assertEquals(1, deque.stealTop());
        assertEquals(3, deque.popBottom());
        assertEquals(2, deque.popBottom());
        assertNull(deque.popBottom());
        assertNull(deque.stealTop());
    }

    @Test
    void thiefSeesFifoOrderAfterTheDequeIsPublished() throws Exception {
        WorkStealingDeque<Integer> deque = new WorkStealingDeque<>(4);
        int count = 32;
        for (int i = 0; i < count; i++) {
            deque.pushBottom(i);
        }
        List<Integer> stolen = new ArrayList<>();
        Thread thief = new Thread(() -> {
            Integer value;
            while ((value = deque.stealTop()) != null) {
                stolen.add(value);
            }
        });
        thief.start();
        thief.join();

        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            expected.add(i);
        }
        assertEquals(expected, stolen);
        assertNull(deque.popBottom());
    }

    @Test
    void emptyOperationsReturnNullAndNullElementsAreRejected() {
        WorkStealingDeque<String> deque = new WorkStealingDeque<>();
        assertNull(deque.popBottom());
        assertNull(deque.stealTop());
        assertTrue(deque.isEmpty());
        NullPointerException missing = assertThrows(NullPointerException.class, () -> deque.pushBottom(null));
        assertEquals("item", missing.getMessage());
    }

    @Test
    void capacityMustBeAPowerOfTwo() {
        assertThrows(IllegalArgumentException.class, () -> new WorkStealingDeque<Integer>(1));
        assertThrows(IllegalArgumentException.class, () -> new WorkStealingDeque<Integer>(3));
        assertThrows(IllegalArgumentException.class, () -> new WorkStealingDeque<Integer>(0));
        assertThrows(IllegalArgumentException.class, () -> new WorkStealingDeque<Integer>(-2));
        WorkStealingDeque<Integer> deque = new WorkStealingDeque<>(32);
        deque.pushBottom(7);
        assertEquals(7, deque.popBottom());
    }

    @Test
    void onlyTheOwnerMayPushOrPop() throws Exception {
        WorkStealingDeque<Integer> deque = new WorkStealingDeque<>();
        deque.pushBottom(1);
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread intruder = new Thread(() -> {
            try {
                deque.pushBottom(2);
            } catch (Throwable thrown) {
                failure.set(thrown);
            }
        });
        intruder.start();
        intruder.join();
        assertTrue(failure.get() instanceof IllegalStateException);

        failure.set(null);
        Thread popper = new Thread(() -> {
            try {
                deque.popBottom();
            } catch (Throwable thrown) {
                failure.set(thrown);
            }
        });
        popper.start();
        popper.join();
        assertTrue(failure.get() instanceof IllegalStateException);
        assertEquals(1, deque.popBottom());
    }

    @Test
    @Timeout(30)
    void oneThiefAndTheOwnerTakeEachElementOnce() throws Exception {
        for (int round = 0; round < 8; round++) {
            takeEachElementOnce(4_000, 1, 2, true);
        }
    }

    @Test
    @Timeout(60)
    void manyThievesAndTheOwnerTakeEachElementOnceUnderResize() throws Exception {
        for (int round = 0; round < 6; round++) {
            takeEachElementOnce(12_000, 4, 2, true);
        }
    }

    @Test
    @Timeout(60)
    void thievesAloneDrainAGrowingDeque() throws Exception {
        for (int round = 0; round < 4; round++) {
            takeEachElementOnce(12_000, 3, 8, false);
        }
    }

    private static void takeEachElementOnce(int count, int thieves, int capacity, boolean ownerPops) throws Exception {
        WorkStealingDeque<Integer> deque = new WorkStealingDeque<>(capacity);
        AtomicIntegerArray seen = new AtomicIntegerArray(count);
        AtomicInteger got = new AtomicInteger();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        AtomicBoolean stop = new AtomicBoolean();
        Thread[] threads = new Thread[thieves];
        for (int i = 0; i < thieves; i++) {
            threads[i] = new Thread(() -> stealUntilStopped(deque, seen, got, failure, stop, count), "thief-" + i);
            threads[i].setDaemon(true);
            threads[i].start();
        }
        try {
            for (int i = 0; i < count; i++) {
                deque.pushBottom(i);
                if (ownerPops && (i & 3) == 0) {
                    Integer value = deque.popBottom();
                    if (value != null) {
                        mark(seen, got, failure, value, count);
                    }
                }
                if ((i & 127) == 0) {
                    Thread.yield();
                }
            }
            if (ownerPops) {
                Integer value;
                while ((value = deque.popBottom()) != null) {
                    mark(seen, got, failure, value, count);
                }
            }
            long deadline = System.nanoTime() + 20_000_000_000L;
            while (got.get() < count && failure.get() == null && System.nanoTime() < deadline) {
                if (ownerPops) {
                    Integer value = deque.popBottom();
                    if (value != null) {
                        mark(seen, got, failure, value, count);
                        continue;
                    }
                }
                Thread.onSpinWait();
            }
        } finally {
            stop.set(true);
            for (Thread thread : threads) {
                thread.join(10_000);
                assertFalse(thread.isAlive(), thread.getName());
            }
        }
        Throwable error = failure.get();
        if (error != null) {
            throw new AssertionError(error.getMessage(), error);
        }
        assertEquals(count, got.get(), "missing elements");
        for (int i = 0; i < count; i++) {
            assertEquals(1, seen.get(i), "value " + i);
        }
    }

    private static void stealUntilStopped(
            WorkStealingDeque<Integer> deque,
            AtomicIntegerArray seen,
            AtomicInteger got,
            AtomicReference<Throwable> failure,
            AtomicBoolean stop,
            int count) {
        try {
            while (failure.get() == null) {
                Integer value = deque.stealTop();
                if (value != null) {
                    mark(seen, got, failure, value, count);
                    continue;
                }
                if (stop.get()) {
                    return;
                }
                Thread.onSpinWait();
            }
        } catch (Throwable thrown) {
            failure.compareAndSet(null, thrown);
        }
    }

    private static void mark(
            AtomicIntegerArray seen,
            AtomicInteger got,
            AtomicReference<Throwable> failure,
            int value,
            int count) {
        if (value < 0 || value >= count || !seen.compareAndSet(value, 0, 1)) {
            failure.compareAndSet(null, new AssertionError("duplicate or out of range: " + value));
            return;
        }
        got.incrementAndGet();
    }
}
