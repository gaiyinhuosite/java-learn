package io.github.gaiyinhuosite.orm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

class QueryBuilderTest {

    @Test
    void buildsParameterizedSqlAndKeepsValuesOutOfTheText() {
        String payload = "a' OR '1'='1; DROP TABLE items";
        BoundQuery query = QueryBuilder.select(Item.class)
                .whereGt("stock", Integer.valueOf(5))
                .whereLike("title", "%a")
                .whereEq("title", payload)
                .orderBy("title", SortDirection.DESC)
                .orderBy("stock")
                .limit(10)
                .offset(2)
                .build();
        assertEquals(
                "SELECT \"id\", \"title\", \"stock\" FROM \"items\""
                        + " WHERE (\"stock\" > ?) AND (\"title\" LIKE ?) AND (\"title\" = ?)"
                        + " ORDER BY \"title\" DESC, \"stock\" ASC LIMIT ? OFFSET ?",
                query.sql());
        assertEquals(List.of(Integer.valueOf(5), "%a", payload, Integer.valueOf(10), Integer.valueOf(2)), query.parameters());
        assertFalse(query.sql().contains(payload));
        assertFalse(query.sql().contains("DROP"));
    }

    @Test
    void countDropsOrderLimitAndOffset() {
        QueryBuilder query = QueryBuilder.select(Item.class)
                .whereGt("stock", Integer.valueOf(5))
                .orderBy("title", SortDirection.DESC)
                .limit(1)
                .offset(4);
        BoundQuery count = query.buildCount();
        assertEquals("SELECT COUNT(*) FROM \"items\" WHERE (\"stock\" > ?)", count.sql());
        assertEquals(List.of(Integer.valueOf(5)), count.parameters());
    }

    @Test
    void whereInQuotesTheColumnAndBindsEveryValue() {
        BoundQuery query = QueryBuilder.select(Item.class)
                .whereIn("title", List.of("Dune", "Foundation"))
                .build();
        assertEquals(
                "SELECT \"id\", \"title\", \"stock\" FROM \"items\" WHERE (\"title\" IN (?, ?))", query.sql());
        assertEquals(List.of("Dune", "Foundation"), query.parameters());
    }

    @Test
    void emptyWhereInMatchesNothingAndNullEqualityUsesIsNull() {
        BoundQuery empty = QueryBuilder.select(Item.class).whereIn("title", List.of()).build();
        assertEquals("SELECT \"id\", \"title\", \"stock\" FROM \"items\" WHERE (1 = 0)", empty.sql());
        assertTrue(empty.parameters().isEmpty());
        assertFalse(empty.sql().contains("IN ("));

        BoundQuery absent = QueryBuilder.select(Item.class).whereEq("title", null).build();
        assertEquals("SELECT \"id\", \"title\", \"stock\" FROM \"items\" WHERE (\"title\" IS NULL)", absent.sql());
        assertTrue(absent.parameters().isEmpty());
    }

    @Test
    void offsetWithoutLimitUsesTheStandardClause() {
        BoundQuery query = QueryBuilder.select(Item.class).offset(4).build();
        assertEquals("SELECT \"id\", \"title\", \"stock\" FROM \"items\" OFFSET ? ROWS", query.sql());
        assertEquals(List.of(Integer.valueOf(4)), query.parameters());
    }

    @Test
    void fieldNamesResolveToQuotedColumnNames() {
        BoundQuery query = QueryBuilder.select(Item.class).whereEq("stock", Integer.valueOf(1)).build();
        assertTrue(query.sql().contains("\"stock\" = ?"));
    }

    @Test
    void identifiersAndBoundsAreRejectedBeforeSqlRuns() {
        IllegalArgumentException injected = assertThrows(
                IllegalArgumentException.class,
                () -> QueryBuilder.select(Item.class).whereEq("title; drop table items", "x"));
        assertTrue(injected.getMessage().contains("illegal identifier"));
        assertThrows(IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).orderBy("stock desc"));
        assertThrows(IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).whereEq("missing", "x"));
        assertThrows(IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).whereGt("stock", null));
        assertThrows(IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).whereLt("stock", null));
        assertThrows(NullPointerException.class, () -> QueryBuilder.select(Item.class).whereLike("title", null));
        assertThrows(NullPointerException.class, () -> QueryBuilder.select(Item.class).whereIn("title", null));
        assertThrows(
                IllegalArgumentException.class,
                () -> QueryBuilder.select(Item.class).whereIn("title", Arrays.asList("ok", null)));
        assertThrows(IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).limit(-1));
        assertThrows(IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).offset(-1));
        assertThrows(NullPointerException.class, () -> QueryBuilder.select(Item.class).orderBy("title", null));

        List<String> tooMany = new ArrayList<>();
        for (int i = 0; i < QueryBuilder.MAX_IN_VALUES + 1; i++) {
            tooMany.add("v" + i);
        }
        IllegalArgumentException cap = assertThrows(
                IllegalArgumentException.class, () -> QueryBuilder.select(Item.class).whereIn("title", tooMany));
        assertTrue(cap.getMessage().contains("1000"));
    }

    @Table(name = "items")
    static final class Item {
        @Id
        @Column(name = "id", nullable = false)
        Long id;

        @Column(name = "title", nullable = false)
        String title;

        @Column(name = "stock", nullable = false)
        Integer stock;
    }
}
