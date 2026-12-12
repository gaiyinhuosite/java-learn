package io.github.gaiyinhuosite.actor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.concurrent.locks.ReentrantLock;

/**
 * FIFO mailbox. The lock makes enqueue and the "should I schedule a run?" decision atomic, so a
 * message cannot sit in the queue with nobody scheduled to take it.
 *
 * <p>At most one dispatcher run owns the queue. {@code scheduled} is set under the lock when a run
 * is submitted, and cleared only by {@link #take()} when the queue is observed empty. Stop signals
 * do not count toward {@code capacity} and are never chosen by {@link Backpressure#DROP_OLDEST}.
 */
final class MessageQueue<T> {

    private final ReentrantLock lock = new ReentrantLock();
    private final ArrayDeque<Envelope<T>> queue = new ArrayDeque<>();
    private final boolean unbounded;
    private final int capacity;
    private final Backpressure backpressure;

    private int userCount;
    private int suspend;
    private boolean scheduled;
    private boolean terminated;
    private boolean stopQueued;

    MessageQueue(Mailbox mailbox) {
        this.unbounded = mailbox.isUnbounded();
        if (unbounded) {
            this.capacity = Integer.MAX_VALUE;
            this.backpressure = null;
        } else {
            this.capacity = mailbox.capacity();
            this.backpressure = mailbox.backpressure();
        }
    }

    Offer<T> offer(Envelope<T> envelope) {
        lock.lock();
        try {
            if (terminated) {
                return Offer.terminated();
            }
            if (!unbounded && userCount >= capacity) {
                Backpressure policy = backpressure;
                if (policy == null) {
                    throw new IllegalStateException("bounded mailbox is missing a backpressure strategy");
                }
                return switch (policy) {
                    case REJECT -> Offer.rejected();
                    case DROP_NEW -> Offer.droppedNew();
                    case DROP_OLDEST -> evictAndOffer(envelope);
                };
            }
            if (userCount == Integer.MAX_VALUE) {
                throw new IllegalStateException("mailbox reached Integer.MAX_VALUE messages");
            }
            queue.addLast(envelope);
            userCount++;
            return Offer.queued(scheduleLocked());
        } finally {
            lock.unlock();
        }
    }

    /**
     * Appends a stop signal. Returns true when the caller must submit a dispatcher run.
     * A second call is a no-op.
     */
    boolean enqueueStop() {
        lock.lock();
        try {
            if (terminated || stopQueued) {
                return false;
            }
            stopQueued = true;
            queue.addLast(Envelope.stop());
            return scheduleLocked();
        } finally {
            lock.unlock();
        }
    }

    void suspend() {
        lock.lock();
        try {
            suspend++;
        } finally {
            lock.unlock();
        }
    }

    /** Drops one suspend. Returns true when the caller must submit a dispatcher run. */
    boolean resume() {
        lock.lock();
        try {
            if (suspend == 0) {
                throw new IllegalStateException("mailbox is not suspended");
            }
            suspend--;
            if (suspend == 0 && !terminated && !queue.isEmpty()) {
                return scheduleLocked();
            }
            return false;
        } finally {
            lock.unlock();
        }
    }

    /**
     * Takes the next envelope. Returns null when the queue is empty; the caller must return from
     * its dispatcher run. Clearing {@code scheduled} and rechecking emptiness both happen under
     * the lock, so an enqueue that arrives in between cannot be forgotten.
     */
    Envelope<T> take() {
        lock.lock();
        try {
            if (terminated) {
                scheduled = false;
                return null;
            }
            Envelope<T> envelope = queue.pollFirst();
            if (envelope == null) {
                scheduled = false;
                if (!terminated && !queue.isEmpty()) {
                    scheduled = true;
                    envelope = queue.pollFirst();
                } else {
                    return null;
                }
            }
            if (envelope != null && !envelope.isStop()) {
                userCount--;
            }
            return envelope;
        } finally {
            lock.unlock();
        }
    }

    List<Envelope<T>> terminateAndDrain() {
        lock.lock();
        try {
            terminated = true;
            scheduled = false;
            stopQueued = true;
            List<Envelope<T>> rest = new ArrayList<>(queue.size());
            while (!queue.isEmpty()) {
                rest.add(queue.removeFirst());
            }
            userCount = 0;
            return rest;
        } finally {
            lock.unlock();
        }
    }

    int size() {
        lock.lock();
        try {
            return userCount;
        } finally {
            lock.unlock();
        }
    }

    private Offer<T> evictAndOffer(Envelope<T> envelope) {
        Envelope<T> evicted = removeOldestUserLocked();
        if (evicted == null) {
            return Offer.droppedNew();
        }
        queue.addLast(envelope);
        // removeOldestUserLocked released one slot; this message fills it again.
        userCount++;
        return Offer.evicted(evicted, scheduleLocked());
    }

    private Envelope<T> removeOldestUserLocked() {
        Iterator<Envelope<T>> iterator = queue.iterator();
        while (iterator.hasNext()) {
            Envelope<T> envelope = iterator.next();
            if (!envelope.isStop()) {
                iterator.remove();
                userCount--;
                return envelope;
            }
        }
        return null;
    }

    private boolean scheduleLocked() {
        if (suspend > 0 || scheduled) {
            return false;
        }
        scheduled = true;
        return true;
    }
}
