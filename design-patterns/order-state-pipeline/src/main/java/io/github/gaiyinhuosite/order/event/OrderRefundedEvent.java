package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderStatus;
import java.time.Instant;
import java.util.Objects;

/**
 * Full refund of the captured payment. Stock and quota go back only when the goods had not shipped.
 */
public record OrderRefundedEvent(
        String orderId,
        long amountCents,
        String idempotencyKey,
        Instant occurredAt,
        OrderStatus fromStatus,
        OrderStatus toStatus)
        implements DomainEvent {

    public OrderRefundedEvent {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(fromStatus, "fromStatus");
        Objects.requireNonNull(toStatus, "toStatus");
    }

    @Override
    public String logLine() {
        return "OrderRefundedEvent " + orderId + " amount=" + amountCents + " key=" + idempotencyKey;
    }
}
