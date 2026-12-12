package io.github.gaiyinhuosite.order.pipeline;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderLine;
import io.github.gaiyinhuosite.order.PlaceOrder;

/** Buyer, key, operator, and lines. No pricing, no stock, no quota. */
public final class ArgumentCheck implements OrderCheck {

    static final int MAX_TOKEN = 64;
    static final int MAX_LINES = 100;
    static final int MAX_QUANTITY = 1_000_000;

    @Override
    public String name() {
        return "argument";
    }

    @Override
    public CheckOutcome apply(PlacementContext context) {
        PlaceOrder command = context.command();
        if (!token(command.idempotencyKey(), MAX_TOKEN)) {
            return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_key", "invalid_key");
        }
        if (!token(command.buyerId(), MAX_TOKEN)) {
            return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_buyer", "invalid_buyer");
        }
        if (!token(command.operator(), MAX_TOKEN)) {
            return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_operator", "invalid_operator");
        }
        if (command.lines().isEmpty() || command.lines().size() > MAX_LINES) {
            return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_lines", "invalid_lines");
        }
        for (OrderLine line : command.lines()) {
            if (!token(line.sku(), MAX_TOKEN)) {
                return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_sku", line.sku());
            }
            if (line.quantity() <= 0 || line.quantity() > MAX_QUANTITY) {
                return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_quantity", line.sku());
            }
            if (line.unitPriceCents() < 0) {
                return CheckOutcome.fail(OrderError.INVALID_ARGUMENT, "invalid_price", line.sku());
            }
        }
        return CheckOutcome.pass();
    }

    private static boolean token(String value, int max) {
        return value != null && !value.isBlank() && value.length() <= max && value.equals(value.trim());
    }
}
