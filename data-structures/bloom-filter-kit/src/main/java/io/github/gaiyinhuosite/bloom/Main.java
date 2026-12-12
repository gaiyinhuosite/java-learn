package io.github.gaiyinhuosite.bloom;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Compares the sketches with the exact {@link HashSet} / {@link HashMap} they replace, then prints
 * the Bloom false-positive rate, HyperLogLog error, and Count-Min heavy hitters.
 *
 * <p>No arguments. Heap sizes are layout estimates for a 64-bit JVM with compressed ordinary
 * object pointers, not a live {@code Runtime} measurement, so the report stays stable:
 * a {@code byte[8]} is 24 bytes, a {@code HashMap.Node} is 32 bytes, and a non-cached {@code Long}
 * value is 16 bytes. {@code HashSet} shares one dummy value, so it costs 56 bytes per entry.
 */
public final class Main {

    private static final long BLOOM_KEYS = 100_000L;
    private static final double BLOOM_FPR = 0.01d;
    private static final int BLOOM_PROBES = 100_000;
    private static final long COUNTING_KEYS = 20_000L;
    private static final int HLL_PRECISION = 14;
    private static final long HLL_KEYS = 100_000L;
    private static final int CMS_EVENTS = 100_000;
    private static final int CMS_DOMAIN = 50_000;
    private static final double CMS_SKEW = 1.2d;
    private static final double CMS_EPSILON = 0.005d;
    private static final double CMS_DELTA = 0.001d;
    private static final double CMS_HEAVY = 0.01d;

    private Main() {
    }

    public static void main(String[] args) {
        if (args.length != 0) {
            throw new IllegalArgumentException("usage: Main");
        }
        System.out.print(report());
    }

    static String report() {
        StringBuilder out = new StringBuilder();
        bloom(out);
        counting(out);
        hyperLogLog(out);
        countMin(out);
        return out.toString();
    }

    private static void bloom(StringBuilder out) {
        BloomFilter filter = BloomFilter.create(BLOOM_KEYS, BLOOM_FPR);
        Set<ByteKey> exact = new HashSet<>();
        for (long key = 0; key < BLOOM_KEYS; key++) {
            byte[] bytes = Keys.ofLong(key);
            filter.add(bytes);
            exact.add(new ByteKey(bytes));
        }
        int falseNegatives = 0;
        for (long key = 0; key < BLOOM_KEYS; key++) {
            if (!filter.mightContain(Keys.ofLong(key))) {
                falseNegatives++;
            }
        }
        int falsePositives = 0;
        for (int probe = 0; probe < BLOOM_PROBES; probe++) {
            byte[] bytes = Keys.ofLong(BLOOM_KEYS + probe);
            if (exact.contains(new ByteKey(bytes))) {
                throw new IllegalStateException("probe key was inserted");
            }
            if (filter.mightContain(bytes)) {
                falsePositives++;
            }
        }
        double empirical = falsePositives / (double) BLOOM_PROBES;
        long hashSetBytes = exact.size() * (32L + 24L);
        out.append("== bloom ==\n");
        line(out, "insertions", BLOOM_KEYS);
        line(out, "targetFalsePositiveRate", num(BLOOM_FPR));
        line(out, "bits", filter.bitSize());
        line(out, "hashes", filter.hashCount());
        line(out, "payloadBytes", filter.payloadBytes());
        line(out, "hashSetEntries", exact.size());
        line(out, "hashSetEstimatedBytes", hashSetBytes);
        line(out, "hashSetModel", "node32+byte[8]=24");
        line(out, "falseNegatives", falseNegatives);
        line(out, "probes", BLOOM_PROBES);
        line(out, "falsePositives", falsePositives);
        line(out, "empiricalRate", num(empirical));
        line(out, "expectedRate", num(filter.expectedFalsePositiveRate(BLOOM_KEYS)));
        line(out, "approximateElementCount", filter.approximateElementCount());
    }

    private static void counting(StringBuilder out) {
        CountingBloomFilter filter = CountingBloomFilter.create(COUNTING_KEYS, BLOOM_FPR);
        for (long key = 0; key < COUNTING_KEYS; key++) {
            filter.add(Keys.ofLong(key));
        }
        long removed = 0L;
        for (long key = 0; key < COUNTING_KEYS; key += 2L) {
            filter.remove(Keys.ofLong(key));
            removed++;
        }
        long kept = 0L;
        long keptMisses = 0L;
        for (long key = 1L; key < COUNTING_KEYS; key += 2L) {
            kept++;
            if (!filter.mightContain(Keys.ofLong(key))) {
                keptMisses++;
            }
        }
        long hashSetBytes = COUNTING_KEYS * (32L + 24L);
        out.append("== counting ==\n");
        line(out, "insertions", COUNTING_KEYS);
        line(out, "bitsPerCounter", filter.bitsPerCounter());
        line(out, "counters", filter.counterCount());
        line(out, "payloadBytes", filter.payloadBytes());
        line(out, "hashSetEstimatedBytes", hashSetBytes);
        line(out, "removed", removed);
        line(out, "kept", kept);
        line(out, "keptFalseNegatives", keptMisses);
    }

