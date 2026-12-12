package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderStatus;
import java.time.Instant;
import java.util.Objects;

/** Goods left the warehouse. The reservation has been deducted from on-hand stock. */
public record OrderShippedEvent(
        String orderId,
        String carrier,
        String trackingNumber,
        String idempotencyKey,
        Instant occurredAt,
        OrderStatus fromStatus,
        OrderStatus toStatus)
        implements DomainEvent {

    public OrderShippedEvent {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(carrier, "carrier");
        Objects.requireNonNull(trackingNumber, "trackingNumber");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(fromStatus, "fromStatus");
        Objects.requireNonNull(toStatus, "toStatus");
    }

    @Override
    public String logLine() {
        return "OrderShippedEvent " + orderId + " carrier=" + carrier + " tracking=" + trackingNumber + " key="
                + idempotencyKey;
    }
}
