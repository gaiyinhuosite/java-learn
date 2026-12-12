package io.github.gaiyinhuosite.order;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.gaiyinhuosite.order.event.OrderCancelledEvent;
import io.github.gaiyinhuosite.order.event.OrderPaidEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

class ConcurrencyTest {

    @Test
    @Timeout(30)
    void payAndCancelFromCreatedOnlyOneSucceeds() throws Exception {
        Shop shop = Shop.standard();
        String id = shop.orders.place(Shop.book("p", 1, 250)).orderId();
        int pairs = 8;
        ExecutorService workers = Executors.newFixedThreadPool(pairs * 2);
        try {
            CountDownLatch ready = new CountDownLatch(pairs * 2);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<TransitionResult>> futures = new ArrayList<>();
            for (int i = 0; i < pairs; i++) {
                int index = i;
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    return shop.orders.pay(new PayCommand(id, "pay-" + index, 250, "alice", "pay"));
                }));
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    return shop.orders.cancel(new CancelCommand(id, "cancel-" + index, "alice", "cancel"));
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int wins = 0;
            int illegal = 0;
            for (Future<TransitionResult> future : futures) {
                try {
                    TransitionResult result = future.get(20, TimeUnit.SECONDS);
                    assertFalse(result.replayed());
                    wins++;
                } catch (ExecutionException ex) {
                    if (ex.getCause() instanceof OrderException failure
                            && failure.error() == OrderError.ILLEGAL_TRANSITION) {
                        illegal++;
                    } else {
                        throw ex;
                    }
                }
            }

            assertEquals(1, wins);
            assertEquals(pairs * 2 - 1, illegal);
            OrderView view = shop.orders.view(id);
            assertTrue(view.status() == OrderStatus.PAID || view.status() == OrderStatus.CANCELLED);
            assertEquals(2, view.audit().size());
            assertEquals(1, shop.listener.received.size());
            if (view.status() == OrderStatus.PAID) {
                assertInstanceOf(OrderPaidEvent.class, shop.listener.received.get(0));
                assertEquals(1, shop.inventory.reserved("book"));
                assertEquals(250, shop.risk.used("alice"));
            } else {
                assertInstanceOf(OrderCancelledEvent.class, shop.listener.received.get(0));
                assertEquals(0, shop.inventory.reserved("book"));
                assertEquals(10, shop.inventory.onHand("book"));
                assertEquals(0, shop.risk.used("alice"));
            }
        } finally {
            shutdown(workers);
        }
    }

    @Test
    @Timeout(30)
    void samePayKeyFromEightThreadsAppliesOnce() throws Exception {
        Shop shop = Shop.standard();
        String id = shop.orders.place(Shop.book("p", 1, 100)).orderId();
        int threads = 8;
        ExecutorService workers = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<TransitionResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    return shop.orders.pay(new PayCommand(id, "same", 100, "alice", "pay"));
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int applied = 0;
            int replayed = 0;
            for (Future<TransitionResult> future : futures) {
                TransitionResult result = future.get(20, TimeUnit.SECONDS);
                assertEquals(OrderStatus.PAID, result.toStatus());
                assertEquals(OrderStatus.CREATED, result.fromStatus());
                if (result.replayed()) {
                    replayed++;
                } else {
                    applied++;
                }
            }

            assertEquals(1, applied);
            assertEquals(threads - 1, replayed);
            assertEquals(1, shop.listener.received.size());
            assertEquals(2, shop.orders.view(id).audit().size());
            assertEquals(1, shop.inventory.reserved("book"));
            assertEquals(100, shop.risk.used("alice"));
        } finally {
            shutdown(workers);
        }
    }

    @Test
    @Timeout(30)
    void eightThreadsCompeteForTheLastUnit() throws Exception {
        Shop shop = Shop.standard();
        for (int i = 0; i < 9; i++) {
            shop.orders.place(Shop.book("seed-" + i, 1, 10));
        }
        assertEquals(1, shop.inventory.available("book"));
        int threads = 8;
        ExecutorService workers = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<PlaceResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                int index = i;
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    return shop.orders.place(Shop.book("last-" + index, 1, 10));
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int placed = 0;
            int rejected = 0;
            for (Future<PlaceResult> future : futures) {
                try {
                    PlaceResult result = future.get(20, TimeUnit.SECONDS);
                    assertFalse(result.replayed());
                    placed++;
                } catch (ExecutionException ex) {
                    if (ex.getCause() instanceof OrderException failure
                            && failure.error() == OrderError.INSUFFICIENT_STOCK) {
                        rejected++;
                    } else {
                        throw ex;
                    }
                }
            }

            assertEquals(1, placed);
            assertEquals(threads - 1, rejected);
            assertEquals(0, shop.inventory.available("book"));
            assertEquals(10, shop.inventory.reserved("book"));
            assertEquals(10, shop.inventory.onHand("book"));
        } finally {
            shutdown(workers);
        }
    }

    @Test
    @Timeout(30)
    void samePlaceKeyFromEightThreadsOpensOnce() throws Exception {
        Shop shop = Shop.standard();
        int threads = 8;
        ExecutorService workers = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch ready = new CountDownLatch(threads);
            CountDownLatch start = new CountDownLatch(1);
            List<Future<PlaceResult>> futures = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                futures.add(workers.submit(() -> {
                    ready.countDown();
                    start.await();
                    return shop.orders.place(Shop.book("same", 1, 40));
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            int opened = 0;
            int replayed = 0;
            String orderId = null;
            for (Future<PlaceResult> future : futures) {
                PlaceResult result = future.get(20, TimeUnit.SECONDS);
                if (orderId == null) {
                    orderId = result.orderId();
                }
                assertEquals(orderId, result.orderId());
                assertEquals(40, result.quote().payableCents());
                if (result.replayed()) {
                    replayed++;
                } else {
                    opened++;
                }
            }

            assertEquals(1, opened);
            assertEquals(threads - 1, replayed);
            assertEquals(1, shop.inventory.reserved("book"));
            assertEquals(40, shop.risk.used("alice"));
            assertEquals(OrderStatus.CREATED, shop.orders.view(orderId).status());
        } finally {
            shutdown(workers);
        }
    }

    private static void shutdown(ExecutorService workers) {
        workers.shutdownNow();
        try {
            if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                throw new AssertionError("workers");
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AssertionError(ex);
        }
    }
}
