package io.github.gaiyinhuosite.pool;

/**
 * Point-in-time counters. The pool does not update a snapshot after it has been returned.
 *
 * <p>{@code total} is physical connections the pool still owns: idle, checked out, or reserved
 * while a new one is being opened. After the open finishes, {@code total == active + idle}.
 * {@code totalBorrowed} counts successful checkouts. {@code totalCreated} counts connections
 * accepted into the pool. {@code totalEvicted} counts connections dropped for idle timeout, max
 * lifetime, a failed validation, or a failed reset. {@code leakCount} counts checkouts reported
 * once each.
 */
public record PoolStats(
        int total,
        int active,
        int idle,
        int waitingThreads,
        long totalBorrowed,
        long totalCreated,
        long totalEvicted,
        long leakCount) {}
