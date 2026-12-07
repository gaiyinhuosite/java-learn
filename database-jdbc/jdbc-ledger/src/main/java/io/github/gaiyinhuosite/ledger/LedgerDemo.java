package io.github.gaiyinhuosite.ledger;

/**
 * Posts a few transfers against whatever {@link JdbcSettings#fromEnvironment()} points at.
 * With no environment variables that is an in-memory H2 database, empty on each run.
 */
public final class LedgerDemo {

    public static void main(String[] args) {
        try (Ledger ledger = Ledger.open(JdbcSettings.fromEnvironment())) {
            ledger.openAccount("cash", 10_000);
            ledger.openAccount("rent", 0);
            ledger.openAccount("food", 500);

            print(ledger.transfer("cash", "rent", 2_500, "rent-2026-12"));
            print(ledger.transfer("cash", "rent", 2_500, "rent-2026-12"));
            print(ledger.transfer("cash", "food", 1_800, "groceries"));
            try {
                ledger.transfer("food", "rent", 10_000, "too-much");
                System.out.println("overdraft unexpectedly succeeded");
            } catch (LedgerException rejected) {
                System.out.println("rejected: " + rejected.getMessage());
            }
            for (Account account : ledger.balances()) {
                System.out.println(account.name() + " " + account.balanceCents());
            }
            System.out.println("total " + ledger.totalBalanceCents());
            for (LedgerEntry entry : ledger.entries("cash")) {
                System.out.println("cash " + entry.amountCents() + " transfer " + entry.transferId());
            }
            ledger.checkInvariant();
            System.out.println("invariant ok");
        }
    }

    private static void print(TransferResult result) {
        System.out.println(result.fromAccount()
                + " -> "
                + result.toAccount()
                + " "
                + result.amountCents()
                + " key="
                + result.idempotencyKey()
                + " id="
                + result.transferId()
                + " replayed="
                + result.replayed());
    }
}
