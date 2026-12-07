package io.github.gaiyinhuosite.ledger;

import java.math.BigInteger;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Moves cents from one account to another in a single JDBC transaction.
 *
 * <p>Both account rows are locked with {@code SELECT ... FOR UPDATE}, smaller id first, so a
 * transfer from A to B and a transfer from B to A cannot each hold the lock the other is waiting
 * for. The balance updates, the transfer row, both ledger lines, and the idempotency key commit
 * together or roll back together. Isolation is read committed. Both rows are locked before
 * either balance changes, which is what keeps the pair consistent.
 *
 * <p>A key that already committed returns that transfer and does not post again. The same key with
 * a different pair of accounts or a different amount is rejected. Insufficient funds rolls back
 * before the key is stored, so the same key can be retried once the account has the money.
 */
public final class TransferService {

    private static final int IDEMPOTENCY_READ_ATTEMPTS = 20;
    private static final String UNIQUE_VIOLATION = "23505";

    private final MiniConnectionPool pool;
    private final AccountRepository accounts;
    private final TransferRepository transfers;
    /** Null outside tests. When set, runs after the writes and before {@code commit}. */
    private final Runnable beforeCommit;

    public TransferService(MiniConnectionPool pool, AccountRepository accounts, TransferRepository transfers) {
        this(pool, accounts, transfers, null);
    }

    TransferService(
            MiniConnectionPool pool, AccountRepository accounts, TransferRepository transfers, Runnable beforeCommit) {
        this.pool = Objects.requireNonNull(pool, "pool");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.transfers = Objects.requireNonNull(transfers, "transfers");
        this.beforeCommit = beforeCommit;
    }

    public Account openAccount(String name, long openingBalanceCents) {
        Objects.requireNonNull(name, "name");
        if (name.isBlank() || name.length() > AccountRepository.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("name");
        }
        if (openingBalanceCents < 0) {
            throw new LedgerException(
                    LedgerError.INVALID_AMOUNT, "opening balance must be >= 0, was " + openingBalanceCents);
        }
        try (Connection conn = pool.acquire()) {
            begin(conn);
            try {
                long id = accounts.insert(conn, name, openingBalanceCents);
                conn.commit();
                return new Account(id, name, openingBalanceCents, openingBalanceCents);
            } catch (Throwable failure) {
                rollback(conn, failure);
                throw translateOpen(failure, name);
            }
        } catch (SQLException failure) {
            throw dataAccess("open account failed", failure);
        }
    }

    public TransferResult transfer(String from, String to, long amountCents, String idempotencyKey) {
        validate(from, to, amountCents, idempotencyKey);
        try (Connection conn = pool.acquire()) {
            begin(conn);
            try {
                TransferResult result = apply(conn, from, to, amountCents, idempotencyKey);
                if (!result.replayed()) {
                    runBeforeCommit();
                }
                conn.commit();
                return result;
            } catch (IdempotencyRace race) {
                rollback(conn, race);
                try {
                    TransferResult result = readWinner(conn, race, from, to);
                    conn.commit();
                    return result;
                } catch (Throwable failure) {
                    rollback(conn, failure);
                    throw translate(failure, "transfer failed");
                }
            } catch (Throwable failure) {
                rollback(conn, failure);
                throw translate(failure, "transfer failed");
            }
        } catch (SQLException failure) {
            throw dataAccess("transfer failed", failure);
        }
    }

    public List<Account> balances() {
        try (Connection conn = pool.acquire()) {
            return accounts.list(conn);
        } catch (SQLException failure) {
            throw dataAccess("balances failed", failure);
        }
    }

    public List<LedgerEntry> entries(String accountName) {
        Objects.requireNonNull(accountName, "accountName");
        try (Connection conn = pool.acquire()) {
            Account account = accounts.findByName(conn, accountName)
                    .orElseThrow(() -> new LedgerException(
                            LedgerError.ACCOUNT_NOT_FOUND, "account " + accountName + " not found"));
            return transfers.entriesForAccount(conn, account.id());
        } catch (SQLException failure) {
            throw dataAccess("entries failed", failure);
        }
    }

    public long totalBalanceCents() {
        BigInteger sum = BigInteger.ZERO;
        for (Account account : balances()) {
            sum = sum.add(BigInteger.valueOf(account.balanceCents()));
        }
        try {
            return sum.longValueExact();
        } catch (ArithmeticException overflow) {
            throw new LedgerException(LedgerError.BALANCE_OVERFLOW, "balance sum does not fit in a long", overflow);
        }
    }

