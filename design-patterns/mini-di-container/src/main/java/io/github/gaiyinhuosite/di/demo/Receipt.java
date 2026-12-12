package io.github.gaiyinhuosite.di.demo;

/** One successful checkout. Amounts are cents. */
public record Receipt(long id, String sku, int quantity, long totalCents, String chargeId) {
}
