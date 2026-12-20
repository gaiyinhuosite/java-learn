package io.github.gaiyinhuosite.csv;

import java.util.ArrayList;
import java.util.List;

/**
 * RFC 4180 reader. Records may end with CRLF or LF. Quoted fields may contain
 * commas, quotes doubled as {@code ""}, and line breaks.
 */
public final class CsvParser {

    private final String text;
    private int index;
    private int line = 1;
    private int column = 1;

    public CsvParser(String text) {
        this.text = text == null ? "" : text;
    }

    public List<List<String>> parse() {
        List<List<String>> records = new ArrayList<>();
        if (text.isEmpty()) {
            return records;
        }
        while (index <= text.length()) {
            if (index == text.length()) {
                break;
            }
            records.add(parseRecord());
            if (index == text.length()) {
                break;
            }
        }
        return records;
    }

    private List<String> parseRecord() {
        List<String> fields = new ArrayList<>();
        while (true) {
            fields.add(parseField());
            if (index >= text.length()) {
                return fields;
            }
            char c = text.charAt(index);
            if (c == ',') {
                advance();
                if (index >= text.length()) {
                    fields.add("");
                    return fields;
                }
                continue;
            }
            if (c == '\n') {
                advance();
                return fields;
            }
            if (c == '\r') {
                advance();
                if (index < text.length() && text.charAt(index) == '\n') {
                    advance();
                }
                return fields;
            }
            throw error("expected comma or end of record");
        }
    }

    private String parseField() {
        if (index < text.length() && text.charAt(index) == '"') {
            return parseQuoted();
        }
        StringBuilder field = new StringBuilder();
        while (index < text.length()) {
            char c = text.charAt(index);
            if (c == ',' || c == '\n' || c == '\r') {
                break;
            }
            if (c == '"') {
                throw error("quote must start a field or be doubled inside quotes");
            }
            field.append(c);
            advance();
        }
        return field.toString();
    }

    private String parseQuoted() {
        advance();
        StringBuilder field = new StringBuilder();
        while (index < text.length()) {
            char c = text.charAt(index);
            if (c == '"') {
                advance();
                if (index < text.length() && text.charAt(index) == '"') {
                    field.append('"');
                    advance();
                    continue;
                }
                return field.toString();
            }
            field.append(c);
            advance();
        }
        throw error("unclosed quoted field");
    }

    private void advance() {
        char c = text.charAt(index);
        index++;
        if (c == '\n') {
            line++;
            column = 1;
        } else if (c == '\r') {
            if (index < text.length() && text.charAt(index) == '\n') {
                return;
            }
            line++;
            column = 1;
        } else {
            column++;
        }
    }

    private CsvException error(String message) {
        return new CsvException(message, line, column);
    }
}
