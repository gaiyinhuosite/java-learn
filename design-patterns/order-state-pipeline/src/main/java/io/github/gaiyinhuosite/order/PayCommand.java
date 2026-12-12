package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** Capture {@code paymentCents}. It has to equal the order's payable, including a zero-payable order. */
public record PayCommand(String orderId, String idempotencyKey, long paymentCents, String operator, String reason) {

    public PayCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
    }

    TransitionWork toWork() {
        return TransitionWork.of(
                orderId, idempotencyKey, OrderStatus.PAID, paymentCents, "", "", "", "", operator, reason);
    }
}
