package io.github.gaiyinhuosite.ratelimit;

/**
 * Admission counters for one key or for a whole {@link KeyedRateLimiterRegistry}.
 * A snapshot is a pair of reads, not a lock-step sample.
 */
public record MetricsSnapshot(long allowed, long rejected) {

    public static final MetricsSnapshot EMPTY = new MetricsSnapshot(0L, 0L);

    public MetricsSnapshot {
        if (allowed < 0L || rejected < 0L) {
            throw new IllegalArgumentException("counts must be non-negative");
        }
    }

    /** Rejected calls divided by all calls. Zero when nothing has been recorded. */
    public double rejectionRate() {
        if (allowed == 0L && rejected == 0L) {
            return 0.0d;
        }
        return (double) rejected / ((double) allowed + (double) rejected);
    }
}
