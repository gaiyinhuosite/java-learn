package io.github.gaiyinhuosite.csv;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class Commands {

    private Commands() {
    }

    public static Table select(Table table, List<String> columns) {
        if (columns.isEmpty()) {
            throw new CsvException("select needs at least one column");
        }
        int[] indexes = new int[columns.size()];
        for (int i = 0; i < columns.size(); i++) {
            indexes[i] = table.columnIndex(columns.get(i));
        }
        List<List<String>> rows = new ArrayList<>();
        for (List<String> row : table.rows()) {
            List<String> next = new ArrayList<>();
            for (int index : indexes) {
                next.add(row.get(index));
            }
            rows.add(next);
        }
        return new Table(columns, rows);
    }

    public static Table where(Table table, String expression) {
        WhereFilter filter = WhereFilter.parse(expression);
        List<List<String>> rows = new ArrayList<>();
        for (List<String> row : table.rows()) {
            if (filter.test(table, row)) {
                rows.add(row);
            }
        }
        return new Table(table.headers(), rows);
    }

    public static Table sort(Table table, List<String> columns, boolean numeric, boolean descending) {
        if (columns.isEmpty()) {
            throw new CsvException("sort needs --by");
        }
        for (String column : columns) {
            table.columnIndex(column);
        }
        List<List<String>> rows = new ArrayList<>(table.rows());
        Comparator<List<String>> comparator = (left, right) -> {
            for (String column : columns) {
                int index = table.columnIndex(column);
                int cmp = numeric
                        ? compareNumeric(left.get(index), right.get(index))
                        : left.get(index).compareTo(right.get(index));
                if (cmp != 0) {
                    return descending ? -cmp : cmp;
                }
            }
            return 0;
        };
        rows.sort(comparator);
        return new Table(table.headers(), rows);
    }

    public static Table group(
            Table table,
            List<String> by,
            boolean count,
            List<String> sum,
            List<String> avg,
            List<String> min,
            List<String> max) {
        if (by.isEmpty()) {
            throw new CsvException("group needs --by");
        }
        if (!count && sum.isEmpty() && avg.isEmpty() && min.isEmpty() && max.isEmpty()) {
            throw new CsvException("group needs at least one aggregation");
        }
        for (String column : by) {
            table.columnIndex(column);
        }
        for (String column : concat(sum, avg, min, max)) {
            table.columnIndex(column);
        }
        Map<List<String>, List<List<String>>> groups = new LinkedHashMap<>();
        for (List<String> row : table.rows()) {
            List<String> key = new ArrayList<>();
            for (String column : by) {
                key.add(table.cell(row, column));
            }
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(row);
        }
        List<String> headers = new ArrayList<>(by);
        if (count) {
            headers.add("count");
        }
        addAggHeaders(headers, "sum", sum);
        addAggHeaders(headers, "avg", avg);
        addAggHeaders(headers, "min", min);
        addAggHeaders(headers, "max", max);
        List<List<String>> rows = new ArrayList<>();
        for (Map.Entry<List<String>, List<List<String>>> entry : groups.entrySet()) {
            List<String> out = new ArrayList<>(entry.getKey());
            List<List<String>> members = entry.getValue();
            if (count) {
                out.add(Integer.toString(members.size()));
            }
            for (String column : sum) {
                out.add(format(sum(table, members, column)));
            }
            for (String column : avg) {
                out.add(avg(table, members, column));
            }
            for (String column : min) {
                out.add(format(min(table, members, column)));
            }
            for (String column : max) {
                out.add(format(max(table, members, column)));
            }
            rows.add(out);
        }
        return new Table(headers, rows);
    }

    private static void addAggHeaders(List<String> headers, String prefix, List<String> columns) {
        for (String column : columns) {
            headers.add(prefix + "_" + column);
        }
    }

    private static List<String> concat(List<String> a, List<String> b, List<String> c, List<String> d) {
        List<String> all = new ArrayList<>();
        all.addAll(a);
        all.addAll(b);
        all.addAll(c);
        all.addAll(d);
        return all;
    }

    private static int compareNumeric(String left, String right) {
        BigDecimal a = WhereFilter.number(left);
        BigDecimal b = WhereFilter.number(right);
        if (a == null && b == null) {
            return left.compareTo(right);
        }
        if (a == null) {
            return 1;
        }
        if (b == null) {
            return -1;
        }
        return a.compareTo(b);
    }

    private static BigDecimal sum(Table table, List<List<String>> rows, String column) {
        BigDecimal total = BigDecimal.ZERO;
        for (List<String> row : rows) {
            total = total.add(requireNumber(table.cell(row, column), column));
        }
        return total;
    }

    private static String avg(Table table, List<List<String>> rows, String column) {
        if (rows.isEmpty()) {
            return "";
        }
        BigDecimal total = sum(table, rows, column);
        return format(total.divide(BigDecimal.valueOf(rows.size()), 8, RoundingMode.HALF_UP));
    }

    private static BigDecimal min(Table table, List<List<String>> rows, String column) {
        BigDecimal best = null;
        for (List<String> row : rows) {
            BigDecimal value = requireNumber(table.cell(row, column), column);
            if (best == null || value.compareTo(best) < 0) {
                best = value;
            }
        }
        return best == null ? BigDecimal.ZERO : best;
    }

    private static BigDecimal max(Table table, List<List<String>> rows, String column) {
        BigDecimal best = null;
        for (List<String> row : rows) {
            BigDecimal value = requireNumber(table.cell(row, column), column);
            if (best == null || value.compareTo(best) > 0) {
                best = value;
            }
        }
        return best == null ? BigDecimal.ZERO : best;
    }

    private static BigDecimal requireNumber(String text, String column) {
        BigDecimal number = WhereFilter.number(text);
        if (number == null) {
            throw new CsvException("column " + column + " is not numeric: " + text);
        }
        return number;
    }

    private static String format(BigDecimal value) {
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped.toPlainString();
    }
}
