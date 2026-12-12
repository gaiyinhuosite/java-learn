package io.github.gaiyinhuosite.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.order.pricing.AppliedDiscount;
import io.github.gaiyinhuosite.order.pricing.Coupon;
import io.github.gaiyinhuosite.order.pricing.CouponKind;
import io.github.gaiyinhuosite.order.pricing.DiscountStrategy;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import io.github.gaiyinhuosite.order.pricing.MemberTierStrategy;
import io.github.gaiyinhuosite.order.pricing.MoneyMath;
import io.github.gaiyinhuosite.order.pricing.PriceQuote;
import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import io.github.gaiyinhuosite.order.pricing.PricingState;
import io.github.gaiyinhuosite.order.pricing.ThresholdRule;
import java.util.List;
import org.junit.jupiter.api.Test;

class PricingTest {

    private final PricingEngine engine = PricingEngine.standard(List.of(new ThresholdRule(10_000, 2_000)));

    @Test
    void demoQuoteMatchesTheWalkthrough() {
        PriceQuote quote = engine.quote(
                MemberTier.GOLD,
                List.of(new OrderLine("book", 2, 8_000), new OrderLine("mug", 1, 4_000)),
                List.of(new Coupon("OFF10", CouponKind.PERCENT, 0, 0, 1_000, 0, "")));

        assertEquals(20_000, quote.subtotalCents());
        assertEquals(5_600, quote.discountCents());
        assertEquals(14_400, quote.payableCents());
        assertEquals(
                List.of(
                        new AppliedDiscount("member-tier", "GOLD", 2_000),
                        new AppliedDiscount("threshold", "10000", 2_000),
                        new AppliedDiscount("coupon", "OFF10", 1_600)),
                quote.discounts());
    }

    @Test
    void regularPriceHasNoDiscountLine() {
        PriceQuote quote = engine.quote(MemberTier.REGULAR, List.of(new OrderLine("book", 1, 1_000)), List.of());

        assertEquals(1_000, quote.payableCents());
        assertTrue(quote.discounts().isEmpty());
    }

    @Test
    void silverTakesFivePercent() {
        PriceQuote quote = engine.quote(MemberTier.SILVER, List.of(new OrderLine("book", 1, 1_000)), List.of());

        assertEquals(50, quote.discountCents());
        assertEquals(950, quote.payableCents());
    }

    @Test
    void platinumTakesFifteenPercent() {
        PricingEngine bare = PricingEngine.standard(List.of());
        PriceQuote quote = bare.quote(MemberTier.PLATINUM, List.of(new OrderLine("book", 1, 2_000)), List.of());

        assertEquals(300, quote.discountCents());
        assertEquals(1_700, quote.payableCents());
    }

