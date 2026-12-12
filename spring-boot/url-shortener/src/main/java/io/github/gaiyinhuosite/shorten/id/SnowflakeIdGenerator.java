package io.github.gaiyinhuosite.shorten.id;

import java.time.Clock;
import java.time.Instant;

/**
 * Twitter-style ids. 41 bits of milliseconds since 2024-01-01, 10 bits of worker, 12 bits of
 * sequence. {@link #nextId()} is synchronized, so one generator is monotonic and safe to share.
 */
public final class SnowflakeIdGenerator {

    public static final int TIMESTAMP_BITS = 41;
    public static final int WORKER_BITS = 10;
    public static final int SEQUENCE_BITS = 12;
    public static final long EPOCH_MILLIS = Instant.parse("2024-01-01T00:00:00Z").toEpochMilli();

    private static final long MAX_WORKER_ID = (1L << WORKER_BITS) - 1;
    private static final long MAX_SEQUENCE = (1L << SEQUENCE_BITS) - 1;
    private static final long MAX_TIMESTAMP = (1L << TIMESTAMP_BITS) - 1;
    private static final int TIME_SHIFT = WORKER_BITS + SEQUENCE_BITS;
    private static final int MAX_CLOCK_SPINS = 50;

    private final long workerId;
    private final Clock clock;
    private final Sleeper sleeper;
    private long lastTimestamp = -1L;
    private long sequence;

    public SnowflakeIdGenerator(long workerId, Clock clock, Sleeper sleeper) {
        if (workerId < 0 || workerId > MAX_WORKER_ID) {
            throw new IllegalArgumentException("workerId must be 0.." + MAX_WORKER_ID);
        }
        if (clock == null || sleeper == null) {
            throw new IllegalArgumentException("clock and sleeper are required");
        }
        this.workerId = workerId;
        this.clock = clock;
        this.sleeper = sleeper;
    }

    public static Sleeper systemSleeper() {
        return () -> {
            try {
                Thread.sleep(1);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("interrupted while waiting for the clock", ex);
            }
        };
    }

    public synchronized long nextId() {
        long now = clock.millis();
        if (now < lastTimestamp) {
            now = await(lastTimestamp);
        }
        if (now == lastTimestamp) {
            if (sequence >= MAX_SEQUENCE) {
                now = await(lastTimestamp + 1);
                sequence = 0L;
            } else {
                sequence++;
            }
        } else {
            sequence = 0L;
        }
        lastTimestamp = now;
        return compose(now, sequence);
    }

    /** Drops the in-memory sequence. Tests call this when the clock moves backwards. */
    public synchronized void reset() {
        lastTimestamp = -1L;
        sequence = 0L;
    }

    public static long timestampMillis(long id) {
        return (id >>> TIME_SHIFT) + EPOCH_MILLIS;
    }

    public static long workerId(long id) {
        return (id >>> SEQUENCE_BITS) & MAX_WORKER_ID;
    }

    public static long sequence(long id) {
        return id & MAX_SEQUENCE;
    }

    private long await(long target) {
        long now = clock.millis();
        int spins = 0;
        while (now < target) {
            if (spins >= MAX_CLOCK_SPINS) {
                throw new IllegalStateException("clock did not advance to " + target + " (now " + now + ")");
            }
            spins++;
            sleeper.park();
            now = clock.millis();
        }
        return now;
    }

    private long compose(long now, long seq) {
        long delta = now - EPOCH_MILLIS;
        if (delta < 0 || delta > MAX_TIMESTAMP) {
            throw new IllegalStateException("snowflake timestamp out of range");
        }
        return (delta << TIME_SHIFT) | (workerId << SEQUENCE_BITS) | seq;
    }

    @FunctionalInterface
    public interface Sleeper {
        void park();
    }
}
