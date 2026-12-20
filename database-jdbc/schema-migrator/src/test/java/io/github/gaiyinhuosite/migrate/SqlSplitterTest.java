package io.github.gaiyinhuosite.migrate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import org.junit.jupiter.api.Test;

class SqlSplitterTest {

    @Test
    void splitsOnSemicolonsOutsideQuotesAndComments() {
        String script = """
                -- header; not a split
                INSERT INTO t VALUES ('a;b', 'it''s');
                /* block; comment */
                INSERT INTO t VALUES ("c;d");
                """;
        List<String> statements = SqlSplitter.split(script);
        assertEquals(2, statements.size());
        assertEquals("INSERT INTO t VALUES ('a;b', 'it''s')", statements.get(0));
        assertEquals("INSERT INTO t VALUES (\"c;d\")", statements.get(1));
    }

    @Test
    void ignoresTrailingEmptyStatement() {
        assertEquals(List.of("SELECT 1"), SqlSplitter.split("SELECT 1;  \n"));
    }

    @Test
    void rejectsUnclosedQuote() {
        assertThrows(MigrationException.class, () -> SqlSplitter.split("INSERT INTO t VALUES ('oops);"));
    }
}
