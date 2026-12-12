package io.github.gaiyinhuosite.orm;

import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.Objects;

/**
 * Binds one borrowed connection to the calling thread for the duration of
 * {@link #executeInTransaction}. The connection is committed when the work returns and rolled
 * back when it throws. Nested calls on the same thread use a savepoint: a failure rolls back to
 * that savepoint and rethrows, leaving the outer transaction open if the caller catches the
 * exception. An outer failure rolls back the whole unit, including work that already released an
 * inner savepoint.
 *
 * <p>Nesting stops at {@link #MAX_NESTING}. Other threads do not see this binding; each of them
 * borrows its own connection.
 */
public final class TransactionManager {

    public static final int MAX_NESTING = 16;

    private final SimpleConnectionPool pool;
    private final ThreadLocal<Binding> bound = new ThreadLocal<>();

    TransactionManager(SimpleConnectionPool pool) {
        this.pool = pool;
    }

    public <T> T executeInTransaction(TransactionWork<T> work) {
        Objects.requireNonNull(work, "work");
        Binding binding = bound.get();
        if (binding != null) {
            return nested(binding, work);
        }
        try {
            return begin(work);
        } catch (SQLException failure) {
            throw new OrmException(text(failure), failure);
        }
    }

    Connection boundConnection() {
        Binding binding = bound.get();
        if (binding == null) {
            return null;
        }
        return binding.connection;
    }

    private <T> T begin(TransactionWork<T> work) throws SQLException {
        try (Connection connection = pool.borrow()) {
            Binding binding = new Binding(connection);
            bound.set(binding);
            try {
                connection.setAutoCommit(false);
                connection.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
                try {
                    T result = work.run();
                    connection.commit();
                    return result;
                } catch (Throwable failure) {
                    rollbackQuietly(connection, failure);
                    throw propagate(failure);
                }
            } finally {
                bound.remove();
                restoreAutoCommit(connection);
            }
        }
    }

    private <T> T nested(Binding binding, TransactionWork<T> work) {
        if (binding.depth >= MAX_NESTING) {
            throw new IllegalStateException("transaction nesting is limited to " + MAX_NESTING);
        }
        binding.depth++;
        try {
            Savepoint savepoint = binding.connection.setSavepoint();
            try {
                T result = work.run();
                binding.connection.releaseSavepoint(savepoint);
                return result;
            } catch (Throwable failure) {
                rollbackSavepoint(binding.connection, savepoint, failure);
                throw propagate(failure);
            }
        } catch (SQLException failure) {
            throw new OrmException(text(failure), failure);
        } finally {
            binding.depth--;
        }
    }

    private static void rollbackQuietly(Connection connection, Throwable failure) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailed) {
            failure.addSuppressed(rollbackFailed);
        }
    }

    private static void rollbackSavepoint(Connection connection, Savepoint savepoint, Throwable failure) {
        try {
            connection.rollback(savepoint);
        } catch (SQLException rollbackFailed) {
            failure.addSuppressed(rollbackFailed);
        }
        try {
            connection.releaseSavepoint(savepoint);
        } catch (SQLException releaseFailed) {
            failure.addSuppressed(releaseFailed);
        }
    }

    private static void restoreAutoCommit(Connection connection) {
        try {
            if (!connection.getAutoCommit()) {
                connection.setAutoCommit(true);
            }
        } catch (SQLException ignored) {
            // The pool resets session state when the connection is returned.
        }
    }

    private static RuntimeException propagate(Throwable failure) {
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        if (failure instanceof Error error) {
            throw error;
        }
        return new OrmException(text(failure), failure);
    }

    private static String text(Throwable failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return "transaction failed";
        }
        return message;
    }

    private static final class Binding {

        private final Connection connection;
        private int depth;

        private Binding(Connection connection) {
            this.connection = connection;
            this.depth = 1;
        }
    }
}
