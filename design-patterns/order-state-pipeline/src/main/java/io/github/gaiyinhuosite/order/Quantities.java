package io.github.gaiyinhuosite.order;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/** Sum of line quantities by sku. Iteration order is the sku's natural order. */
public final class Quantities {

    private Quantities() {}

    public static Map<String, Integer> bySku(List<OrderLine> lines) {
        Objects.requireNonNull(lines, "lines");
        Map<String, Integer> qty = new TreeMap<>();
        for (OrderLine line : lines) {
            Objects.requireNonNull(line, "line");
            qty.merge(line.sku(), line.quantity(), Math::addExact);
        }
        return Collections.unmodifiableMap(qty);
    }
}
