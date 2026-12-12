package io.github.gaiyinhuosite.order;

import java.util.Objects;

/** One transition attempt. The fingerprint is every field that would be written or audited. */
final class TransitionWork {

    private final String orderId;
    private final String idempotencyKey;
    private final OrderStatus target;
    private final long amountCents;
    private final String warehouseCode;
    private final String carrier;
    private final String trackingNumber;
    private final String signedBy;
    private final String operator;
    private final String reason;
    private final String fingerprint;

    private TransitionWork(
            String orderId,
            String idempotencyKey,
            OrderStatus target,
            long amountCents,
            String warehouseCode,
            String carrier,
            String trackingNumber,
            String signedBy,
            String operator,
            String reason,
            String fingerprint) {
        this.orderId = orderId;
        this.idempotencyKey = idempotencyKey;
        this.target = target;
        this.amountCents = amountCents;
        this.warehouseCode = warehouseCode;
        this.carrier = carrier;
        this.trackingNumber = trackingNumber;
        this.signedBy = signedBy;
        this.operator = operator;
        this.reason = reason;
        this.fingerprint = fingerprint;
    }

    static TransitionWork of(
            String orderId,
            String idempotencyKey,
            OrderStatus target,
            long amountCents,
            String warehouseCode,
            String carrier,
            String trackingNumber,
            String signedBy,
            String operator,
            String reason) {
        Objects.requireNonNull(orderId, "orderId");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(warehouseCode, "warehouseCode");
        Objects.requireNonNull(carrier, "carrier");
        Objects.requireNonNull(trackingNumber, "trackingNumber");
        Objects.requireNonNull(signedBy, "signedBy");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
        return new TransitionWork(
                orderId,
                idempotencyKey,
                target,
                amountCents,
                warehouseCode,
                carrier,
                trackingNumber,
                signedBy,
                operator,
                reason,
                fingerprint(
                        target,
                        amountCents,
                        warehouseCode,
                        carrier,
                        trackingNumber,
                        signedBy,
                        operator,
                        reason,
                        orderId));
    }

    private static String fingerprint(
            OrderStatus target,
            long amountCents,
            String warehouseCode,
            String carrier,
            String trackingNumber,
            String signedBy,
            String operator,
            String reason,
            String orderId) {
        StringBuilder out = new StringBuilder();
        text(out, target.name());
        out.append(amountCents).append('\n');
        text(out, warehouseCode);
        text(out, carrier);
        text(out, trackingNumber);
        text(out, signedBy);
        text(out, operator);
        text(out, reason);
        text(out, orderId);
        return out.toString();
    }

    private static void text(StringBuilder out, String value) {
        out.append(value.length()).append(':').append(value).append('\n');
    }

    String orderId() {
        return orderId;
    }

    String idempotencyKey() {
        return idempotencyKey;
    }

    OrderStatus target() {
        return target;
    }

    long amountCents() {
        return amountCents;
    }

    String warehouseCode() {
        return warehouseCode;
    }

    String carrier() {
        return carrier;
    }

    String trackingNumber() {
        return trackingNumber;
    }

    String signedBy() {
        return signedBy;
    }

    String operator() {
        return operator;
    }

    String reason() {
        return reason;
    }

    String fingerprint() {
        return fingerprint;
    }
}
