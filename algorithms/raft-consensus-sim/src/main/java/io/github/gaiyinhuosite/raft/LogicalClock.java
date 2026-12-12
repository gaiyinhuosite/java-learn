package io.github.gaiyinhuosite.raft;

/**
 * Discrete logical clock. Time advances only when {@link RaftCluster} ticks, so an election and a
 * packet delay are a fixed number of steps and do not depend on wall-clock scheduling.
 */
public final class LogicalClock {

    private int now;

    LogicalClock() {
    }

    /** Current tick. Zero before the cluster has stepped. */
    public int now() {
        return now;
    }

    int tick() {
        now++;
        return now;
    }
}
