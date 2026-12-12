package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.event.DomainEvent;
import io.github.gaiyinhuosite.order.event.OrderAllocatedEvent;
import io.github.gaiyinhuosite.order.event.OrderCancelledEvent;
import io.github.gaiyinhuosite.order.event.OrderDeliveredEvent;
import io.github.gaiyinhuosite.order.event.OrderPaidEvent;
import io.github.gaiyinhuosite.order.event.OrderRefundedEvent;
import io.github.gaiyinhuosite.order.event.OrderShippedEvent;
import io.github.gaiyinhuosite.order.inventory.Inventory;
import io.github.gaiyinhuosite.order.pricing.AppliedDiscount;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import io.github.gaiyinhuosite.order.pricing.PriceQuote;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * One order. Transitions, the audit row, and the idempotency record are written under the order
 * lock, after stock and quota side effects. The event is returned so the caller can publish it
 * after the lock is released.
 */
final class Order {

    private enum StockPhase {
        RESERVED,
        CONSUMED,
        RELEASED
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final String id;
    private final String buyerId;
    private final MemberTier memberTier;
    private final List<OrderLine> lines;
    private final Map<String, Integer> quantities;
    private final long subtotalCents;
    private final long discountCents;
    private final long payableCents;
    private final List<AppliedDiscount> discounts;
    private final List<AuditEntry> audit = new ArrayList<>();
    private final Map<String, TransitionRecord> transitions = new HashMap<>();

    private OrderStatus status = OrderStatus.CREATED;
    private boolean paid;
    private long paidCents;
    private boolean refunded;
    private long refundedCents;
    private String warehouseCode = "";
    private String carrier = "";
    private String trackingNumber = "";
    private String signedBy = "";
    private StockPhase stockPhase = StockPhase.RESERVED;
    private boolean quotaHeld = true;

    private Order(String id, PlaceOrder command, PriceQuote quote, Instant placedAt) {
        this.id = id;
        this.buyerId = command.buyerId();
        this.memberTier = command.memberTier();
        this.lines = List.copyOf(command.lines());
        this.quantities = Quantities.bySku(this.lines);
        this.subtotalCents = quote.subtotalCents();
        this.discountCents = quote.discountCents();
        this.payableCents = quote.payableCents();
        this.discounts = quote.discounts();
        audit.add(new AuditEntry(
                1, null, OrderStatus.CREATED, placedAt, command.operator(), "place", command.idempotencyKey()));
    }

    static Order open(String id, PlaceOrder command, PriceQuote quote, Instant placedAt) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(quote, "quote");
        Objects.requireNonNull(placedAt, "placedAt");
        return new Order(id, command, quote, placedAt);
    }

    String id() {
        return id;
    }

    long payableCents() {
        return payableCents;
    }

    /** Caller holds {@link #lock}. */
    OrderStatus statusNow() {
        return status;
    }

    /** Caller holds {@link #lock}. */
    long paidCentsNow() {
        return paidCents;
    }

    OrderView view() {
        lock.lock();
        try {
            return new OrderView(
                    id,
                    buyerId,
                    memberTier,
                    status,
                    subtotalCents,
                    discountCents,
                    payableCents,
                    paid,
                    paidCents,
                    refunded,
                    refundedCents,
                    warehouseCode,
                    carrier,
                    trackingNumber,
                    signedBy,
                    lines,
                    discounts,
                    List.copyOf(audit));
        } finally {
            lock.unlock();
        }
    }

    Applied transition(TransitionWork work, TransitionTable table, Inventory inventory, RiskBook risk, Clock clock) {
        lock.lock();
        try {
            rejectMalformed(work);
            TransitionRecord prior = transitions.get(work.idempotencyKey());
            if (prior != null) {
                if (!prior.fingerprint.equals(work.fingerprint())) {
                    throw new OrderException(
                            OrderError.IDEMPOTENCY_CONFLICT,
                            "idempotency_conflict",
                            "key " + work.idempotencyKey() + " already applied " + prior.result.fromStatus() + " -> "
                                    + prior.result.toStatus(),
                            id,
                            prior.result.fromStatus(),
                            prior.result.toStatus());
                }
                return Applied.replay(prior.result);
            }
            TransitionGuard guard = table.guard(status, work.target());
            if (guard == null) {
                throw new OrderException(
                        OrderError.ILLEGAL_TRANSITION,
                        "illegal_transition",
                        status + " -> " + work.target(),
                        id,
                        status,
                        work.target());
            }
            guard.check(this, work);
            Instant at = clock.instant();
            effects(work, inventory, risk);
            OrderStatus from = status;
            applyFields(work);
            status = work.target();
            AuditEntry entry = new AuditEntry(
                    audit.size() + 1,
                    from,
                    status,
                    at,
                    work.operator(),
                    work.reason(),
                    work.idempotencyKey());
            DomainEvent event = eventFor(entry);
            audit.add(entry);
            TransitionResult result = new TransitionResult(id, from, status, false, work.idempotencyKey());
            transitions.put(work.idempotencyKey(), new TransitionRecord(work.fingerprint(), result));
            return Applied.commit(result, event);
        } finally {
            lock.unlock();
        }
    }

