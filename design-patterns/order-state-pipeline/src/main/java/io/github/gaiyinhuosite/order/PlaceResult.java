package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.pricing.PriceQuote;
import java.util.Objects;

/** The order a placement settled on. {@code replayed} means this key had already opened that order. */
public record PlaceResult(String orderId, boolean replayed, PriceQuote quote) {

    public PlaceResult {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(quote, "quote");
    }
}
