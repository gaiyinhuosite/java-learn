package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderStatus;
import java.time.Instant;
import java.util.Objects;

/** Recipient signed. */
public record OrderDeliveredEvent(
        String orderId,
        String signedBy,
        String idempotencyKey,
        Instant occurredAt,
        OrderStatus fromStatus,
        OrderStatus toStatus)
        implements DomainEvent {

    public OrderDeliveredEvent {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(signedBy, "signedBy");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(fromStatus, "fromStatus");
        Objects.requireNonNull(toStatus, "toStatus");
    }

    @Override
    public String logLine() {
        return "OrderDeliveredEvent " + orderId + " signedBy=" + signedBy + " key=" + idempotencyKey;
    }
}
