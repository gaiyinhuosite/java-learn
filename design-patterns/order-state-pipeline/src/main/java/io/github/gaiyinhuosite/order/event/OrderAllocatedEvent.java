package io.github.gaiyinhuosite.order.event;

import io.github.gaiyinhuosite.order.OrderStatus;
import java.time.Instant;
import java.util.Objects;

/** Warehouse accepted the order. Stock stays reserved until shipment. */
public record OrderAllocatedEvent(
        String orderId,
        String warehouseCode,
        String idempotencyKey,
        Instant occurredAt,
        OrderStatus fromStatus,
        OrderStatus toStatus)
        implements DomainEvent {

    public OrderAllocatedEvent {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(warehouseCode, "warehouseCode");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(occurredAt, "occurredAt");
        Objects.requireNonNull(fromStatus, "fromStatus");
        Objects.requireNonNull(toStatus, "toStatus");
    }

    @Override
    public String logLine() {
        return "OrderAllocatedEvent " + orderId + " warehouse=" + warehouseCode + " key=" + idempotencyKey;
    }
}
