package io.github.gaiyinhuosite.di.demo;

/** Prices a sku, reserves stock, and charges the card gateway. */
public interface CheckoutService {

    Receipt place(String sku, int quantity);
}
