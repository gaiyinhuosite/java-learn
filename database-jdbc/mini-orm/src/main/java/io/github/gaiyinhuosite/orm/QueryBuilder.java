package io.github.gaiyinhuosite.orm;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Fluent SELECT for one entity. Not thread-safe. Column tokens are field names or column names
 * from {@link EntityMetadata}; both are whitelisted, then quoted. Every value is a {@code ?}
 * parameter. {@code null} in {@link #whereEq} becomes {@code IS NULL}. An empty {@link #whereIn}
 * becomes {@code 1 = 0} so it matches nothing and never builds {@code IN ()}.
 *
 * <p>{@link #buildCount()} keeps the WHERE clause and drops ORDER BY, LIMIT, and OFFSET, so the
 * same builder can page a list and count the filtered rows.
 */
public final class QueryBuilder {

    public static final int MAX_IN_VALUES = 1000;

    private final EntityMetadata metadata;
    private final List<Predicate> predicates = new ArrayList<>();
    private final List<Order> orders = new ArrayList<>();
    private Integer limit;
    private Integer offset;

    private QueryBuilder(EntityMetadata metadata) {
        this.metadata = metadata;
    }

    public static QueryBuilder select(Class<?> entityType) {
        return new QueryBuilder(EntityMetadata.of(entityType));
    }

    public Class<?> entityType() {
        return metadata.entityType();
    }

    public QueryBuilder whereEq(String column, Object value) {
        String quoted = quotedColumn(column);
        if (value == null) {
            predicates.add(new Predicate(quoted + " IS NULL", List.of()));
        } else {
            predicates.add(new Predicate(quoted + " = ?", List.of(value)));
        }
        return this;
    }

    public QueryBuilder whereGt(String column, Object value) {
        requireValue(value);
        predicates.add(new Predicate(quotedColumn(column) + " > ?", List.of(value)));
        return this;
    }

    public QueryBuilder whereLt(String column, Object value) {
        requireValue(value);
        predicates.add(new Predicate(quotedColumn(column) + " < ?", List.of(value)));
        return this;
    }

    public QueryBuilder whereLike(String column, String pattern) {
        Objects.requireNonNull(pattern, "pattern");
        predicates.add(new Predicate(quotedColumn(column) + " LIKE ?", List.of(pattern)));
        return this;
    }

    public QueryBuilder whereIn(String column, List<?> values) {
        Objects.requireNonNull(values, "values");
        if (values.size() > MAX_IN_VALUES) {
            throw new IllegalArgumentException("whereIn accepts at most " + MAX_IN_VALUES + " values");
        }
        String quoted = quotedColumn(column);
        if (values.isEmpty()) {
            predicates.add(new Predicate("1 = 0", List.of()));
            return this;
        }
        StringBuilder sql = new StringBuilder();
        sql.append(quoted).append(" IN (");
        List<Object> parameters = new ArrayList<>(values.size());
        for (int i = 0; i < values.size(); i++) {
            Object value = values.get(i);
            if (value == null) {
                throw new IllegalArgumentException("whereIn rejects null");
            }
            if (i > 0) {
                sql.append(", ");
            }
            sql.append('?');
            parameters.add(value);
        }
        sql.append(')');
        predicates.add(new Predicate(sql.toString(), List.copyOf(parameters)));
        return this;
    }

    public QueryBuilder orderBy(String column) {
        return orderBy(column, SortDirection.ASC);
    }

    public QueryBuilder orderBy(String column, SortDirection direction) {
        Objects.requireNonNull(direction, "direction");
        orders.add(new Order(quotedColumn(column), direction));
        return this;
    }

    public QueryBuilder limit(int rowLimit) {
        if (rowLimit < 0) {
            throw new IllegalArgumentException("limit");
        }
        this.limit = Integer.valueOf(rowLimit);
        return this;
    }

    public QueryBuilder offset(int rowOffset) {
        if (rowOffset < 0) {
            throw new IllegalArgumentException("offset");
        }
        this.offset = Integer.valueOf(rowOffset);
        return this;
    }

    public BoundQuery build() {
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT ");
        appendSelectList(sql);
        sql.append(" FROM ").append(Identifiers.quote(metadata.tableName()));
        List<Object> parameters = new ArrayList<>();
        appendWhere(sql, parameters);
        appendOrder(sql);
        if (limit != null) {
            sql.append(" LIMIT ?");
            parameters.add(limit);
        }
        if (offset != null) {
            if (limit == null) {
                sql.append(" OFFSET ? ROWS");
            } else {
                sql.append(" OFFSET ?");
            }
            parameters.add(offset);
        }
        return new BoundQuery(sql.toString(), parameters);
    }

    public BoundQuery buildCount() {
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT COUNT(*) FROM ").append(Identifiers.quote(metadata.tableName()));
        List<Object> parameters = new ArrayList<>();
        appendWhere(sql, parameters);
        return new BoundQuery(sql.toString(), parameters);
    }

    private void appendSelectList(StringBuilder sql) {
        List<ColumnBinding> columns = metadata.columns();
        for (int i = 0; i < columns.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            sql.append(Identifiers.quote(columns.get(i).columnName()));
        }
    }

    private void appendWhere(StringBuilder sql, List<Object> parameters) {
        if (predicates.isEmpty()) {
            return;
        }
        sql.append(" WHERE ");
        for (int i = 0; i < predicates.size(); i++) {
            if (i > 0) {
                sql.append(" AND ");
            }
            Predicate predicate = predicates.get(i);
            sql.append('(').append(predicate.sql()).append(')');
            parameters.addAll(predicate.parameters());
        }
    }

    private void appendOrder(StringBuilder sql) {
        if (orders.isEmpty()) {
            return;
        }
        sql.append(" ORDER BY ");
        for (int i = 0; i < orders.size(); i++) {
            if (i > 0) {
                sql.append(", ");
            }
            Order order = orders.get(i);
            sql.append(order.quotedColumn()).append(' ').append(order.direction().name());
        }
    }

    private String quotedColumn(String column) {
        Objects.requireNonNull(column, "column");
        return Identifiers.quote(metadata.requireColumn(column).columnName());
    }

    private static void requireValue(Object value) {
        if (value == null) {
            throw new IllegalArgumentException("value");
        }
    }

    private record Predicate(String sql, List<Object> parameters) {

        private Predicate {
            parameters = List.copyOf(parameters);
        }
    }

    private record Order(String quotedColumn, SortDirection direction) {}
}
