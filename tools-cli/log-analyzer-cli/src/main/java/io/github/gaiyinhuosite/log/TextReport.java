package io.github.gaiyinhuosite.log;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Aligned plain-text report. Numeric columns are right-aligned. Lines end with {@code \n}. */
public final class TextReport {

    private TextReport() {}

    public static String format(Report report) {
        StringBuilder out = new StringBuilder();
        stat(out, "requests", Long.toString(report.requests()));
        stat(out, "filtered", Long.toString(report.filtered()));
        stat(out, "bad_lines", Long.toString(report.badLines()));
        stat(out, "errors", Long.toString(report.errors()));
        stat(out, "error_rate", Formats.fixed(report.errorRate() * 100d, 2) + "%");
        stat(out, "from", instant(report.from()));
        stat(out, "to", instant(report.to()));
        stat(out, "qps", report.qps() == null ? "-" : Formats.fixed(report.qps(), 6));
        out.append('\n');
        out.append("latency_ms\n");
        stat(out, "p50", percentile(report.p50()));
        stat(out, "p95", percentile(report.p95()));
        stat(out, "p99", percentile(report.p99()));
        out.append('\n');
        out.append("status\n");
        for (Map.Entry<Integer, Long> entry : report.status().entrySet()) {
            stat(out, Integer.toString(entry.getKey()), Long.toString(entry.getValue()));
        }
        out.append('\n');
        out.append("endpoints\n");
        for (String line : table(report.endpoints())) {
            out.append(line).append('\n');
        }
        out.append('\n');
        out.append("slowest\n");
        for (String line : table(report.slowest())) {
            out.append(line).append('\n');
        }
        return out.toString();
    }

    private static void stat(StringBuilder out, String key, String value) {
        out.append(String.format(Locale.ROOT, "%-12s%s\n", key, value));
    }

    private static String instant(java.time.Instant value) {
        return value == null ? "-" : Timestamps.format(value);
    }

    private static String percentile(Long value) {
        return value == null ? "-" : Long.toString(value);
    }

    private static List<String> table(List<Report.Endpoint> rows) {
        List<String[]> body = new ArrayList<>();
        body.add(new String[] {"method", "path", "count", "avg_ms", "qps", "p50", "p95", "p99"});
        for (Report.Endpoint endpoint : rows) {
            body.add(new String[] {
                endpoint.method(),
                endpoint.path(),
                Long.toString(endpoint.count()),
                Formats.fixed(endpoint.avgMs(), 3),
                endpoint.qps() == null ? "-" : Formats.fixed(endpoint.qps(), 6),
                Long.toString(endpoint.p50()),
                Long.toString(endpoint.p95()),
                Long.toString(endpoint.p99())
            });
        }
        return align(body, new boolean[] {false, false, true, true, true, true, true, true});
    }

    private static List<String> align(List<String[]> rows, boolean[] right) {
        int columns = rows.get(0).length;
        int[] width = new int[columns];
        for (String[] row : rows) {
            for (int column = 0; column < columns; column++) {
                width[column] = Math.max(width[column], row[column].length());
            }
        }
        List<String> lines = new ArrayList<>(rows.size());
        for (String[] row : rows) {
            StringBuilder line = new StringBuilder();
            for (int column = 0; column < columns; column++) {
                if (column > 0) {
                    line.append("  ");
                }
                line.append(pad(row[column], width[column], right[column]));
            }
            lines.add(line.toString());
        }
        return lines;
    }

    private static String pad(String text, int width, boolean right) {
        int extra = width - text.length();
        if (extra <= 0) {
            return text;
        }
        String spaces = " ".repeat(extra);
        return right ? spaces + text : text + spaces;
    }
}
