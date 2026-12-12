package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderStatus;
import java.time.Instant;

/** A state change that has already been stored on the order. */
public interface DomainEvent {

    String orderId();

    String idempotencyKey();

    Instant occurredAt();

    OrderStatus fromStatus();

    OrderStatus toStatus();

    String logLine();
}