    /**
     * Locks every account in id order (the same order as {@link #transfer}) and checks three
     * facts: the sum of balances still equals the sum of opening balances, the ledger lines sum to
     * zero, and each balance equals its opening balance plus its own lines.
     */
    public void checkInvariant() {
        try (Connection conn = pool.acquire()) {
            begin(conn);
            try {
                List<Account> snapshot = accounts.lockAll(conn);
                BigInteger balanceSum = BigInteger.ZERO;
                BigInteger openingSum = BigInteger.ZERO;
                for (Account account : snapshot) {
                    balanceSum = balanceSum.add(BigInteger.valueOf(account.balanceCents()));
                    openingSum = openingSum.add(BigInteger.valueOf(account.openingBalanceCents()));
                }
                if (!balanceSum.equals(openingSum)) {
                    throw new LedgerException(
                            LedgerError.INVARIANT,
                            "balance sum " + balanceSum + " does not equal opening sum " + openingSum);
                }
                long entrySum = transfers.sumEntries(conn);
                if (entrySum != 0L) {
                    throw new LedgerException(LedgerError.INVARIANT, "ledger entries sum to " + entrySum);
                }
                Map<Long, Long> posted = transfers.sumEntriesByAccount(conn);
                for (Account account : snapshot) {
                    long delta = posted.getOrDefault(account.id(), 0L);
                    long expected;
                    try {
                        expected = Math.addExact(account.openingBalanceCents(), delta);
                    } catch (ArithmeticException overflow) {
                        throw new LedgerException(
                                LedgerError.INVARIANT,
                                "account " + account.name() + " entries do not fit in a balance",
                                overflow);
                    }
                    if (account.balanceCents() != expected) {
                        throw new LedgerException(
                                LedgerError.INVARIANT,
                                "account " + account.name() + " balance " + account.balanceCents()
                                        + " does not match opening plus entries " + expected);
                    }
                }
                conn.commit();
            } catch (Throwable failure) {
                rollback(conn, failure);
                throw translate(failure, "invariant check failed");
            }
        } catch (SQLException failure) {
            throw dataAccess("invariant check failed", failure);
        }
    }

    private TransferResult apply(Connection conn, String from, String to, long amountCents, String idempotencyKey)
            throws SQLException {
        Account fromAccount = requireAccount(conn, from);
        Account toAccount = requireAccount(conn, to);
        Optional<TransferRecord> existing = transfers.findByKey(conn, idempotencyKey);
        if (existing.isPresent()) {
            assertSameRequest(existing.get(), fromAccount.id(), toAccount.id(), amountCents);
            return replay(existing.get(), from, to);
        }

        // Smaller id first, so opposite transfers take the row locks in the same order.
        long lowId = Math.min(fromAccount.id(), toAccount.id());
        long highId = Math.max(fromAccount.id(), toAccount.id());
        Account low = accounts.lockById(conn, lowId);
        Account high = accounts.lockById(conn, highId);
        Account lockedFrom = low.id() == fromAccount.id() ? low : high;
        Account lockedTo = low.id() == toAccount.id() ? low : high;

        Optional<TransferRecord> raced = transfers.findByKey(conn, idempotencyKey);
        if (raced.isPresent()) {
            assertSameRequest(raced.get(), fromAccount.id(), toAccount.id(), amountCents);
            return replay(raced.get(), from, to);
        }
        if (lockedFrom.balanceCents() < amountCents) {
            throw new LedgerException(
                    LedgerError.INSUFFICIENT_FUNDS,
                    from + " has " + lockedFrom.balanceCents() + " cents, need " + amountCents);
        }
        long debited = subtract(lockedFrom.balanceCents(), amountCents);
        long credited = add(lockedTo.balanceCents(), amountCents);
        accounts.updateBalance(conn, lockedFrom.id(), debited);
        accounts.updateBalance(conn, lockedTo.id(), credited);

        long now = System.currentTimeMillis();
        long transferId = transfers.insertTransfer(conn, lockedFrom.id(), lockedTo.id(), amountCents, now);
        transfers.insertEntries(conn, transferId, lockedFrom.id(), lockedTo.id(), amountCents, now);
        try {
            transfers.insertKey(conn, idempotencyKey, transferId, lockedFrom.id(), lockedTo.id(), amountCents);
        } catch (SQLException failure) {
            if (isUniqueViolation(failure)) {
                throw new IdempotencyRace(idempotencyKey, fromAccount.id(), toAccount.id(), amountCents);
            }
            throw failure;
        }
        return new TransferResult(transferId, idempotencyKey, from, to, amountCents, false);
    }

    private TransferResult readWinner(Connection conn, IdempotencyRace race, String from, String to)
            throws SQLException {
        for (int attempt = 1; attempt <= IDEMPOTENCY_READ_ATTEMPTS; attempt++) {
            Optional<TransferRecord> row = transfers.findByKey(conn, race.key);
            if (row.isPresent()) {
                assertSameRequest(row.get(), race.fromAccountId, race.toAccountId, race.amountCents);
                return replay(row.get(), from, to);
            }
            conn.commit();
            if (attempt == IDEMPOTENCY_READ_ATTEMPTS) {
                break;
            }
            sleepBeforeReread(attempt);
            conn.setAutoCommit(false);
        }
        throw new LedgerException(
                LedgerError.DATA_ACCESS,
                "idempotency key " + race.key + " conflicted but the committed transfer was not visible");
    }

