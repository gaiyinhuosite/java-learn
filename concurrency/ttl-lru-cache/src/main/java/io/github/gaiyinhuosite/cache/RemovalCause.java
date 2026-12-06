package io.github.gaiyinhuosite.cache;

/** Why an entry left the cache. */
public enum RemovalCause {
    /** {@code put} overwrote a live entry. */
    REPLACED,
    /** The entry's TTL elapsed. */
    EXPIRED,
    /** The entry was the least recently used and the cache was over capacity. */
    EVICTED,
    /** {@code remove} or {@code clear}. */
    EXPLICIT
}
