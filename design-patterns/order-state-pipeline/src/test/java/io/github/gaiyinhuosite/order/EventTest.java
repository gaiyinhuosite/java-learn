package io.github.gaiyinhuosite.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.order.event.DomainEvent;
import io.github.gaiyinhuosite.order.event.DomainEventListener;
import io.github.gaiyinhuosite.order.event.PublishPolicy;
import io.github.gaiyinhuosite.order.pipeline.CheckPipeline;
import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class EventTest {

    @Test
    void listenerFailureStaysOffTheOrderAndTheNextListenerStillRuns() {
        AtomicInteger second = new AtomicInteger();
        Shop shop = shop(PublishPolicy.ISOLATE, throwing("bad"), counting("next", second));
        String id = shop.orders.place(Shop.book("p", 1, 80)).orderId();

        TransitionResult paid = shop.orders.pay(new PayCommand(id, "pay", 80, "alice", "pay"));

        assertEquals(OrderStatus.PAID, paid.toStatus());
        assertEquals(OrderStatus.PAID, shop.orders.view(id).status());
        assertEquals(2, shop.orders.view(id).audit().size());
        assertEquals(1, shop.inventory.reserved("book"));
        assertEquals(1, second.get());
        assertEquals(1, shop.listener.received.size());
        assertEquals(1, shop.publisher.failures().size());
        assertEquals("bad", shop.publisher.failures().get(0).listener());
        assertEquals("IllegalStateException", shop.publisher.failures().get(0).exceptionType());
        assertEquals("down", shop.publisher.failures().get(0).message());
        assertEquals(id, shop.publisher.failures().get(0).orderId());
        assertEquals("pay", shop.publisher.failures().get(0).idempotencyKey());

        shop.listener.received.clear();
        TransitionResult replay = shop.orders.pay(new PayCommand(id, "pay", 80, "alice", "pay"));
        assertTrue(replay.replayed());
        assertTrue(shop.listener.received.isEmpty());
        assertEquals(1, second.get());
        assertEquals(1, shop.publisher.failures().size());
    }

    @Test
    void recordAndThrowKeepsThePaidOrder() {
        AtomicInteger second = new AtomicInteger();
        Shop shop = shop(PublishPolicy.RECORD_AND_THROW, throwing("bad"), counting("next", second));
        String id = shop.orders.place(Shop.book("p", 1, 80)).orderId();

        OrderException failure = assertThrows(
                OrderException.class, () -> shop.orders.pay(new PayCommand(id, "pay", 80, "alice", "pay")));

        assertEquals(OrderError.LISTENER_FAILED, failure.error());
        assertEquals("listener_failed", failure.code());
        assertEquals(id, failure.orderId());
        assertEquals(OrderStatus.CREATED, failure.fromStatus());
        assertEquals(OrderStatus.PAID, failure.toStatus());
        assertInstanceOf(IllegalStateException.class, failure.getCause());
        assertEquals(OrderStatus.PAID, shop.orders.view(id).status());
        assertEquals(2, shop.orders.view(id).audit().size());
        assertEquals(1, shop.inventory.reserved("book"));
        assertEquals(80, shop.risk.used("alice"));
        assertEquals(1, second.get());
        assertEquals(1, shop.publisher.failures().size());

        TransitionResult replay = shop.orders.pay(new PayCommand(id, "pay", 80, "alice", "pay"));
        assertTrue(replay.replayed());
        assertEquals(1, second.get());
        assertEquals(OrderStatus.PAID, shop.orders.view(id).status());
    }

    private static Shop shop(PublishPolicy policy, DomainEventListener... extra) {
        return Shop.of(
                CheckPipeline.standard(PricingEngine.standard(List.of())),
                new RiskBook(Set.of(), 50_000, 200_000),
                policy,
                extra);
    }

    private static DomainEventListener throwing(String name) {
        return new DomainEventListener() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void onEvent(DomainEvent event) {
                throw new IllegalStateException("down");
            }
        };
    }

    private static DomainEventListener counting(String name, AtomicInteger calls) {
        return new DomainEventListener() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public void onEvent(DomainEvent event) {
                calls.incrementAndGet();
            }
        };
    }
}
