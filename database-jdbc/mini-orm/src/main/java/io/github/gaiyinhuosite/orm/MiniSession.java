package io.github.gaiyinhuosite.orm;

import java.util.Objects;

/**
 * Opens the pool, the transaction manager, and repositories. Close the session to close the pool.
 * Repository calls made on this thread inside {@link TransactionManager#executeInTransaction}
 * share one connection.
 */
public final class MiniSession implements AutoCloseable {

    private final SimpleConnectionPool pool;
    private final TransactionManager transactions;
    private final EntityMapper mapper;

    private MiniSession(SimpleConnectionPool pool, TransactionManager transactions, EntityMapper mapper) {
        this.pool = pool;
        this.transactions = transactions;
        this.mapper = mapper;
    }

    public static MiniSession open(PoolConfig config) {
        Objects.requireNonNull(config, "config");
        SimpleConnectionPool pool = SimpleConnectionPool.open(config);
        try {
            return new MiniSession(pool, new TransactionManager(pool), new EntityMapper());
        } catch (RuntimeException failure) {
            pool.close();
            throw failure;
        }
    }

    public SimpleConnectionPool pool() {
        return pool;
    }

    public TransactionManager transactions() {
        return transactions;
    }

    public <T, I> GenericRepository<T, I> repository(Class<T> entityType, Class<I> idType) {
        Objects.requireNonNull(entityType, "entityType");
        Objects.requireNonNull(idType, "idType");
        EntityMetadata metadata = EntityMetadata.of(entityType);
        if (!metadata.id().javaType().equals(idType)) {
            throw new IllegalArgumentException(
                    "id type " + idType.getName() + " does not match " + metadata.id().javaType().getName());
        }
        return new GenericRepository<>(entityType, metadata, pool, transactions, mapper);
    }

    @Override
    public void close() {
        pool.close();
    }
}
