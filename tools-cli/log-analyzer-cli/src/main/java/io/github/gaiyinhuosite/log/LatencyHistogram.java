package io.github.gaiyinhuosite.log;

/**
 * Fixed-size latency histogram. The sample list is not retained, so memory stays constant as the
 * file grows.
 *
 * <p>Values in {@code [0, 1024)} each have their own bucket. A percentile that lands there is the
 * same value nearest-rank would return on the sorted samples. From 1024 ms up to {@code 2^30} ms,
 * every power-of-two range is split into 64 buckets. The value reported for a coarse bucket is its
 * inclusive upper bound, so the result is never below the true sample and the gap is less than one
 * bucket width. That width is {@code 1/64} of the power-of-two floor, and the relative error is
 * under {@code 1/64} (about 1.56%). Latencies at or above {@code 2^30} ms share one overflow
 * bucket and are reported as {@code 2^30}.
 *
 * <p>Nearest rank: the percentile {@code p} is the sample at position {@code ceil(p/100 * N)} when
 * samples are sorted ascending and positions start at 1. For {@code N = 100} and values {@code
 * 1..100}, P50 is 50, P95 is 95, and P99 is 99.
 */
public final class LatencyHistogram {

    static final int EXACT_LIMIT = 1024;
    static final int SUB_BUCKETS = 64;
    static final int MIN_MAGNITUDE = 10;
    static final int MAX_MAGNITUDE = 30;

    private static final int COARSE_MAGNITUDES = MAX_MAGNITUDE - MIN_MAGNITUDE;
    private static final int OVERFLOW_INDEX = EXACT_LIMIT + COARSE_MAGNITUDES * SUB_BUCKETS;

    private final long[] counts = new long[OVERFLOW_INDEX + 1];
    private long total;

    public void add(long latencyMs) {
        if (latencyMs < 0) {
            throw new IllegalArgumentException("latencyMs: " + latencyMs);
        }
        counts[indexOf(latencyMs)]++;
        total++;
    }

    public long total() {
        return total;
    }

    public Long p50() {
        return percentile(50);
    }

    public Long p95() {
        return percentile(95);
    }

    public Long p99() {
        return percentile(99);
    }

    /**
     * Nearest-rank percentile for {@code percent} in {@code 1..100}. Returns null when no samples
     * have been added.
     */
    public Long percentile(int percent) {
        if (percent < 1 || percent > 100) {
            throw new IllegalArgumentException("percent: " + percent);
        }
        if (total == 0) {
            return null;
        }
        long rank = (percent * total + 99) / 100;
        long seen = 0;
        for (int i = 0; i < counts.length; i++) {
            seen += counts[i];
            if (seen >= rank) {
                return representative(i);
            }
        }
        throw new IllegalStateException("histogram counts do not add up to " + total);
    }

    private static int indexOf(long latencyMs) {
        if (latencyMs < EXACT_LIMIT) {
            return (int) latencyMs;
        }
        if (latencyMs >= (1L << MAX_MAGNITUDE)) {
            return OVERFLOW_INDEX;
        }
        int magnitude = 63 - Long.numberOfLeadingZeros(latencyMs);
        long base = 1L << magnitude;
        long width = base / SUB_BUCKETS;
        long offset = (latencyMs - base) / width;
        int magnitudeIndex = magnitude - MIN_MAGNITUDE;
        return EXACT_LIMIT + magnitudeIndex * SUB_BUCKETS + (int) offset;
    }

    private static long representative(int index) {
        if (index < EXACT_LIMIT) {
            return index;
        }
        if (index >= OVERFLOW_INDEX) {
            return 1L << MAX_MAGNITUDE;
        }
        int relative = index - EXACT_LIMIT;
        int magnitude = MIN_MAGNITUDE + relative / SUB_BUCKETS;
        int offset = relative % SUB_BUCKETS;
        long base = 1L << magnitude;
        long width = base / SUB_BUCKETS;
        long lower = base + offset * width;
        return lower + width - 1;
    }
}
