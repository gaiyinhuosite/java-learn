package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import java.util.Objects;

/** Pass, or a domain failure that stops the rest of the chain. */
public final class CheckOutcome {

    private static final CheckOutcome PASS = new CheckOutcome(null);

    private final OrderException failure;

    private CheckOutcome(OrderException failure) {
        this.failure = failure;
    }

    public static CheckOutcome pass() {
        return PASS;
    }

    public static CheckOutcome fail(OrderError error, String code, String message) {
        return new CheckOutcome(new OrderException(error, code, message));
    }

    public static CheckOutcome fail(OrderException exception) {
        return new CheckOutcome(Objects.requireNonNull(exception, "exception"));
    }

    public boolean passed() {
        return failure == null;
    }

    public OrderException exception() {
        if (failure == null) {
            throw new IllegalStateException("passed");
        }
        return failure;
    }
}