    private void rejectMalformed(TransitionWork work) {
        if (!Tokens.ok(work.idempotencyKey(), 64)) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_key", "invalid_key", id, null, null);
        }
        if (!Tokens.ok(work.operator(), 64)) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_operator", "invalid_operator", id, null, null);
        }
        if (work.reason().length() > 200) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_reason", "invalid_reason", id, null, null);
        }
        if (!id.equals(work.orderId())) {
            throw new OrderException(OrderError.ORDER_NOT_FOUND, "order_not_found", work.orderId());
        }
    }

    /** Stock and quota move before the status field changes, so a failure leaves the old status. */
    private void effects(TransitionWork work, Inventory inventory, RiskBook risk) {
        switch (work.target()) {
            case SHIPPED -> consumeStock(inventory);
            case CANCELLED -> releaseHold(inventory, risk);
            case REFUNDED -> {
                if (status == OrderStatus.PAID || status == OrderStatus.ALLOCATED) {
                    releaseHold(inventory, risk);
                }
            }
            case CREATED, PAID, ALLOCATED, DELIVERED -> {
                // No stock or quota change.
            }
        }
    }

    private void applyFields(TransitionWork work) {
        switch (work.target()) {
            case PAID -> {
                paid = true;
                paidCents = work.amountCents();
            }
            case ALLOCATED -> warehouseCode = work.warehouseCode();
            case SHIPPED -> {
                carrier = work.carrier();
                trackingNumber = work.trackingNumber();
            }
            case DELIVERED -> signedBy = work.signedBy();
            case REFUNDED -> {
                refunded = true;
                refundedCents = work.amountCents();
            }
            case CREATED, CANCELLED -> {
                // Status alone records these.
            }
        }
    }

    private void consumeStock(Inventory inventory) {
        if (stockPhase != StockPhase.RESERVED) {
            throw new IllegalStateException("stock " + stockPhase);
        }
        inventory.consumeAll(quantities);
        stockPhase = StockPhase.CONSUMED;
    }

    private void releaseHold(Inventory inventory, RiskBook risk) {
        if (stockPhase != StockPhase.RESERVED) {
            throw new IllegalStateException("stock " + stockPhase);
        }
        inventory.releaseAll(quantities);
        try {
            if (quotaHeld && payableCents > 0) {
                risk.restore(buyerId, payableCents);
            }
        } catch (RuntimeException ex) {
            inventory.reserveAll(quantities);
            throw ex;
        }
        stockPhase = StockPhase.RELEASED;
        quotaHeld = false;
    }

    private DomainEvent eventFor(AuditEntry entry) {
        return switch (entry.toStatus()) {
            case PAID -> new OrderPaidEvent(
                    id, buyerId, paidCents, entry.idempotencyKey(), entry.at(), entry.fromStatus(), entry.toStatus());
            case ALLOCATED -> new OrderAllocatedEvent(
                    id, warehouseCode, entry.idempotencyKey(), entry.at(), entry.fromStatus(), entry.toStatus());
            case SHIPPED -> new OrderShippedEvent(
                    id,
                    carrier,
                    trackingNumber,
                    entry.idempotencyKey(),
                    entry.at(),
                    entry.fromStatus(),
                    entry.toStatus());
            case DELIVERED -> new OrderDeliveredEvent(
                    id, signedBy, entry.idempotencyKey(), entry.at(), entry.fromStatus(), entry.toStatus());
            case CANCELLED -> new OrderCancelledEvent(
                    id, entry.idempotencyKey(), entry.at(), entry.fromStatus(), entry.toStatus());
            case REFUNDED -> new OrderRefundedEvent(
                    id, refundedCents, entry.idempotencyKey(), entry.at(), entry.fromStatus(), entry.toStatus());
            case CREATED -> throw new IllegalStateException("created");
        };
    }

    static final class Applied {
        private final TransitionResult result;
        private final DomainEvent event;

        private Applied(TransitionResult result, DomainEvent event) {
            this.result = result;
            this.event = event;
        }

        static Applied replay(TransitionResult committed) {
            return new Applied(committed.asReplay(), null);
        }

        static Applied commit(TransitionResult result, DomainEvent event) {
            return new Applied(result, Objects.requireNonNull(event, "event"));
        }

        TransitionResult result() {
            return result;
        }

        DomainEvent event() {
            return event;
        }
    }

    private static final class TransitionRecord {
        private final String fingerprint;
        private final TransitionResult result;

        private TransitionRecord(String fingerprint, TransitionResult result) {
            this.fingerprint = fingerprint;
            this.result = result;
        }
    }
}
