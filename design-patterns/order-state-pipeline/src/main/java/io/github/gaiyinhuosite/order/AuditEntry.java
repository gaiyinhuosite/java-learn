package io.github.gaiyinhuosite.order;

import java.time.Instant;
import java.util.Objects;

/**
 * One committed state change. {@code fromStatus} is null on the placement entry. The list on an
 * order is append-only; a rejected call does not add a row, and a replay does not add a second one.
 */
public record AuditEntry(
        int sequence,
        OrderStatus fromStatus,
        OrderStatus toStatus,
        Instant at,
        String operator,
        String reason,
        String idempotencyKey) {

    public AuditEntry {
        Objects.requireNonNull(toStatus, "toStatus");
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(operator, "operator");
        Objects.requireNonNull(reason, "reason");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        if (sequence <= 0) {
            throw new IllegalArgumentException("sequence");
        }
    }
}
