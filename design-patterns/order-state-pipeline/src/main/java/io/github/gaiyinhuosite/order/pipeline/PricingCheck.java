package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.OrderException;
import io.github.gaiyinhuosite.order.pricing.PriceQuote;
import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import java.util.Objects;

/** Prices the order and stores the quote for the checks that follow. */
public final class PricingCheck implements OrderCheck {

    private final PricingEngine engine;

    public PricingCheck(PricingEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    @Override
    public String name() {
        return "pricing";
    }

    @Override
    public CheckOutcome apply(PlacementContext context) {
        try {
            PriceQuote quote = engine.quote(
                    context.command().memberTier(), context.command().lines(), context.command().coupons());
            context.setQuote(quote);
            return CheckOutcome.pass();
        } catch (OrderException ex) {
            return CheckOutcome.fail(ex);
        }
    }
}
