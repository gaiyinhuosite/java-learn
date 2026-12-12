package io.github.gaiyinhuosite.order.pricing;

import io.github.gaiyinhuosite.order.OrderLine;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Mutable payable while strategies run. A requested discount larger than the payable is capped. */
public final class PricingState {

    private final MemberTier tier;
    private final List<OrderLine> lines;
    private final List<Coupon> coupons;
    private final long subtotalCents;
    private long payableCents;
    private final List<AppliedDiscount> applied = new ArrayList<>();

    PricingState(MemberTier tier, List<OrderLine> lines, List<Coupon> coupons, long subtotalCents) {
        this.tier = Objects.requireNonNull(tier, "tier");
        this.lines = List.copyOf(lines);
        this.coupons = List.copyOf(coupons);
        if (subtotalCents < 0) {
            throw new IllegalArgumentException("subtotalCents");
        }
        this.subtotalCents = subtotalCents;
        this.payableCents = subtotalCents;
    }

    public MemberTier tier() {
        return tier;
    }

    public List<OrderLine> lines() {
        return lines;
    }

    public List<Coupon> coupons() {
        return coupons;
    }

    public long subtotalCents() {
        return subtotalCents;
    }

    public long payableCents() {
        return payableCents;
    }

    public void subtract(String strategy, String code, long requestedCents) {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(code, "code");
        if (requestedCents < 0) {
            throw new IllegalArgumentException("requestedCents");
        }
        long taken = Math.min(requestedCents, payableCents);
        if (taken == 0) {
            return;
        }
        payableCents -= taken;
        applied.add(new AppliedDiscount(strategy, code, taken));
    }

    PriceQuote toQuote() {
        long discount = 0;
        for (AppliedDiscount item : applied) {
            discount = Math.addExact(discount, item.discountCents());
        }
        return new PriceQuote(subtotalCents, discount, payableCents, List.copyOf(applied));
    }
}
