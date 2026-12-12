package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import io.github.gaiyinhuosite.order.pricing.PriceQuote;

/** Blacklist and limits against the priced payable. Consumes daily quota when the check passes. */
public final class RiskCheck implements OrderCheck {

    @Override
    public String name() {
        return "risk";
    }

    @Override
    public CheckOutcome apply(PlacementContext context) {
        PriceQuote quote = context.quote();
        if (quote == null) {
            return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "missing_quote", "missing_quote");
        }
        try {
            context.consumeQuota(context.command().buyerId(), quote.payableCents());
            return CheckOutcome.pass();
        } catch (OrderException ex) {
            return CheckOutcome.fail(ex);
        }
    }
}