    private static void hyperLogLog(StringBuilder out) {
        HyperLogLog left = HyperLogLog.create(HLL_PRECISION);
        HyperLogLog right = HyperLogLog.create(HLL_PRECISION);
        for (long key = 0; key < HLL_KEYS; key++) {
            left.add(Keys.ofLong(key));
        }
        for (long key = HLL_KEYS; key < HLL_KEYS * 2; key++) {
            right.add(Keys.ofLong(key));
        }
        long alone = left.estimateCardinality();
        left.merge(right);
        long merged = left.estimateCardinality();
        out.append("== hyperloglog ==\n");
        line(out, "precision", HLL_PRECISION);
        line(out, "registers", left.registerCount());
        line(out, "payloadBytes", left.payloadBytes());
        line(out, "standardError", num(left.relativeStandardError()));
        line(out, "truth", HLL_KEYS);
        line(out, "estimate", alone);
        line(out, "relativeError", num(relative(HLL_KEYS, alone)));
        line(out, "mergedTruth", HLL_KEYS * 2);
        line(out, "mergedEstimate", merged);
        line(out, "mergedRelativeError", num(relative(HLL_KEYS * 2, merged)));
    }

    private static void countMin(StringBuilder out) {
        CountMinSketch sketch = CountMinSketch.create(CMS_EPSILON, CMS_DELTA, CMS_HEAVY);
        Map<ByteKey, Long> exact = new HashMap<>();
        ZipfSampler zipf = new ZipfSampler(CMS_DOMAIN, CMS_SKEW);
        Random random = new Random(12L);
        long[] truth = new long[CMS_DOMAIN];
        for (int event = 0; event < CMS_EVENTS; event++) {
            int id = zipf.sample(random);
            truth[id]++;
            byte[] key = Keys.ofLong(id);
            sketch.add(key, 1L);
            exact.merge(new ByteKey(key), 1L, Long::sum);
        }
        int underestimates = 0;
        long maxOverestimate = 0L;
        for (int id = 0; id < CMS_DOMAIN; id++) {
            long estimate = sketch.estimate(Keys.ofLong(id));
            if (estimate < truth[id]) {
                underestimates++;
            }
            maxOverestimate = Math.max(maxOverestimate, estimate - truth[id]);
        }
        long heavyMin = (long) Math.ceil(CMS_HEAVY * CMS_EVENTS);
        int trueHeavy = 0;
        int missed = 0;
        List<CountMinSketch.HeavyHitter> hits = sketch.heavyHitters();
        Set<Long> reported = new HashSet<>();
        for (CountMinSketch.HeavyHitter hit : hits) {
            reported.add(Long.valueOf(Keys.toLong(hit.key())));
        }
        for (int id = 0; id < CMS_DOMAIN; id++) {
            if (truth[id] >= heavyMin) {
                trueHeavy++;
                if (!reported.contains(Long.valueOf(id))) {
                    missed++;
                }
            }
        }
        long hashMapBytes = exact.size() * (32L + 24L + 16L);
        out.append("== count-min ==\n");
        line(out, "epsilon", num(CMS_EPSILON));
        line(out, "delta", num(CMS_DELTA));
        line(out, "width", sketch.width());
        line(out, "depth", sketch.depth());
        line(out, "payloadBytes", sketch.payloadBytes());
        line(out, "events", CMS_EVENTS);
        line(out, "domain", CMS_DOMAIN);
        line(out, "distinct", exact.size());
        line(out, "hashMapEstimatedBytes", hashMapBytes);
        line(out, "hashMapModel", "node32+byte[8]=24+Long16");
        line(out, "underestimates", underestimates);
        line(out, "maxOverestimate", maxOverestimate);
        line(out, "heavyFraction", num(CMS_HEAVY));
        line(out, "heavyMinCount", heavyMin);
        line(out, "trueHeavyHitters", trueHeavy);
        line(out, "reportedHeavyHitters", hits.size());
        line(out, "missedHeavyHitters", missed);
        for (CountMinSketch.HeavyHitter hit : hits) {
            long id = Keys.toLong(hit.key());
            out.append("heavy key=").append(id)
                    .append(" true=").append(truth[(int) id])
                    .append(" estimate=").append(hit.estimate())
                    .append('\n');
        }
    }

    private static double relative(long truth, long estimate) {
        return Math.abs(estimate - truth) / (double) truth;
    }

    private static void line(StringBuilder out, String name, Object value) {
        out.append(name).append('=').append(value).append('\n');
    }

    private static String num(double value) {
        return String.format(Locale.ROOT, "%.6f", value);
    }
}
