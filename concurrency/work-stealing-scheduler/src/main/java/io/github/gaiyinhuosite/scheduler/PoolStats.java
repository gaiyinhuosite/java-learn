package io.github.gaiyinhuosite.scheduler;

/**
 * Snapshot of a {@link WorkStealingPool}. {@code pending} counts tasks accepted and not yet
 * finished, including tasks that are still queued. {@code steals} counts tasks taken from another
 * worker's deque. Polls of the external injection queue are not steals.
 */
public record PoolStats(
        int parallelism,
        long submitted,
        long completed,
        long steals,
        long parks,
        int pending) {
}
