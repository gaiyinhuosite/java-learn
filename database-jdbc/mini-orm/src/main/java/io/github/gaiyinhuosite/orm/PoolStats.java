package io.github.gaiyinhuosite.orm;

/**
 * A point-in-time snapshot. {@code live} counts physical connections toward {@code maxSize},
 * including ones idle, checked out, or in the middle of being opened. {@code totalCreated} only
 * goes up. {@code leaksDetected} counts borrowings that stayed out past the leak threshold, one
 * warning per checkout.
 */
public record PoolStats(
        int minSize,
        int maxSize,
        int idle,
        int active,
        int waiting,
        int live,
        int totalCreated,
        long borrowTimeouts,
        long leaksDetected,
        long validationFailures) {}
