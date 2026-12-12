package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import java.util.Map;

/** Unit prices in cents, loaded when the container creates the bean. */
@Component
@Singleton
public final class Catalog {

    private Map<String, Long> prices;

    @PostConstruct
    public void load() {
        prices = Map.of("book", 2_000L, "mug", 1_500L);
        System.out.println("init catalog");
    }

    @PreDestroy
    public void close() {
        System.out.println("close catalog");
    }

    public long price(String sku) {
        Long cents = prices.get(sku);
        if (cents == null) {
            throw new IllegalArgumentException("unknown sku " + sku);
        }
        return cents;
    }
}
