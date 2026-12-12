package io.github.gaiyinhuosite.bloom;

import java.util.Arrays;
import java.util.Objects;

/**
 * Counting Bloom filter with saturating counters.
 *
 * <p>The counter array has the same length {@code m} and hash count {@code k} as a
 * {@link BloomFilter} built from the same {@code (expectedInsertions, targetFalsePositiveRate)}.
 * Each counter is {@code bitsPerCounter} bits wide, from 1 to 8, and defaults to 4. One
 * {@link #add} increments each distinct hashed counter by one and stops at {@code 2^b - 1}.
 * {@link #remove} decrements and stops at 0. Neither operation wraps, so a hot counter cannot
 * overflow back to zero and erase every key that hashed there.
 *
 * <p>While every counter stays below the maximum, deleting a key that was inserted (and not
 * deleted more times than it was inserted) does not hide any sibling that is still present.
 * Once a counter sticks at the maximum, further inserts are lost and a later delete can drive
 * it below the true multiplicity. That is a false negative, and it is why 4 bits is the usual
 * width: the expected count per slot is about {@code ln 2}, far from 15.
 *
 * <p>Not thread-safe. Keys are not retained.
 */
public final class CountingBloomFilter {

    public static final int DEFAULT_BITS_PER_COUNTER = 4;

    private final int counters;
    private final int hashCount;
    private final int bitsPerCounter;
    private final int maximum;
    private final byte[] data;
    private final int[] slots;

    private CountingBloomFilter(int counters, int hashCount, int bitsPerCounter, byte[] data) {
        this.counters = counters;
        this.hashCount = hashCount;
        this.bitsPerCounter = bitsPerCounter;
        this.maximum = (1 << bitsPerCounter) - 1;
        this.data = data;
        this.slots = new int[hashCount];
    }

    public static CountingBloomFilter create(long expectedInsertions, double targetFalsePositiveRate) {
        return create(expectedInsertions, targetFalsePositiveRate, DEFAULT_BITS_PER_COUNTER);
    }

    public static CountingBloomFilter create(
            long expectedInsertions, double targetFalsePositiveRate, int bitsPerCounter) {
        int count = Sizing.bits(expectedInsertions, targetFalsePositiveRate);
        int hashes = Sizing.hashes(expectedInsertions, count);
        return raw(count, hashes, bitsPerCounter);
    }

    static CountingBloomFilter raw(int counters, int hashCount, int bitsPerCounter) {
        if (counters < 1) {
            throw new IllegalArgumentException("counters must be >= 1");
        }
        if (hashCount < 1 || hashCount > Sizing.MAX_HASHES) {
            throw new IllegalArgumentException("hash count must be in [1, " + Sizing.MAX_HASHES + "]");
        }
        if (bitsPerCounter < 1 || bitsPerCounter > 8) {
            throw new IllegalArgumentException("bitsPerCounter must be in [1, 8]");
        }
        long bits = (long) counters * bitsPerCounter;
        long bytes = (bits + 7L) / 8L;
        if (bytes > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("counting bloom filter is too large");
        }
        return new CountingBloomFilter(counters, hashCount, bitsPerCounter, new byte[(int) bytes]);
    }

    public int counterCount() {
        return counters;
    }

    public int hashCount() {
        return hashCount;
    }

    public int bitsPerCounter() {
        return bitsPerCounter;
    }

    /** Largest value a counter can hold: {@code 2^bitsPerCounter - 1}. */
    public int maximumCount() {
        return maximum;
    }

    public int payloadBytes() {
        return data.length;
    }

    byte[] payloadCopy() {
        return data.clone();
    }

    public void add(byte[] key) {
        int used = locate(key);
        for (int i = 0; i < used; i++) {
            int index = slots[i];
            int value = counterAt(index);
            if (value < maximum) {
                setCounterAt(index, value + 1);
            }
        }
    }

    public void remove(byte[] key) {
        int used = locate(key);
        for (int i = 0; i < used; i++) {
            int index = slots[i];
            int value = counterAt(index);
            if (value > 0) {
                setCounterAt(index, value - 1);
            }
        }
    }

    public boolean mightContain(byte[] key) {
        int used = locate(key);
        for (int i = 0; i < used; i++) {
            if (counterAt(slots[i]) == 0) {
                return false;
            }
        }
        return true;
    }

    int counterAt(int index) {
        checkIndex(index);
        int start = index * bitsPerCounter;
        int byteIndex = start >>> 3;
        int shift = start & 7;
        int value = data[byteIndex] & 0xff;
        if (shift + bitsPerCounter <= 8) {
            return (value >>> shift) & maximum;
        }
        int lowBits = 8 - shift;
        int next = data[byteIndex + 1] & 0xff;
        return ((value >>> shift) | (next << lowBits)) & maximum;
    }

    void setCounterAt(int index, int value) {
        checkIndex(index);
        if (value < 0 || value > maximum) {
            throw new IllegalArgumentException("counter out of range");
        }
        int start = index * bitsPerCounter;
        int byteIndex = start >>> 3;
        int shift = start & 7;
        if (shift + bitsPerCounter <= 8) {
            int cleared = (data[byteIndex] & 0xff) & ~(maximum << shift);
            data[byteIndex] = (byte) (cleared | (value << shift));
            return;
        }
        int lowBits = 8 - shift;
        int lowMask = (1 << lowBits) - 1;
        int clearedLow = (data[byteIndex] & 0xff) & ~(lowMask << shift);
        data[byteIndex] = (byte) (clearedLow | ((value & lowMask) << shift));
        int highBits = bitsPerCounter - lowBits;
        int highMask = (1 << highBits) - 1;
        int clearedHigh = (data[byteIndex + 1] & 0xff) & ~highMask;
        data[byteIndex + 1] = (byte) (clearedHigh | ((value >>> lowBits) & highMask));
    }

    /** Distinct double-hash positions for {@code key}, written into a fresh array. */
    int[] hashIndexes(byte[] key) {
        int used = locate(key);
        return Arrays.copyOf(slots, used);
    }

    private int locate(byte[] key) {
        Objects.requireNonNull(key, "key");
        long[] hash = Murmur3.hash128(key, 0);
        long combined = hash[0];
        long step = hash[1];
        int used = 0;
        for (int i = 0; i < hashCount; i++) {
            int index = (int) ((combined & Long.MAX_VALUE) % counters);
            combined += step;
            boolean seen = false;
            for (int previous = 0; previous < used; previous++) {
                if (slots[previous] == index) {
                    seen = true;
                    break;
                }
            }
            if (!seen) {
                slots[used] = index;
                used++;
            }
        }
        return used;
    }

    private void checkIndex(int index) {
        if (index < 0 || index >= counters) {
            throw new IndexOutOfBoundsException(index);
        }
    }
}
