package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** Assign a warehouse. The stock hold from placement stays in place. */
public record AllocateCommand(
        String orderId, String idempotencyKey, String warehouseCode, String operator, String reason) {

    public AllocateCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(warehouseCode, "warehouseCode");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
    }

    TransitionWork toWork() {
        return TransitionWork.of(
                orderId, idempotencyKey, OrderStatus.ALLOCATED, 0, warehouseCode, "", "", "", operator, reason);
    }
}
