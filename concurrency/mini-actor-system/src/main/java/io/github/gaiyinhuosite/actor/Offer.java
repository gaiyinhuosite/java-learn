package io.github.gaiyinhuosite.actor;

/** Result of trying to enqueue one user message. The mailbox lock is not held when this is returned. */
final class Offer<T> {

    enum Status {
        QUEUED,
        REJECTED,
        DROPPED_NEW,
        TERMINATED
    }

    private final Status status;
    private final boolean schedule;
    private final Envelope<T> evicted;

    private Offer(Status status, boolean schedule, Envelope<T> evicted) {
        this.status = status;
        this.schedule = schedule;
        this.evicted = evicted;
    }

    static <T> Offer<T> queued(boolean schedule) {
        return new Offer<>(Status.QUEUED, schedule, null);
    }

    static <T> Offer<T> evicted(Envelope<T> evicted, boolean schedule) {
        return new Offer<>(Status.QUEUED, schedule, evicted);
    }

    static <T> Offer<T> rejected() {
        return new Offer<>(Status.REJECTED, false, null);
    }

    static <T> Offer<T> droppedNew() {
        return new Offer<>(Status.DROPPED_NEW, false, null);
    }

    static <T> Offer<T> terminated() {
        return new Offer<>(Status.TERMINATED, false, null);
    }

    Status status() {
        return status;
    }

    boolean schedule() {
        return schedule;
    }

    Envelope<T> evicted() {
        return evicted;
    }
}