    @Test
    void oneCentRoundsHalfUpAtFiftyPercentAndDownJustBelow() {
        PricingEngine bare = PricingEngine.standard(List.of());
        PriceQuote half = bare.quote(
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 1, 1)),
                List.of(new Coupon("HALF", CouponKind.PERCENT, 0, 0, 5_000, 0, "")));
        PriceQuote under = bare.quote(
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 1, 1)),
                List.of(new Coupon("UNDER", CouponKind.PERCENT, 0, 0, 4_900, 0, "")));

        assertEquals(0, half.payableCents());
        assertEquals(1, half.discountCents());
        assertEquals(1, under.payableCents());
        assertTrue(under.discounts().isEmpty());
        assertEquals(2, MoneyMath.percentOff(10, 1_500));
        assertEquals(1, MoneyMath.percentOff(10, 1_400));
    }

    @Test
    void zeroSubtotalStaysZero() {
        PriceQuote quote = engine.quote(MemberTier.GOLD, List.of(new OrderLine("book", 1, 0)), List.of());

        assertEquals(0, quote.subtotalCents());
        assertEquals(0, quote.payableCents());
        assertTrue(quote.discounts().isEmpty());
    }

    @Test
    void capAndFixedAmountCannotDrivePayableNegative() {
        PricingEngine bare = PricingEngine.standard(List.of());
        PriceQuote capped = bare.quote(
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 1, 10_000)),
                List.of(new Coupon("CAP", CouponKind.PERCENT, 0, 0, 5_000, 300, "")));
        PriceQuote fixed = bare.quote(
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 1, 100)),
                List.of(new Coupon("BIG", CouponKind.FIXED, 0, 500, 0, 0, "")));

        assertEquals(300, capped.discountCents());
        assertEquals(9_700, capped.payableCents());
        assertEquals(0, fixed.payableCents());
        assertEquals(100, fixed.discounts().get(0).discountCents());
    }

    @Test
    void percentCouponsStackOnTheRemainder() {
        PricingEngine bare = PricingEngine.standard(List.of());
        PriceQuote quote = bare.quote(
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 1, 10_000)),
                List.of(
                        new Coupon("P2", CouponKind.PERCENT, 0, 0, 1_000, 0, "g2"),
                        new Coupon("P1", CouponKind.PERCENT, 0, 0, 1_000, 0, "g1")));

        assertEquals(8_100, quote.payableCents());
        assertEquals("P1", quote.discounts().get(0).code());
        assertEquals(1_000, quote.discounts().get(0).discountCents());
        assertEquals("P2", quote.discounts().get(1).code());
        assertEquals(900, quote.discounts().get(1).discountCents());
    }

    @Test
    void thresholdCouponsShareThePayableOnEntry() {
        PricingEngine bare = PricingEngine.standard(List.of());
        PriceQuote quote = bare.quote(
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 1, 10_000)),
                List.of(
                        new Coupon("B", CouponKind.THRESHOLD, 1_000, 700, 0, 0, "gb"),
                        new Coupon("A", CouponKind.THRESHOLD, 1_000, 500, 0, 0, "ga")));

        assertEquals(8_800, quote.payableCents());
        assertEquals(List.of("A", "B"), quote.discounts().stream().map(AppliedDiscount::code).toList());
    }

    @Test
    void exclusiveCouponsAndDuplicateCodesAreRejected() {
        OrderException exclusive = assertThrows(
                OrderException.class,
                () -> engine.quote(
                        MemberTier.REGULAR,
                        List.of(new OrderLine("book", 1, 1_000)),
                        List.of(
                                new Coupon("A", CouponKind.FIXED, 0, 100, 0, 0, "promo"),
                                new Coupon("B", CouponKind.FIXED, 0, 200, 0, 0, "promo"))));
        assertEquals(OrderError.COUPON_CONFLICT, exclusive.error());
        assertEquals("coupon_conflict", exclusive.code());

        OrderException duplicate = assertThrows(
                OrderException.class,
                () -> engine.quote(
                        MemberTier.REGULAR,
                        List.of(new OrderLine("book", 1, 1_000)),
                        List.of(
                                new Coupon("A", CouponKind.FIXED, 0, 100, 0, 0, ""),
                                new Coupon("A", CouponKind.FIXED, 0, 50, 0, 0, "other"))));
        assertEquals(OrderError.COUPON_CONFLICT, duplicate.error());
        assertEquals("duplicate_coupon", duplicate.code());
    }

    @Test
    void bestThresholdWinsAndMemberPriceIsItsBase() {
        PricingEngine tiers = PricingEngine.standard(List.of(
                new ThresholdRule(10_000, 1_000),
                new ThresholdRule(20_000, 3_000),
                new ThresholdRule(50_000, 9_000)));
        PriceQuote regular = tiers.quote(MemberTier.REGULAR, List.of(new OrderLine("book", 1, 30_000)), List.of());
        assertEquals(27_000, regular.payableCents());
        assertEquals("20000", regular.discounts().get(0).code());

        PricingEngine afterMember = PricingEngine.standard(List.of(
                new ThresholdRule(19_000, 5_000), new ThresholdRule(10_000, 1_000)));
        PriceQuote gold = afterMember.quote(MemberTier.GOLD, List.of(new OrderLine("book", 1, 20_000)), List.of());
        assertEquals(17_000, gold.payableCents());
        assertEquals("GOLD", gold.discounts().get(0).code());
        assertEquals("10000", gold.discounts().get(1).code());
    }

    @Test
    void unmetThresholdAddsNothing() {
        PriceQuote quote = engine.quote(MemberTier.REGULAR, List.of(new OrderLine("book", 1, 9_999)), List.of());

        assertEquals(9_999, quote.payableCents());
        assertTrue(quote.discounts().isEmpty());
    }

    @Test
    void customStrategyRunsInListOrder() {
        PricingEngine custom = new PricingEngine(List.of(new MemberTierStrategy(), new DiscountStrategy() {
            @Override
            public String name() {
                return "new-user";
            }

            @Override
            public void apply(PricingState state) {
                state.subtract(name(), "NEW", 300);
            }
        }));

        PriceQuote quote = custom.quote(MemberTier.GOLD, List.of(new OrderLine("book", 1, 1_000)), List.of());

        assertEquals(600, quote.payableCents());
        assertEquals("member-tier", quote.discounts().get(0).strategy());
        assertEquals(100, quote.discounts().get(0).discountCents());
        assertEquals("new-user", quote.discounts().get(1).strategy());
        assertEquals(300, quote.discounts().get(1).discountCents());
    }

    @Test
    void lineOverflowAndIllegalRateAreRejected() {
        OrderException overflow = assertThrows(
                OrderException.class,
                () -> engine.quote(MemberTier.REGULAR, List.of(new OrderLine("book", 2, Long.MAX_VALUE)), List.of()));
        assertEquals(OrderError.PRICING_OVERFLOW, overflow.error());
        assertEquals("pricing_overflow", overflow.code());

        OrderException rate = assertThrows(
                OrderException.class,
                () -> engine.quote(
                        MemberTier.REGULAR,
                        List.of(new OrderLine("book", 1, 100)),
                        List.of(new Coupon("X", CouponKind.PERCENT, 0, 0, 10_001, 0, ""))));
        assertEquals(OrderError.INVALID_ARGUMENT, rate.error());
        assertEquals("invalid_coupon", rate.code());
    }
}
