package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Exact sliding window. Every admitted request keeps its timestamp and its permit count in a
 * pre-sized ring. A timestamp is inside the window when its age is in {@code [0, window)}.
 *
 * <p>The ring is one structure, so a short {@link ReentrantLock} covers eviction and the insert.
 * The critical section only moves indexes and counters. Slots are allocated up front: the hot path
 * does not allocate the ring, and memory is O(limit). There are at most {@code limit} occupied
 * slots, because each slot holds at least one permit.
 *
 * <p>Nothing is returned until the oldest permits age out. A burst spends the whole budget, then
 * the next permit waits for the full window. While the clock is frozen, concurrent callers admit
 * at most {@code limit} permits.
 */
public final class SlidingWindowLogRateLimiter implements RateLimiter {

    private final long limit;
    private final long windowNanos;
    private final NanoClock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private final long[] timestamps;
    private final int[] counts;
    private int head;
    private int size;
    private long used;

    private SlidingWindowLogRateLimiter(long limit, long windowNanos, NanoClock clock) {
        this.limit = limit;
        this.windowNanos = windowNanos;
        this.clock = clock;
        this.timestamps = new long[(int) limit];
        this.counts = new int[(int) limit];
    }

    public static SlidingWindowLogRateLimiter create(long limit, Duration window) {
        return create(limit, window, NanoClock.SYSTEM);
    }

    public static SlidingWindowLogRateLimiter create(long limit, Duration window, NanoClock clock) {
        if (limit <= 0L || limit > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("limit must be in 1..Integer.MAX_VALUE");
        }
        long windowNanos = RateMath.positiveNanos(window, "window");
        RateMath.requireClock(clock);
        return new SlidingWindowLogRateLimiter(limit, windowNanos, clock);
    }

    @Override
    public RateLimitDecision tryAcquire() {
        return tryAcquire(1);
    }

    @Override
    public RateLimitDecision tryAcquire(int permits) {
        RateMath.requirePositivePermits(permits, limit);
        lock.lock();
        try {
            long now = clock.nanoTime();
            evict(now);
            if (used + permits <= limit) {
                append(stampForInsert(now), permits);
                return Decisions.allow(limit - used, limit, resetAt(now));
            }
            return Decisions.reject(limit - used, retryAfter(permits, now), limit, resetAt(now));
        } finally {
            lock.unlock();
        }
    }

    @Override
    public long limit() {
        return limit;
    }

    private void evict(long now) {
        while (size > 0 && !inside(timestamps[head], now)) {
            used -= counts[head];
            head++;
            if (head == timestamps.length) {
                head = 0;
            }
            size--;
        }
    }

    private boolean inside(long timestamp, long now) {
        long age = now - timestamp;
        if (age < 0L) {
            return true;
        }
        return age < windowNanos;
    }

    /** Keeps the ring ordered when the clock steps backward, so the head stays the oldest. */
    private long stampForInsert(long now) {
        if (size == 0) {
            return now;
        }
        long newest = timestamps[index(size - 1)];
        return now >= newest ? now : newest;
    }

    private void append(long stamp, int permits) {
        int slot = index(size);
        timestamps[slot] = stamp;
        counts[slot] = permits;
        size++;
        used += permits;
    }

    private int index(int logical) {
        int raw = head + logical;
        int length = timestamps.length;
        return raw < length ? raw : raw - length;
    }

    private long retryAfter(int permits, long now) {
        long mustFree = used + permits - limit;
        long freed = 0L;
        long wait = 1L;
        for (int i = 0; i < size; i++) {
            int slot = index(i);
            freed += counts[slot];
            long age = now - timestamps[slot];
            long until = age < 0L ? windowNanos : windowNanos - age;
            if (until < 1L) {
                until = 1L;
            }
            wait = until;
            if (freed >= mustFree) {
                return wait;
            }
        }
        return wait;
    }

    private long resetAt(long now) {
        if (size == 0) {
            return now;
        }
        return RateMath.saturatingAdd(timestamps[index(size - 1)], windowNanos);
    }
}
