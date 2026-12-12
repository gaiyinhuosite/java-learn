package io.github.gaiyinhuosite.order.inventory;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Sellable stock. {@code available = onHand - reserved}. Reserving holds units for an order.
 * Shipping turns the hold into a deduction. Releasing a hold puts the units back on sale.
 * Each call is atomic across the skus it is given.
 */
public final class Inventory {

    private final ReentrantLock lock = new ReentrantLock();
    private final Map<String, Stock> stocks = new HashMap<>();

    public void add(String sku, int onHand) {
        Objects.requireNonNull(sku, "sku");
        if (sku.isBlank() || !sku.equals(sku.trim()) || onHand < 0) {
            throw new IllegalArgumentException("sku");
        }
        lock.lock();
        try {
            if (stocks.containsKey(sku)) {
                throw new IllegalArgumentException("sku");
            }
            stocks.put(sku, new Stock(onHand));
        } finally {
            lock.unlock();
        }
    }

    public int onHand(String sku) {
        lock.lock();
        try {
            return require(sku).onHand;
        } finally {
            lock.unlock();
        }
    }

    public int reserved(String sku) {
        lock.lock();
        try {
            return require(sku).reserved;
        } finally {
            lock.unlock();
        }
    }

    public int available(String sku) {
        lock.lock();
        try {
            Stock stock = require(sku);
            return stock.onHand - stock.reserved;
        } finally {
            lock.unlock();
        }
    }

    public void reserveAll(Map<String, Integer> quantities) {
        Objects.requireNonNull(quantities, "quantities");
        lock.lock();
        try {
            for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
                Integer qty = entry.getValue();
                if (qty == null || qty <= 0) {
                    throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_quantity", String.valueOf(entry.getKey()));
                }
                if (!stocks.containsKey(entry.getKey())) {
                    throw new OrderException(OrderError.UNKNOWN_SKU, "unknown_sku", entry.getKey());
                }
            }
            for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
                Stock stock = stocks.get(entry.getKey());
                if (stock.onHand - stock.reserved < entry.getValue()) {
                    throw new OrderException(OrderError.INSUFFICIENT_STOCK, "insufficient_stock", entry.getKey());
                }
            }
            for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
                stocks.get(entry.getKey()).reserved += entry.getValue();
            }
        } finally {
            lock.unlock();
        }
    }

    public void releaseAll(Map<String, Integer> quantities) {
        mutate(quantities, false);
    }

    public void consumeAll(Map<String, Integer> quantities) {
        mutate(quantities, true);
    }

    private void mutate(Map<String, Integer> quantities, boolean consume) {
        Objects.requireNonNull(quantities, "quantities");
        lock.lock();
        try {
            for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
                Stock stock = stocks.get(entry.getKey());
                int qty = entry.getValue();
                if (stock == null || qty <= 0 || stock.reserved < qty || (consume && stock.onHand < qty)) {
                    throw new IllegalStateException("stock " + entry.getKey());
                }
            }
            for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
                Stock stock = stocks.get(entry.getKey());
                int qty = entry.getValue();
                stock.reserved -= qty;
                if (consume) {
                    stock.onHand -= qty;
                }
            }
        } finally {
            lock.unlock();
        }
    }

    private Stock require(String sku) {
        Stock stock = stocks.get(sku);
        if (stock == null) {
            throw new OrderException(OrderError.UNKNOWN_SKU, "unknown_sku", sku);
        }
        return stock;
    }

    private static final class Stock {
        private int onHand;
        private int reserved;

        private Stock(int onHand) {
            this.onHand = onHand;
        }
    }
}
