package io.github.gaiyinhuosite.cron;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/** A clock whose instant tests can move without sleeping. */
final class ManualClock extends Clock {

    private final ZoneId zone;
    private volatile Instant instant;

    ManualClock(Instant instant, ZoneId zone) {
        this.instant = Objects.requireNonNull(instant, "instant");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    void set(Instant instant) {
        this.instant = Objects.requireNonNull(instant, "instant");
    }

    @Override
    public ZoneId getZone() {
        return zone;
    }

    @Override
    public Clock withZone(ZoneId zone) {
        return new ManualClock(instant, zone);
    }

    @Override
    public Instant instant() {
        return instant;
    }
}
