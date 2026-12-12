package io.github.gaiyinhuosite.orm;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Converts a {@link ResultSet} row into field values and binds Java values as JDBC parameters.
 * Nulls use the column's JDBC type. Enums are stored as {@link Enum#name()}.
 */
public final class EntityMapper {

    public EntityMapper() {}

    public void bind(PreparedStatement statement, int index, Object value, Class<?> javaType) throws SQLException {
        if (value == null) {
            statement.setNull(index, jdbcType(javaType));
            return;
        }
        if (value instanceof String text) {
            statement.setString(index, text);
            return;
        }
        if (value instanceof Integer number) {
            statement.setInt(index, number.intValue());
            return;
        }
        if (value instanceof Long number) {
            statement.setLong(index, number.longValue());
            return;
        }
        if (value instanceof Boolean flag) {
            statement.setBoolean(index, flag.booleanValue());
            return;
        }
        if (value instanceof Double number) {
            statement.setDouble(index, number.doubleValue());
            return;
        }
        if (value instanceof BigDecimal number) {
            statement.setBigDecimal(index, number);
            return;
        }
        if (value instanceof LocalDate date) {
            statement.setObject(index, date);
            return;
        }
        if (value instanceof LocalDateTime dateTime) {
            statement.setObject(index, dateTime);
            return;
        }
        if (value instanceof Instant instant) {
            statement.setTimestamp(index, Timestamp.from(instant));
            return;
        }
        if (value instanceof UUID uuid) {
            statement.setObject(index, uuid);
            return;
        }
        if (value instanceof Enum<?> enumerated) {
            statement.setString(index, enumerated.name());
            return;
        }
        throw new OrmException("unsupported parameter type " + value.getClass().getName());
    }

    public Object read(ResultSet resultSet, ColumnBinding column) throws SQLException {
        String label = column.columnName();
        Class<?> javaType = column.javaType();
        Object raw = readRaw(resultSet, label, javaType);
        return coerce(raw, javaType);
    }

    public Object coerce(Object raw, Class<?> javaType) {
        if (raw == null) {
            if (javaType.isPrimitive()) {
                throw new OrmException("null value for primitive column " + javaType.getName());
            }
            return null;
        }
        if (javaType.isInstance(raw) || box(javaType).isInstance(raw)) {
            return raw;
        }
        if (javaType.isEnum()) {
            if (raw instanceof String name) {
                return enumConstant(javaType, name);
            }
            throw new OrmException("cannot map " + raw.getClass().getName() + " to " + javaType.getName());
        }
        Class<?> boxed = box(javaType);
        if (raw instanceof Number number) {
            if (boxed == Long.class) {
                return Long.valueOf(number.longValue());
            }
            if (boxed == Integer.class) {
                return Integer.valueOf(number.intValue());
            }
            if (boxed == Double.class) {
                return Double.valueOf(number.doubleValue());
            }
        }
        if (javaType == Instant.class && raw instanceof Timestamp timestamp) {
            return timestamp.toInstant();
        }
        if (javaType == LocalDateTime.class && raw instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        if (javaType == LocalDate.class && raw instanceof java.sql.Date date) {
            return date.toLocalDate();
        }
        if (javaType == UUID.class && raw instanceof String text) {
            return UUID.fromString(text);
        }
        throw new OrmException("cannot map " + raw.getClass().getName() + " to " + javaType.getName());
    }

    private Object readRaw(ResultSet resultSet, String label, Class<?> javaType) throws SQLException {
        if (javaType == String.class) {
            return resultSet.getString(label);
        }
        if (javaType == Long.class || javaType == long.class) {
            long value = resultSet.getLong(label);
            return resultSet.wasNull() ? null : Long.valueOf(value);
        }
        if (javaType == Integer.class || javaType == int.class) {
            int value = resultSet.getInt(label);
            return resultSet.wasNull() ? null : Integer.valueOf(value);
        }
        if (javaType == Boolean.class || javaType == boolean.class) {
            boolean value = resultSet.getBoolean(label);
            return resultSet.wasNull() ? null : Boolean.valueOf(value);
        }
        if (javaType == Double.class || javaType == double.class) {
            double value = resultSet.getDouble(label);
            return resultSet.wasNull() ? null : Double.valueOf(value);
        }
        if (javaType == BigDecimal.class) {
            return resultSet.getBigDecimal(label);
        }
        if (javaType == LocalDate.class) {
            return resultSet.getObject(label, LocalDate.class);
        }
        if (javaType == LocalDateTime.class) {
            return resultSet.getObject(label, LocalDateTime.class);
        }
        if (javaType == Instant.class) {
            Timestamp timestamp = resultSet.getTimestamp(label);
            return timestamp == null ? null : timestamp.toInstant();
        }
        if (javaType == UUID.class) {
            return resultSet.getObject(label, UUID.class);
        }
        if (javaType.isEnum()) {
            String name = resultSet.getString(label);
            if (name == null) {
                return null;
            }
            return enumConstant(javaType, name);
        }
        throw new OrmException("unsupported column type " + javaType.getName());
    }

    private static Object enumConstant(Class<?> javaType, String name) {
        Object[] constants = javaType.getEnumConstants();
        if (constants != null) {
            for (Object constant : constants) {
                if (constant instanceof Enum<?> enumerated && enumerated.name().equals(name)) {
                    return constant;
                }
            }
        }
        throw new OrmException("unknown value " + name + " for " + javaType.getName());
    }

    private static int jdbcType(Class<?> javaType) {
        if (javaType == String.class || javaType.isEnum()) {
            return Types.VARCHAR;
        }
        if (javaType == Long.class || javaType == long.class) {
            return Types.BIGINT;
        }
        if (javaType == Integer.class || javaType == int.class) {
            return Types.INTEGER;
        }
        if (javaType == Boolean.class || javaType == boolean.class) {
            return Types.BOOLEAN;
        }
        if (javaType == Double.class || javaType == double.class) {
            return Types.DOUBLE;
        }
        if (javaType == BigDecimal.class) {
            return Types.DECIMAL;
        }
        if (javaType == LocalDate.class) {
            return Types.DATE;
        }
        if (javaType == LocalDateTime.class || javaType == Instant.class) {
            return Types.TIMESTAMP;
        }
        if (javaType == UUID.class) {
            return Types.OTHER;
        }
        throw new OrmException("unsupported type " + javaType.getName());
    }

    private static Class<?> box(Class<?> javaType) {
        if (javaType == int.class) {
            return Integer.class;
        }
        if (javaType == long.class) {
            return Long.class;
        }
        if (javaType == boolean.class) {
            return Boolean.class;
        }
        if (javaType == double.class) {
            return Double.class;
        }
        return javaType;
    }
}
