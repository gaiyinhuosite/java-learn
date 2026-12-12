package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** Cancel before payment. After payment the order is refunded instead. */
public record CancelCommand(String orderId, String idempotencyKey, String operator, String reason) {

    public CancelCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
    }

    TransitionWork toWork() {
        return TransitionWork.of(orderId, idempotencyKey, OrderStatus.CANCELLED, 0, "", "", "", "", operator, reason);
    }
}
