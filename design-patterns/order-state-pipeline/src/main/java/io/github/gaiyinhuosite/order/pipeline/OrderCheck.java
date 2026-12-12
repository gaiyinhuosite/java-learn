package io.github.gaiyinhuosite.order.pipeline;

/** One step in the placement chain. Return a failure to skip every check after this one. */
public interface OrderCheck {

    String name();

    CheckOutcome apply(PlacementContext context);
}
