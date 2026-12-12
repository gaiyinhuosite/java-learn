package io.github.gaiyinhuosite.order;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;

/**
 * A clock that moves only when {@link #advance(Duration)} is called. Not meant to be shared across
 * threads that both advance and read it as a timeline; each call is synchronized on its own.
 */
public final class ManualClock extends Clock {

    private final ZoneId zone = ZoneOffset.UTC;
    private Instant now;

    public ManualClock(Instant start) {
        this.now = Objects.requireNonNull(start, "start");
    }

    public synchronized void advance(Duration step) {
        Objects.requireNonNull(step, "step");
        if (step.isNegative() || step.isZero()) {
            throw new IllegalArgumentException("step");
        }
        now = now.plus(step);
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public synchronized Instant instant() {
        return now;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant(), Objects.requireNonNull(zone, "zone"));
    }
}
