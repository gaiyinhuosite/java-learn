package io.github.gaiyinhuosite.order.pricing;

/** Member discount on whatever payable is current when this strategy runs. */
public final class MemberTierStrategy implements DiscountStrategy {

    @Override
    public String name() {
        return "member-tier";
    }

    @Override
    public void apply(PricingState state) {
        long discount = MoneyMath.percentOff(state.payableCents(), state.tier().offBasisPoints());
        state.subtract(name(), state.tier().name(), discount);
    }
}
