package io.github.gaiyinhuosite.order;

/** Why an order call was rejected. The exception's code string is the stable detail. */
public enum OrderError {
    INVALID_ARGUMENT,
    COUPON_CONFLICT,
    PRICING_OVERFLOW,
    RISK_BLACKLISTED,
    RISK_ORDER_LIMIT,
    RISK_DAILY_LIMIT,
    INSUFFICIENT_STOCK,
    UNKNOWN_SKU,
    ILLEGAL_TRANSITION,
    GUARD_REJECTED,
    IDEMPOTENCY_CONFLICT,
    ORDER_NOT_FOUND,
    LISTENER_FAILED
}
