package io.github.gaiyinhuosite.order.pricing;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Coupons. Thresholds all look at the payable on entry, so a later threshold still sees the
 * original base. Percent and fixed amounts then come off whatever is left, in code order.
 * A percent cap of 0 means there is no cap.
 */
public final class CouponStrategy implements DiscountStrategy {

    @Override
    public String name() {
        return "coupon";
    }

    @Override
    public void apply(PricingState state) {
        List<Coupon> ordered = new ArrayList<>(state.coupons());
        ordered.sort(Comparator.comparingInt(CouponStrategy::rank).thenComparing(Coupon::code));
        long thresholdBase = state.payableCents();
        for (Coupon coupon : ordered) {
            switch (coupon.kind()) {
                case THRESHOLD -> applyThreshold(state, coupon, thresholdBase);
                case PERCENT -> applyPercent(state, coupon);
                case FIXED -> state.subtract(name(), coupon.code(), coupon.offCents());
            }
        }
    }

    private void applyThreshold(PricingState state, Coupon coupon, long thresholdBase) {
        if (thresholdBase >= coupon.thresholdCents()) {
            state.subtract(name(), coupon.code(), coupon.offCents());
        }
    }

    private void applyPercent(PricingState state, Coupon coupon) {
        long raw = MoneyMath.percentOff(state.payableCents(), coupon.rateBasisPoints());
        if (coupon.capCents() > 0) {
            raw = Math.min(raw, coupon.capCents());
        }
        state.subtract(name(), coupon.code(), raw);
    }

    private static int rank(Coupon coupon) {
        return switch (coupon.kind()) {
            case THRESHOLD -> 0;
            case PERCENT -> 1;
            case FIXED -> 2;
        };
    }
}
