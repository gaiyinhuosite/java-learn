package io.github.gaiyinhuosite.order.pricing;

import java.util.List;
import java.util.Objects;

/**
 * Store promotion. Among rules whose minimum is within the current payable, the largest reduction
 * wins. A tie keeps the higher minimum. Rules do not stack with each other.
 */
public final class ThresholdStrategy implements DiscountStrategy {

    private final List<ThresholdRule> rules;

    public ThresholdStrategy(List<ThresholdRule> rules) {
        this.rules = List.copyOf(Objects.requireNonNull(rules, "rules"));
    }

    @Override
    public String name() {
        return "threshold";
    }

    @Override
    public void apply(PricingState state) {
        long base = state.payableCents();
        ThresholdRule best = null;
        for (ThresholdRule rule : rules) {
            if (rule.minimumCents() > base) {
                continue;
            }
            if (best == null || better(rule, best)) {
                best = rule;
            }
        }
        if (best == null) {
            return;
        }
        state.subtract(name(), Long.toString(best.minimumCents()), best.offCents());
    }

    private static boolean better(ThresholdRule candidate, ThresholdRule best) {
        if (candidate.offCents() != best.offCents()) {
            return candidate.offCents() > best.offCents();
        }
        return candidate.minimumCents() > best.minimumCents();
    }
}
