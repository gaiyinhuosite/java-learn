package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lock-free leaky bucket as a water level. The bucket starts empty, so a quiet caller can pour in
 * {@code capacity} permits at once. Accepted permits raise the level; the level then falls
 * continuously at {@code permits} per {@code per}. A request that would overflow the burst cap is
 * rejected.
 *
 * <p>This is the dual of {@link TokenBucketRateLimiter}: water = capacity − tokens, for the same
 * capacity and rate. Admission counts match. {@code resetAtNanos} here is when the bucket is empty
 * again, not when a token bucket would be full.
 *
 * <p>Level and the drain timestamp are one {@link State} swapped by {@link AtomicReference}. The
 * reject path does not publish, so a drain that has not yet freed a whole permit is not truncated.
 * While the clock is frozen, concurrent callers admit at most {@code capacity} permits.
 */
public final class LeakyBucketRateLimiter implements RateLimiter {

    private final long capacity;
    private final long capacityScaled;
    private final long scaledPerPeriod;
    private final long periodNanos;
    private final NanoClock clock;
    private final AtomicReference<State> state;

    private LeakyBucketRateLimiter(long capacity, long scaledPerPeriod, long periodNanos, NanoClock clock) {
        this.capacity = capacity;
        this.capacityScaled = capacity * RateMath.SCALE;
        this.scaledPerPeriod = scaledPerPeriod;
        this.periodNanos = periodNanos;
        this.clock = clock;
        this.state = new AtomicReference<>(new State(0L, clock.nanoTime()));
    }

    public static LeakyBucketRateLimiter create(long capacity, long permits, Duration per) {
        return create(capacity, permits, per, NanoClock.SYSTEM);
    }

    /**
     * @param capacity burst cap, the most water the bucket will hold
     * @param permits  water removed each {@code per}
     */
    public static LeakyBucketRateLimiter create(long capacity, long permits, Duration per, NanoClock clock) {
        RateMath.scalePermits(capacity, "capacity");
        long scaledPerPeriod = RateMath.scalePermits(permits, "permits");
        long periodNanos = RateMath.positiveNanos(per, "per");
        RateMath.requireClock(clock);
        return new LeakyBucketRateLimiter(capacity, scaledPerPeriod, periodNanos, clock);
    }

    @Override
    public RateLimitDecision tryAcquire() {
        return tryAcquire(1);
    }

    @Override
    public RateLimitDecision tryAcquire(int permits) {
        RateMath.requirePositivePermits(permits, capacity);
        long need = permits * RateMath.SCALE;
        while (true) {
            State current = state.get();
            long now = clock.nanoTime();
            long stamp = Math.max(now, current.updatedAtNanos);
            long level = projected(current.levelScaled, RateMath.monotonicElapsed(stamp, current.updatedAtNanos));
            if (level <= capacityScaled - need) {
                long updated = level + need;
                if (state.compareAndSet(current, new State(updated, stamp))) {
                    return Decisions.allow(freePermits(updated), capacity, resetAt(updated, stamp));
                }
                continue;
            }
            if (state.get() != current) {
                continue;
            }
            long overflow = level + need - capacityScaled;
            return Decisions.reject(
                    freePermits(level),
                    RateMath.mulDivCeil(overflow, periodNanos, scaledPerPeriod),
                    capacity,
                    resetAt(level, stamp));
        }
    }

    @Override
    public long limit() {
        return capacity;
    }

    private long projected(long levelScaled, long elapsed) {
        if (elapsed <= 0L || levelScaled == 0L) {
            return levelScaled;
        }
        long drained = RateMath.mulDivFloor(elapsed, scaledPerPeriod, periodNanos);
        if (drained >= levelScaled) {
            return 0L;
        }
        return levelScaled - drained;
    }

    private long freePermits(long levelScaled) {
        return (capacityScaled - levelScaled) / RateMath.SCALE;
    }

    private long resetAt(long levelScaled, long stamp) {
        if (levelScaled <= 0L) {
            return stamp;
        }
        return RateMath.saturatingAdd(stamp, RateMath.mulDivCeil(levelScaled, periodNanos, scaledPerPeriod));
    }

    /** Water level and the clock reading it was computed from, swapped together. */
    private record State(long levelScaled, long updatedAtNanos) {
    }
}
