package io.github.gaiyinhuosite.ledger;

import java.util.Objects;

/** One account. Balances are cents. {@code openingBalanceCents} is the amount it was created with. */
public record Account(long id, String name, long openingBalanceCents, long balanceCents) {

    public Account {
        Objects.requireNonNull(name, "name");
        if (id <= 0) {
            throw new IllegalArgumentException("id");
        }
        if (name.isBlank()) {
            throw new IllegalArgumentException("name");
        }
        if (openingBalanceCents < 0 || balanceCents < 0) {
            throw new IllegalArgumentException("balance");
        }
    }
}
