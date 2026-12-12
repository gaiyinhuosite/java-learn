package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.pricing.Coupon;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import java.util.List;
import java.util.Objects;

/** A request to price, check, and open an order. The idempotency key commits at most one order. */
public record PlaceOrder(
        String idempotencyKey,
        String buyerId,
        MemberTier memberTier,
        List<OrderLine> lines,
        List<Coupon> coupons,
        String operator) {

    public PlaceOrder {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(buyerId, "buyerId");
        Objects.requireNonNull(memberTier, "memberTier");
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(coupons, "coupons");
        Objects.requireNonNull(operator, "operator");
        lines = List.copyOf(lines);
        coupons = List.copyOf(coupons);
    }

    /** Stable identity of the commercial request. The idempotency key itself is not part of it. */
    public String fingerprint() {
        StringBuilder out = new StringBuilder();
        text(out, buyerId);
        text(out, memberTier.name());
        text(out, operator);
        out.append(lines.size()).append('\n');
        for (OrderLine line : lines) {
            text(out, line.sku());
            out.append(line.quantity()).append('\n');
            out.append(line.unitPriceCents()).append('\n');
        }
        out.append(coupons.size()).append('\n');
        for (Coupon coupon : coupons) {
            text(out, coupon.code());
            text(out, coupon.kind().name());
            out.append(coupon.thresholdCents()).append('\n');
            out.append(coupon.offCents()).append('\n');
            out.append(coupon.rateBasisPoints()).append('\n');
            out.append(coupon.capCents()).append('\n');
            text(out, coupon.exclusionGroup());
        }
        return out.toString();
    }

    private static void text(StringBuilder out, String value) {
        out.append(value.length()).append(':').append(value).append('\n');
    }
}
