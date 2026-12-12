package io.github.gaiyinhuosite.order.event;

import java.util.Objects;

/** A listener that threw. The order transition that produced the event is still committed. */
public record ListenerFailure(
        String orderId, String idempotencyKey, String listener, String exceptionType, String message) {

    public ListenerFailure {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(listener, "listener");
        Objects.requireNonNull(exceptionType, "exceptionType");
        if (message == null) {
            message = "";
        }
    }
}
