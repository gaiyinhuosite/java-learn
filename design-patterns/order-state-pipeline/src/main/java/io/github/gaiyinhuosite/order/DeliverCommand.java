package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** Record who signed for the delivery. */
public record DeliverCommand(
        String orderId, String idempotencyKey, String signedBy, String operator, String reason) {

    public DeliverCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(signedBy, "signedBy");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
    }

    TransitionWork toWork() {
        return TransitionWork.of(
                orderId, idempotencyKey, OrderStatus.DELIVERED, 0, "", "", "", signedBy, operator, reason);
    }
}
