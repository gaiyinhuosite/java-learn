package io.github.gaiyinhuosite.ledger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Transfers, the two ledger lines of each transfer, and idempotency keys. */
public final class TransferRepository {

    static final int MAX_KEY_LENGTH = 128;

    private static final String INSERT_TRANSFER = """
            INSERT INTO transfers (from_account_id, to_account_id, amount_cents, created_at_epoch_ms)
            VALUES (?, ?, ?, ?)
            """;

    private static final String INSERT_ENTRY = """
            INSERT INTO ledger_entries (transfer_id, account_id, amount_cents, created_at_epoch_ms)
            VALUES (?, ?, ?, ?)
            """;

    private static final String INSERT_KEY = """
            INSERT INTO idempotency_keys (
                idempotency_key, transfer_id, from_account_id, to_account_id, amount_cents)
            VALUES (?, ?, ?, ?, ?)
            """;

    private static final String FIND_KEY = """
            SELECT k.transfer_id, k.idempotency_key, k.from_account_id, k.to_account_id,
                   k.amount_cents, t.created_at_epoch_ms
            FROM idempotency_keys k
            JOIN transfers t ON t.id = k.transfer_id
            WHERE k.idempotency_key = ?
            """;

    private static final String ENTRIES_FOR_ACCOUNT = """
            SELECT id, transfer_id, account_id, amount_cents, created_at_epoch_ms
            FROM ledger_entries
            WHERE account_id = ?
            ORDER BY id
            """;

    private static final String SUM_ENTRIES = """
            SELECT COALESCE(SUM(amount_cents), 0)
            FROM ledger_entries
            """;

    private static final String SUM_ENTRIES_BY_ACCOUNT = """
            SELECT account_id, COALESCE(SUM(amount_cents), 0)
            FROM ledger_entries
            GROUP BY account_id
            """;

    public long insertTransfer(
            Connection conn, long fromAccountId, long toAccountId, long amountCents, long createdAtEpochMs)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_TRANSFER, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, fromAccountId);
            ps.setLong(2, toAccountId);
            ps.setLong(3, amountCents);
            ps.setLong(4, createdAtEpochMs);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("transfer insert did not write one row");
            }
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("transfer insert did not return a key");
                }
                return keys.getLong(1);
            }
        }
    }

    public void insertEntries(
            Connection conn,
            long transferId,
            long fromAccountId,
            long toAccountId,
            long amountCents,
            long createdAtEpochMs)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_ENTRY)) {
            ps.setLong(1, transferId);
            ps.setLong(2, fromAccountId);
            ps.setLong(3, -amountCents);
            ps.setLong(4, createdAtEpochMs);
            ps.addBatch();
            ps.setLong(1, transferId);
            ps.setLong(2, toAccountId);
            ps.setLong(3, amountCents);
            ps.setLong(4, createdAtEpochMs);
            ps.addBatch();
            int[] counts = ps.executeBatch();
            if (counts.length != 2 || !wroteOne(counts[0]) || !wroteOne(counts[1])) {
                throw new SQLException("ledger entry batch did not write two rows");
            }
        }
    }

    public void insertKey(
            Connection conn,
            String idempotencyKey,
            long transferId,
            long fromAccountId,
            long toAccountId,
            long amountCents)
            throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT_KEY)) {
            ps.setString(1, idempotencyKey);
            ps.setLong(2, transferId);
            ps.setLong(3, fromAccountId);
            ps.setLong(4, toAccountId);
            ps.setLong(5, amountCents);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("idempotency insert did not write one row");
            }
        }
    }

    public Optional<TransferRecord> findByKey(Connection conn, String idempotencyKey) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(FIND_KEY)) {
            ps.setString(1, idempotencyKey);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(new TransferRecord(
                        rs.getLong(1),
                        rs.getString(2),
                        rs.getLong(3),
                        rs.getLong(4),
                        rs.getLong(5),
                        rs.getLong(6)));
            }
        }
    }

    public List<LedgerEntry> entriesForAccount(Connection conn, long accountId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(ENTRIES_FOR_ACCOUNT)) {
            ps.setLong(1, accountId);
            try (ResultSet rs = ps.executeQuery()) {
                List<LedgerEntry> entries = new ArrayList<>();
                while (rs.next()) {
                    entries.add(new LedgerEntry(
                            rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4), rs.getLong(5)));
                }
                return List.copyOf(entries);
            }
        }
    }

    public long sumEntries(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SUM_ENTRIES);
                ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                throw new SQLException("entry sum returned no row");
            }
            return rs.getLong(1);
        }
    }

    public Map<Long, Long> sumEntriesByAccount(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(SUM_ENTRIES_BY_ACCOUNT);
                ResultSet rs = ps.executeQuery()) {
            Map<Long, Long> posted = new HashMap<>();
            while (rs.next()) {
                posted.put(rs.getLong(1), rs.getLong(2));
            }
            return Map.copyOf(posted);
        }
    }

    private static boolean wroteOne(int count) {
        return count == 1 || count == Statement.SUCCESS_NO_INFO;
    }
}
