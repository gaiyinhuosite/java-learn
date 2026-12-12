package io.github.gaiyinhuosite.order;

import java.util.HashMap;
import java.util.Map;

/**
 * Legal edges. Cancel exists only from {@link OrderStatus#CREATED}. Paying and cancelling are
 * therefore alternatives: the lock lets one of them commit. After payment the exit is a refund.
 * A missing edge is an illegal transition. An edge whose guard throws is a guard rejection.
 */
final class TransitionTable {

    private final Map<Edge, TransitionGuard> edges = new HashMap<>();

    static TransitionTable standard() {
        TransitionTable table = new TransitionTable();
        table.allow(OrderStatus.CREATED, OrderStatus.PAID, TransitionTable::pay);
        table.allow(OrderStatus.CREATED, OrderStatus.CANCELLED, TransitionTable::cancel);
        table.allow(OrderStatus.PAID, OrderStatus.ALLOCATED, TransitionTable::allocate);
        table.allow(OrderStatus.PAID, OrderStatus.REFUNDED, TransitionTable::refund);
        table.allow(OrderStatus.ALLOCATED, OrderStatus.SHIPPED, TransitionTable::ship);
        table.allow(OrderStatus.ALLOCATED, OrderStatus.REFUNDED, TransitionTable::refund);
        table.allow(OrderStatus.SHIPPED, OrderStatus.DELIVERED, TransitionTable::deliver);
        table.allow(OrderStatus.SHIPPED, OrderStatus.REFUNDED, TransitionTable::refund);
        table.allow(OrderStatus.DELIVERED, OrderStatus.REFUNDED, TransitionTable::refund);
        return table;
    }

    TransitionGuard guard(OrderStatus from, OrderStatus to) {
        return edges.get(new Edge(from, to));
    }

    private void allow(OrderStatus from, OrderStatus to, TransitionGuard guard) {
        edges.put(new Edge(from, to), guard);
    }

    private static void pay(Order order, TransitionWork work) {
        requireReason(order, work);
        if (work.amountCents() != order.payableCents()) {
            throw rejected(
                    order,
                    work,
                    "payment_mismatch",
                    "payment " + work.amountCents() + " payable " + order.payableCents());
        }
    }

    private static void cancel(Order order, TransitionWork work) {
        requireReason(order, work);
    }

    private static void allocate(Order order, TransitionWork work) {
        requireReason(order, work);
        requireDetail(order, work, work.warehouseCode(), "missing_warehouse");
    }

    private static void ship(Order order, TransitionWork work) {
        requireReason(order, work);
        requireDetail(order, work, work.carrier(), "missing_carrier");
        requireDetail(order, work, work.trackingNumber(), "missing_tracking");
    }

    private static void deliver(Order order, TransitionWork work) {
        requireReason(order, work);
        requireDetail(order, work, work.signedBy(), "missing_signature");
    }

    private static void refund(Order order, TransitionWork work) {
        requireReason(order, work);
        if (work.amountCents() != order.paidCentsNow()) {
            throw rejected(
                    order,
                    work,
                    "refund_mismatch",
                    "refund " + work.amountCents() + " paid " + order.paidCentsNow());
        }
    }

    private static void requireReason(Order order, TransitionWork work) {
        if (work.reason().isBlank()) {
            throw rejected(order, work, "missing_reason", "missing_reason");
        }
    }

    private static void requireDetail(Order order, TransitionWork work, String value, String code) {
        if (!Tokens.ok(value, 64)) {
            throw rejected(order, work, code, code);
        }
    }

    private static OrderException rejected(Order order, TransitionWork work, String code, String message) {
        return new OrderException(
                OrderError.GUARD_REJECTED, code, message, order.id(), order.statusNow(), work.target());
    }

    private record Edge(OrderStatus from, OrderStatus to) {}
}
