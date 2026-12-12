package io.github.gaiyinhuosite.di.demo;

import io.github.gaiyinhuosite.di.MiniContainer;
import io.github.gaiyinhuosite.di.aop.MethodTiming;

/**
 * Scans this package, checks out a book and a mug on the card gateway, then prints timing and
 * destroys beans in reverse initialization order. {@code wallet} is registered and not created.
 */
public final class Main {

    public static void main(String[] args) {
        try (MiniContainer container = new MiniContainer()) {
            container.scan("io.github.gaiyinhuosite.di.demo");
            CheckoutService checkout = container.get(CheckoutService.class);
            print(checkout.place("book", 2));
            print(checkout.place("mug", 1));

            RequestTrace first = container.get(RequestTrace.class);
            RequestTrace second = container.get(RequestTrace.class);
            System.out.println("prototype same=" + (first == second) + " ids=" + first.id() + "," + second.id());

            for (MethodTiming timing : container.timings().snapshot()) {
                System.out.println("timed " + timing.method() + " count=" + timing.invocations()
                        + " nanos=" + timing.totalNanos());
            }
            for (String line : container.get(AuditLog.class).entries()) {
                System.out.println("audit " + line);
            }
        }
    }

    private static void print(Receipt receipt) {
        System.out.println("receipt id=" + receipt.id()
                + " sku=" + receipt.sku()
                + " qty=" + receipt.quantity()
                + " total=" + receipt.totalCents()
                + " charge=" + receipt.chargeId());
    }
}
