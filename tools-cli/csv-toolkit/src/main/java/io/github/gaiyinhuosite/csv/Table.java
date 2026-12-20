package io.github.gaiyinhuosite.csv;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Table {

    private final List<String> headers;
    private final List<List<String>> rows;

    public Table(List<String> headers, List<List<String>> rows) {
        this.headers = List.copyOf(headers);
        List<List<String>> copy = new ArrayList<>();
        for (List<String> row : rows) {
            if (row.size() != headers.size()) {
                throw new CsvException("row has " + row.size() + " fields, header has " + headers.size());
            }
            copy.add(List.copyOf(row));
        }
        this.rows = List.copyOf(copy);
    }

    public static Table parse(String text) {
        List<List<String>> records = new CsvParser(text).parse();
        if (records.isEmpty()) {
            throw new CsvException("CSV has no header row");
        }
        List<String> headers = records.get(0);
        if (headers.isEmpty()) {
            throw new CsvException("CSV header is empty");
        }
        Map<String, Integer> seen = new LinkedHashMap<>();
        for (int i = 0; i < headers.size(); i++) {
            String name = headers.get(i);
            if (name.isEmpty()) {
                throw new CsvException("header column " + (i + 1) + " is empty");
            }
            if (seen.put(name, i) != null) {
                throw new CsvException("duplicate header: " + name);
            }
        }
        return new Table(headers, records.subList(1, records.size()));
    }

    public List<String> headers() {
        return headers;
    }

    public List<List<String>> rows() {
        return rows;
    }

    public int columnIndex(String name) {
        int index = headers.indexOf(name);
        if (index < 0) {
            throw new CsvException("unknown column: " + name);
        }
        return index;
    }

    public String cell(List<String> row, String column) {
        return row.get(columnIndex(column));
    }

    public List<List<String>> toRecords() {
        List<List<String>> records = new ArrayList<>();
        records.add(headers);
        records.addAll(rows);
        return records;
    }
}
