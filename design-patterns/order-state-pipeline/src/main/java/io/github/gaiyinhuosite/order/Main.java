package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.event.DomainEvent;
import io.github.gaiyinhuosite.order.event.DomainEventListener;
import io.github.gaiyinhuosite.order.event.DomainEventPublisher;
import io.github.gaiyinhuosite.order.event.PublishPolicy;
import io.github.gaiyinhuosite.order.inventory.Inventory;
import io.github.gaiyinhuosite.order.pipeline.CheckPipeline;
import io.github.gaiyinhuosite.order.pricing.AppliedDiscount;
import io.github.gaiyinhuosite.order.pricing.Coupon;
import io.github.gaiyinhuosite.order.pricing.CouponKind;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import io.github.gaiyinhuosite.order.pricing.ThresholdRule;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * One order from quote to delivery, then a blacklisted buyer. The clock is fixed so the audit
 * lines do not depend on the machine time.
 */
public final class Main {

    public static void main(String[] args) {
        Inventory inventory = new Inventory();
        inventory.add("book", 10);
        inventory.add("mug", 5);
        RiskBook risk = new RiskBook(Set.of("fraud-user"), 50_000L, 200_000L);
        PricingEngine pricing = PricingEngine.standard(List.of(new ThresholdRule(10_000L, 2_000L)));
        ManualClock clock = new ManualClock(Instant.parse("2026-12-12T00:00:00Z"));
        DomainEventPublisher publisher = new DomainEventPublisher(List.of(new PrintingListener()), PublishPolicy.ISOLATE);
        OrderService orders = new OrderService(CheckPipeline.standard(pricing), inventory, risk, publisher, clock);

        PlaceResult placed = orders.place(new PlaceOrder(
                "place-1",
                "alice",
                MemberTier.GOLD,
                List.of(new OrderLine("book", 2, 8_000L), new OrderLine("mug", 1, 4_000L)),
                List.of(new Coupon("OFF10", CouponKind.PERCENT, 0L, 0L, 1_000, 0L, "")),
                "alice"));
        System.out.println("placed " + placed.orderId() + " payable=" + placed.quote().payableCents()
                + " replayed=" + placed.replayed());
        System.out.println("subtotal " + placed.quote().subtotalCents());
        for (AppliedDiscount discount : placed.quote().discounts()) {
            System.out.println("discount " + discount.strategy() + " " + discount.code() + " " + discount.discountCents());
        }

        String orderId = placed.orderId();
        long payable = placed.quote().payableCents();
        clock.advance(Duration.ofSeconds(1));
        print(orders.pay(new PayCommand(orderId, "pay-1", payable, "alice", "pay")));
        print(orders.pay(new PayCommand(orderId, "pay-1", payable, "alice", "pay")));

        clock.advance(Duration.ofSeconds(1));
        print(orders.allocate(new AllocateCommand(orderId, "alloc-1", "WH-1", "bob", "allocate")));

        clock.advance(Duration.ofSeconds(1));
        print(orders.ship(new ShipCommand(orderId, "ship-1", "SF", "SF1234567890", "bob", "ship")));

        clock.advance(Duration.ofSeconds(1));
        print(orders.deliver(new DeliverCommand(orderId, "deliver-1", "Sam", "cara", "deliver")));

        for (AuditEntry entry : orders.view(orderId).audit()) {
            String from = entry.fromStatus() == null ? "-" : entry.fromStatus().name();
            System.out.println("audit " + entry.sequence() + " " + from + " -> " + entry.toStatus()
                    + " at " + entry.at() + " by " + entry.operator()
                    + " reason=" + entry.reason() + " key=" + entry.idempotencyKey());
        }
        System.out.println("book onHand=" + inventory.onHand("book")
                + " reserved=" + inventory.reserved("book")
                + " available=" + inventory.available("book"));

        try {
            orders.place(new PlaceOrder(
                    "place-fraud",
                    "fraud-user",
                    MemberTier.REGULAR,
                    List.of(new OrderLine("book", 1, 1_000L)),
                    List.of(),
                    "fraud-user"));
            System.out.println("blacklist unexpectedly passed");
        } catch (OrderException rejected) {
            System.out.println("rejected: " + rejected.code() + " buyer fraud-user");
        }
    }

    private static void print(TransitionResult result) {
        System.out.println(verb(result.toStatus()) + " " + result.orderId() + " " + result.fromStatus()
                + " -> " + result.toStatus() + " replayed=" + result.replayed());
    }

    private static String verb(OrderStatus status) {
        return switch (status) {
            case PAID -> "paid";
            case ALLOCATED -> "allocated";
            case SHIPPED -> "shipped";
            case DELIVERED -> "delivered";
            case CANCELLED -> "cancelled";
            case REFUNDED -> "refunded";
            case CREATED -> "created";
        };
    }

    private static final class PrintingListener implements DomainEventListener {

        @Override
        public String name() {
            return "stdout";
        }

        @Override
        public void onEvent(DomainEvent event) {
            System.out.println("event " + event.logLine());
        }
    }
}
