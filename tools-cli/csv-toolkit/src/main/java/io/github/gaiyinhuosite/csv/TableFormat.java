package io.github.gaiyinhuosite.csv;

import java.util.ArrayList;
import java.util.List;

public final class TableFormat {

    private TableFormat() {
    }

    public static String csv(Table table) {
        return CsvWriter.write(table.toRecords());
    }

    public static String aligned(Table table) {
        List<List<String>> records = table.toRecords();
        int cols = table.headers().size();
        int[] widths = new int[cols];
        for (List<String> record : records) {
            for (int i = 0; i < cols; i++) {
                widths[i] = Math.max(widths[i], record.get(i).length());
            }
        }
        StringBuilder out = new StringBuilder();
        writeAligned(out, records.get(0), widths);
        List<String> rule = new ArrayList<>();
        for (int width : widths) {
            rule.add("-".repeat(Math.max(width, 1)));
        }
        writeAligned(out, rule, widths);
        for (int r = 1; r < records.size(); r++) {
            writeAligned(out, records.get(r), widths);
        }
        return out.toString();
    }

    private static void writeAligned(StringBuilder out, List<String> record, int[] widths) {
        for (int i = 0; i < record.size(); i++) {
            if (i > 0) {
                out.append("  ");
            }
            String cell = record.get(i);
            out.append(cell);
            if (i < record.size() - 1) {
                out.append(" ".repeat(widths[i] - cell.length()));
            }
        }
        out.append('\n');
    }
}
