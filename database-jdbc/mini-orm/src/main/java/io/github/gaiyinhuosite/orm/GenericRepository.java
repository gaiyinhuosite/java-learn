package io.github.gaiyinhuosite.orm;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * CRUD for one entity type. Outside a transaction each call borrows a connection and auto-commits.
 * Inside {@link TransactionManager#executeInTransaction} every call uses the connection bound to
 * this thread and does not return it.
 *
 * <p>An auto-increment id left {@code null} is omitted from the INSERT and written back from the
 * generated key. A batch must be all generated or all explicit. Identifiers in the SQL come from
 * {@link EntityMetadata}; values are bound as parameters.
 */
public final class GenericRepository<T, I> {

    private final Class<T> entityType;
    private final EntityMetadata metadata;
    private final SimpleConnectionPool pool;
    private final TransactionManager transactions;
    private final EntityMapper mapper;

    GenericRepository(
            Class<T> entityType,
            EntityMetadata metadata,
            SimpleConnectionPool pool,
            TransactionManager transactions,
            EntityMapper mapper) {
        this.entityType = entityType;
        this.metadata = metadata;
        this.pool = pool;
        this.transactions = transactions;
        this.mapper = mapper;
    }

    public void createTableIfNotExists() {
        execute(connection -> {
            try (Statement statement = connection.createStatement()) {
                statement.execute(metadata.createTableSql());
            }
        });
    }

    public T insert(T entity) {
        Objects.requireNonNull(entity, "entity");
        insertAll(List.of(entity));
        return entity;
    }

    public List<T> insertBatch(List<T> entities) {
        Objects.requireNonNull(entities, "entities");
        if (entities.isEmpty()) {
            return List.of();
        }
        for (T entity : entities) {
            Objects.requireNonNull(entity, "entity");
        }
        insertAll(entities);
        return List.copyOf(entities);
    }

    public Optional<T> findById(I id) {
        Objects.requireNonNull(id, "id");
        return withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(metadata.selectByIdSql())) {
                mapper.bind(statement, 1, id, metadata.id().javaType());
                try (ResultSet rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        return Optional.empty();
                    }
                    T entity = mapRow(rows);
                    if (rows.next()) {
                        throw new OrmException("findById returned more than one row");
                    }
                    return Optional.of(entity);
                }
            }
        });
    }

    public List<T> findAll() {
        return withConnection(connection -> query(connection, metadata.selectAllSql(), List.of()));
    }

    public List<T> query(QueryBuilder query) {
        Objects.requireNonNull(query, "query");
        checkQuery(query);
        BoundQuery built = query.build();
        return withConnection(connection -> query(connection, built.sql(), built.parameters()));
    }

    public int update(T entity) {
        Objects.requireNonNull(entity, "entity");
        if (metadata.id().read(entity) == null) {
            throw new IllegalArgumentException("id is required");
        }
        List<ColumnBinding> sets = metadata.updatableColumns();
        String sql = metadata.updateSql();
        return withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                int index = 1;
                for (ColumnBinding column : sets) {
                    mapper.bind(statement, index, column.read(entity), column.javaType());
                    index++;
                }
                mapper.bind(statement, index, metadata.id().read(entity), metadata.id().javaType());
                return Integer.valueOf(statement.executeUpdate());
            }
        }).intValue();
    }

    public int deleteById(I id) {
        Objects.requireNonNull(id, "id");
        return withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(metadata.deleteByIdSql())) {
                mapper.bind(statement, 1, id, metadata.id().javaType());
                return Integer.valueOf(statement.executeUpdate());
            }
        }).intValue();
    }

    public long count() {
        return count(metadata.countSql(), List.of());
    }

    /** Counts rows matching the builder's WHERE clause. ORDER BY, LIMIT, and OFFSET are ignored. */
    public long count(QueryBuilder query) {
        Objects.requireNonNull(query, "query");
        checkQuery(query);
        BoundQuery built = query.buildCount();
        return count(built.sql(), built.parameters());
    }

    private void insertAll(List<T> entities) {
        boolean omitId = omitGeneratedId(entities.get(0));
        for (int i = 1; i < entities.size(); i++) {
            if (omitGeneratedId(entities.get(i)) != omitId) {
                throw new IllegalArgumentException(
                        "batch insert rows must all omit generated ids or all provide them");
            }
        }
        List<ColumnBinding> columns = metadata.insertColumns(omitId);
        String sql = metadata.insertSql(omitId);
        int keyMode = omitId ? Statement.RETURN_GENERATED_KEYS : Statement.NO_GENERATED_KEYS;
        execute(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql, keyMode)) {
                for (T entity : entities) {
                    bindColumns(statement, entity, columns);
                    statement.addBatch();
                }
                int[] counts = statement.executeBatch();
                checkBatchCounts(counts, entities.size());
                if (omitId) {
                    backfillKeys(statement, entities);
                }
            }
        });
    }

    private boolean omitGeneratedId(T entity) {
        Object id = metadata.id().read(entity);
        if (!metadata.id().autoIncrement()) {
            if (id == null) {
                throw new IllegalArgumentException("id is required");
            }
            return false;
        }
        return id == null;
    }

    private void bindColumns(PreparedStatement statement, T entity, List<ColumnBinding> columns) throws SQLException {
        for (int i = 0; i < columns.size(); i++) {
            ColumnBinding column = columns.get(i);
            mapper.bind(statement, i + 1, column.read(entity), column.javaType());
        }
    }

    private void backfillKeys(PreparedStatement statement, List<T> entities) throws SQLException {
        try (ResultSet keys = statement.getGeneratedKeys()) {
            for (T entity : entities) {
                if (!keys.next()) {
                    throw new OrmException("missing generated key");
                }
                Object coerced = mapper.coerce(keys.getObject(1), metadata.id().javaType());
                metadata.id().write(entity, coerced);
            }
            if (keys.next()) {
                throw new OrmException("extra generated key");
            }
        }
    }

    private static void checkBatchCounts(int[] counts, int expected) {
        if (counts.length != expected) {
            throw new OrmException("batch returned " + counts.length + " results for " + expected + " rows");
        }
        for (int count : counts) {
            if (count == Statement.SUCCESS_NO_INFO || count > 0) {
                continue;
            }
            throw new OrmException("batch insert failed (count " + count + ")");
        }
    }

    private long count(String sql, List<Object> parameters) {
        return withConnection(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                bindParameters(statement, parameters);
                try (ResultSet rows = statement.executeQuery()) {
                    if (!rows.next()) {
                        throw new OrmException("count returned no row");
                    }
                    return Long.valueOf(rows.getLong(1));
                }
            }
        }).longValue();
    }

    private List<T> query(Connection connection, String sql, List<Object> parameters) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            bindParameters(statement, parameters);
            try (ResultSet rows = statement.executeQuery()) {
                List<T> found = new ArrayList<>();
                while (rows.next()) {
                    found.add(mapRow(rows));
                }
                return List.copyOf(found);
            }
        }
    }

    private void bindParameters(PreparedStatement statement, List<Object> parameters) throws SQLException {
        for (int i = 0; i < parameters.size(); i++) {
            Object value = parameters.get(i);
            if (value == null) {
                throw new OrmException("null query parameter");
            }
            mapper.bind(statement, i + 1, value, value.getClass());
        }
    }

    private T mapRow(ResultSet rows) throws SQLException {
        T entity = entityType.cast(metadata.newInstance());
        for (ColumnBinding column : metadata.columns()) {
            column.write(entity, mapper.read(rows, column));
        }
        return entity;
    }

    private void checkQuery(QueryBuilder query) {
        if (query.entityType() != entityType) {
            throw new IllegalArgumentException(
                    "query entity " + query.entityType().getName() + " does not match " + entityType.getName());
        }
    }

    private void execute(SqlRun work) {
        withConnection(connection -> {
            work.use(connection);
            return Boolean.TRUE;
        });
    }

    private <R> R withConnection(SqlWork<R> work) {
        Connection bound = transactions.boundConnection();
        try {
            if (bound != null) {
                return work.use(bound);
            }
            try (Connection borrowed = pool.borrow()) {
                return work.use(borrowed);
            }
        } catch (SQLException failure) {
            throw new OrmException(text(failure), failure);
        }
    }

    private static String text(SQLException failure) {
        String message = failure.getMessage();
        if (message == null || message.isBlank()) {
            return "database error";
        }
        return message;
    }

    @FunctionalInterface
    private interface SqlWork<R> {

        R use(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    private interface SqlRun {

        void use(Connection connection) throws SQLException;
    }
}
