package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.pricing.PricingEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Runs checks in order. The first failure compensates side effects already taken and does not call
 * the rest. The standard order is argument, pricing, risk, inventory.
 */
public final class CheckPipeline {

    private final List<OrderCheck> checks;

    public CheckPipeline(List<OrderCheck> checks) {
        this.checks = List.copyOf(Objects.requireNonNull(checks, "checks"));
        if (this.checks.isEmpty()) {
            throw new IllegalArgumentException("checks");
        }
    }

    public static CheckPipeline standard(PricingEngine engine) {
        Objects.requireNonNull(engine, "engine");
        return new CheckPipeline(List.of(
                new ArgumentCheck(), new PricingCheck(engine), new RiskCheck(), new InventoryCheck()));
    }

    public List<String> names() {
        List<String> names = new ArrayList<>();
        for (OrderCheck check : checks) {
            names.add(check.name());
        }
        return List.copyOf(names);
    }

    public CheckOutcome run(PlacementContext context) {
        Objects.requireNonNull(context, "context");
        for (OrderCheck check : checks) {
            CheckOutcome outcome = check.apply(context);
            if (outcome == null) {
                context.compensate();
                throw new IllegalStateException(check.name());
            }
            if (!outcome.passed()) {
                context.compensate();
                return outcome;
            }
        }
        return CheckOutcome.pass();
    }
}
