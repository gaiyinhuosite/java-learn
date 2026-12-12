package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.OrderException;
import io.github.gaiyinhuosite.order.Quantities;
import java.util.Map;

/** Reserves one hold for the summed quantity of each sku. Unknown and short stock fail here. */
public final class InventoryCheck implements OrderCheck {

    @Override
    public String name() {
        return "inventory";
    }

    @Override
    public CheckOutcome apply(PlacementContext context) {
        Map<String, Integer> need = Quantities.bySku(context.command().lines());
        try {
            context.reserveAll(need);
            return CheckOutcome.pass();
        } catch (OrderException ex) {
            return CheckOutcome.fail(ex);
        }
    }
}
