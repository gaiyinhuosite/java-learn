package io.github.gaiyinhuosite.order.pricing;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import io.github.gaiyinhuosite.order.OrderLine;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Runs pricing strategies in list order. The standard list is member tier, then one store
 * threshold, then coupons. Mutual exclusion is rejected before any strategy runs.
 */
public final class PricingEngine {

    private final List<DiscountStrategy> strategies;

    public PricingEngine(List<DiscountStrategy> strategies) {
        this.strategies = List.copyOf(Objects.requireNonNull(strategies, "strategies"));
        if (this.strategies.isEmpty()) {
            throw new IllegalArgumentException("strategies");
        }
        for (DiscountStrategy strategy : this.strategies) {
            Objects.requireNonNull(strategy, "strategy");
        }
    }

    public static PricingEngine standard(List<ThresholdRule> storeThresholds) {
        Objects.requireNonNull(storeThresholds, "storeThresholds");
        return new PricingEngine(List.of(
                new MemberTierStrategy(), new ThresholdStrategy(storeThresholds), new CouponStrategy()));
    }

    public PriceQuote quote(MemberTier tier, List<OrderLine> lines, List<Coupon> coupons) {
        Objects.requireNonNull(tier, "tier");
        Objects.requireNonNull(lines, "lines");
        Objects.requireNonNull(coupons, "coupons");
        validateCoupons(coupons);
        long subtotal = 0;
        for (OrderLine line : lines) {
            Objects.requireNonNull(line, "line");
            subtotal = MoneyMath.add(subtotal, MoneyMath.lineAmount(line.unitPriceCents(), line.quantity()));
        }
        PricingState state = new PricingState(tier, lines, coupons, subtotal);
        for (DiscountStrategy strategy : strategies) {
            strategy.apply(state);
        }
        return state.toQuote();
    }

    private static void validateCoupons(List<Coupon> coupons) {
        Set<String> codes = new HashSet<>();
        Map<String, String> groups = new HashMap<>();
        for (Coupon coupon : coupons) {
            Objects.requireNonNull(coupon, "coupon");
            if (!token(coupon.code())) {
                throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_coupon", coupon.code());
            }
            if (!codes.add(coupon.code())) {
                throw new OrderException(OrderError.COUPON_CONFLICT, "duplicate_coupon", coupon.code());
            }
            if (coupon.thresholdCents() < 0 || coupon.capCents() < 0) {
                throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_coupon", coupon.code());
            }
            if (coupon.rateBasisPoints() < 0 || coupon.rateBasisPoints() > 10_000) {
                throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_coupon", coupon.code());
            }
            if (coupon.kind() != CouponKind.PERCENT && coupon.offCents() <= 0) {
                throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_coupon", coupon.code());
            }
            if (coupon.offCents() < 0) {
                throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_coupon", coupon.code());
            }
            String group = coupon.exclusionGroup();
            if (group.isEmpty()) {
                continue;
            }
            if (!token(group)) {
                throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_coupon", group);
            }
            String previous = groups.putIfAbsent(group, coupon.code());
            if (previous != null) {
                throw new OrderException(OrderError.COUPON_CONFLICT, "coupon_conflict", group);
            }
        }
    }

    private static boolean token(String value) {
        return !value.isBlank() && value.length() <= 64 && value.equals(value.trim());
    }
}
