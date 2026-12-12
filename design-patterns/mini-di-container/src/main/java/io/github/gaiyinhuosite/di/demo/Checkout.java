package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.annotation.Component;
import io.github.gaiyinhuosite.di.annotation.Inject;
import io.github.gaiyinhuosite.di.annotation.Intercepted;
import io.github.gaiyinhuosite.di.annotation.PostConstruct;
import io.github.gaiyinhuosite.di.annotation.PreDestroy;
import io.github.gaiyinhuosite.di.annotation.Qualifier;
import io.github.gaiyinhuosite.di.annotation.Singleton;
import io.github.gaiyinhuosite.di.annotation.Timed;
import java.util.Objects;

/**
 * Checkout graph. Collaborators come from the constructor except {@link AuditLog}, which is
 * field-injected. {@code place} is traced and timed; the card charge is timed on its own.
 */
@Component
@Singleton
public final class Checkout implements CheckoutService {

    private final ReceiptNumbers numbers;
    private final Catalog catalog;
    private final Inventory inventory;
    private final PaymentGateway payments;

    @Inject
    private AuditLog audit;

    @Inject
    public Checkout(
            ReceiptNumbers numbers,
            Catalog catalog,
            Inventory inventory,
            @Qualifier("card") PaymentGateway payments) {
        this.numbers = Objects.requireNonNull(numbers, "numbers");
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.inventory = Objects.requireNonNull(inventory, "inventory");
        this.payments = Objects.requireNonNull(payments, "payments");
    }

    @PostConstruct
    public void open() {
        System.out.println("init checkout");
    }

    @PreDestroy
    public void close() {
        System.out.println("close checkout");
    }

    @Override
    @Intercepted(TracingInterceptor.class)
    @Timed
    public Receipt place(String sku, int quantity) {
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive");
        }
        long total = Math.multiplyExact(catalog.price(sku), quantity);
        inventory.reserve(sku, quantity);
        String chargeId = payments.charge(total);
        audit.record(sku, quantity, total, chargeId);
        return new Receipt(numbers.next(), sku, quantity, total, chargeId);
    }
}
