package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import java.util.HashMap;
import java.util.Map;

/** In-memory stock. Reservation fails when the sku is unknown or short. */
@Component
@Singleton
public final class Warehouse implements Inventory {

    private final Map<String, Integer> stock = new HashMap<>();

    @PostConstruct
    public void load() {
        stock.put("book", 10);
        stock.put("mug", 5);
        System.out.println("init warehouse");
    }

    @PreDestroy
    public void close() {
        System.out.println("close warehouse");
    }

    @Override
    public void reserve(String sku, int quantity) {
        Integer left = stock.get(sku);
        if (left == null || left < quantity) {
            throw new IllegalStateException("out of stock " + sku);
        }
        stock.put(sku, left - quantity);
    }
}
