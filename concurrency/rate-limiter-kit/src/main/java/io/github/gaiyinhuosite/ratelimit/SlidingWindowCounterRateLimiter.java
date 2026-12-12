package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Weighted fixed-window counter. Two counts and the start of the current window fit in one
 * {@link State}, swapped with {@link AtomicReference}. Memory is O(1) no matter how large the
 * limit is.
 *
 * <p>The estimate at a reading {@code now} is
 * {@code previous * (window - elapsed) / window + current}. {@code elapsed} is how far {@code now}
 * is into the current window. Windows are aligned to the clock reading at construction, not to
 * the wall-clock minute.
 *
 * <p>The weight is the approximation. A burst at the end of the previous window is only partly
 * counted later, so this limiter can admit a request the {@linkplain SlidingWindowLogRateLimiter
 * exact log} still rejects. Inside one frozen window, with an empty previous count, concurrent
 * callers still cannot pass {@code limit}.
 */
public final class SlidingWindowCounterRateLimiter implements RateLimiter {

    private final long limit;
    private final long windowNanos;
    private final NanoClock clock;
    private final AtomicReference<State> state;

    private SlidingWindowCounterRateLimiter(long limit, long windowNanos, NanoClock clock) {
        this.limit = limit;
        this.windowNanos = windowNanos;
        this.clock = clock;
        this.state = new AtomicReference<>(new State(clock.nanoTime(), 0L, 0L));
    }

    public static SlidingWindowCounterRateLimiter create(long limit, Duration window) {
        return create(limit, window, NanoClock.SYSTEM);
    }

    public static SlidingWindowCounterRateLimiter create(long limit, Duration window, NanoClock clock) {
        if (limit <= 0L) {
            throw new IllegalArgumentException("limit must be positive");
        }
        long windowNanos = RateMath.positiveNanos(window, "window");
        RateMath.requireClock(clock);
        return new SlidingWindowCounterRateLimiter(limit, windowNanos, clock);
    }

    @Override
    public RateLimitDecision tryAcquire() {
        return tryAcquire(1);
    }

    @Override
    public RateLimitDecision tryAcquire(int permits) {
        RateMath.requirePositivePermits(permits, limit);
        while (true) {
            State current = state.get();
            long now = clock.nanoTime();
            Sample sample = sample(current, now);
            if (admits(sample, permits)) {
                State next = new State(sample.windowStart, sample.previous, sample.current + permits);
                if (state.compareAndSet(current, next)) {
                    Sample after = new Sample(sample.windowStart, sample.previous, next.current, sample.elapsed);
                    return Decisions.allow(remaining(after), limit, resetAt(after, now));
                }
                continue;
            }
            if (state.get() != current) {
                continue;
            }
            return Decisions.reject(remaining(sample), retryAfter(sample, permits), limit, resetAt(sample, now));
        }
    }

    @Override
    public long limit() {
        return limit;
    }

    private Sample sample(State base, long now) {
        if (now <= base.windowStart) {
            return new Sample(base.windowStart, base.previous, base.current, 0L);
        }
        long elapsedTotal = now - base.windowStart;
        if (elapsedTotal < 0L || elapsedTotal / windowNanos >= 2L) {
            long into = elapsedTotal < 0L ? 0L : elapsedTotal % windowNanos;
            long start = elapsedTotal < 0L ? now : now - into;
            return new Sample(start, 0L, 0L, into);
        }
        if (elapsedTotal < windowNanos) {
            return new Sample(base.windowStart, base.previous, base.current, elapsedTotal);
        }
        long into = elapsedTotal - windowNanos;
        return new Sample(now - into, base.current, 0L, into);
    }

    private boolean admits(Sample sample, int permits) {
        long incoming = sample.current + permits;
        if (incoming < sample.current) {
            return false;
        }
        if (sample.previous == 0L) {
            return incoming <= limit;
        }
        if (incoming > limit) {
            return false;
        }
        long room = limit - incoming;
        return RateMath.compareProducts(room, windowNanos, sample.previous, sample.prevWeight(windowNanos)) >= 0;
    }

    private long remaining(Sample sample) {
        if (sample.current >= limit) {
            return 0L;
        }
        if (sample.previous == 0L) {
            return limit - sample.current;
        }
        long weighted = RateMath.mulDivCeil(sample.previous, sample.prevWeight(windowNanos), windowNanos);
        if (weighted >= limit - sample.current) {
            return 0L;
        }
        return limit - weighted - sample.current;
    }

    /**
     * Earliest delay at which {@code permits} fit, assuming no other caller is admitted.
     * At most two windows: the current count has to become the previous count and then age out.
     */
    private long retryAfter(Sample sample, int permits) {
        long incoming = sample.current + permits;
        if (incoming >= sample.current && incoming <= limit && sample.previous > 0L) {
            long room = limit - incoming;
            long maxWeight = RateMath.mulDivFloor(room, windowNanos, sample.previous);
            if (maxWeight < windowNanos) {
                long needElapsed = windowNanos - maxWeight;
                if (needElapsed > sample.elapsed) {
                    return needElapsed - sample.elapsed;
                }
            }
        }
        long toBoundary = windowNanos - sample.elapsed;
        if (sample.current == 0L) {
            return toBoundary;
        }
        long roomNext = limit - permits;
        if (roomNext == 0L) {
            return RateMath.saturatingAdd(toBoundary, windowNanos);
        }
        long maxWeightNext = RateMath.mulDivFloor(roomNext, windowNanos, sample.current);
        if (maxWeightNext >= windowNanos) {
            return toBoundary;
        }
        if (maxWeightNext == 0L) {
            return RateMath.saturatingAdd(toBoundary, windowNanos);
        }
        return RateMath.saturatingAdd(toBoundary, windowNanos - maxWeightNext);
    }

    private long resetAt(Sample sample, long now) {
        if (sample.previous == 0L && sample.current == 0L) {
            return now;
        }
        long toBoundary = windowNanos - sample.elapsed;
        if (sample.current == 0L) {
            return RateMath.saturatingAdd(now, toBoundary);
        }
        return RateMath.saturatingAdd(now, RateMath.saturatingAdd(toBoundary, windowNanos));
    }

    private record State(long windowStart, long previous, long current) {
    }

    private record Sample(long windowStart, long previous, long current, long elapsed) {
        long prevWeight(long window) {
            return window - elapsed;
        }
    }
}
