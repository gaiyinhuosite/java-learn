package io.github.gaiyinhuosite.actor;

import java.util.Objects;

/**
 * Immutable mailbox configuration. Each actor gets its own queue built from this description, so
 * one {@code Mailbox} value can be shared across actors.
 *
 * <p>An unbounded mailbox accepts every user message until the process runs out of memory. A
 * bounded mailbox applies a {@link Backpressure} strategy when the number of queued user messages
 * reaches {@code capacity}. Stop signals are extra and do not consume capacity.
 */
public final class Mailbox {

    private final boolean unbounded;
    private final int capacity;
    private final Backpressure backpressure;

    private Mailbox(boolean unbounded, int capacity, Backpressure backpressure) {
        this.unbounded = unbounded;
        this.capacity = capacity;
        this.backpressure = backpressure;
    }

    public static Mailbox unbounded() {
        return new Mailbox(true, -1, null);
    }

    /**
     * @param capacity maximum queued user messages, at least 1
     * @param backpressure what to do when {@code capacity} is reached
     */
    public static Mailbox bounded(int capacity, Backpressure backpressure) {
        if (capacity < 1) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        Objects.requireNonNull(backpressure, "backpressure");
        return new Mailbox(false, capacity, backpressure);
    }

    public boolean isUnbounded() {
        return unbounded;
    }

    /** @throws IllegalStateException if this mailbox is unbounded */
    public int capacity() {
        if (unbounded) {
            throw new IllegalStateException("unbounded mailbox has no capacity");
        }
        return capacity;
    }

    /** @throws IllegalStateException if this mailbox is unbounded */
    public Backpressure backpressure() {
        if (unbounded) {
            throw new IllegalStateException("unbounded mailbox has no backpressure");
        }
        return backpressure;
    }

    @Override
    public String toString() {
        if (unbounded) {
            return "Mailbox{unbounded}";
        }
        return "Mailbox{capacity=" + capacity + ", backpressure=" + backpressure + "}";
    }
}
