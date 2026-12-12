package io.github.gaiyinhuosite.scheduler;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Directed acyclic graph of tasks, executed on a {@link WorkStealingPool}.
 *
 * <p>An edge {@code dependency -> task} means the dependency runs first. {@link #addTask} rejects
 * a new edge that closes a cycle and leaves the previous graph in place. The reported path is only
 * the cycle. Missing dependencies are allowed until {@link #execute}, which checks them before any
 * task starts.
 *
 * <p>Ready tasks run in parallel. A worker that finishes a task pushes newly ready successors onto
 * its own deque, and idle workers steal them. If a task throws, every transitive successor that
 * has not started is cancelled and its supplier is not called. Branches that do not depend on the
 * failure still run. {@link #execute} then throws {@link DagExecutionException} with telemetry for
 * every node.
 *
 * <p>Build the graph from one thread. {@link #execute} must not run on a worker of the same pool:
 * it waits for the graph, and that worker would be unable to help.
 */
public final class DagScheduler {

    private static final int PENDING = 0;
    private static final int QUEUED = 1;
    private static final int RUNNING = 2;
    private static final int SUCCESS = 3;
    private static final int FAILED = 4;
    private static final int CANCELLED = 5;

    private final WorkStealingPool pool;
    private final Object graph = new Object();
    private final Map<String, Node> nodes = new LinkedHashMap<>();

    private boolean started;
    private CountDownLatch done;

    public DagScheduler(WorkStealingPool pool) {
        this.pool = Objects.requireNonNull(pool, "pool");
    }

    public void addTask(String id, List<String> dependencies, Supplier<?> task) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(dependencies, "dependencies");
        Objects.requireNonNull(task, "task");
        if (id.isBlank()) {
            throw new IllegalArgumentException("task id is blank");
        }
        List<String> deps = List.copyOf(dependencies);
        Set<String> unique = new HashSet<>();
        for (String dependency : deps) {
            if (!unique.add(dependency)) {
                throw new IllegalArgumentException(
                        "duplicate dependency \"" + dependency + "\" of task \"" + id + "\"");
            }
        }
        synchronized (graph) {
            if (started) {
                throw new IllegalStateException("dag already started");
            }
            if (nodes.containsKey(id)) {
                throw new IllegalArgumentException("duplicate task \"" + id + "\"");
            }
            nodes.put(id, new Node(id, deps, task));
            try {
                detectCycles();
            } catch (CycleDetectedException cycle) {
                nodes.remove(id);
                throw cycle;
            }
        }
    }

    public DagResult execute() throws InterruptedException {
        List<Node> roots;
        synchronized (graph) {
            if (started) {
                throw new IllegalStateException("dag already started");
            }
            if (pool.ownsCurrentThread()) {
                throw new IllegalStateException("execute cannot run on a worker of this pool");
            }
            validateDependencies();
            detectCycles();
            if (nodes.isEmpty()) {
                started = true;
                return new DagResult(List.of(), Map.of());
            }
            link();
            done = new CountDownLatch(nodes.size());
            started = true;
            roots = new ArrayList<>();
            for (Node node : nodes.values()) {
                if (node.predecessors.isEmpty()) {
                    roots.add(node);
                }
            }
        }
        for (Node root : roots) {
            schedule(root);
        }
        try {
            done.await();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw interrupted;
        }
        return finish();
    }

    private void validateDependencies() {
        for (Node node : nodes.values()) {
            for (String dependency : node.dependencyIds) {
                if (!nodes.containsKey(dependency)) {
                    throw new IllegalArgumentException(
                            "unknown dependency \"" + dependency + "\" of task \"" + node.id + "\"");
                }
            }
        }
    }

    private void link() {
        for (Node node : nodes.values()) {
            node.predecessors.clear();
            node.successors.clear();
        }
        for (Node node : nodes.values()) {
            for (String dependency : node.dependencyIds) {
                Node predecessor = nodes.get(dependency);
                predecessor.successors.add(node);
                node.predecessors.add(predecessor);
            }
        }
        for (Node node : nodes.values()) {
            node.pending.set(node.predecessors.size());
        }
    }

    /**
     * Depth-first search on precedence edges ({@code dependency -> task}). A back edge to a gray
     * node is a cycle. The path starts at that node, not at the root of the search.
     */
    private void detectCycles() {
        Map<String, List<String>> outgoing = new LinkedHashMap<>();
        for (String id : nodes.keySet()) {
            outgoing.put(id, new ArrayList<>());
        }
        for (Node node : nodes.values()) {
            for (String dependency : node.dependencyIds) {
                List<String> successors = outgoing.get(dependency);
                if (successors != null) {
                    successors.add(node.id);
                }
            }
        }
        Map<String, Color> color = new HashMap<>();
        for (String id : nodes.keySet()) {
            if (color.get(id) != Color.BLACK) {
                walk(id, outgoing, color, new ArrayList<>());
            }
        }
    }

    private void walk(String id, Map<String, List<String>> outgoing, Map<String, Color> color, List<String> stack) {
        color.put(id, Color.GRAY);
        stack.add(id);
        for (String successor : outgoing.get(id)) {
            Color seen = color.get(successor);
            if (seen == Color.GRAY) {
                int from = stack.indexOf(successor);
                List<String> cycle = new ArrayList<>(stack.subList(from, stack.size()));
                cycle.add(successor);
                throw new CycleDetectedException(cycle);
            }
            if (seen != Color.BLACK) {
                walk(successor, outgoing, color, stack);
            }
        }
        stack.remove(stack.size() - 1);
        color.put(id, Color.BLACK);
    }

    private void schedule(Node node) {
        if (!node.status.compareAndSet(PENDING, QUEUED)) {
            return;
        }
        try {
            pool.submitLocal(() -> {
                runNode(node);
                return null;
            });
        } catch (Throwable failure) {
            node.error = failure;
            node.workerId = -1;
            node.durationNanos = 0L;
            node.stealCount = 0;
            node.status.set(FAILED);
            done.countDown();
            cancelDownstream(node);
        }
    }

    private void runNode(Node node) {
        node.status.set(RUNNING);
        long start = System.nanoTime();
        int workerId = WorkStealingPool.currentWorkerId();
        int steals = WorkStealingPool.currentStealCount();
        Throwable failure = null;
        try {
            node.result = node.supplier.get();
        } catch (Throwable thrown) {
            failure = thrown;
        }
        node.durationNanos = Math.max(0L, System.nanoTime() - start);
        node.workerId = workerId;
        node.stealCount = steals;
        if (failure == null) {
            node.status.set(SUCCESS);
            scheduleReady(node);
        } else {
            node.error = failure;
            node.status.set(FAILED);
            cancelDownstream(node);
        }
        done.countDown();
        if (failure != null) {
            rethrow(failure);
        }
    }

    private void scheduleReady(Node node) {
        for (Node successor : node.successors) {
            if (successor.pending.decrementAndGet() == 0) {
                schedule(successor);
            }
        }
    }

    private void cancelDownstream(Node node) {
        ArrayDeque<Node> stack = new ArrayDeque<>(node.successors);
        while (!stack.isEmpty()) {
            Node next = stack.removeLast();
            if (!next.status.compareAndSet(PENDING, CANCELLED)) {
                continue;
            }
            next.workerId = -1;
            next.durationNanos = 0L;
            next.stealCount = 0;
            done.countDown();
            stack.addAll(next.successors);
        }
    }

    private DagResult finish() {
        List<TaskStat> stats = new ArrayList<>(nodes.size());
        Map<String, Object> results = new LinkedHashMap<>();
        List<String> cancelled = new ArrayList<>();
        String failedId = null;
        Throwable cause = null;
        for (Node node : nodes.values()) {
            int code = node.status.get();
            TaskStatus status = switch (code) {
                case SUCCESS -> TaskStatus.SUCCESS;
                case FAILED -> TaskStatus.FAILED;
                case CANCELLED -> TaskStatus.CANCELLED;
                default -> throw new IllegalStateException("task \"" + node.id + "\" did not finish");
            };
            stats.add(new TaskStat(node.id, status, node.durationNanos, node.workerId, node.stealCount));
            if (status == TaskStatus.SUCCESS) {
                results.put(node.id, node.result);
            } else if (status == TaskStatus.FAILED && failedId == null) {
                failedId = node.id;
                cause = node.error;
            } else if (status == TaskStatus.CANCELLED) {
                cancelled.add(node.id);
            }
        }
        DagResult result = new DagResult(stats, results);
        if (failedId != null) {
            throw new DagExecutionException(failedId, cancelled, result, cause);
        }
        return result;
    }

    private static void rethrow(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            throw runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        throw new IllegalStateException(failure);
    }

    private enum Color {
        GRAY,
        BLACK
    }

    private static final class Node {
        final String id;
        final List<String> dependencyIds;
        final Supplier<?> supplier;
        final List<Node> predecessors = new ArrayList<>();
        final List<Node> successors = new ArrayList<>();
        final AtomicInteger pending = new AtomicInteger();
        final AtomicInteger status = new AtomicInteger(PENDING);

        Object result;
        Throwable error;
        long durationNanos;
        int workerId = -1;
        int stealCount;

        Node(String id, List<String> dependencyIds, Supplier<?> supplier) {
            this.id = id;
            this.dependencyIds = dependencyIds;
            this.supplier = supplier;
        }
    }
}
