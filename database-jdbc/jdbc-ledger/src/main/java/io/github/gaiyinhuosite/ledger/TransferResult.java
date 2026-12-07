package io.github.gaiyinhuosite.ledger;

import java.util.Objects;

/**
 * The transfer a call settled on. {@code replayed} is true when this key had already committed and
 * no balance was changed by this call.
 */
public record TransferResult(
        long transferId,
        String idempotencyKey,
        String fromAccount,
        String toAccount,
        long amountCents,
        boolean replayed) {

    public TransferResult {
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        Objects.requireNonNull(fromAccount, "fromAccount");
        Objects.requireNonNull(toAccount, "toAccount");
        if (transferId <= 0) {
            throw new IllegalArgumentException("transferId");
        }
        if (amountCents <= 0) {
            throw new IllegalArgumentException("amountCents");
        }
    }
}
