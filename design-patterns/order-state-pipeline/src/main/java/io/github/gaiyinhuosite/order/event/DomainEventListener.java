package io.github.gaiyinhuosite.order.event;

/** Receives events after the order lock is released. Throw to report a failure; the order stays. */
public interface DomainEventListener {

    String name();

    void onEvent(DomainEvent event);
}
