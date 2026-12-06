package io.github.gaiyinhuosite.cache;

/**
 * Point-in-time counters. The cache does not update a snapshot after it has been returned.
 */
public record CacheStats(
        long hitCount,
        long missCount,
        long putCount,
        long evictionCount,
        long expirationCount,
        long removalCount) {

    public long requestCount() {
        return hitCount + missCount;
    }

    /** {@code 0} when nothing has been read yet. */
    public double hitRate() {
        long requests = requestCount();
        if (requests == 0) {
            return 0.0d;
        }
        return (double) hitCount / (double) requests;
    }
}
