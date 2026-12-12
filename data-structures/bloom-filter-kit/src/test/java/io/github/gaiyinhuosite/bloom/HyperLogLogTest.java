package io.github.gaiyinhuosite.bloom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class HyperLogLogTest {

    @ParameterizedTest
    @CsvSource({
            "14, 100",
            "14, 1000",
            "12, 500",
            "12, 50000",
            "12, 400000",
            "10, 20000",
            "8, 10000",
            "4, 5000",
            "16, 2000"
    })
    void relativeErrorStaysWithinFiveStandardErrors(int precision, int cardinality) {
        HyperLogLog sketch = HyperLogLog.create(precision);
        for (int key = 0; key < cardinality; key++) {
            sketch.add(Keys.ofLong(key));
        }
        long estimate = sketch.estimateCardinality();
        double bound = 5.0d * sketch.relativeStandardError();
        double error = Math.abs(estimate - cardinality) / (double) cardinality;
        assertTrue(error <= bound,
                "p=" + precision + " truth=" + cardinality + " estimate=" + estimate
                        + " error=" + error + " bound=" + bound);
    }

    @Test
    void duplicatesCountAsOneAndAnEmptySketchIsZero() {
        HyperLogLog sketch = HyperLogLog.create(12);
        assertEquals(0L, sketch.estimateCardinality());
        byte[] key = Keys.ofLong(5L);
        for (int time = 0; time < 1_000; time++) {
            sketch.add(key);
        }
        assertEquals(1L, sketch.estimateCardinality());
    }

    @Test
    void mergeMatchesTheUnionAndIsIdempotent() {
        int precision = 12;
        HyperLogLog left = HyperLogLog.create(precision);
        HyperLogLog right = HyperLogLog.create(precision);
        for (int key = 0; key < 30_000; key++) {
            left.add(Keys.ofLong(key));
        }
        for (int key = 10_000; key < 40_000; key++) {
            right.add(Keys.ofLong(key));
        }
        HyperLogLog leftBefore = left.copy();
        HyperLogLog rightBefore = right.copy();
        HyperLogLog merged = left.copy();
        merged.merge(right);
        HyperLogLog swapped = right.copy();
        swapped.merge(left);
        assertEquals(merged, swapped);
        assertEquals(leftBefore, left);
        assertEquals(rightBefore, right);

        HyperLogLog again = merged.copy();
        again.merge(merged);
        assertEquals(merged, again);

        long estimate = merged.estimateCardinality();
        double error = Math.abs(estimate - 40_000L) / 40_000.0d;
        double bound = 5.0d * merged.relativeStandardError();
        assertTrue(error <= bound, "merged estimate " + estimate + " error " + error);

        HyperLogLog disjoint = HyperLogLog.create(precision);
        for (int key = 40_000; key < 70_000; key++) {
            disjoint.add(Keys.ofLong(key));
        }
        merged.merge(disjoint);
        long wider = merged.estimateCardinality();
        double widerError = Math.abs(wider - 70_000L) / 70_000.0d;
        assertTrue(widerError <= bound, "wider estimate " + wider + " error " + widerError);
    }

    @Test
    void smallRangeUsesLinearCounting() {
        HyperLogLog sketch = HyperLogLog.create(14);
        int cardinality = 200;
        for (int key = 0; key < cardinality; key++) {
            sketch.add(Keys.ofLong(key));
        }
        long estimate = sketch.estimateCardinality();
        double error = Math.abs(estimate - cardinality) / (double) cardinality;
        assertTrue(error < 0.02d, "estimate " + estimate);
        assertTrue(estimate < 1_000L, "linear counting was not applied, estimate " + estimate);
    }

    @Test
    void rejectsBadPrecisionAndMismatchedMerges() {
        assertThrows(IllegalArgumentException.class, () -> HyperLogLog.create(3));
        assertThrows(IllegalArgumentException.class, () -> HyperLogLog.create(17));
        HyperLogLog sketch = HyperLogLog.create(4);
        assertEquals(16, sketch.registerCount());
        assertEquals(16, sketch.payloadBytes());
        assertThrows(NullPointerException.class, () -> sketch.add(null));
        assertThrows(NullPointerException.class, () -> sketch.merge(null));
        assertThrows(IllegalArgumentException.class, () -> sketch.merge(HyperLogLog.create(5)));
        double expected = 1.04d / Math.sqrt(16.0d);
        assertEquals(expected, sketch.relativeStandardError());
    }
}
