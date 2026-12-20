package io.github.gaiyinhuosite.csv;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CsvParserTest {

    @Test
    void parsesPlainRowsAndLfOrCrlf() {
        List<List<String>> lf = new CsvParser("a,b\n1,2\n").parse();
        assertEquals(List.of(List.of("a", "b"), List.of("1", "2")), lf);
        List<List<String>> crlf = new CsvParser("a,b\r\n1,2\r\n").parse();
        assertEquals(lf, crlf);
    }

    @Test
    void quotedCommaQuoteAndNewline() {
        String text = "name,note\r\n\"Ada, L\",\"said \"\"hi\"\"\"\r\n\"Bo\",\"line1\nline2\"\r\n";
        List<List<String>> records = new CsvParser(text).parse();
        assertEquals("Ada, L", records.get(1).get(0));
        assertEquals("said \"hi\"", records.get(1).get(1));
        assertEquals("line1\nline2", records.get(2).get(1));
    }

    @Test
    void trailingCommaKeepsEmptyField() {
        List<List<String>> records = new CsvParser("a,b,\n1,2,").parse();
        assertEquals(List.of("a", "b", ""), records.get(0));
        assertEquals(List.of("1", "2", ""), records.get(1));
    }

    @Test
    void lastRecordWithoutNewline() {
        List<List<String>> records = new CsvParser("a,b\n1,2").parse();
        assertEquals(2, records.size());
        assertEquals("2", records.get(1).get(1));
    }

    @Test
    void emptyInputIsEmpty() {
        assertTrue(new CsvParser("").parse().isEmpty());
    }

    @Test
    void writerQuotesOnlyWhenNeededAndRoundTrips() {
        List<List<String>> records = List.of(
                List.of("name", "note"),
                List.of("Ada, L", "said \"hi\""),
                List.of("Bo", "plain"));
        String csv = CsvWriter.write(records);
        assertEquals("name,note\r\n\"Ada, L\",\"said \"\"hi\"\"\"\r\nBo,plain\r\n", csv);
        assertEquals(records, new CsvParser(csv).parse());
    }

    @Test
    void unclosedQuoteAndBareQuoteAreErrors() {
        CsvException unclosed = assertThrows(CsvException.class, () -> new CsvParser("\"abc").parse());
        assertTrue(unclosed.getMessage().contains("unclosed"));

        CsvException bare = assertThrows(CsvException.class, () -> new CsvParser("ab\"c,d").parse());
        assertTrue(bare.getMessage().contains("quote"));
        assertTrue(bare.line() >= 1);
    }

    @Test
    void tableRejectsDuplicateAndMismatchedRows() {
        CsvException dup = assertThrows(CsvException.class, () -> Table.parse("a,a\n1,2\n"));
        assertTrue(dup.getMessage().contains("duplicate"));

        CsvException width = assertThrows(CsvException.class, () -> Table.parse("a,b\n1\n"));
        assertTrue(width.getMessage().contains("fields"));
    }
}
