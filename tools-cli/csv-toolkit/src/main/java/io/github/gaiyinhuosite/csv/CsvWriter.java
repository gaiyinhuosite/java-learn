package io.github.gaiyinhuosite.csv;

import java.util.List;

/** RFC 4180 writer. Fields that contain comma, quote, CR, or LF are quoted. */
public final class CsvWriter {

    private CsvWriter() {
    }

    public static String write(List<List<String>> records) {
        StringBuilder out = new StringBuilder();
        for (List<String> record : records) {
            writeRecord(out, record);
        }
        return out.toString();
    }

    public static void writeRecord(StringBuilder out, List<String> record) {
        for (int i = 0; i < record.size(); i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(escape(record.get(i)));
        }
        out.append("\r\n");
    }

    public static String escape(String field) {
        String value = field == null ? "" : field;
        boolean quote = false;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == ',' || c == '"' || c == '\n' || c == '\r') {
                quote = true;
                break;
            }
        }
        if (!quote) {
            return value;
        }
        StringBuilder escaped = new StringBuilder();
        escaped.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c == '"') {
                escaped.append('"');
            }
            escaped.append(c);
        }
        escaped.append('"');
        return escaped.toString();
    }
}
