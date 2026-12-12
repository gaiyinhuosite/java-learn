package io.github.gaiyinhuosite.order.pricing;

import java.util.Objects;

/** One discount that actually reduced the payable. Zero amounts are not recorded. */
public record AppliedDiscount(String strategy, String code, long discountCents) {

    public AppliedDiscount {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(code, "code");
        if (strategy.isBlank() || code.isBlank() || discountCents <= 0) {
            throw new IllegalArgumentException("discount");
        }
    }
}
