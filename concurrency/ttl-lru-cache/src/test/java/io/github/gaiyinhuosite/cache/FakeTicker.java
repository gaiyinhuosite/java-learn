package io.github.gaiyinhuosite.cache;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;

final class FakeTicker implements Ticker {
    private final AtomicLong nanos;

    FakeTicker() {
        this(0L);
    }

    FakeTicker(long startNanos) {
        this.nanos = new AtomicLong(startNanos);
    }

    void advance(Duration duration) {
        nanos.addAndGet(duration.toNanos());
    }

    @Override
    public long nanoTime() {
        return nanos.get();
    }
}
