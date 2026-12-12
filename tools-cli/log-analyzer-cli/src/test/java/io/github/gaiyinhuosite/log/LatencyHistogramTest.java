package io.github.gaiyinhuosite.log;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class LatencyHistogramTest {

    @Test
    void nearestRankOnExactBucketsMatchesTheSortedSample() {
        LatencyHistogram one = new LatencyHistogram();
        assertNull(one.p50());
        assertNull(one.p95());
        assertNull(one.p99());
        one.add(7);
        assertEquals(7L, one.p50().longValue());
        assertEquals(7L, one.p95().longValue());
        assertEquals(7L, one.p99().longValue());

        LatencyHistogram four = new LatencyHistogram();
        four.add(40);
        four.add(10);
        four.add(30);
        four.add(20);
        assertEquals(20L, four.p50().longValue());
        assertEquals(40L, four.p95().longValue());
        assertEquals(40L, four.p99().longValue());

        LatencyHistogram hundred = new LatencyHistogram();
        for (int value = 1; value <= 100; value++) {
            hundred.add(value);
        }
        assertEquals(100L, hundred.total());
        assertEquals(50L, hundred.p50().longValue());
        assertEquals(95L, hundred.p95().longValue());
        assertEquals(99L, hundred.p99().longValue());
    }

    @Test
    void valuesBelowTheExactLimitAreReportedUnchanged() {
        for (long value = 0; value < LatencyHistogram.EXACT_LIMIT; value += 17) {
            LatencyHistogram histogram = new LatencyHistogram();
            histogram.add(value);
            assertEquals(value, histogram.p99().longValue());
        }
        LatencyHistogram last = new LatencyHistogram();
        last.add(LatencyHistogram.EXACT_LIMIT - 1L);
        assertEquals(LatencyHistogram.EXACT_LIMIT - 1L, last.p50().longValue());
    }

    @Test
    void coarseBucketsNeverUnderstateAndStayInsideTheRelativeBound() {
        long[] samples = {
            1024L, 1025L, 1039L, 1040L, 1500L, 2001L, 2048L, 4095L, 4096L,
            50_000L, (1L << 20) - 1, 1L << 20, (1L << 29) + 123, (1L << 30) - 1
        };
        for (long value : samples) {
            LatencyHistogram histogram = new LatencyHistogram();
            histogram.add(value);
            long reported = histogram.p99();
            assertTrue(reported >= value, value + " -> " + reported);
            assertTrue(
                    reported - value < value / LatencyHistogram.SUB_BUCKETS,
                    value + " -> " + reported);
        }
    }

    @Test
    void mixedExactAndCoarseSamplesKeepRank() {
        LatencyHistogram histogram = new LatencyHistogram();
        histogram.add(100);
        histogram.add(2001);
        assertEquals(100L, histogram.p50().longValue());
        long p99 = histogram.p99();
        assertTrue(p99 >= 2001L);
        assertTrue(p99 - 2001L < 2001L / LatencyHistogram.SUB_BUCKETS);
    }

    @Test
    void overflowBucketCollapsesEverythingAtOrAboveTwoToTheThirtieth() {
        LatencyHistogram histogram = new LatencyHistogram();
        long floor = 1L << LatencyHistogram.MAX_MAGNITUDE;
        histogram.add(floor);
        histogram.add(floor + 100);
        assertEquals(floor, histogram.p50().longValue());
        assertEquals(floor, histogram.p99().longValue());
    }

    @Test
    void rejectsNegativeSamplesAndOutOfRangePercents() {
        LatencyHistogram histogram = new LatencyHistogram();
        assertThrows(IllegalArgumentException.class, () -> histogram.add(-1));
        histogram.add(1);
        assertThrows(IllegalArgumentException.class, () -> histogram.percentile(0));
        assertThrows(IllegalArgumentException.class, () -> histogram.percentile(101));
    }
}
