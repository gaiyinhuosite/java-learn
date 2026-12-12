package io.github.gaiyinhuosite.orm;

import java.util.List;
import java.util.Objects;

/**
 * A SQL string whose only dynamic values are {@code parameters}, in order, one per {@code ?}.
 * Identifiers in {@code sql} were already checked and quoted.
 */
public record BoundQuery(String sql, List<Object> parameters) {

    public BoundQuery {
        Objects.requireNonNull(sql, "sql");
        Objects.requireNonNull(parameters, "parameters");
        parameters = List.copyOf(parameters);
    }
}
