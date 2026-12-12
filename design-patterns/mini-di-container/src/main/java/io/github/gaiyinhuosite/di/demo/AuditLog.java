package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import java.util.ArrayList;
import java.util.List;

/** Append-only lines written by checkout. Injected into {@link Checkout} by field. */
@Component
@Singleton
public final class AuditLog {

    private final List<String> entries = new ArrayList<>();

    @PostConstruct
    public void open() {
        System.out.println("init audit");
    }

    @PreDestroy
    public void close() {
        System.out.println("close audit");
    }

    public void record(String sku, int quantity, long totalCents, String chargeId) {
        entries.add(sku + " x" + quantity + " =" + totalCents + " " + chargeId);
    }

    public List<String> entries() {
        return List.copyOf(entries);
    }
}
