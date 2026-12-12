package io.github.gaiyinhuosite.order.pricing;

/** One pricing step. Implementations subtract from {@link PricingState} and must not go below zero. */
public interface DiscountStrategy {

    String name();

    void apply(PricingState state);
}
