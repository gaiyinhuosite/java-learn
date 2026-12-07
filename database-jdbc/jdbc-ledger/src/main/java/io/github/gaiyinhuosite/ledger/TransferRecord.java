package io.github.gaiyinhuosite.ledger;

import java.util.Objects;

/** A committed transfer, joined with the idempotency key that posted it. */
public record TransferRecord(
        long transferId,
        String idempotencyKey,
        long fromAccountId,
        long toAccountId,
        long amountCents,
        long createdAtEpochMs) {

    public TransferRecord {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        if (transferId <= 0 || fromAccountId <= 0 || toAccountId <= 0) {
            throw new IllegalArgumentException("id");
        }
        if (fromAccountId == toAccountId) {
            throw new IllegalArgumentException("accounts");
        }
        if (amountCents <= 0) {
            throw new IllegalArgumentException("amountCents");
        }
        if (createdAtEpochMs < 0) {
            throw new IllegalArgumentException("createdAtEpochMs");
        }
    }
}
