package io.github.gaiyinhuosite.ledger;

/** Why a ledger call was rejected. {@link LedgerError#DATA_ACCESS} wraps an unexpected SQL failure. */
public enum LedgerError {
    INVALID_AMOUNT,
    SAME_ACCOUNT,
    ACCOUNT_NOT_FOUND,
    ACCOUNT_EXISTS,
    INSUFFICIENT_FUNDS,
    IDEMPOTENCY_CONFLICT,
    BALANCE_OVERFLOW,
    INVARIANT,
    DATA_ACCESS
}
