package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** Refund the full captured amount. Partial refunds are rejected. */
public record RefundCommand(
        String orderId, String idempotencyKey, long refundCents, String operator, String reason) {

    public RefundCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
    }

    TransitionWork toWork() {
        return TransitionWork.of(
                orderId, idempotencyKey, OrderStatus.REFUNDED, refundCents, "", "", "", "", operator, reason);
    }
}
