package io.github.gaiyinhuosite.bloom;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Count-Min sketch for positive frequencies.
 *
 * <p>{@code width = ceil(e / epsilon)} and {@code depth = ceil(ln(1 / delta))}, or the caller
 * passes the dimensions directly. Each row is updated with Kirsch-Mitzenmacher double hashing of
 * a MurmurHash3 128-bit digest. {@link #estimate} returns the minimum cell, so it is never below
 * the true total of positive {@link #add} calls for that key (until a cell would overflow a
 * {@code long}, which throws). With probability at least {@code 1 - delta}, the overestimate is
 * at most {@code epsilon} times the sum of every count added.
 *
 * <p>Heavy hitters are tracked when a positive {@code heavyHitterFraction} is supplied. A key is
 * remembered when its estimate reaches that fraction of the mass inserted so far, then reported
 * by {@link #heavyHitters()} if it still does. Keys that only looked heavy early in the stream
 * are dropped on the next query. The sketch copies any key it keeps.
 *
 * <p>Not thread-safe. {@link #merge} adds cell-wise and requires the same shape and the same
 * heavy-hitter fraction. Counts must be positive.
 */
public final class CountMinSketch {

    private final int width;
    private final int depth;
    private final double heavyHitterFraction;
    private final long[][] table;
    private final Set<ByteKey> candidates = new LinkedHashSet<>();
    private long total;

    private CountMinSketch(int width, int depth, double heavyHitterFraction) {
        this.width = width;
        this.depth = depth;
        this.heavyHitterFraction = heavyHitterFraction;
        this.table = new long[depth][width];
    }

    public static CountMinSketch create(double epsilon, double delta) {
        return create(epsilon, delta, 0.0d);
    }

    public static CountMinSketch create(double epsilon, double delta, double heavyHitterFraction) {
        checkProbability(epsilon, "epsilon");
        checkProbability(delta, "delta");
        checkFraction(heavyHitterFraction);
        double rawWidth = Math.ceil(Math.E / epsilon);
        double rawDepth = Math.ceil(Math.log(1.0d / delta));
        if (rawWidth > Integer.MAX_VALUE || rawDepth > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("count-min sketch is too large");
        }
        return sized((int) rawWidth, (int) rawDepth, heavyHitterFraction);
    }

    public static CountMinSketch create(int width, int depth) {
        return create(width, depth, 0.0d);
    }

    public static CountMinSketch create(int width, int depth, double heavyHitterFraction) {
        checkFraction(heavyHitterFraction);
        return sized(width, depth, heavyHitterFraction);
    }

    public int width() {
        return width;
    }

    public int depth() {
        return depth;
    }

    /** Error factor implied by the width: {@code e / width}. */
    public double epsilon() {
        return Math.E / width;
    }

    /** Failure probability implied by the depth: {@code e^(-depth)}. */
    public double delta() {
        return Math.exp(-depth);
    }

    public double heavyHitterFraction() {
        return heavyHitterFraction;
    }

    public boolean tracksHeavyHitters() {
        return heavyHitterFraction > 0.0d;
    }

    public long totalCount() {
        return total;
    }

    /** Bytes of the counter table, not counting the heavy-hitter key set. */
    public long payloadBytes() {
        return (long) width * depth * Long.BYTES;
    }

    public void add(byte[] key, long count) {
        Objects.requireNonNull(key, "key");
        if (count <= 0L) {
            throw new IllegalArgumentException("count must be positive");
        }
        long[] hash = Murmur3.hash128(key, 0);
        long combined = hash[0];
        long step = hash[1];
        for (int row = 0; row < depth; row++) {
            int column = (int) ((combined & Long.MAX_VALUE) % width);
            table[row][column] = Math.addExact(table[row][column], count);
            combined += step;
        }
        total = Math.addExact(total, count);
        if (heavyHitterFraction > 0.0d && estimate(key) >= heavyHitterFraction * total) {
            candidates.add(new ByteKey(key));
            if (candidates.size() > 4096) {
                prune();
            }
        }
    }

    public long estimate(byte[] key) {
        Objects.requireNonNull(key, "key");
        long[] hash = Murmur3.hash128(key, 0);
        long combined = hash[0];
        long step = hash[1];
        long minimum = Long.MAX_VALUE;
        for (int row = 0; row < depth; row++) {
            int column = (int) ((combined & Long.MAX_VALUE) % width);
            long value = table[row][column];
            if (value < minimum) {
                minimum = value;
            }
            combined += step;
        }
        return minimum;
    }

    /**
     * Keys whose current estimate is at least {@link #heavyHitterFraction()} of
     * {@link #totalCount()}, heaviest first. Throws when this sketch was built without a
     * heavy-hitter fraction.
     */
    public List<HeavyHitter> heavyHitters() {
        if (heavyHitterFraction == 0.0d) {
            throw new IllegalStateException("heavy hitters are not being tracked");
        }
        prune();
        List<HeavyHitter> hits = new ArrayList<>(candidates.size());
        for (ByteKey candidate : candidates) {
            hits.add(new HeavyHitter(candidate.bytes(), estimate(candidate.bytes())));
        }
        hits.sort(Comparator.comparingLong(HeavyHitter::estimate)
                .reversed()
                .thenComparing(CountMinSketch::unsignedKey));
        return List.copyOf(hits);
    }

    /**
     * Cell-wise sum. Both sketches must share width, depth, and heavy-hitter fraction.
     * Candidate keys are copied across and filtered on the next {@link #heavyHitters()} call.
     */
    public void merge(CountMinSketch other) {
        Objects.requireNonNull(other, "other");
        if (width != other.width || depth != other.depth) {
            throw new IllegalArgumentException("count-min sketches have different shape");
        }
        if (Double.compare(heavyHitterFraction, other.heavyHitterFraction) != 0) {
            throw new IllegalArgumentException("count-min sketches track different fractions");
        }
        for (int row = 0; row < depth; row++) {
            for (int column = 0; column < width; column++) {
                table[row][column] = Math.addExact(table[row][column], other.table[row][column]);
            }
        }
        total = Math.addExact(total, other.total);
        for (ByteKey candidate : other.candidates) {
            candidates.add(new ByteKey(candidate.bytes()));
        }
    }

    /** One key remembered by the heavy-hitter helper, with its current estimate. */
    public record HeavyHitter(byte[] key, long estimate) {
        public HeavyHitter {
            Objects.requireNonNull(key, "key");
            key = key.clone();
            if (estimate < 0L) {
                throw new IllegalArgumentException("estimate");
            }
        }

        @Override
        public byte[] key() {
            return key.clone();
        }
    }

    private void prune() {
        if (total == 0L) {
            candidates.clear();
            return;
        }
        double threshold = heavyHitterFraction * total;
        candidates.removeIf(candidate -> estimate(candidate.bytes()) < threshold);
    }

    private static int unsignedKey(HeavyHitter left, HeavyHitter right) {
        byte[] a = left.key();
        byte[] b = right.key();
        int length = Math.min(a.length, b.length);
        for (int i = 0; i < length; i++) {
            int compared = Integer.compare(a[i] & 0xff, b[i] & 0xff);
            if (compared != 0) {
                return compared;
            }
        }
        return Integer.compare(a.length, b.length);
    }

    private static CountMinSketch sized(int width, int depth, double heavyHitterFraction) {
        if (width < 2 || width > 10_000_000) {
            throw new IllegalArgumentException("width must be in [2, 10000000]");
        }
        if (depth < 1 || depth > 64) {
            throw new IllegalArgumentException("depth must be in [1, 64]");
        }
        return new CountMinSketch(width, depth, heavyHitterFraction);
    }

    private static void checkProbability(double value, String name) {
        if (!(value > 0.0d && value < 1.0d)) {
            throw new IllegalArgumentException(name + " must be in (0, 1)");
        }
    }

    private static void checkFraction(double fraction) {
        if (Double.isNaN(fraction) || fraction < 0.0d || fraction >= 1.0d) {
            throw new IllegalArgumentException("heavyHitterFraction must be in [0, 1)");
        }
    }
}
