package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** Hand the goods to a carrier. This consumes the stock hold. */
public record ShipCommand(
        String orderId,
        String idempotencyKey,
        String carrier,
        String trackingNumber,
        String operator,
        String reason) {

    public ShipCommand {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(carrier, "carrier");
        Objects.requireNonNull(trackingNumber, "trackingNumber");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
    }

    TransitionWork toWork() {
        return TransitionWork.of(
                orderId,
                idempotencyKey,
                OrderStatus.SHIPPED,
                0,
                "",
                carrier,
                trackingNumber,
                "",
                operator,
                reason);
    }
}
