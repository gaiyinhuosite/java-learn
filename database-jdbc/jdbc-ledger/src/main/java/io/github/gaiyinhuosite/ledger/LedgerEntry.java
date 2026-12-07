package io.github.gaiyinhuosite.ledger;

/**
 * One side of a transfer. {@code amountCents} is negative on the account that paid and positive on
 * the account that was paid. The two sides of a transfer sum to zero.
 */
public record LedgerEntry(
        long id, long transferId, long accountId, long amountCents, long createdAtEpochMs) {

    public LedgerEntry {
        if (id <= 0 || transferId <= 0 || accountId <= 0) {
            throw new IllegalArgumentException("id");
        }
        if (amountCents == 0) {
            throw new IllegalArgumentException("amountCents");
        }
        if (createdAtEpochMs < 0) {
            throw new IllegalArgumentException("createdAtEpochMs");
        }
    }
}
