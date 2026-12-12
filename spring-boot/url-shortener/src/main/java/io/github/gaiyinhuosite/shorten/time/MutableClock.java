package io.github.gaiyinhuosite.shorten.time;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Clock that stays put until {@link #set(Instant)} or {@link #advance(Duration)}. Production uses
 * {@link Clock#systemUTC()} unless {@code shortener.clock=mutable}.
 */
public final class MutableClock extends Clock {

    public static final Instant DEFAULT_START = Instant.parse("2026-06-01T00:00:00Z");

    private final AtomicLong millis = new AtomicLong();

    public MutableClock(Instant start) {
        set(start);
    }

    public void set(Instant instant) {
        millis.set(Objects.requireNonNull(instant, "instant").toEpochMilli());
    }

    public void advance(Duration step) {
        Objects.requireNonNull(step, "step");
        long delta = step.toMillis();
        if (delta < 1) {
            throw new IllegalArgumentException("step");
        }
        millis.addAndGet(delta);
    }

    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return Clock.fixed(instant(), Objects.requireNonNull(zone, "zone"));
    }

    @Override
    public Instant instant() {
        return Instant.ofEpochMilli(millis.get());
    }

    @Override
    public long millis() {
        return millis.get();
    }
}
