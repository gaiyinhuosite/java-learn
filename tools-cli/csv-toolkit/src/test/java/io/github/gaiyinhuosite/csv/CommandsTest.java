package io.github.gaiyinhuosite.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CommandsTest {

    private static final String PEOPLE = """
            name,dept,age,salary,city
            Ada,eng,36,120,London
            Lin,eng,29,90,Shanghai
            Bo,sales,41,80,London
            Cy,sales,33,70,Paris
            Dee,eng,36,110,Paris
            """;

    @Test
    void selectKeepsRequestedOrder() {
        Table table = Commands.select(Table.parse(PEOPLE), List.of("city", "name"));
        assertEquals(List.of("city", "name"), table.headers());
        assertEquals(List.of("London", "Ada"), table.rows().get(0));
    }

    @Test
    void whereSupportsNumericCompareAndLogic() {
        Table older = Commands.where(Table.parse(PEOPLE), "age >= 36 AND city = London");
        assertEquals(2, older.rows().size());
        assertEquals("Ada", older.rows().get(0).get(0));
        assertEquals("Bo", older.rows().get(1).get(0));

        Table either = Commands.where(Table.parse(PEOPLE), "dept = sales OR name = Lin");
        assertEquals(3, either.rows().size());
    }

    @Test
    void whereParenthesesAndQuotedValues() {
        Table table = Commands.where(Table.parse(PEOPLE), "(city = \"Paris\" OR city = Shanghai) AND age < 36");
        assertEquals(2, table.rows().size());
        assertEquals("Lin", table.rows().get(0).get(0));
        assertEquals("Cy", table.rows().get(1).get(0));
    }

    @Test
    void sortNumericAndDescending() {
        Table asc = Commands.sort(Table.parse(PEOPLE), List.of("age", "name"), true, false);
        assertEquals("Lin", asc.rows().get(0).get(0));
        assertEquals("Cy", asc.rows().get(1).get(0));
        assertEquals("Ada", asc.rows().get(2).get(0));
        assertEquals("Dee", asc.rows().get(3).get(0));

        Table desc = Commands.sort(Table.parse(PEOPLE), List.of("salary"), true, true);
        assertEquals("Ada", desc.rows().get(0).get(0));
        assertEquals("Cy", desc.rows().get(4).get(0));
    }

    @Test
    void groupByAggregates() {
        Table grouped = Commands.group(
                Table.parse(PEOPLE),
                List.of("dept"),
                true,
                List.of("salary"),
                List.of("salary"),
                List.of("age"),
                List.of("age"));
        assertEquals(List.of("dept", "count", "sum_salary", "avg_salary", "min_age", "max_age"), grouped.headers());
        assertEquals(List.of("eng", "3", "320", "106.66666667", "29", "36"), grouped.rows().get(0));
        assertEquals(List.of("sales", "2", "150", "75", "33", "41"), grouped.rows().get(1));
    }

    @Test
    void unknownColumnAndBadFilterFail() {
        CsvException column = assertThrows(
                CsvException.class, () -> Commands.select(Table.parse(PEOPLE), List.of("missing")));
        assertTrue(column.getMessage().contains("unknown column"));

        assertThrows(CsvException.class, () -> Commands.where(Table.parse(PEOPLE), "age >"));
    }

    @Test
    void alignedTablePadsColumns() {
        Table table = Commands.select(Table.parse(PEOPLE), List.of("name", "age"));
        String text = TableFormat.aligned(table);
        assertTrue(text.startsWith("name  age\n"));
        assertTrue(text.contains("----  ---\n"));
        assertTrue(text.contains("Ada   36\n"));
    }
}
