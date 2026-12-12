package io.github.gaiyinhuosite.bloom;

import java.util.Arrays;
import java.util.Objects;

/**
 * HyperLogLog cardinality sketch with the small-range linear counting correction.
 *
 * <p>Precision {@code p} is in {@code [4, 16]} and selects {@code m = 2^p} registers. Each key is
 * hashed with the first 64 bits of MurmurHash3 128-bit. The high {@code p} bits choose the
 * register; the rank stored there is one plus the number of leading zeros in the remaining bits.
 * {@link #merge} keeps the register-wise maximum, so sketches of the same precision can be
 * combined without the raw keys.
 *
 * <p>The raw estimate is {@code α_m · m^2 / Σ 2^(-M_j)}. When that estimate is at most
 * {@code 2.5 m} and some registers are still zero, it is replaced by the linear counting
 * estimate {@code m · ln(m / V)}. The relative standard error of the raw estimator is about
 * {@code 1.04 / sqrt(m)}.
 *
 * <p>Not thread-safe. {@link #merge} modifies this sketch and does not modify the argument.
 * Adding the same key again does not increase the estimate beyond one distinct value.
 */
public final class HyperLogLog {

    private static final double TWO_64 = 18446744073709551616.0d;
    private static final double LARGE_RANGE = TWO_64 / 30.0d;

    private final int precision;
    private final byte[] registers;
    private final double alpha;

    private HyperLogLog(int precision, byte[] registers) {
        this.precision = precision;
        this.registers = registers;
        this.alpha = alpha(registers.length);
    }

    public static HyperLogLog create(int precision) {
        if (precision < 4 || precision > 16) {
            throw new IllegalArgumentException("precision must be in [4, 16]");
        }
        return new HyperLogLog(precision, new byte[1 << precision]);
    }

    public int precision() {
        return precision;
    }

    public int registerCount() {
        return registers.length;
    }

    public int payloadBytes() {
        return registers.length;
    }

    /** {@code 1.04 / sqrt(m)}, the standard error quoted by the HyperLogLog paper. */
    public double relativeStandardError() {
        return 1.04d / Math.sqrt(registers.length);
    }

    public HyperLogLog copy() {
        return new HyperLogLog(precision, registers.clone());
    }

    public void add(byte[] key) {
        Objects.requireNonNull(key, "key");
        long hash = Murmur3.hash128(key, 0)[0];
        int index = (int) (hash >>> (64 - precision));
        long rest = (hash << precision) | (1L << (precision - 1));
        int rank = Long.numberOfLeadingZeros(rest) + 1;
        int current = registers[index] & 0xff;
        if (rank > current) {
            registers[index] = (byte) rank;
        }
    }

    public long estimateCardinality() {
        return Math.round(estimate());
    }

    /**
     * Register-wise maximum. {@code other} must use the same precision. This sketch changes;
     * {@code other} does not.
     */
    public void merge(HyperLogLog other) {
        Objects.requireNonNull(other, "other");
        if (precision != other.precision) {
            throw new IllegalArgumentException("hyperloglog precisions differ");
        }
        for (int i = 0; i < registers.length; i++) {
            int theirs = other.registers[i] & 0xff;
            if (theirs > (registers[i] & 0xff)) {
                registers[i] = other.registers[i];
            }
        }
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof HyperLogLog other
                && precision == other.precision
                && Arrays.equals(registers, other.registers);
    }

    @Override
    public int hashCode() {
        return 31 * precision + Arrays.hashCode(registers);
    }

    private double estimate() {
        int zeros = 0;
        double sum = 0.0d;
        int m = registers.length;
        for (byte register : registers) {
            int value = register & 0xff;
            if (value == 0) {
                zeros++;
            }
            sum += Math.scalb(1.0d, -value);
        }
        double estimate = alpha * m * m / sum;
        if (estimate <= 2.5d * m) {
            if (zeros > 0) {
                estimate = m * Math.log(m / (double) zeros);
            }
        } else if (estimate > LARGE_RANGE) {
            estimate = -TWO_64 * Math.log1p(-estimate / TWO_64);
        }
        if (Double.isNaN(estimate) || estimate < 0.0d) {
            return 0.0d;
        }
        return estimate;
    }

    private static double alpha(int m) {
        return switch (m) {
            case 16 -> 0.673d;
            case 32 -> 0.697d;
            case 64 -> 0.709d;
            default -> 0.7213d / (1.0d + 1.079d / m);
        };
    }
}
