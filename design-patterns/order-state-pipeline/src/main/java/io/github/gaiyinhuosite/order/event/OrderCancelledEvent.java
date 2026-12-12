package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderStatus;
import java.time.Instant;
import java.util.Objects;

/** Cancelled before payment. The stock hold and the daily quota are released. */
public record OrderCancelledEvent(
        String orderId,
        String idempotencyKey,
        Instant occurredAt,
        OrderStatus fromStatus,
        OrderStatus toStatus)
        implements DomainEvent {

    public OrderCancelledEvent {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(fromStatus, "fromStatus");
        Objects.requireNonNull(toStatus, "toStatus");
    }

    @Override
    public String logLine() {
        return "OrderCancelledEvent " + orderId + " key=" + idempotencyKey;
    }
}
