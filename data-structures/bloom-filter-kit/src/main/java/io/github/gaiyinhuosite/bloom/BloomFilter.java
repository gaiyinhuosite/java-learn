package io.github.gaiyinhuosite.bloom;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * Bloom filter sized from an expected insertion count and a target false-positive rate.
 *
 * <p>Bit length and hash count are {@code m = ceil(-n ln p / (ln 2)^2)} and
 * {@code k = round((m / n) ln 2)}. Positions use Kirsch-Mitzenmacher double hashing: one
 * MurmurHash3 128-bit digest supplies {@code h1} and {@code h2}, and bit {@code i} is
 * {@code (h1 + i · h2) mod m} on the non-negative interpretation of the sum.
 *
 * <p>{@link #mightContain} is never a false negative. {@link #union} is a bitwise OR and returns
 * a new filter. The element-count estimate is {@code -m / k · ln(1 - X / m)} where {@code X} is
 * the number of bits set. A full bit array reports {@link Long#MAX_VALUE}.
 *
 * <p>Not thread-safe. The filter does not retain the {@code byte[]} passed to {@link #add}.
 *
 * <p>The binary form is big-endian: magic {@code BLM1}, version {@code 1}, {@code k}, {@code m},
 * the bit words, then CRC32 of every preceding byte.
 */
public final class BloomFilter {

    static final int MAGIC = 0x424c4d31;
    static final int VERSION = 1;

    private final int bitSize;
    private final int hashCount;
    private final long[] words;
    private final int[] slots;

    private BloomFilter(int bitSize, int hashCount, long[] words) {
        this.bitSize = bitSize;
        this.hashCount = hashCount;
        this.words = words;
        this.slots = new int[hashCount];
    }

    public static BloomFilter create(long expectedInsertions, double targetFalsePositiveRate) {
        int bits = Sizing.bits(expectedInsertions, targetFalsePositiveRate);
        int hashes = Sizing.hashes(expectedInsertions, bits);
        int wordCount = (bits >>> 6) + ((bits & 63) == 0 ? 0 : 1);
        return new BloomFilter(bits, hashes, new long[wordCount]);
    }

    /** Bits in the array ({@code m}). */
    public int bitSize() {
        return bitSize;
    }

    /** Hash positions per key ({@code k}). */
    public int hashCount() {
        return hashCount;
    }

    /** Bytes occupied by the bit words, including unused padding in the last word. */
    public int payloadBytes() {
        return words.length * Long.BYTES;
    }

    /** Number of bits currently set. */
    public long setBitCount() {
        long count = 0L;
        for (long word : words) {
            count += Long.bitCount(word);
        }
        return count;
    }

    /**
     * Expected false-positive rate after {@code insertions} distinct keys, from the bit array
     * this filter was built with: {@code (1 - e^(-k n / m))^k}.
     */
    public double expectedFalsePositiveRate(long insertions) {
        if (insertions < 0L) {
            throw new IllegalArgumentException("insertions must be >= 0");
        }
        if (insertions == 0L) {
            return 0.0d;
        }
        double exponent = -hashCount * (insertions / (double) bitSize);
        return Math.pow(1.0d - Math.exp(exponent), hashCount);
    }

    /** @return {@code true} when at least one bit changed */
    public boolean add(byte[] key) {
        locate(key);
        boolean changed = false;
        for (int slot : slots) {
            changed |= setBit(slot);
        }
        return changed;
    }

    public boolean mightContain(byte[] key) {
        locate(key);
        for (int slot : slots) {
            if (!testBit(slot)) {
                return false;
            }
        }
        return true;
    }

    /**
     * New filter whose bits are the bitwise OR of this filter and {@code other}. Both filters
     * must have been built with the same {@code m} and {@code k}. Neither input is modified.
     */
    public BloomFilter union(BloomFilter other) {
        Objects.requireNonNull(other, "other");
        if (bitSize != other.bitSize || hashCount != other.hashCount) {
            throw new IllegalArgumentException("bloom filters have different shape");
        }
        long[] merged = Arrays.copyOf(words, words.length);
        for (int i = 0; i < merged.length; i++) {
            merged[i] |= other.words[i];
        }
        return new BloomFilter(bitSize, hashCount, merged);
    }

    /**
     * Approximate number of distinct keys inserted. A saturated bit array, where the formula
     * diverges, returns {@link Long#MAX_VALUE}.
     */
    public long approximateElementCount() {
        long set = setBitCount();
        if (set == 0L) {
            return 0L;
        }
        if (set == bitSize) {
            return Long.MAX_VALUE;
        }
        double ratio = set / (double) bitSize;
        double estimate = -(bitSize / (double) hashCount) * Math.log(1.0d - ratio);
        if (Double.isNaN(estimate) || estimate <= 0.0d) {
            return 0L;
        }
        return Math.round(estimate);
    }

    public byte[] toBytes() {
        int body = Integer.BYTES * 4 + words.length * Long.BYTES;
        ByteBuffer buffer = ByteBuffer.allocate(body + Integer.BYTES).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(MAGIC);
        buffer.putInt(VERSION);
        buffer.putInt(hashCount);
        buffer.putInt(bitSize);
        for (long word : words) {
            buffer.putLong(word);
        }
        byte[] encoded = buffer.array();
        CRC32 crc = new CRC32();
        crc.update(encoded, 0, body);
        buffer.putInt((int) crc.getValue());
        return encoded;
    }

    public static BloomFilter fromBytes(byte[] encoded) {
        Objects.requireNonNull(encoded, "encoded");
        if (encoded.length < Integer.BYTES * 5) {
            throw new IllegalArgumentException("truncated bloom filter");
        }
        ByteBuffer buffer = ByteBuffer.wrap(encoded).order(ByteOrder.BIG_ENDIAN);
        int magic = buffer.getInt();
        if (magic != MAGIC) {
            throw new IllegalArgumentException("bloom filter magic");
        }
        int version = buffer.getInt();
        if (version != VERSION) {
            throw new IllegalArgumentException("bloom filter version");
        }
        int hashes = buffer.getInt();
        int bits = buffer.getInt();
        if (hashes < 1 || hashes > Sizing.MAX_HASHES) {
            throw new IllegalArgumentException("bloom filter hash count");
        }
        if (bits < 1) {
            throw new IllegalArgumentException("bloom filter bit size");
        }
        int wordCount = (bits >>> 6) + ((bits & 63) == 0 ? 0 : 1);
        int expected = Integer.BYTES * 4 + wordCount * Long.BYTES + Integer.BYTES;
        if (encoded.length != expected) {
            throw new IllegalArgumentException("bloom filter length");
        }
        int body = expected - Integer.BYTES;
        CRC32 crc = new CRC32();
        crc.update(encoded, 0, body);
        int stored = buffer.getInt(body);
        if ((int) crc.getValue() != stored) {
            throw new IllegalArgumentException("bloom filter checksum");
        }
        long[] restored = new long[wordCount];
        for (int i = 0; i < wordCount; i++) {
            restored[i] = buffer.getLong();
        }
        int usedInLastWord = bits & 63;
        if (usedInLastWord != 0) {
            long padding = -1L << usedInLastWord;
            if ((restored[wordCount - 1] & padding) != 0L) {
                throw new IllegalArgumentException("bloom filter padding");
            }
        }
        return new BloomFilter(bits, hashes, restored);
    }

    @Override
    public boolean equals(Object obj) {
        return obj instanceof BloomFilter other
                && bitSize == other.bitSize
                && hashCount == other.hashCount
                && Arrays.equals(words, other.words);
    }

    @Override
    public int hashCode() {
        int result = bitSize;
        result = 31 * result + hashCount;
        result = 31 * result + Arrays.hashCode(words);
        return result;
    }

    @Override
    public String toString() {
        return "BloomFilter[m=" + bitSize + ", k=" + hashCount + ", set=" + setBitCount() + "]";
    }

    private void locate(byte[] key) {
        Objects.requireNonNull(key, "key");
        long[] hash = Murmur3.hash128(key, 0);
        long combined = hash[0];
        long step = hash[1];
        for (int i = 0; i < hashCount; i++) {
            slots[i] = (int) ((combined & Long.MAX_VALUE) % bitSize);
            combined += step;
        }
    }

    private boolean setBit(int bit) {
        int word = bit >>> 6;
        long mask = 1L << (bit & 63);
        long previous = words[word];
        words[word] = previous | mask;
        return words[word] != previous;
    }

    private boolean testBit(int bit) {
        return (words[bit >>> 6] & (1L << (bit & 63))) != 0L;
    }
}
