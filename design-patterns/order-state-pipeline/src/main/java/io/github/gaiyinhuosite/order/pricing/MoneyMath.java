package io.github.gaiyinhuosite.order.pricing;

import io.github.gaiyinhuosite.order.OrderError;
import io.github.gaiyinhuosite.order.OrderException;
import java.math.BigInteger;

/** Cents arithmetic. Percentages are basis points, 10_000 = 100%, rounded half up. */
public final class MoneyMath {

    private MoneyMath() {}

    public static long add(long left, long right) {
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException ex) {
            throw new OrderException(OrderError.PRICING_OVERFLOW, "pricing_overflow", "subtotal overflow", ex);
        }
    }

    public static long lineAmount(long unitPriceCents, int quantity) {
        if (unitPriceCents < 0) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_price", Long.toString(unitPriceCents));
        }
        if (quantity <= 0) {
            throw new OrderException(OrderError.INVALID_ARGUMENT, "invalid_quantity", Integer.toString(quantity));
        }
        try {
            return Math.multiplyExact(unitPriceCents, quantity);
        } catch (ArithmeticException ex) {
            throw new OrderException(OrderError.PRICING_OVERFLOW, "pricing_overflow", "line overflow", ex);
        }
    }

    /**
     * {@code amountCents * basisPoints / 10_000}, half up, ties away from zero. Both inputs are
     * non-negative and {@code basisPoints} is at most 10_000, so the result fits in a long.
     */
    public static long percentOff(long amountCents, int basisPoints) {
        if (amountCents < 0) {
            throw new IllegalArgumentException("amountCents");
        }
        if (basisPoints < 0 || basisPoints > 10_000) {
            throw new IllegalArgumentException("basisPoints");
        }
        if (amountCents == 0 || basisPoints == 0) {
            return 0;
        }
        BigInteger discount = BigInteger.valueOf(amountCents)
                .multiply(BigInteger.valueOf(basisPoints))
                .add(BigInteger.valueOf(5_000))
                .divide(BigInteger.valueOf(10_000));
        try {
            return discount.longValueExact();
        } catch (ArithmeticException ex) {
            throw new OrderException(OrderError.PRICING_OVERFLOW, "pricing_overflow", "discount overflow", ex);
        }
    }
}
