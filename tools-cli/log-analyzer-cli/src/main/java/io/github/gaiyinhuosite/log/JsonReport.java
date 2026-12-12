package io.github.gaiyinhuosite.log;

import java.util.Map;

/** Pretty-printed JSON report. Object keys stay in a fixed order. */
public final class JsonReport {

    private JsonReport() {}

    public static String format(Report report) {
        StringBuilder out = new StringBuilder();
        out.append("{\n");
        field(out, 1, "requests", Long.toString(report.requests()), true);
        field(out, 1, "filtered", Long.toString(report.filtered()), true);
        field(out, 1, "badLines", Long.toString(report.badLines()), true);
        field(out, 1, "errors", Long.toString(report.errors()), true);
        field(out, 1, "errorRate", Formats.fixed(report.errorRate(), 6), true);
        field(out, 1, "from", instant(report.from()), true);
        field(out, 1, "to", instant(report.to()), true);
        field(out, 1, "qps", nullableNumber(report.qps(), 6), true);
        out.append("  \"latencyMs\": {\n");
        field(out, 2, "p50", nullableLong(report.p50()), true);
        field(out, 2, "p95", nullableLong(report.p95()), true);
        field(out, 2, "p99", nullableLong(report.p99()), false);
        out.append("  },\n");
        out.append("  \"status\": {\n");
        writeStatus(out, report);
        out.append("  },\n");
        writeEndpoints(out, "endpoints", report.endpoints(), true);
        writeEndpoints(out, "slowest", report.slowest(), false);
        out.append("}\n");
        return out.toString();
    }

    private static void writeStatus(StringBuilder out, Report report) {
        int index = 0;
        int size = report.status().size();
        for (Map.Entry<Integer, Long> entry : report.status().entrySet()) {
            index++;
            field(out, 2, Integer.toString(entry.getKey()), Long.toString(entry.getValue()), index < size);
        }
    }

    private static void writeEndpoints(StringBuilder out, String name, java.util.List<Report.Endpoint> rows, boolean comma) {
        out.append("  \"").append(name).append("\": [\n");
        for (int i = 0; i < rows.size(); i++) {
            Report.Endpoint endpoint = rows.get(i);
            out.append("    {\n");
            field(out, 3, "method", quote(endpoint.method()), true);
            field(out, 3, "path", quote(endpoint.path()), true);
            field(out, 3, "count", Long.toString(endpoint.count()), true);
            field(out, 3, "avgMs", Formats.fixed(endpoint.avgMs(), 3), true);
            field(out, 3, "qps", nullableNumber(endpoint.qps(), 6), true);
            field(out, 3, "p50", Long.toString(endpoint.p50()), true);
            field(out, 3, "p95", Long.toString(endpoint.p95()), true);
            field(out, 3, "p99", Long.toString(endpoint.p99()), false);
            out.append("    }");
            if (i + 1 < rows.size()) {
                out.append(',');
            }
            out.append('\n');
        }
        out.append("  ]");
        if (comma) {
            out.append(',');
        }
        out.append('\n');
    }

    private static void field(StringBuilder out, int indent, String name, String rawJson, boolean comma) {
        out.append("  ".repeat(indent));
        out.append('"').append(name).append("\": ").append(rawJson);
        if (comma) {
            out.append(',');
        }
        out.append('\n');
    }

    private static String instant(java.time.Instant value) {
        return value == null ? "null" : quote(Timestamps.format(value));
    }

    private static String nullableLong(Long value) {
        return value == null ? "null" : Long.toString(value);
    }

    private static String nullableNumber(Double value, int digits) {
        return value == null ? "null" : Formats.fixed(value, digits);
    }

    private static String quote(String value) {
        return "\"" + Json.escape(value) + "\"";
    }
}
