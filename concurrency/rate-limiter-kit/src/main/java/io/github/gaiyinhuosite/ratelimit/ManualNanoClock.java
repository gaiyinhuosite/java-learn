package io.github.gaiyinhuosite.ratelimit;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/** Monotonic clock that moves only when a test or the demo advances it. */
public final class ManualNanoClock implements NanoClock {

    private final AtomicLong nanos;

    public ManualNanoClock() {
        this(0L);
    }

    public ManualNanoClock(long startNanos) {
        this.nanos = new AtomicLong(startNanos);
    }

    public void advance(Duration duration) {
        Objects.requireNonNull(duration, "duration");
        long delta;
        try {
            delta = duration.toNanos();
        } catch (ArithmeticException ex) {
            throw new IllegalArgumentException("duration is too large", ex);
        }
        if (delta <= 0L) {
            throw new IllegalArgumentException("duration must be positive");
        }
        advanceNanos(delta);
    }

    public void advanceNanos(long delta) {
        if (delta <= 0L) {
            throw new IllegalArgumentException("delta must be positive");
        }
        nanos.updateAndGet(current -> RateMath.saturatingAdd(current, delta));
    }

    @Override
    public long nanoTime() {
        return nanos.get();
    }
}
