package io.github.gaiyinhuosite.ledger;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Objects;

/**
 * Opens the schema, the pool, and a {@link TransferService}. Close the ledger to close the pool.
 */
public final class Ledger implements AutoCloseable {

    public static final int DEFAULT_POOL_SIZE = 8;
    public static final Duration DEFAULT_ACQUIRE_TIMEOUT = Duration.ofSeconds(5);

    private final MiniConnectionPool pool;
    private final TransferService transfers;

    private Ledger(MiniConnectionPool pool, TransferService transfers) {
        this.pool = pool;
        this.transfers = transfers;
    }

    public static Ledger open(JdbcSettings settings) {
        return open(settings, DEFAULT_POOL_SIZE, DEFAULT_ACQUIRE_TIMEOUT);
    }

    public static Ledger open(JdbcSettings settings, int poolSize, Duration acquireTimeout) {
        return open(settings, poolSize, acquireTimeout, null);
    }

    static Ledger open(JdbcSettings settings, int poolSize, Duration acquireTimeout, Runnable beforeCommit) {
        Objects.requireNonNull(settings, "settings");
        MiniConnectionPool pool = new MiniConnectionPool(
                settings.url(), settings.user(), settings.password(), poolSize, acquireTimeout);
        try {
            migrate(pool);
            TransferService transfers = new TransferService(pool, new AccountRepository(), new TransferRepository(), beforeCommit);
            return new Ledger(pool, transfers);
        } catch (RuntimeException failure) {
            pool.close();
            throw failure;
        }
    }

    public Account openAccount(String name, long openingBalanceCents) {
        return transfers.openAccount(name, openingBalanceCents);
    }

    public TransferResult transfer(String from, String to, long amountCents, String idempotencyKey) {
        return transfers.transfer(from, to, amountCents, idempotencyKey);
    }

    public List<Account> balances() {
        return transfers.balances();
    }

    public List<LedgerEntry> entries(String accountName) {
        return transfers.entries(accountName);
    }

    public long totalBalanceCents() {
        return transfers.totalBalanceCents();
    }

    public void checkInvariant() {
        transfers.checkInvariant();
    }

    @Override
    public void close() {
        pool.close();
    }

    private static void migrate(MiniConnectionPool pool) {
        try (Connection conn = pool.acquire()) {
            new SchemaMigrator().apply(conn);
        } catch (SQLException failure) {
            throw new LedgerException(LedgerError.DATA_ACCESS, "schema migration failed", failure);
        }
    }
}
