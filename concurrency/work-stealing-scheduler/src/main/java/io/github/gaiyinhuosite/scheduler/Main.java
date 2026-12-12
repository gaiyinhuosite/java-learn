package io.github.gaiyinhuosite.scheduler;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Supplier;

/**
 * Runs a small extract-transform-load graph and prints per-task telemetry plus per-worker steal
 * counts.
 *
 * <p>Usage: {@code mvn -q -DskipTests compile exec:java} or {@code java ... Main [parallelism]}.
 */
public final class Main {

    private static final int SHARDS = 8;
    private static final long STAGE_NANOS = 2_000_000L;

    private Main() {
    }

    public static void main(String[] args) throws InterruptedException {
        System.out.print(run(parallelism(args)));
    }

    public static String run(int parallelism) throws InterruptedException {
        if (parallelism < 1) {
            throw new IllegalArgumentException("parallelism must be at least 1");
        }
        try (WorkStealingPool pool = WorkStealingPool.create(parallelism)) {
            DagScheduler dag = new DagScheduler(pool);
            build(dag);
            DagResult result = dag.execute();
            return format(result, pool);
        }
    }

    static int parallelism(String[] args) {
        if (args.length > 1) {
            throw new IllegalArgumentException("usage: Main [parallelism]");
        }
        if (args.length == 0) {
            return Math.max(2, Runtime.getRuntime().availableProcessors());
        }
        int value = Integer.parseInt(args[0]);
        if (value < 1) {
            throw new IllegalArgumentException("parallelism must be at least 1");
        }
        return value;
    }

    private static void build(DagScheduler dag) {
        dag.addTask("discover", List.of(), stage("discover"));
        List<String> cleans = new ArrayList<>(SHARDS);
        List<String> audits = new ArrayList<>(SHARDS);
        for (int shard = 0; shard < SHARDS; shard++) {
            String extract = "extract.shard." + shard;
            String clean = "clean.shard." + shard;
            String audit = "audit.shard." + shard;
            dag.addTask(extract, List.of("discover"), stage(extract));
            dag.addTask(clean, List.of(extract), stage(clean));
            dag.addTask(audit, List.of(clean), stage(audit));
            cleans.add(clean);
            audits.add(audit);
        }
        dag.addTask("merge", cleans, stage("merge"));
        List<String> publishDeps = new ArrayList<>(audits.size() + 1);
        publishDeps.add("merge");
        publishDeps.addAll(audits);
        dag.addTask("publish", publishDeps, stage("publish"));
    }

    private static Supplier<Integer> stage(String id) {
        return () -> {
            int hash = id.hashCode();
            for (int i = 0; i < 2_000; i++) {
                hash = hash * 31 + i;
            }
            LockSupport.parkNanos(STAGE_NANOS);
            return hash;
        };
    }

    private static String format(DagResult result, WorkStealingPool pool) {
        StringBuilder out = new StringBuilder();
        List<WorkerStats> workers = pool.workerStats();
        PoolStats stats = pool.stats();
        out.append(String.format(Locale.ROOT, "work-stealing etl  parallelism=%d  tasks=%d%n",
                pool.parallelism(), result.tasks().size()));
        out.append(String.format(Locale.ROOT, "%-18s %-9s %6s %6s %8s%n",
                "task", "status", "worker", "steal", "us"));
        int checksum = 0;
        for (TaskStat task : result.tasks()) {
            long micros = task.durationNanos() / 1_000L;
            out.append(String.format(Locale.ROOT, "%-18s %-9s %6d %6d %8d%n",
                    task.taskId(), task.status(), task.workerId(), task.stealCount(), micros));
            if (result.hasResult(task.taskId()) && result.result(task.taskId()) instanceof Integer value) {
                checksum ^= value;
            }
        }
        long executed = 0L;
        for (WorkerStats worker : workers) {
            executed += worker.executed();
        }
        out.append(String.format(Locale.ROOT, "%-8s %10s %8s %8s %8s%n",
                "worker", "executed", "steals", "parks", "share"));
        for (WorkerStats worker : workers) {
            double share = executed == 0L ? 0.0 : (100.0 * worker.executed() / executed);
            out.append(String.format(Locale.ROOT, "%-8d %10d %8d %8d %7.1f%%%n",
                    worker.workerId(), worker.executed(), worker.steals(), worker.parks(), share));
        }
        out.append(String.format(Locale.ROOT,
                "submitted=%d completed=%d steals=%d parks=%d pending=%d%n",
                stats.submitted(), stats.completed(), stats.steals(), stats.parks(), stats.pending()));
        out.append(String.format(Locale.ROOT, "checksum=%d%n", checksum));
        return out.toString();
    }
}
