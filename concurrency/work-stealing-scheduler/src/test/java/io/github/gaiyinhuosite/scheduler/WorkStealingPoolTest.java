package io.github.gaiyinhuosite.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class WorkStealingPoolTest {

    @Test
    void submitReturnsTheValueAndRecordsTheWorker() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(2)) {
            assertEquals(-1, WorkStealingPool.currentWorkerId());
            TaskFuture<String> future = pool.submit(() -> {
                assertTrue(WorkStealingPool.currentWorkerId() >= 0);
                assertEquals(0, WorkStealingPool.currentStealCount());
                return "ok";
            });
            assertEquals("ok", future.get(5, TimeUnit.SECONDS));
            assertTrue(future.isDone());
            assertFalse(future.isCancelled());
            assertTrue(future.workerId() >= 0);
            assertEquals(0, future.stealCount());
            assertTrue(future.durationNanos() >= 0L);
        }
    }

    @Test
    void nullResultIsASuccessfulResult() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            TaskFuture<String> future = pool.submit(() -> null);
            assertNull(future.get(5, TimeUnit.SECONDS));
            assertTrue(future.isDone());
        }
    }

    @Test
    void getWrapsTheTaskException() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            TaskFuture<Integer> future = pool.submit(() -> {
                throw new IllegalStateException("boom");
            });
            ExecutionException wrapped = assertThrows(ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
            assertEquals("boom", wrapped.getCause().getMessage());
            assertTrue(future.isDone());
            assertTrue(future.workerId() >= 0);
        }
    }

    @Test
    void getTimesOutWhileTheTaskIsBlocked() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            TaskFuture<String> future = pool.submit(() -> {
                release.await();
                return "later";
            });
            assertThrows(TimeoutException.class, () -> future.get(30, TimeUnit.MILLISECONDS));
            assertFalse(future.isDone());
            release.countDown();
            assertEquals("later", future.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(20)
    void singleWorkerRunsLocalTasksLifo() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            List<Integer> order = new ArrayList<>();
            TaskFuture<List<TaskFuture<Integer>>> parent = pool.submit(() -> {
                List<TaskFuture<Integer>> children = new ArrayList<>();
                children.add(pool.submitLocal(() -> {
                    order.add(1);
                    return 1;
                }));
                children.add(pool.submitLocal(() -> {
                    order.add(2);
                    return 2;
                }));
                children.add(pool.submitLocal(() -> {
                    order.add(3);
                    return 3;
                }));
                order.add(0);
                return children;
            });
            List<TaskFuture<Integer>> children = parent.get(5, TimeUnit.SECONDS);
            for (TaskFuture<Integer> child : children) {
                child.get(5, TimeUnit.SECONDS);
            }
            assertEquals(List.of(0, 3, 2, 1), order);
            assertEquals(0L, pool.stats().steals());
        }
    }

    @Test
    @Timeout(20)
    void idleWorkersStealLocalFanOut() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(4)) {
            Set<Integer> workers = java.util.concurrent.ConcurrentHashMap.newKeySet();
            CountDownLatch release = new CountDownLatch(1);
            int children = 32;
            try {
                TaskFuture<List<TaskFuture<Integer>>> parent = pool.submit(() -> {
                    List<TaskFuture<Integer>> spawned = new ArrayList<>();
                    for (int i = 0; i < children; i++) {
                        int id = i;
                        spawned.add(pool.submitLocal(() -> {
                            workers.add(WorkStealingPool.currentWorkerId());
                            if (!release.await(20, TimeUnit.SECONDS)) {
                                throw new IllegalStateException("not released");
                            }
                            return id;
                        }));
                    }
                    return spawned;
                });
                List<TaskFuture<Integer>> spawned = parent.get(5, TimeUnit.SECONDS);
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                while (workers.size() < 2 && System.nanoTime() < deadline) {
                    Thread.onSpinWait();
                }
                release.countDown();
                int sum = 0;
                int stolenTasks = 0;
                for (TaskFuture<Integer> child : spawned) {
                    sum += child.get(10, TimeUnit.SECONDS);
                    stolenTasks += child.stealCount();
                }
                assertEquals((children - 1) * children / 2, sum);
                assertTrue(workers.size() >= 2, "workers=" + workers);
                assertTrue(pool.stats().steals() > 0L);
                assertEquals(pool.stats().steals(), stolenTasks + parent.stealCount());
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    @Timeout(30)
    void manyTasksReturnEveryValue() throws Exception {
        int count = 20_000;
        try (WorkStealingPool pool = WorkStealingPool.create(4)) {
            List<TaskFuture<Integer>> futures = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                int value = i;
                futures.add(pool.submit(() -> value));
            }
            long sum = 0L;
            for (TaskFuture<Integer> future : futures) {
                sum += future.get(30, TimeUnit.SECONDS);
            }
            assertEquals((long) (count - 1) * count / 2, sum);
            PoolStats stats = pool.stats();
            assertEquals(count, stats.submitted());
            assertEquals(count, stats.completed());
            assertEquals(0, stats.pending());
            long executed = 0L;
            for (WorkerStats worker : pool.workerStats()) {
                executed += worker.executed();
            }
            assertEquals(count, executed);
        }
    }

    @Test
    @Timeout(20)
    void cancelBeforeStartSkipsTheCallable() throws Exception {
        int workers = 3;
        CountDownLatch started = new CountDownLatch(workers);
        CountDownLatch release = new CountDownLatch(1);
        AtomicBoolean ran = new AtomicBoolean();
        try (WorkStealingPool pool = WorkStealingPool.create(workers)) {
            for (int i = 0; i < workers; i++) {
                pool.submit(() -> {
                    started.countDown();
                    release.await();
                    return null;
                });
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            TaskFuture<String> late = pool.submit(() -> {
                ran.set(true);
                return "late";
            });
            assertTrue(late.cancel(false));
            assertFalse(late.cancel(true));
            assertTrue(late.isCancelled());
            release.countDown();
            assertThrows(CancellationException.class, () -> late.get(5, TimeUnit.SECONDS));
            assertFalse(ran.get());
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(20)
    void cancelDoesNotInterruptARunningTask() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            TaskFuture<String> future = pool.submit(() -> {
                started.countDown();
                release.await();
                return "done";
            });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertFalse(future.cancel(true));
            assertFalse(future.isCancelled());
            release.countDown();
            assertEquals("done", future.get(5, TimeUnit.SECONDS));
        }
    }

    @Test
    @Timeout(20)
    void shutdownRunsQueuedTasksAndRejectsNewWork() throws Exception {
        int workers = 3;
        CountDownLatch started = new CountDownLatch(workers);
        CountDownLatch release = new CountDownLatch(1);
        AtomicInteger extra = new AtomicInteger();
        try (WorkStealingPool pool = WorkStealingPool.create(workers)) {
            for (int i = 0; i < workers; i++) {
                pool.submit(() -> {
                    started.countDown();
                    release.await();
                    return null;
                });
            }
            assertTrue(started.await(5, TimeUnit.SECONDS));
            int queued = 25;
            for (int i = 0; i < queued; i++) {
                pool.submit(() -> {
                    extra.incrementAndGet();
                    return null;
                });
            }
            pool.shutdown();
            assertTrue(pool.isShutdown());
            assertThrows(RejectedExecutionException.class, () -> pool.submit(() -> 1));
            assertThrows(RejectedExecutionException.class, () -> pool.submitLocal(() -> 1));
            assertFalse(pool.isTerminated());
            release.countDown();
            assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
            assertTrue(pool.isTerminated());
            assertEquals(queued, extra.get());
            assertEquals(workers + queued, pool.stats().completed());
        }
    }

    @Test
    @Timeout(20)
    void awaitTerminationTimesOutWhileWorkIsBlocked() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            pool.submit(() -> {
                release.await();
                return null;
            });
            pool.shutdown();
            assertFalse(pool.awaitTermination(40, TimeUnit.MILLISECONDS));
            release.countDown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            assertTrue(pool.isTerminated());
        }
    }

    @Test
    @Timeout(20)
    void idleWorkersParkAndShutdownWakesThem() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(4)) {
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (pool.stats().parks() < pool.parallelism() && System.nanoTime() < deadline) {
                Thread.onSpinWait();
            }
            assertTrue(pool.stats().parks() >= pool.parallelism(), "parks=" + pool.stats().parks());
            pool.shutdown();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            assertTrue(pool.isTerminated());
            assertEquals(0, pool.stats().pending());
        }
    }

    @Test
    void rejectsANonPositiveParallelismAndANullTask() {
        assertThrows(IllegalArgumentException.class, () -> WorkStealingPool.create(0));
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            assertThrows(NullPointerException.class, () -> pool.submit(null));
            assertThrows(IllegalArgumentException.class, () -> pool.awaitTermination(-1, TimeUnit.SECONDS));
        }
    }
}
