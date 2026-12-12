package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.PlaceOrder;
import io.github.gaiyinhuosite.order.inventory.Inventory;
import io.github.gaiyinhuosite.order.pricing.PriceQuote;
import io.github.gaiyinhuosite.order.risk.RiskBook;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The order being placed, plus side effects a check has already applied. Those side effects are
 * undone, last one first, when a later check fails. {@link #commit()} drops them once the order
 * exists.
 */
public final class PlacementContext {

    private final PlaceOrder command;
    private final Inventory inventory;
    private final RiskBook risk;
    private final List<Runnable> compensations = new ArrayList<>();
    private PriceQuote quote;

    public PlacementContext(PlaceOrder command, Inventory inventory, RiskBook risk) {
        this.command = Objects.requireNonNull(command, "command");
        this.inventory = Objects.requireNonNull(inventory, "inventory");
        this.risk = Objects.requireNonNull(risk, "risk");
    }

    public PlaceOrder command() {
        return command;
    }

    public Inventory inventory() {
        return inventory;
    }

    public RiskBook risk() {
        return risk;
    }

    public PriceQuote quote() {
        return quote;
    }

    void setQuote(PriceQuote quote) {
        this.quote = Objects.requireNonNull(quote, "quote");
    }

    public void reserveAll(Map<String, Integer> quantities) {
        Map<String, Integer> copy = copyQuantities(quantities);
        inventory.reserveAll(copy);
        compensations.add(() -> inventory.releaseAll(copy));
    }

    public void consumeQuota(String buyerId, long payableCents) {
        risk.checkAndConsume(buyerId, payableCents);
        compensations.add(() -> risk.restore(buyerId, payableCents));
    }

    public void compensate() {
        RuntimeException first = null;
        for (int i = compensations.size() - 1; i >= 0; i--) {
            try {
                compensations.get(i).run();
            } catch (RuntimeException ex) {
                if (first == null) {
                    first = ex;
                }
            }
        }
        compensations.clear();
        if (first != null) {
            throw first;
        }
    }

    public void commit() {
        compensations.clear();
    }

    private static Map<String, Integer> copyQuantities(Map<String, Integer> quantities) {
        Objects.requireNonNull(quantities, "quantities");
        Map<String, Integer> copy = new TreeMap<>();
        for (Map.Entry<String, Integer> entry : quantities.entrySet()) {
            Objects.requireNonNull(entry.getKey(), "sku");
            Objects.requireNonNull(entry.getValue(), "qty");
            copy.merge(entry.getKey(), entry.getValue(), Math::addExact);
        }
        return copy;
    }
}