    private static void sleepBeforeReread(int attempt) {
        try {
            Thread.sleep(Math.min(25L * attempt, 200L));
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new LedgerException(LedgerError.DATA_ACCESS, "interrupted while reading an idempotent transfer", interrupted);
        }
    }

    private static TransferResult replay(TransferRecord record, String from, String to) {
        return new TransferResult(
                record.transferId(), record.idempotencyKey(), from, to, record.amountCents(), true);
    }

    private static void assertSameRequest(TransferRecord record, long fromId, long toId, long amountCents) {
        if (record.fromAccountId() != fromId || record.toAccountId() != toId || record.amountCents() != amountCents) {
            throw new LedgerException(
                    LedgerError.IDEMPOTENCY_CONFLICT,
                    "idempotency key " + record.idempotencyKey() + " was already used with different arguments");
        }
    }

    private Account requireAccount(Connection conn, String name) throws SQLException {
        return accounts.findByName(conn, name)
                .orElseThrow(() -> new LedgerException(LedgerError.ACCOUNT_NOT_FOUND, "account " + name + " not found"));
    }

    private void runBeforeCommit() {
        if (beforeCommit != null) {
            beforeCommit.run();
        }
    }

    private static void validate(String from, String to, long amountCents, String idempotencyKey) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(idempotencyKey, "idempotencyKey");
        if (from.isBlank() || from.length() > AccountRepository.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("from");
        }
        if (to.isBlank() || to.length() > AccountRepository.MAX_NAME_LENGTH) {
            throw new IllegalArgumentException("to");
        }
        if (idempotencyKey.isBlank() || idempotencyKey.length() > TransferRepository.MAX_KEY_LENGTH) {
            throw new IllegalArgumentException("idempotencyKey");
        }
        if (amountCents <= 0) {
            throw new LedgerException(LedgerError.INVALID_AMOUNT, "amount must be positive, was " + amountCents);
        }
        if (from.equals(to)) {
            throw new LedgerException(LedgerError.SAME_ACCOUNT, "cannot transfer from an account to itself");
        }
    }

    private static long subtract(long balanceCents, long amountCents) {
        try {
            return Math.subtractExact(balanceCents, amountCents);
        } catch (ArithmeticException overflow) {
            throw new LedgerException(LedgerError.BALANCE_OVERFLOW, "balance overflow", overflow);
        }
    }

    private static long add(long balanceCents, long amountCents) {
        try {
            return Math.addExact(balanceCents, amountCents);
        } catch (ArithmeticException overflow) {
            throw new LedgerException(LedgerError.BALANCE_OVERFLOW, "balance overflow", overflow);
        }
    }

    private static void begin(Connection conn) throws SQLException {
        if (!conn.getAutoCommit()) {
            conn.rollback();
            conn.setAutoCommit(true);
        }
        conn.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        conn.setAutoCommit(false);
    }

    private static void rollback(Connection conn, Throwable failure) {
        try {
            conn.rollback();
        } catch (SQLException rollbackFailed) {
            failure.addSuppressed(rollbackFailed);
        }
    }

    private static RuntimeException translateOpen(Throwable failure, String name) {
        if (isUniqueViolation(failure)) {
            return new LedgerException(LedgerError.ACCOUNT_EXISTS, "account already exists: " + name, failure);
        }
        return translate(failure, "open account failed");
    }

    private static RuntimeException translate(Throwable failure, String action) {
        if (failure instanceof LedgerException ledgerException) {
            return ledgerException;
        }
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return dataAccess(action, failure);
    }

    private static boolean isUniqueViolation(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof SQLException sql) {
                if (UNIQUE_VIOLATION.equals(sql.getSQLState())) {
                    return true;
                }
                SQLException next = sql.getNextException();
                while (next != null) {
                    if (UNIQUE_VIOLATION.equals(next.getSQLState())) {
                        return true;
                    }
                    next = next.getNextException();
                }
            }
            current = current.getCause();
        }
        return false;
    }

    private static LedgerException dataAccess(String message, Throwable cause) {
        return new LedgerException(LedgerError.DATA_ACCESS, message, cause);
    }

    /** The other transaction committed this key. Our uncommitted balance changes must roll back. */
    private static final class IdempotencyRace extends RuntimeException {

        private static final long serialVersionUID = 1L;

        private final String key;
        private final long fromAccountId;
        private final long toAccountId;
        private final long amountCents;

        private IdempotencyRace(String key, long fromAccountId, long toAccountId, long amountCents) {
            this.key = key;
            this.fromAccountId = fromAccountId;
            this.toAccountId = toAccountId;
            this.amountCents = amountCents;
        }
    }
}
