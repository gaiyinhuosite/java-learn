package io.github.gaiyinhuosite.order;

import io.github.gaiyinhuosite.order.pricing.AppliedDiscount;
import io.github.gaiyinhuosite.order.pricing.MemberTier;
import java.util.List;
import java.util.Objects;

/** Point-in-time read of an order. The lists cannot be used to mutate the order. */
public record OrderView(
        String id,
        String buyerId,
        MemberTier memberTier,
        OrderStatus status,
        long subtotalCents,
        long discountCents,
        long payableCents,
        boolean paid,
        long paidCents,
        boolean refunded,
        long refundedCents,
        String warehouseCode,
        String carrier,
        String trackingNumber,
        String signedBy,
        List<OrderLine> lines,
        List<AppliedDiscount> discounts,
        List<AuditEntry> audit) {

    public OrderView {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(buyerId, "buyerId");
        Objects.requireNonNull(memberTier, "memberTier");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(warehouseCode, "warehouseCode");
        Objects.requireNonNull(carrier, "carrier");
        Objects.requireNonNull(trackingNumber, "trackingNumber");
        Objects.requireNonNull(signedBy, "signedBy");
        if (subtotalCents < 0 || discountCents < 0 || payableCents < 0 || paidCents < 0 || refundedCents < 0) {
            throw new IllegalArgumentException("amount");
        }
        lines = List.copyOf(lines);
        discounts = List.copyOf(discounts);
        audit = List.copyOf(audit);
    }
}
