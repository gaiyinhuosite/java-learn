package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.event.DomainEvent;
import io.github.gaiyinhuosite.order.event.DomainEventListener;
import io.github.gaiyinhuosite.order.event.DomainEventPublisher;
import io.github.gaiyinhuosite.order.event.PublishPolicy;
import io.github.gaiyinhuosite.order.inventory.Inventory;
import io.github.gaiyinhuosite.order.pipeline.CheckPipeline;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import io.github.gaiyinhuosite.order.pricing.ThresholdRule;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/** A shop with ten books, five mugs, and a fixed clock. Each test builds its own. */
final class Shop {

    final Inventory inventory = new Inventory();
    final RiskBook risk;
    final ManualClock clock = new ManualClock(Instant.parse("2026-12-12T00:00:00Z"));
    final RecordingListener listener = new RecordingListener();
    final DomainEventPublisher publisher;
    final OrderService orders;

    private Shop(RiskBook risk, PublishPolicy policy, List<DomainEventListener> extra, CheckPipeline pipeline) {
        this.risk = risk;
        inventory.add("book", 10);
        inventory.add("mug", 5);
        List<DomainEventListener> listeners = new ArrayList<>();
        listeners.add(listener);
        listeners.addAll(extra);
        this.publisher = new DomainEventPublisher(listeners, policy);
        this.orders = new OrderService(pipeline, inventory, risk, publisher, clock);
    }

    static Shop standard() {
        return of(
                CheckPipeline.standard(PricingEngine.standard(List.of(new ThresholdRule(10_000, 2_000)))),
                new RiskBook(Set.of("fraud-user"), 50_000, 200_000),
                PublishPolicy.ISOLATE);
    }

    static Shop risk(RiskBook risk) {
        return of(CheckPipeline.standard(PricingEngine.standard(List.of())), risk, PublishPolicy.ISOLATE);
    }

    static Shop of(CheckPipeline pipeline, RiskBook risk, PublishPolicy policy, DomainEventListener... extra) {
        List<DomainEventListener> more = new ArrayList<>();
        Collections.addAll(more, extra);
        return new Shop(risk, policy, more, pipeline);
    }

    void advance() {
        clock.advance(Duration.ofSeconds(1));
    }

    static PlaceOrder book(String key, int quantity, long unitPriceCents) {
        return order(key, "alice", quantity, unitPriceCents);
    }

    static PlaceOrder order(String key, String buyerId, int quantity, long unitPriceCents) {
        return new PlaceOrder(
                key,
                buyerId,
                MemberTier.REGULAR,
                List.of(new OrderLine("book", quantity, unitPriceCents)),
                List.of(),
                buyerId);
    }

    static final class RecordingListener implements DomainEventListener {

        final List<DomainEvent> received = Collections.synchronizedList(new ArrayList<>());

        @Override
        public String name() {
            return "record";
        }

        @Override
        public void onEvent(DomainEvent event) {
            received.add(event);
        }
    }
}
