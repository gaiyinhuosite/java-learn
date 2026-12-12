package io.github.gaiyinhuosite.scheduler;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class DagSchedulerTest {

    @Test
    void emptyGraphCompletes() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagResult result = new DagScheduler(pool).execute();
            assertTrue(result.tasks().isEmpty());
        }
    }

    @Test
    void chainRunsInDependencyOrder() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            Set<String> finished = ConcurrentHashMap.newKeySet();
            AtomicReference<String> violation = new AtomicReference<>();
            addChecked(dag, "a", List.of(), finished, violation);
            addChecked(dag, "b", List.of("a"), finished, violation);
            addChecked(dag, "c", List.of("b"), finished, violation);
            DagResult result = dag.execute();
            assertNull(violation.get());
            assertEquals(List.of("a", "b", "c"), ids(result));
            assertEquals(TaskStatus.SUCCESS, result.task("c").status());
            assertEquals("c", result.result("c"));
        }
    }

    @Test
    @Timeout(20)
    void diamondRunsTheMiddleBranchesInParallelAndJoinsAfterBoth() throws Exception {
        CyclicBarrier both = new CyclicBarrier(2);
        try (WorkStealingPool pool = WorkStealingPool.create(2)) {
            DagScheduler dag = new DagScheduler(pool);
            Set<String> finished = ConcurrentHashMap.newKeySet();
            dag.addTask("a", List.of(), () -> {
                finished.add("a");
                return "a";
            });
            dag.addTask("b", List.of("a"), join(both, finished, "b"));
            dag.addTask("c", List.of("a"), join(both, finished, "c"));
            dag.addTask("d", List.of("b", "c"), () -> {
                assertTrue(finished.contains("b"));
                assertTrue(finished.contains("c"));
                finished.add("d");
                return "d";
            });
            DagResult result = dag.execute();
            assertEquals("d", result.result("d"));
            assertTrue(result.task("b").workerId() >= 0);
            assertTrue(result.task("c").workerId() >= 0);
            assertTrue(result.task("d").durationNanos() >= 0L);
        }
    }

    @Test
    void singleWorkerStillCompletesADiamond() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            Set<String> finished = ConcurrentHashMap.newKeySet();
            AtomicReference<String> violation = new AtomicReference<>();
            addChecked(dag, "a", List.of(), finished, violation);
            addChecked(dag, "b", List.of("a"), finished, violation);
            addChecked(dag, "c", List.of("a"), finished, violation);
            addChecked(dag, "d", List.of("b", "c"), finished, violation);
            dag.execute();
            assertNull(violation.get());
            assertEquals(4, finished.size());
        }
    }

    @Test
    void selfCycleNamesTheNodeTwice() {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            CycleDetectedException cycle = assertThrows(
                    CycleDetectedException.class,
                    () -> dag.addTask("a", List.of("a"), () -> "a"));
            assertEquals(List.of("a", "a"), cycle.cyclePath());
            assertEquals("cycle detected: a -> a", cycle.getMessage());
        }
    }

    @Test
    void twoNodeCycleIsReportedOnTheClosingEdge() {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("a", List.of("b"), () -> "a");
            CycleDetectedException cycle = assertThrows(
                    CycleDetectedException.class,
                    () -> dag.addTask("b", List.of("a"), () -> "b"));
            assertEquals(List.of("a", "b", "a"), cycle.cyclePath());
        }
    }

    @Test
    void cyclePathExcludesTheWalkThatEnteredIt() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            AtomicBoolean ran = new AtomicBoolean();
            dag.addTask("x", List.of(), () -> {
                ran.set(true);
                return "x";
            });
            dag.addTask("a", List.of("x", "c"), () -> "a");
            dag.addTask("b", List.of("a"), () -> "b");
            CycleDetectedException cycle = assertThrows(
                    CycleDetectedException.class,
                    () -> dag.addTask("c", List.of("b"), () -> "c"));
            assertEquals(List.of("a", "b", "c", "a"), cycle.cyclePath());
            dag.addTask("c", List.of(), () -> "c");
            DagResult result = dag.execute();
            assertEquals("c", result.result("c"));
            assertEquals("a", result.result("a"));
            assertTrue(ran.get());
            assertFalse(result.tasks().stream().anyMatch(task -> task.taskId().equals("missing")));
        }
    }

    @Test
    void rejectedCycleLeavesTheEarlierTaskRunnable() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("ok", List.of(), () -> "yes");
            assertThrows(CycleDetectedException.class, () -> dag.addTask("bad", List.of("bad"), () -> "no"));
            DagResult result = dag.execute();
            assertEquals("yes", result.result("ok"));
            assertEquals(1, result.tasks().size());
        }
    }

    @Test
    void unknownDependencyRunsNothing() {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            AtomicBoolean ran = new AtomicBoolean();
            dag.addTask("a", List.of("missing"), () -> {
                ran.set(true);
                return "a";
            });
            IllegalArgumentException error = assertThrows(IllegalArgumentException.class, dag::execute);
            assertTrue(error.getMessage().contains("missing"));
            assertTrue(error.getMessage().contains("a"));
            assertFalse(ran.get());
        }
    }

    @Test
    void duplicateIdsDependenciesAndBlankIdsAreRejected() {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("a", List.of(), () -> "a");
            assertThrows(IllegalArgumentException.class, () -> dag.addTask("a", List.of(), () -> "again"));
            assertThrows(IllegalArgumentException.class, () -> dag.addTask("b", List.of("a", "a"), () -> "b"));
            assertThrows(IllegalArgumentException.class, () -> dag.addTask(" ", List.of(), () -> "blank"));
            assertThrows(NullPointerException.class, () -> dag.addTask(null, List.of(), () -> "n"));
            assertThrows(NullPointerException.class, () -> dag.addTask("c", null, () -> "n"));
            assertThrows(NullPointerException.class, () -> dag.addTask("c", List.of(), null));
        }
    }

    @Test
    @Timeout(20)
    void failureCancelsDownstreamAndLetsAnIndependentBranchFinish() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(4)) {
            DagScheduler dag = new DagScheduler(pool);
            AtomicBoolean cRan = new AtomicBoolean();
            AtomicBoolean dRan = new AtomicBoolean();
            AtomicBoolean eRan = new AtomicBoolean();
            dag.addTask("a", List.of(), () -> "a");
            dag.addTask("b", List.of("a"), () -> {
                throw new IllegalStateException("boom");
            });
            dag.addTask("c", List.of("b"), () -> {
                cRan.set(true);
                return "c";
            });
            dag.addTask("d", List.of("c"), () -> {
                dRan.set(true);
                return "d";
            });
            dag.addTask("e", List.of(), () -> {
                eRan.set(true);
                return "e";
            });
            DagExecutionException error = assertThrows(DagExecutionException.class, dag::execute);
            assertEquals("b", error.taskId());
            assertEquals(List.of("c", "d"), error.cancelledTaskIds());
            assertEquals("boom", error.getCause().getMessage());
            assertEquals(TaskStatus.FAILED, error.result().task("b").status());
            assertTrue(error.result().task("b").workerId() >= 0);
            assertEquals(TaskStatus.CANCELLED, error.result().task("c").status());
            assertEquals(-1, error.result().task("c").workerId());
            assertEquals(0L, error.result().task("d").durationNanos());
            assertEquals(TaskStatus.SUCCESS, error.result().task("e").status());
            assertFalse(cRan.get());
            assertFalse(dRan.get());
            assertTrue(eRan.get());
            assertFalse(error.result().hasResult("b"));
        }
    }

    @Test
    @Timeout(20)
    void diamondCancelsTheJoinWhenOneSideFails() throws Exception {
        CountDownLatch bEntered = new CountDownLatch(1);
        AtomicBoolean cRan = new AtomicBoolean();
        AtomicBoolean dRan = new AtomicBoolean();
        try (WorkStealingPool pool = WorkStealingPool.create(4)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("a", List.of(), () -> "a");
            dag.addTask("b", List.of("a"), () -> {
                bEntered.countDown();
                throw new IllegalStateException("boom");
            });
            dag.addTask("c", List.of("a"), () -> {
                try {
                    if (!bEntered.await(5, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("b did not start");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                }
                cRan.set(true);
                return "c";
            });
            dag.addTask("d", List.of("b", "c"), () -> {
                dRan.set(true);
                return "d";
            });
            DagExecutionException error = assertThrows(DagExecutionException.class, dag::execute);
            assertEquals("b", error.taskId());
            assertEquals(List.of("d"), error.cancelledTaskIds());
            assertTrue(cRan.get());
            assertFalse(dRan.get());
            assertEquals(TaskStatus.SUCCESS, error.result().task("c").status());
            assertEquals("c", error.result().result("c"));
        }
    }

    @Test
    @Timeout(20)
    void independentFailuresAreBothRecordedAndTheEarlierIdIsReported() {
        try (WorkStealingPool pool = WorkStealingPool.create(2)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("a", List.of(), () -> {
                throw new IllegalStateException("a");
            });
            dag.addTask("b", List.of(), () -> {
                throw new IllegalStateException("b");
            });
            DagExecutionException error = assertThrows(DagExecutionException.class, dag::execute);
            assertEquals("a", error.taskId());
            assertEquals("a", error.getCause().getMessage());
            assertTrue(error.cancelledTaskIds().isEmpty());
            assertEquals(TaskStatus.FAILED, error.result().task("a").status());
            assertEquals(TaskStatus.FAILED, error.result().task("b").status());
        }
    }

    @Test
    void nullSupplierResultIsKept() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("a", List.of(), () -> null);
            DagResult result = dag.execute();
            assertTrue(result.hasResult("a"));
            assertNull(result.result("a"));
        }
    }

    @Test
    void executeTwiceAndAddAfterStartAreRejected() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            DagScheduler dag = new DagScheduler(pool);
            dag.addTask("a", List.of(), () -> "a");
            dag.execute();
            assertThrows(IllegalStateException.class, dag::execute);
            assertThrows(IllegalStateException.class, () -> dag.addTask("b", List.of(), () -> "b"));
        }
    }

    @Test
    @Timeout(20)
    void executeRefusesToBlockAWorkerOfTheSamePool() throws Exception {
        try (WorkStealingPool pool = WorkStealingPool.create(1)) {
            AtomicReference<Throwable> failure = new AtomicReference<>();
            pool.submit(() -> {
                try {
                    new DagScheduler(pool).execute();
                } catch (Throwable thrown) {
                    failure.set(thrown);
                }
                return null;
            }).get(5, TimeUnit.SECONDS);
            assertTrue(failure.get() instanceof IllegalStateException);
        }
    }

    @Test
    @Timeout(30)
    void layeredGraphRespectsEdgesAndRunsEveryNode() throws Exception {
        int layers = 10;
        int width = 6;
        try (WorkStealingPool pool = WorkStealingPool.create(4)) {
            DagScheduler dag = new DagScheduler(pool);
            Set<String> finished = ConcurrentHashMap.newKeySet();
            AtomicReference<String> violation = new AtomicReference<>();
            AtomicInteger ran = new AtomicInteger();
            for (int layer = 0; layer < layers; layer++) {
                for (int index = 0; index < width; index++) {
                    String id = id(layer, index);
                    List<String> deps = new ArrayList<>();
                    if (layer > 0) {
                        deps.add(id(layer - 1, index));
                        deps.add(id(layer - 1, (index + 1) % width));
                    }
                    dag.addTask(id, deps, () -> {
                        for (String dependency : deps) {
                            if (!finished.contains(dependency)) {
                                violation.compareAndSet(null, id + " before " + dependency);
                            }
                        }
                        finished.add(id);
                        ran.incrementAndGet();
                        return id;
                    });
                }
            }
            DagResult result = dag.execute();
            assertNull(violation.get());
            assertEquals(layers * width, ran.get());
            assertEquals(layers * width, result.tasks().size());
            assertEquals(id(layers - 1, 0), result.result(id(layers - 1, 0)));
            int steals = 0;
            for (TaskStat task : result.tasks()) {
                assertEquals(TaskStatus.SUCCESS, task.status());
                assertTrue(task.workerId() >= 0);
                steals += task.stealCount();
            }
            assertEquals(pool.stats().steals(), steals);
        }
    }

    private static void addChecked(
            DagScheduler dag,
            String id,
            List<String> dependencies,
            Set<String> finished,
            AtomicReference<String> violation) {
        dag.addTask(id, dependencies, () -> {
            for (String dependency : dependencies) {
                if (!finished.contains(dependency)) {
                    violation.compareAndSet(null, id + " before " + dependency);
                }
            }
            finished.add(id);
            return id;
        });
    }

    private static Supplier<String> join(CyclicBarrier barrier, Set<String> finished, String id) {
        return () -> {
            if (!finished.contains("a")) {
                throw new IllegalStateException(id + " before a");
            }
            try {
                barrier.await(5, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new IllegalStateException(id + " did not overlap", failure);
            }
            finished.add(id);
            return id;
        };
    }

    private static List<String> ids(DagResult result) {
        List<String> ids = new ArrayList<>();
        for (TaskStat task : result.tasks()) {
            ids.add(task.taskId());
        }
        return ids;
    }

    private static String id(int layer, int index) {
        return layer + "-" + index;
    }
}
