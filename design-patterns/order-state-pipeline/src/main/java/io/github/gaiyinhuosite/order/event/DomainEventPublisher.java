package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Fans an event out to listeners. A listener exception is recorded and does not roll the order
 * back. Replays of a transition are not published; that decision sits with the caller.
 */
public final class DomainEventPublisher {

    private final List<DomainEventListener> listeners;
    private final PublishPolicy policy;
    private final List<ListenerFailure> failures = new ArrayList<>();
    private final ReentrantLock lock = new ReentrantLock();

    public DomainEventPublisher(List<DomainEventListener> listeners, PublishPolicy policy) {
        this.listeners = List.copyOf(Objects.requireNonNull(listeners, "listeners"));
        this.policy = Objects.requireNonNull(policy, "policy");
        for (DomainEventListener listener : this.listeners) {
            Objects.requireNonNull(listener.name(), "listener.name");
        }
    }

    public PublishPolicy policy() {
        return policy;
    }

    public void publish(DomainEvent event) {
        Objects.requireNonNull(event, "event");
        List<ListenerFailure> found = new ArrayList<>();
        RuntimeException first = null;
        for (DomainEventListener listener : listeners) {
            try {
                listener.onEvent(event);
            } catch (RuntimeException ex) {
                String message = ex.getMessage() == null ? "" : ex.getMessage();
                found.add(new ListenerFailure(
                        event.orderId(),
                        event.idempotencyKey(),
                        listener.name(),
                        ex.getClass().getSimpleName(),
                        message));
                if (first == null) {
                    first = ex;
                }
            }
        }
        if (!found.isEmpty()) {
            lock.lock();
            try {
                failures.addAll(found);
            } finally {
                lock.unlock();
            }
        }
        if (first != null && policy == PublishPolicy.RECORD_AND_THROW) {
            String message = first.getMessage() == null ? "listener failed" : first.getMessage();
            throw new OrderException(
                    OrderError.LISTENER_FAILED,
                    "listener_failed",
                    message,
                    event.orderId(),
                    event.fromStatus(),
                    event.toStatus(),
                    first);
        }
    }

    public List<ListenerFailure> failures() {
        lock.lock();
        try {
            return List.copyOf(failures);
        } finally {
            lock.unlock();
        }
    }
}
