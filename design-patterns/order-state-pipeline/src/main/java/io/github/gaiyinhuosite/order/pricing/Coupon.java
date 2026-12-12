package io.github.gaiyinhuosite.order.pricing;

import java.util.Objects;

/**
 * One coupon. A blank {@code exclusionGroup} stacks with everything. Two coupons that share a
 * non-blank group are rejected rather than silently picking a winner. {@code capCents == 0} means
 * a percent coupon has no cap. {@code rateBasisPoints} is 10_000 for 100%.
 */
public record Coupon(
        String code,
        CouponKind kind,
        long thresholdCents,
        long offCents,
        int rateBasisPoints,
        long capCents,
        String exclusionGroup) {

    public Coupon {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(kind, "kind");
        if (exclusionGroup == null) {
            exclusionGroup = "";
        }
    }
}
