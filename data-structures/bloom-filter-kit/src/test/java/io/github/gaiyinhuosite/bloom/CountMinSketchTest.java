package io.github.gaiyinhuosite.bloom;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.junit.jupiter.api.Test;

class CountMinSketchTest {

    @Test
    void dimensionsFollowEpsilonAndDelta() {
        CountMinSketch sketch = CountMinSketch.create(0.01d, 0.02d);
        assertEquals((int) Math.ceil(Math.E / 0.01d), sketch.width());
        assertEquals((int) Math.ceil(Math.log(1.0d / 0.02d)), sketch.depth());
        assertEquals(0.0d, sketch.heavyHitterFraction());
        assertFalse(sketch.tracksHeavyHitters());
        assertThrows(IllegalStateException.class, sketch::heavyHitters);
        assertEquals(sketch.width() * (long) sketch.depth() * Long.BYTES, sketch.payloadBytes());
    }

    @Test
    void estimatesNeverFallBelowTheTrueCount() {
        int keys = 400;
        long[] truth = new long[keys];
        CountMinSketch sketch = CountMinSketch.create(0.01d, 1.0e-6d);
        Random random = new Random(7L);
        for (int event = 0; event < 20_000; event++) {
            int id = random.nextInt(keys);
            long count = 1L + random.nextInt(5);
            truth[id] += count;
            sketch.add(Keys.ofLong(id), count);
        }
        long total = 0L;
        for (long count : truth) {
            total += count;
        }
        assertEquals(total, sketch.totalCount());
        for (int id = 0; id < keys; id++) {
            assertTrue(sketch.estimate(Keys.ofLong(id)) >= truth[id], "underestimate at " + id);
        }
        assertTrue(sketch.estimate(Keys.ofLong(keys + 5L)) >= 0L);
    }

    @Test
    void zipfHeavyHittersStayInsideTheErrorBound() {
        int domain = 2_000;
        int events = 80_000;
        double fraction = 0.02d;
        double epsilon = 0.005d;
        CountMinSketch sketch = CountMinSketch.create(epsilon, 1.0e-8d, fraction);
        long[] truth = new long[domain];
        ZipfSampler zipf = new ZipfSampler(domain, 1.2d);
        Random random = new Random(99L);
        for (int event = 0; event < events; event++) {
            int id = zipf.sample(random);
            truth[id]++;
            sketch.add(Keys.ofLong(id), 1L);
        }
        long allowance = (long) Math.floor(sketch.epsilon() * sketch.totalCount());
        int under = 0;
        long worst = 0L;
        for (int id = 0; id < domain; id++) {
            long estimate = sketch.estimate(Keys.ofLong(id));
            if (estimate < truth[id]) {
                under++;
            }
            worst = Math.max(worst, estimate - truth[id]);
        }
        assertEquals(0, under);
        assertTrue(worst <= allowance, "overestimate " + worst + " allowance " + allowance);

        long minimum = (long) Math.ceil(fraction * events);
        List<CountMinSketch.HeavyHitter> hits = sketch.heavyHitters();
        Set<Long> reported = new HashSet<>();
        for (CountMinSketch.HeavyHitter hit : hits) {
            long id = Keys.toLong(hit.key());
            reported.add(Long.valueOf(id));
            assertTrue(hit.estimate() >= minimum, "reported " + id + " estimate " + hit.estimate());
            assertTrue(hit.estimate() >= truth[(int) id]);
            assertTrue(hit.estimate() - truth[(int) id] <= allowance);
        }
        for (int id = 0; id < domain; id++) {
            if (truth[id] >= minimum) {
                assertTrue(reported.contains(Long.valueOf(id)), "missed heavy key " + id + " count " + truth[id]);
            }
        }
        assertTrue(reported.size() >= 1);
    }

    @Test
    void mergeAddsFrequenciesAndHeavyHitters() {
        double fraction = 0.3d;
        CountMinSketch left = CountMinSketch.create(512, 5, fraction);
        CountMinSketch right = CountMinSketch.create(512, 5, fraction);
        left.add(Keys.ofLong(1L), 40L);
        left.add(Keys.ofLong(2L), 10L);
        right.add(Keys.ofLong(1L), 30L);
        right.add(Keys.ofLong(3L), 50L);
        long leftOne = left.estimate(Keys.ofLong(1L));
        long rightThree = right.estimate(Keys.ofLong(3L));
        left.merge(right);
        assertEquals(130L, left.totalCount());
        assertTrue(left.estimate(Keys.ofLong(1L)) >= 70L);
        assertTrue(left.estimate(Keys.ofLong(1L)) >= leftOne);
        assertTrue(left.estimate(Keys.ofLong(2L)) >= 10L);
        assertTrue(left.estimate(Keys.ofLong(3L)) >= 50L);
        assertTrue(left.estimate(Keys.ofLong(3L)) >= rightThree);
        assertEquals(30L, right.estimate(Keys.ofLong(1L)));

        List<CountMinSketch.HeavyHitter> hits = left.heavyHitters();
        Set<Long> ids = new HashSet<>();
        for (CountMinSketch.HeavyHitter hit : hits) {
            ids.add(Long.valueOf(Keys.toLong(hit.key())));
        }
        assertTrue(ids.contains(Long.valueOf(1L)));
        assertTrue(ids.contains(Long.valueOf(3L)));
        assertFalse(ids.contains(Long.valueOf(2L)));
    }

    @Test
    void helperDropsKeysThatAreNoLongerHeavy() {
        CountMinSketch sketch = CountMinSketch.create(256, 4, 0.2d);
        sketch.add(Keys.ofLong(1L), 1L);
        sketch.add(Keys.ofLong(2L), 100L);
        List<CountMinSketch.HeavyHitter> hits = sketch.heavyHitters();
        assertEquals(1, hits.size());
        assertArrayEquals(Keys.ofLong(2L), hits.get(0).key());
        assertTrue(hits.get(0).estimate() >= 100L);
    }

    @Test
    void rejectsBadArgumentsAndMismatchedMerges() {
        assertThrows(IllegalArgumentException.class, () -> CountMinSketch.create(0.0d, 0.01d));
        assertThrows(IllegalArgumentException.class, () -> CountMinSketch.create(0.01d, 1.0d));
        assertThrows(IllegalArgumentException.class, () -> CountMinSketch.create(0.01d, 0.01d, 1.0d));
        assertThrows(IllegalArgumentException.class, () -> CountMinSketch.create(0.01d, 0.01d, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> CountMinSketch.create(1, 4));
        assertThrows(IllegalArgumentException.class, () -> CountMinSketch.create(4, 0));
        CountMinSketch sketch = CountMinSketch.create(32, 3, 0.1d);
        assertThrows(IllegalArgumentException.class, () -> sketch.add(Keys.ofLong(1L), 0L));
        assertThrows(IllegalArgumentException.class, () -> sketch.add(Keys.ofLong(1L), -5L));
        assertThrows(NullPointerException.class, () -> sketch.add(null, 1L));
        assertThrows(NullPointerException.class, () -> sketch.estimate(null));
        assertThrows(NullPointerException.class, () -> sketch.merge(null));
        assertThrows(IllegalArgumentException.class, () -> sketch.merge(CountMinSketch.create(64, 3, 0.1d)));
        assertThrows(IllegalArgumentException.class, () -> sketch.merge(CountMinSketch.create(32, 3, 0.2d)));
    }
}
