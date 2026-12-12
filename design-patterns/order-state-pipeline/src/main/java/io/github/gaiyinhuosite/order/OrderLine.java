package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** One line. {@code unitPriceCents} is the list price before discounts, in cents. */
public record OrderLine(String sku, int quantity, long unitPriceCents) {

    public OrderLine {
        Objects.requireNonNull(sku, "sku");
    }
}
