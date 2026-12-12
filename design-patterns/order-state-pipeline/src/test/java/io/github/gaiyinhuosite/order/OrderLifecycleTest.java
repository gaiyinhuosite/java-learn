package io.github.gaiyinhuosite.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.order.event.OrderAllocatedEvent;
import io.github.gaiyinhuosite.order.event.OrderCancelledEvent;
import io.github.gaiyinhuosite.order.event.OrderDeliveredEvent;
import io.github.gaiyinhuosite.order.event.OrderPaidEvent;
import io.github.gaiyinhuosite.order.event.OrderShippedEvent;
import io.github.gaiyinhuosite.order.pricing.Coupon;
import io.github.gaiyinhuosite.order.pricing.CouponKind;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderLifecycleTest {

    @Test
    void placementStoresTheDemoQuoteAndHoldsStock() {
        Shop shop = Shop.standard();

        PlaceResult placed = shop.orders.place(new PlaceOrder(
                "place-1",
                "alice",
                MemberTier.GOLD,
                List.of(new OrderLine("book", 2, 8_000), new OrderLine("mug", 1, 4_000)),
                List.of(new Coupon("OFF10", CouponKind.PERCENT, 0, 0, 1_000, 0, "")),
                "alice"));

        assertEquals(14_400, placed.quote().payableCents());
        OrderView view = shop.orders.view(placed.orderId());
        assertEquals(OrderStatus.CREATED, view.status());
        assertEquals(20_000, view.subtotalCents());
        assertEquals(5_600, view.discountCents());
        assertEquals(14_400, view.payableCents());
        assertEquals(3, view.discounts().size());
        assertFalse(view.paid());
        assertEquals(2, shop.inventory.reserved("book"));
        assertEquals(8, shop.inventory.available("book"));
        assertEquals(10, shop.inventory.onHand("book"));
        assertEquals(1, shop.inventory.reserved("mug"));
        assertEquals(4, shop.inventory.available("mug"));
        assertEquals(5, shop.inventory.onHand("mug"));
        assertEquals(14_400, shop.risk.used("alice"));
    }

    @Test
    void guardsReplaysAndTheAuditChainStayConsistentThroughDelivery() {
        Shop shop = Shop.standard();
        Instant start = Instant.parse("2026-12-12T00:00:00Z");
        PlaceResult placed = shop.orders.place(Shop.book("place", 2, 100));
        String id = placed.orderId();

        OrderException mismatch = assertThrows(
                OrderException.class, () -> shop.orders.pay(new PayCommand(id, "pay", 1, "alice", "pay")));
        assertEquals(OrderError.GUARD_REJECTED, mismatch.error());
        assertEquals("payment_mismatch", mismatch.code());
        assertEquals("payment 1 payable 200", mismatch.getMessage());
        assertEquals(OrderStatus.CREATED, shop.orders.view(id).status());
        assertEquals(1, shop.orders.view(id).audit().size());
        assertTrue(shop.listener.received.isEmpty());

        shop.advance();
        TransitionResult paid = shop.orders.pay(new PayCommand(id, "pay", 200, "alice", "pay"));
        assertFalse(paid.replayed());
        assertEquals(OrderStatus.CREATED, paid.fromStatus());
        assertEquals(OrderStatus.PAID, paid.toStatus());

        TransitionResult replay = shop.orders.pay(new PayCommand(id, "pay", 200, "alice", "pay"));
        assertTrue(replay.replayed());
        assertEquals(paid.fromStatus(), replay.fromStatus());
        assertEquals(1, shop.listener.received.size());

        OrderException conflict = assertThrows(
                OrderException.class, () -> shop.orders.pay(new PayCommand(id, "pay", 200, "alice", "other")));
        assertEquals(OrderError.IDEMPOTENCY_CONFLICT, conflict.error());
        assertEquals(2, shop.orders.view(id).audit().size());
        assertEquals(1, shop.listener.received.size());

        OrderException warehouse = assertThrows(
                OrderException.class,
                () -> shop.orders.allocate(new AllocateCommand(id, "alloc", " ", "bob", "allocate")));
        assertEquals("missing_warehouse", warehouse.code());
        assertEquals(OrderStatus.PAID, shop.orders.view(id).status());

        shop.advance();
        shop.orders.allocate(new AllocateCommand(id, "alloc", "WH-1", "bob", "allocate"));
        assertEquals(2, shop.inventory.reserved("book"));
        assertEquals(10, shop.inventory.onHand("book"));

        assertEquals(
                "missing_carrier",
                assertThrows(
                                OrderException.class,
                                () -> shop.orders.ship(new ShipCommand(id, "ship", "", "SF1", "bob", "ship")))
                        .code());
        OrderException tracking = assertThrows(
                OrderException.class, () -> shop.orders.ship(new ShipCommand(id, "ship", "SF", "", "bob", "ship")));
        assertEquals(OrderError.GUARD_REJECTED, tracking.error());
        assertEquals("missing_tracking", tracking.code());
        assertEquals(OrderStatus.ALLOCATED, shop.orders.view(id).status());

        shop.advance();
        shop.orders.ship(new ShipCommand(id, "ship", "SF", "SF1", "bob", "ship"));
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(8, shop.inventory.onHand("book"));
        assertEquals(8, shop.inventory.available("book"));

        assertEquals(
                "missing_signature",
                assertThrows(
                                OrderException.class,
                                () -> shop.orders.deliver(new DeliverCommand(id, "deliver", "", "cara", "deliver")))
                        .code());

        shop.advance();
        shop.orders.deliver(new DeliverCommand(id, "deliver", "Sam", "cara", "deliver"));

        OrderException cancel = assertThrows(
                OrderException.class, () -> shop.orders.cancel(new CancelCommand(id, "cancel", "alice", "late")));
        assertEquals(OrderError.ILLEGAL_TRANSITION, cancel.error());
        assertEquals(OrderStatus.DELIVERED, cancel.fromStatus());
        assertEquals(OrderStatus.CANCELLED, cancel.toStatus());

        OrderView view = shop.orders.view(id);
        assertEquals(OrderStatus.DELIVERED, view.status());
        assertTrue(view.paid());
        assertEquals(200, view.paidCents());
        assertEquals("WH-1", view.warehouseCode());
        assertEquals("SF", view.carrier());
        assertEquals("SF1", view.trackingNumber());
        assertEquals("Sam", view.signedBy());
        List<AuditEntry> audit = view.audit();
        assertEquals(5, audit.size());
        assertNull(audit.get(0).fromStatus());
        assertEquals(OrderStatus.CREATED, audit.get(0).toStatus());
        assertEquals("place", audit.get(0).reason());
        assertEquals("place", audit.get(0).idempotencyKey());
        assertEquals("alice", audit.get(0).operator());
        for (int i = 0; i < audit.size(); i++) {
            assertEquals(i + 1, audit.get(i).sequence());
            if (i > 0) {
                assertEquals(audit.get(i - 1).toStatus(), audit.get(i).fromStatus());
            }
        }
        assertEquals(start, audit.get(0).at());
        assertEquals(start.plusSeconds(1), audit.get(1).at());
        assertEquals(start.plusSeconds(2), audit.get(2).at());
        assertEquals(start.plusSeconds(3), audit.get(3).at());
        assertEquals(start.plusSeconds(4), audit.get(4).at());
        assertEquals("pay", audit.get(1).idempotencyKey());
        assertEquals("bob", audit.get(2).operator());
        assertEquals("ship", audit.get(3).reason());
        assertEquals("cara", audit.get(4).operator());
        assertThrows(UnsupportedOperationException.class, () -> audit.add(audit.get(0)));
        assertThrows(UnsupportedOperationException.class, () -> view.lines().clear());

        assertEquals(4, shop.listener.received.size());
        OrderPaidEvent paidEvent = assertInstanceOf(OrderPaidEvent.class, shop.listener.received.get(0));
        assertEquals(200, paidEvent.amountCents());
        assertEquals("alice", paidEvent.buyerId());
        assertEquals(audit.get(1).at(), paidEvent.occurredAt());
        assertEquals("WH-1", assertInstanceOf(OrderAllocatedEvent.class, shop.listener.received.get(1)).warehouseCode());
        OrderShippedEvent shippedEvent = assertInstanceOf(OrderShippedEvent.class, shop.listener.received.get(2));
        assertEquals("SF", shippedEvent.carrier());
        assertEquals("SF1", shippedEvent.trackingNumber());
        assertEquals(audit.get(3).at(), shippedEvent.occurredAt());
        assertEquals(
                "Sam",
                assertInstanceOf(OrderDeliveredEvent.class, shop.listener.received.get(3)).signedBy());
    }

    @Test
    void illegalEdgesDoNotWriteAuditOrMoveStock() {
        Shop shop = Shop.standard();
        String id = shop.orders.place(Shop.book("p", 1, 100)).orderId();

        OrderException ship = assertThrows(
                OrderException.class, () -> shop.orders.ship(new ShipCommand(id, "ship", "SF", "T1", "bob", "ship")));
        assertEquals(OrderError.ILLEGAL_TRANSITION, ship.error());
        assertEquals("CREATED -> SHIPPED", ship.getMessage());
        assertEquals(OrderStatus.CREATED, ship.fromStatus());
        assertEquals(OrderStatus.SHIPPED, ship.toStatus());
        assertEquals(id, ship.orderId());
        assertEquals(1, shop.orders.view(id).audit().size());
        assertEquals(1, shop.inventory.reserved("book"));
        assertTrue(shop.listener.received.isEmpty());

        OrderException refund = assertThrows(
                OrderException.class, () -> shop.orders.refund(new RefundCommand(id, "refund", 100, "alice", "no")));
        assertEquals(OrderError.ILLEGAL_TRANSITION, refund.error());
        assertEquals(OrderStatus.CREATED, refund.fromStatus());
        assertEquals(OrderStatus.REFUNDED, refund.toStatus());

        shop.orders.pay(new PayCommand(id, "pay", 100, "alice", "pay"));
        OrderException cancel = assertThrows(
                OrderException.class, () -> shop.orders.cancel(new CancelCommand(id, "cancel", "alice", "no")));
        assertEquals(OrderError.ILLEGAL_TRANSITION, cancel.error());
        assertEquals(OrderStatus.PAID, shop.orders.view(id).status());
        assertEquals(1, shop.inventory.reserved("book"));
        assertEquals(100, shop.risk.used("alice"));
    }

    @Test
    void cancelRequiresAReasonThenReleasesTheHold() {
        Shop shop = Shop.standard();
        PlaceResult placed = shop.orders.place(Shop.book("p", 2, 150));
        assertEquals(300, shop.risk.used("alice"));

        OrderException blank = assertThrows(
                OrderException.class, () -> shop.orders.cancel(new CancelCommand(placed.orderId(), "c", "alice", "  ")));
        assertEquals(OrderError.GUARD_REJECTED, blank.error());
        assertEquals("missing_reason", blank.code());
        assertEquals(2, shop.inventory.reserved("book"));
        assertEquals(1, shop.orders.view(placed.orderId()).audit().size());

        TransitionResult cancelled = shop.orders.cancel(new CancelCommand(placed.orderId(), "c", "alice", "changed mind"));
        assertEquals(OrderStatus.CANCELLED, cancelled.toStatus());
        assertEquals(OrderStatus.CREATED, cancelled.fromStatus());
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(10, shop.inventory.onHand("book"));
        assertEquals(0, shop.risk.used("alice"));
        assertInstanceOf(OrderCancelledEvent.class, shop.listener.received.get(0));
        assertEquals(2, shop.orders.view(placed.orderId()).audit().size());

        TransitionResult replay = shop.orders.cancel(new CancelCommand(placed.orderId(), "c", "alice", "changed mind"));
        assertTrue(replay.replayed());
        assertEquals(1, shop.listener.received.size());

        OrderException pay = assertThrows(
                OrderException.class,
                () -> shop.orders.pay(new PayCommand(placed.orderId(), "pay", 300, "alice", "pay")));
        assertEquals(OrderError.ILLEGAL_TRANSITION, pay.error());
    }

    @Test
    void refundBeforeShipRestoresStockAndQuota() {
        Shop shop = Shop.standard();
        String id = shop.orders.place(Shop.book("p", 2, 100)).orderId();
        shop.orders.pay(new PayCommand(id, "pay", 200, "alice", "pay"));

        OrderException wrong = assertThrows(
                OrderException.class, () -> shop.orders.refund(new RefundCommand(id, "refund", 100, "alice", "partial")));
        assertEquals("refund_mismatch", wrong.code());
        assertEquals("refund 100 paid 200", wrong.getMessage());
        assertEquals(OrderStatus.PAID, shop.orders.view(id).status());
        assertEquals(2, shop.inventory.reserved("book"));
        assertEquals(200, shop.risk.used("alice"));
        assertEquals(2, shop.orders.view(id).audit().size());

        shop.orders.refund(new RefundCommand(id, "refund", 200, "alice", "full"));
        OrderView view = shop.orders.view(id);
        assertEquals(OrderStatus.REFUNDED, view.status());
        assertTrue(view.refunded());
        assertEquals(200, view.refundedCents());
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(10, shop.inventory.onHand("book"));
        assertEquals(0, shop.risk.used("alice"));

        OrderException again = assertThrows(
                OrderException.class, () -> shop.orders.refund(new RefundCommand(id, "again", 200, "alice", "full")));
        assertEquals(OrderError.ILLEGAL_TRANSITION, again.error());
        assertEquals(OrderStatus.REFUNDED, again.fromStatus());
    }

    @Test
    void refundFromAllocatedReleasesTheHold() {
        Shop shop = Shop.standard();
        String id = shop.orders.place(Shop.book("p", 1, 80)).orderId();
        shop.orders.pay(new PayCommand(id, "pay", 80, "alice", "pay"));
        shop.orders.allocate(new AllocateCommand(id, "alloc", "WH-1", "bob", "allocate"));

        shop.orders.refund(new RefundCommand(id, "refund", 80, "alice", "full"));

        assertEquals(OrderStatus.REFUNDED, shop.orders.view(id).status());
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(10, shop.inventory.onHand("book"));
        assertEquals(0, shop.risk.used("alice"));
    }

    @Test
    void refundAfterShipmentDoesNotRestockOrReturnQuota() {
        Shop shop = Shop.standard();
        String id = shop.orders.place(Shop.book("p", 3, 100)).orderId();
        shop.orders.pay(new PayCommand(id, "pay", 300, "alice", "pay"));
        shop.orders.allocate(new AllocateCommand(id, "alloc", "WH-1", "bob", "allocate"));
        shop.orders.ship(new ShipCommand(id, "ship", "SF", "T", "bob", "ship"));
        assertEquals(7, shop.inventory.onHand("book"));

        shop.orders.deliver(new DeliverCommand(id, "deliver", "Sam", "cara", "deliver"));
        shop.orders.refund(new RefundCommand(id, "refund", 300, "alice", "return"));

        assertEquals(OrderStatus.REFUNDED, shop.orders.view(id).status());
        assertEquals(300, shop.orders.view(id).refundedCents());
        assertEquals(7, shop.inventory.onHand("book"));
        assertEquals(0, shop.inventory.reserved("book"));
        assertEquals(300, shop.risk.used("alice"));
        List<AuditEntry> audit = shop.orders.view(id).audit();
        assertEquals(6, audit.size());
        assertEquals(OrderStatus.DELIVERED, audit.get(5).fromStatus());
        assertEquals(OrderStatus.REFUNDED, audit.get(5).toStatus());
    }

    @Test
    void zeroPayableCanBePaid() {
        Shop shop = Shop.standard();
        PlaceResult placed = shop.orders.place(Shop.book("free", 1, 0));
        assertEquals(0, placed.quote().payableCents());
        assertTrue(placed.quote().discounts().isEmpty());

        TransitionResult paid = shop.orders.pay(new PayCommand(placed.orderId(), "pay", 0, "alice", "pay"));

        assertEquals(OrderStatus.PAID, paid.toStatus());
        assertEquals(0, shop.orders.view(placed.orderId()).paidCents());
        assertTrue(shop.orders.view(placed.orderId()).paid());
        OrderPaidEvent event = assertInstanceOf(OrderPaidEvent.class, shop.listener.received.get(0));
        assertEquals(0, event.amountCents());
        assertEquals(1, shop.inventory.reserved("book"));
        assertEquals(0, shop.risk.used("alice"));
    }

    @Test
    void missingOrderAndBlankOperatorAreRejected() {
        Shop shop = Shop.standard();
        OrderException missing = assertThrows(
                OrderException.class, () -> shop.orders.pay(new PayCommand("ord-9", "pay", 1, "alice", "pay")));
        assertEquals(OrderError.ORDER_NOT_FOUND, missing.error());
        assertEquals("order_not_found", missing.code());

        String id = shop.orders.place(Shop.book("p", 1, 100)).orderId();
        OrderException operator = assertThrows(
                OrderException.class, () -> shop.orders.pay(new PayCommand(id, "pay", 100, " ", "pay")));
        assertEquals(OrderError.INVALID_ARGUMENT, operator.error());
        assertEquals("invalid_operator", operator.code());
        assertEquals(OrderStatus.CREATED, shop.orders.view(id).status());
        assertEquals(1, shop.orders.view(id).audit().size());
    }
}
