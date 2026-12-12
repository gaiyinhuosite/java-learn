package io.github.gaiyinhuosite.order;

import java.util.Objects;

/**
 * A rejected order operation. {@link #error()} is the category and {@link #code()} is the stable
 * detail. {@link #orderId()}, {@link #fromStatus()} and {@link #toStatus()} are null when the
 * failure happens before those exist.
 */
public final class OrderException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    private final OrderError error;
    private final String code;
    private final String orderId;
    private final OrderStatus fromStatus;
    private final OrderStatus toStatus;

    public OrderException(OrderError error, String code, String message) {
        this(error, code, message, null, null, null, null);
    }

    public OrderException(OrderError error, String code, String message, Throwable cause) {
        this(error, code, message, null, null, null, cause);
    }

    public OrderException(
            OrderError error,
            String code,
            String message,
            String orderId,
            OrderStatus fromStatus,
            OrderStatus toStatus) {
        this(error, code, message, orderId, fromStatus, toStatus, null);
    }

    public OrderException(
            OrderError error,
            String code,
            String message,
            String orderId,
            OrderStatus fromStatus,
            OrderStatus toStatus,
            Throwable cause) {
        super(message, cause);
        this.error = Objects.requireNonNull(error, "error");
        this.code = Objects.requireNonNull(code, "code");
        this.orderId = orderId;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
    }

    public OrderError error() {
        return error;
    }

    public String code() {
        return code;
    }

    public String orderId() {
        return orderId;
    }

    public OrderStatus fromStatus() {
        return fromStatus;
    }

    public OrderStatus toStatus() {
        return toStatus;
    }
}
