package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Lock-free token bucket. The bucket starts full, so a quiet caller can take {@code capacity}
 * permits at once. Refill is continuous: {@code permits} tokens arrive evenly across {@code per}.
 *
 * <p>Balance and the refill timestamp live in one immutable {@link State}. {@link AtomicReference}
 * swaps that pair, so a thread cannot observe a new balance with the previous timestamp. The
 * reject path does not publish a new state. Publishing a truncated refill on every miss would
 * throw away the fractional token that had not reached {@link RateMath#SCALE} yet.
 *
 * <p>While the clock is frozen, concurrent callers admit at most {@code capacity} permits.
 */
public final class TokenBucketRateLimiter implements RateLimiter {

    private final long capacity;
    private final long capacityScaled;
    private final long scaledPerPeriod;
    private final long periodNanos;
    private final NanoClock clock;
    private final AtomicReference<State> state;

    private TokenBucketRateLimiter(long capacity, long scaledPerPeriod, long periodNanos, NanoClock clock) {
        this.capacity = capacity;
        this.capacityScaled = capacity * RateMath.SCALE;
        this.scaledPerPeriod = scaledPerPeriod;
        this.periodNanos = periodNanos;
        this.clock = clock;
        this.state = new AtomicReference<>(new State(capacityScaled, clock.nanoTime()));
    }

    public static TokenBucketRateLimiter create(long capacity, long permits, Duration per) {
        return create(capacity, permits, per, NanoClock.SYSTEM);
    }

    /**
     * @param capacity burst size, also the maximum of one {@code tryAcquire}
     * @param permits  tokens added each {@code per}; the sustained rate is {@code permits/per}
     */
    public static TokenBucketRateLimiter create(long capacity, long permits, Duration per, NanoClock clock) {
        RateMath.scalePermits(capacity, "capacity");
        long scaledPerPeriod = RateMath.scalePermits(permits, "permits");
        long periodNanos = RateMath.positiveNanos(per, "per");
        RateMath.requireClock(clock);
        return new TokenBucketRateLimiter(capacity, scaledPerPeriod, periodNanos, clock);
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
            long available = projected(current.storedScaled, RateMath.monotonicElapsed(stamp, current.updatedAtNanos));
            if (available >= need) {
                long stored = available - need;
                if (state.compareAndSet(current, new State(stored, stamp))) {
                    return Decisions.allow(stored / RateMath.SCALE, capacity, resetAt(stored, stamp));
                }
                continue;
            }
            if (state.get() != current) {
                continue;
            }
            return Decisions.reject(
                    available / RateMath.SCALE,
                    retryAfter(need - available),
                    capacity,
                    resetAt(available, stamp));
        }
    }

    @Override
    public long limit() {
        return capacity;
    }

    private long projected(long storedScaled, long elapsed) {
        if (elapsed <= 0L || storedScaled >= capacityScaled) {
            return storedScaled;
        }
        long added = RateMath.mulDivFloor(elapsed, scaledPerPeriod, periodNanos);
        if (added >= capacityScaled - storedScaled) {
            return capacityScaled;
        }
        return storedScaled + added;
    }

    private long retryAfter(long deficitScaled) {
        return RateMath.mulDivCeil(deficitScaled, periodNanos, scaledPerPeriod);
    }

    private long resetAt(long storedScaled, long stamp) {
        long missing = capacityScaled - storedScaled;
        if (missing <= 0L) {
            return stamp;
        }
        return RateMath.saturatingAdd(stamp, RateMath.mulDivCeil(missing, periodNanos, scaledPerPeriod));
    }

    /** Balance and the clock reading it was computed from, swapped together. */
    private record State(long storedScaled, long updatedAtNanos) {
    }
}
