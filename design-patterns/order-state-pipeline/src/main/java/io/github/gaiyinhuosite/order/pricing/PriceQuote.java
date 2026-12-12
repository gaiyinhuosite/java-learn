package io.github.gaiyinhuosite.order.pricing;

import java.util.List;
import java.util.Objects;

/** Priced order. {@code payableCents = subtotalCents - discountCents}, never negative. */
public record PriceQuote(long subtotalCents, long discountCents, long payableCents, List<AppliedDiscount> discounts) {

    public PriceQuote {
        discounts = List.copyOf(discounts);
        if (subtotalCents < 0 || discountCents < 0 || payableCents < 0) {
            throw new IllegalArgumentException("amount");
        }
        if (subtotalCents - discountCents != payableCents) {
            throw new IllegalArgumentException("payable");
        }
        long sum = 0;
        for (AppliedDiscount discount : discounts) {
            Objects.requireNonNull(discount, "discount");
            sum = Math.addExact(sum, discount.discountCents());
        }
        if (sum != discountCents) {
            throw new IllegalArgumentException("discounts");
        }
    }
}
