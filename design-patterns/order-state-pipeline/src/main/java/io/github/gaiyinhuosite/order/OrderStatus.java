package io.github.gaiyinhuosite.order;

/**
 * Fulfillment states. Cancel is only legal before payment. After payment the way out is a refund.
 * The transition table is the list of legal edges.
 */
public enum OrderStatus {
    CREATED,
    PAID,
    ALLOCATED,
    SHIPPED,
    DELIVERED,
    CANCELLED,
    REFUNDED
}
