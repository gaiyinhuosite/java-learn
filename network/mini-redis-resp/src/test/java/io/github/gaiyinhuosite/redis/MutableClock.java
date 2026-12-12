package io.github.gaiyinhuosite.redis;

/** Test clock. Writes are visible to the event-loop thread. */
final class MutableClock implements Clock {

    private volatile long millis;

    MutableClock() {}

    MutableClock(long millis) {
        this.millis = millis;
    }

    void advance(long delta) {
        millis += delta;
    }

    @Override
    public long millis() {
        return millis;
    }
}
