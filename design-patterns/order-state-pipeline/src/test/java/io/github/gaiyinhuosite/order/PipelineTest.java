package io.github.gaiyinhuosite.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.order.event.PublishPolicy;
import io.github.gaiyinhuosite.order.pipeline.CheckOutcome;
import io.github.gaiyinhuosite.order.pipeline.CheckPipeline;
import io.github.gaiyinhuosite.order.pipeline.OrderCheck;
import io.github.gaiyinhuosite.order.pipeline.PlacementContext;
import io.github.gaiyinhuosite.order.pricing.Coupon;
import io.github.gaiyinhuosite.order.pricing.CouponKind;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class PipelineTest {

    @Test
    void standardOrderIsArgumentThenPricingThenRiskThenInventory() {
        List<String> names = CheckPipeline.standard(PricingEngine.standard(List.of())).names();

        assertEquals(List.of("argument", "pricing", "risk", "inventory"), names);
    }

    @Test
    void invalidPriceStopsBeforeTheBlacklist() {
        Shop shop = Shop.standard();

        OrderException failure = assertThrows(
                OrderException.class,
                () -> shop.orders.place(new PlaceOrder(
                        "k",
                        "fraud-user",
                        MemberTier.REGULAR,
                        List.of(new OrderLine("book", 1, -1)),
                        List.of(),
                        "fraud-user")));

        assertEquals("invalid_price", failure.code());
        assertEquals(0, shop.risk.used("fraud-user"));
        assertEquals(10, shop.inventory.available("book"));
    }

    @Test
    void blankBuyerAndEmptyLinesDoNotTouchStock() {
        Shop shop = Shop.standard();

        assertEquals(
                "invalid_lines",
                assertThrows(
                                OrderException.class,
                                () -> shop.orders.place(new PlaceOrder(
                                        "k", "alice", MemberTier.REGULAR, List.of(), List.of(), "alice")))
                        .code());
        assertEquals(
                "invalid_buyer",
                assertThrows(
                                OrderException.class,
                                () -> shop.orders.place(new PlaceOrder(
                                        "k2",
                                        " ",
                                        MemberTier.REGULAR,
                                        List.of(new OrderLine("book", 1, 100)),
                                        List.of(),
                                        "alice")))
                        .code());
        assertEquals(10, shop.inventory.available("book"));
        assertEquals(0, shop.risk.used("alice"));
    }

    @Test
    void blacklistDoesNotReserveOrConsumeQuota() {
        Shop shop = Shop.standard();

        OrderException failure = assertThrows(
                OrderException.class, () -> shop.orders.place(Shop.order("k", "fraud-user", 1, 1_000)));

        assertEquals(OrderError.RISK_BLACKLISTED, failure.error());
        assertEquals("risk_blacklisted", failure.code());
        assertEquals(0, shop.risk.used("fraud-user"));
        assertEquals(0, shop.inventory.reserved("book"));
    }

    @Test
    void dailyLimitIsInclusiveAndCancelGivesTheQuotaBack() {
        Shop shop = Shop.risk(new RiskBook(Set.of(), 10_000, 1_000));
        PlaceResult first = shop.orders.place(Shop.book("a", 1, 600));
        shop.orders.place(Shop.book("b", 1, 400));
        assertEquals(1_000, shop.risk.used("alice"));

        OrderException daily = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("c", 1, 1)));
        assertEquals(OrderError.RISK_DAILY_LIMIT, daily.error());

        shop.orders.cancel(new CancelCommand(first.orderId(), "cancel-a", "alice", "changed mind"));
        assertEquals(400, shop.risk.used("alice"));
        assertEquals(9, shop.inventory.available("book"));

        PlaceResult third = shop.orders.place(Shop.book("c", 1, 1));
        assertFalse(third.replayed());
        assertEquals(401, shop.risk.used("alice"));
    }

    @Test
    void perOrderLimitIsInclusive() {
        Shop shop = Shop.risk(new RiskBook(Set.of(), 1_000, 5_000));

        assertFalse(shop.orders.place(Shop.book("ok", 1, 1_000)).replayed());
        OrderException over = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("over", 1, 1_001)));

        assertEquals(OrderError.RISK_ORDER_LIMIT, over.error());
        assertEquals(1_000, shop.risk.used("alice"));
        assertEquals(1, shop.inventory.reserved("book"));
    }

    @Test
    void unknownSkuAndShortStockRestoreQuota() {
        Shop shop = Shop.standard();

        OrderException unknown = assertThrows(
                OrderException.class,
                () -> shop.orders.place(new PlaceOrder(
                        "u", "alice", MemberTier.REGULAR, List.of(new OrderLine("nope", 1, 500)), List.of(), "alice")));
        assertEquals(OrderError.UNKNOWN_SKU, unknown.error());
        assertEquals(0, shop.risk.used("alice"));

        OrderException shortStock = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("s", 11, 100)));
        assertEquals(OrderError.INSUFFICIENT_STOCK, shortStock.error());
        assertEquals("insufficient_stock", shortStock.code());
        assertEquals(0, shop.risk.used("alice"));
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(10, shop.inventory.onHand("book"));
    }

    @Test
    void failedPlaceDoesNotConsumeTheIdempotencyKey() {
        Shop shop = Shop.standard();
        assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("again", 11, 100)));

        PlaceResult placed = shop.orders.place(Shop.book("again", 1, 100));

        assertFalse(placed.replayed());
        assertEquals(1, shop.inventory.reserved("book"));
        assertEquals(100, shop.orders.view(placed.orderId()).payableCents());
    }

    @Test
    void failureSkipsLaterChecks() {
        AtomicInteger later = new AtomicInteger();
        CheckPipeline pipeline = new CheckPipeline(List.of(failing("forced"), counting(later)));
        Shop shop = Shop.of(pipeline, new RiskBook(Set.of(), 50_000, 200_000), PublishPolicy.ISOLATE);

        OrderException failure = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("k", 1, 100)));

        assertEquals("forced", failure.code());
        assertEquals(0, later.get());
        assertEquals(10, shop.inventory.available("book"));
    }

    @Test
    void laterFailureRollsBackReserveAndQuota() {
        CheckPipeline pipeline = new CheckPipeline(List.of(holding(), new OrderCheck() {
            @Override
            public String name() {
                return "observe";
            }

            @Override
            public CheckOutcome apply(PlacementContext context) {
                assertEquals(8, context.inventory().available("book"));
                assertEquals(500, context.risk().used("alice"));
                return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "forced", "forced");
            }
        }));
        Shop shop = Shop.of(pipeline, new RiskBook(Set.of(), 50_000, 200_000), PublishPolicy.ISOLATE);

        OrderException failure = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("k", 1, 100)));

        assertEquals("forced", failure.code());
        assertEquals(10, shop.inventory.available("book"));
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(10, shop.inventory.onHand("book"));
        assertEquals(0, shop.risk.used("alice"));
        OrderException missing = assertThrows(OrderException.class, () -> shop.orders.view("ord-1"));
        assertEquals(OrderError.ORDER_NOT_FOUND, missing.error());
    }

    @Test
    void passingPipelineWithoutAQuoteDoesNotOpenAnOrder() {
        CheckPipeline pipeline = new CheckPipeline(List.of(new OrderCheck() {
            @Override
            public String name() {
                return "pass";
            }

            @Override
            public CheckOutcome apply(PlacementContext context) {
                return CheckOutcome.pass();
            }
        }));
        Shop shop = Shop.of(pipeline, new RiskBook(Set.of(), 1, 1), PublishPolicy.ISOLATE);

        OrderException failure = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("k", 1, 100)));

        assertEquals("missing_quote", failure.code());
        assertEquals(0, shop.inventory.reserved("book"));
        assertThrows(OrderException.class, () -> shop.orders.view("ord-1"));
    }

    @Test
    void sameSkuOnTwoLinesReservesTheSum() {
        Shop shop = Shop.standard();

        PlaceResult placed = shop.orders.place(new PlaceOrder(
                "k",
                "alice",
                MemberTier.REGULAR,
                List.of(new OrderLine("book", 2, 100), new OrderLine("book", 3, 100)),
                List.of(),
                "alice"));

        assertEquals(500, placed.quote().payableCents());
        assertEquals(5, shop.inventory.reserved("book"));
        assertEquals(5, shop.inventory.available("book"));
        assertEquals(10, shop.inventory.onHand("book"));
    }

    @Test
    void replayDoesNotReserveAgainAndADifferentRequestConflicts() {
        Shop shop = Shop.standard();
        PlaceResult first = shop.orders.place(Shop.book("k", 2, 100));
        PlaceResult second = shop.orders.place(Shop.book("k", 2, 100));

        assertFalse(first.replayed());
        assertTrue(second.replayed());
        assertEquals(first.orderId(), second.orderId());
        assertEquals(first.quote(), second.quote());
        assertEquals(2, shop.inventory.reserved("book"));

        OrderException conflict = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("k", 1, 100)));
        assertEquals(OrderError.IDEMPOTENCY_CONFLICT, conflict.error());
        assertEquals("idempotency_conflict", conflict.code());
        assertEquals(2, shop.inventory.reserved("book"));
        assertEquals(200, shop.orders.view(first.orderId()).payableCents());
    }

    @Test
    void couponConflictAndOverflowDoNotReserve() {
        Shop shop = Shop.standard();

        OrderException conflict = assertThrows(
                OrderException.class,
                () -> shop.orders.place(new PlaceOrder(
                        "k",
                        "alice",
                        MemberTier.REGULAR,
                        List.of(new OrderLine("book", 1, 1_000)),
                        List.of(
                                new Coupon("A", CouponKind.FIXED, 0, 100, 0, 0, "promo"),
                                new Coupon("B", CouponKind.FIXED, 0, 80, 0, 0, "promo")),
                        "alice")));
        assertEquals("coupon_conflict", conflict.code());

        OrderException overflow = assertThrows(OrderException.class, () -> shop.orders.place(Shop.book("over", 2, Long.MAX_VALUE)));
        assertEquals(OrderError.PRICING_OVERFLOW, overflow.error());
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(0, shop.risk.used("alice"));
    }

    private static OrderCheck failing(String code) {
        return new OrderCheck() {
            @Override
            public String name() {
                return "fail";
            }

            @Override
            public CheckOutcome apply(PlacementContext context) {
                return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, code, code);
            }
        };
    }

    private static OrderCheck counting(AtomicInteger calls) {
        return new OrderCheck() {
            @Override
            public String name() {
                return "later";
            }

            @Override
            public CheckOutcome apply(PlacementContext context) {
                calls.incrementAndGet();
                return CheckOutcome.pass();
            }
        };
    }

    private static OrderCheck holding() {
        return new OrderCheck() {
            @Override
            public String name() {
                return "hold";
            }

            @Override
            public CheckOutcome apply(PlacementContext context) {
                context.reserveAll(Map.of("book", 2));
                context.consumeQuota("alice", 500);
                return CheckOutcome.pass();
            }
        };
    }
}
