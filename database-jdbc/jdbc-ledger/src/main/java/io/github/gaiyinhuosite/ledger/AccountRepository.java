package io.github.gaiyinhuosite.ledger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** Account rows. Callers own the connection and the transaction. */
public final class AccountRepository {

    static final int MAX_NAME_LENGTH = 64;

    private static final String INSERT = """
            INSERT INTO accounts (name, opening_balance_cents, balance_cents)
            VALUES (?, ?, ?)
            """;

    private static final String FIND_BY_NAME = """
            SELECT id, name, opening_balance_cents, balance_cents
            FROM accounts
            WHERE name = ?
            """;

    private static final String LOCK_BY_ID = """
            SELECT id, name, opening_balance_cents, balance_cents
            FROM accounts
            WHERE id = ?
            FOR UPDATE
            """;

    private static final String LOCK_ALL = """
            SELECT id, name, opening_balance_cents, balance_cents
            FROM accounts
            ORDER BY id
            FOR UPDATE
            """;

    private static final String UPDATE_BALANCE = """
            UPDATE accounts
            SET balance_cents = ?
            WHERE id = ?
            """;

    public long insert(Connection conn, String name, long openingBalanceCents) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(INSERT, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, name);
            ps.setLong(2, openingBalanceCents);
            ps.setLong(3, openingBalanceCents);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("account insert did not write one row");
            }
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next()) {
                    throw new SQLException("account insert did not return a key");
                }
                return keys.getLong(1);
            }
        }
    }

    public Optional<Account> findByName(Connection conn, String name) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(FIND_BY_NAME)) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return Optional.empty();
                }
                return Optional.of(map(rs));
            }
        }
    }

    /** Locks one row. The caller locks the smaller id first when a transfer touches two accounts. */
    public Account lockById(Connection conn, long id) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(LOCK_BY_ID)) {
            ps.setLong(1, id);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new LedgerException(LedgerError.ACCOUNT_NOT_FOUND, "account id " + id + " not found");
                }
                return map(rs);
            }
        }
    }

    /** Locks every account in id order and returns that snapshot. */
    public List<Account> lockAll(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(LOCK_ALL);
                ResultSet rs = ps.executeQuery()) {
            List<Account> accounts = new ArrayList<>();
            while (rs.next()) {
                accounts.add(map(rs));
            }
            return List.copyOf(accounts);
        }
    }

    public List<Account> list(Connection conn) throws SQLException {
        String sql = """
                SELECT id, name, opening_balance_cents, balance_cents
                FROM accounts
                ORDER BY id
                """;
        try (PreparedStatement ps = conn.prepareStatement(sql);
                ResultSet rs = ps.executeQuery()) {
            List<Account> accounts = new ArrayList<>();
            while (rs.next()) {
                accounts.add(map(rs));
            }
            return List.copyOf(accounts);
        }
    }

    public void updateBalance(Connection conn, long id, long balanceCents) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(UPDATE_BALANCE)) {
            ps.setLong(1, balanceCents);
            ps.setLong(2, id);
            if (ps.executeUpdate() != 1) {
                throw new SQLException("balance update did not write one row for id " + id);
            }
        }
    }

    private static Account map(ResultSet rs) throws SQLException {
        return new Account(rs.getLong(1), rs.getString(2), rs.getLong(3), rs.getLong(4));
    }
}
