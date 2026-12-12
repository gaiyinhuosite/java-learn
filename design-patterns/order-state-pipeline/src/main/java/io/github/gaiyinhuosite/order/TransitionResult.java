package io.github.gaiyinhuosite.order;

import java.util.Objects;

/**
 * A committed transition. {@code replayed} is true when this key had already been applied and this
 * call did not change the order or publish another event.
 */
public record TransitionResult(
        String orderId, OrderStatus fromStatus, OrderStatus toStatus, boolean replayed, String idempotencyKey) {

    public TransitionResult {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(fromStatus, "fromStatus");
        Objects.requireNonNull(toStatus, "toStatus");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
    }

    public TransitionResult asReplay() {
        if (replayed) {
            return this;
        }
        return new TransitionResult(orderId, fromStatus, toStatus, true, idempotencyKey);
    }
}
