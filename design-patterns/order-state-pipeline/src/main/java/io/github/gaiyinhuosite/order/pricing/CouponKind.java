package io.github.gaiyinhuosite.order.pricing;

/**
 * Coupon shapes. The engine applies every threshold coupon first, then percent, then fixed.
 * Within a shape, coupon codes are sorted.
 */
public enum CouponKind {
    THRESHOLD,
    PERCENT,
    FIXED
}
