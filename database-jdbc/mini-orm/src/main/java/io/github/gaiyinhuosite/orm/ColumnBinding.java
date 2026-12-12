package io.github.gaiyinhuosite.orm;

import java.lang.reflect.Field;

/** One persisted field. The reflection handle stays inside the package. */
public final class ColumnBinding {

    private final Field field;
    private final String columnName;
    private final boolean nullable;
    private final boolean unique;
    private final boolean id;
    private final boolean autoIncrement;

    ColumnBinding(
            Field field,
            String columnName,
            boolean nullable,
            boolean unique,
            boolean id,
            boolean autoIncrement) {
        this.field = field;
        this.columnName = columnName;
        this.nullable = nullable;
        this.unique = unique;
        this.id = id;
        this.autoIncrement = autoIncrement;
        field.setAccessible(true);
    }

    public String columnName() {
        return columnName;
    }

    public String fieldName() {
        return field.getName();
    }

    public Class<?> javaType() {
        return field.getType();
    }

    public boolean nullable() {
        return nullable;
    }

    public boolean unique() {
        return unique;
    }

    public boolean id() {
        return id;
    }

    public boolean autoIncrement() {
        return autoIncrement;
    }

    Object read(Object entity) {
        try {
            return field.get(entity);
        } catch (IllegalAccessException failure) {
            throw new OrmException("cannot read " + field.getName(), failure);
        }
    }

    void write(Object entity, Object value) {
        try {
            field.set(entity, value);
        } catch (IllegalAccessException failure) {
            throw new OrmException("cannot write " + field.getName(), failure);
        }
    }
}
