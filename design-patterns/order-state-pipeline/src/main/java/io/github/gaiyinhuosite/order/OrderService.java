package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.event.DomainEventPublisher;
import io.github.gaiyinhuosite.order.inventory.Inventory;
import io.github.gaiyinhuosite.order.pipeline.CheckOutcome;
import io.github.gaiyinhuosite.order.pipeline.CheckPipeline;
import io.github.gaiyinhuosite.order.pipeline.PlacementContext;
import io.github.gaiyinhuosite.order.pricing.PriceQuote;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Places orders and moves them through fulfillment. A placement key and each transition key commit
 * at most once. Listeners run after that commit and cannot roll it back. A failed placement does
 * not consume the key, so the same key can be retried after the request is fixed.
 */
public final class OrderService {

    private final CheckPipeline pipeline;
    private final Inventory inventory;
    private final RiskBook risk;
    private final DomainEventPublisher events;
    private final Clock clock;
    private final TransitionTable table = TransitionTable.standard();
    private final AtomicLong sequence = new AtomicLong();
    private final ConcurrentHashMap<String, PlaceRecord> placements = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Order> byId = new ConcurrentHashMap<>();

    public OrderService(
            CheckPipeline pipeline, Inventory inventory, RiskBook risk, DomainEventPublisher events, Clock clock) {
        this.pipeline = Objects.requireNonNull(pipeline, "pipeline");
        this.inventory = Objects.requireNonNull(inventory, "inventory");
        this.risk = Objects.requireNonNull(risk, "risk");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public PlaceResult place(PlaceOrder command) {
        Objects.requireNonNull(command, "command");
        String fingerprint = command.fingerprint();
        PlaceAttempt attempt = new PlaceAttempt();
        placements.compute(command.idempotencyKey(), (key, existing) -> {
            if (existing != null) {
                if (!existing.fingerprint().equals(fingerprint)) {
                    attempt.error = new OrderException(
                            OrderError.IDEMPOTENCY_CONFLICT,
                            "idempotency_conflict",
                            "key " + key + " already placed " + existing.orderId(),
                            existing.orderId(),
                            null,
                            null);
                    return existing;
                }
                attempt.result = new PlaceResult(existing.orderId(), true, existing.quote());
                return existing;
            }
            return openNew(command, fingerprint, attempt);
        });
        if (attempt.error != null) {
            throw attempt.error;
        }
        if (attempt.result == null) {
            throw new IllegalStateException("place");
        }
        return attempt.result;
    }

    public TransitionResult pay(PayCommand command) {
        Objects.requireNonNull(command, "command");
        return transit(command.toWork());
    }

    public TransitionResult cancel(CancelCommand command) {
        Objects.requireNonNull(command, "command");
        return transit(command.toWork());
    }

    public TransitionResult allocate(AllocateCommand command) {
        Objects.requireNonNull(command, "command");
        return transit(command.toWork());
    }

    public TransitionResult ship(ShipCommand command) {
        Objects.requireNonNull(command, "command");
        return transit(command.toWork());
    }

    public TransitionResult deliver(DeliverCommand command) {
        Objects.requireNonNull(command, "command");
        return transit(command.toWork());
    }

    public TransitionResult refund(RefundCommand command) {
        Objects.requireNonNull(command, "command");
        return transit(command.toWork());
    }

    public OrderView view(String orderId) {
        if (!Tokens.ok(orderId, 64)) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_order", "invalid_order");
        }
        Order order = byId.get(orderId);
        if (order == null) {
            throw new OrderException(OrderError.ORDER_NOT_FOUND, "order_not_found", orderId);
        }
        return order.view();
    }

    private PlaceRecord openNew(PlaceOrder command, String fingerprint, PlaceAttempt attempt) {
        PlacementContext context = new PlacementContext(command, inventory, risk);
        try {
            CheckOutcome outcome = pipeline.run(context);
            if (!outcome.passed()) {
                attempt.error = outcome.exception();
                return null;
            }
            PriceQuote quote = context.quote();
            if (quote == null) {
                context.compensate();
                attempt.error = new OrderException(OrderError.INVALID_ARGUMENT, "missing_quote", "missing_quote");
                return null;
            }
            String orderId = "ord-" + sequence.incrementAndGet();
            Order order = Order.open(orderId, command, quote, clock.instant());
            PlaceRecord record = new PlaceRecord(fingerprint, orderId, quote);
            PlaceResult result = new PlaceResult(orderId, false, quote);
            byId.put(orderId, order);
            context.commit();
            attempt.result = result;
            return record;
        } catch (RuntimeException ex) {
            context.compensate();
            throw ex;
        }
    }

    private TransitionResult transit(TransitionWork work) {
        if (!Tokens.ok(work.orderId(), 64)) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_order", "invalid_order");
        }
        Order order = byId.get(work.orderId());
        if (order == null) {
            throw new OrderException(OrderError.ORDER_NOT_FOUND, "order_not_found", work.orderId());
        }
        Order.Applied applied = order.transition(work, table, inventory, risk, clock);
        if (applied.event() != null) {
            events.publish(applied.event());
        }
        return applied.result();
    }

    private record PlaceRecord(String fingerprint, String orderId, PriceQuote quote) {}

    private static final class PlaceAttempt {
        private PlaceResult result;
        private OrderException error;
    }
}
