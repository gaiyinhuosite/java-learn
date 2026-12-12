package io.github.gaiyinhuosite.lsm;

/**
 * Knobs for the active memtable and for SSTables written after this store is opened.
 *
 * <p>Already written SSTables keep the block size and Bloom settings they were built with.
 * Those live in the file, not here.
 */
public final class Options {

    /** 1 MiB memtable, 4 KiB data blocks, 10 Bloom bits per key (about 1% false positives). */
    public static final Options DEFAULT = new Options(1024 * 1024, 4096, 10);

    private final int memTableFlushBytes;
    private final int blockSizeBytes;
    private final int bloomBitsPerKey;

    /**
     * @param memTableFlushBytes flush after the memtable's approximate size reaches this many bytes
     * @param blockSizeBytes target size of one SSTable data block; a single large entry may exceed it
     * @param bloomBitsPerKey bits reserved per key when a table is written
     */
    public Options(int memTableFlushBytes, int blockSizeBytes, int bloomBitsPerKey) {
        if (memTableFlushBytes < 64) {
            throw new IllegalArgumentException("memTableFlushBytes must be >= 64");
        }
        if (blockSizeBytes < 64) {
            throw new IllegalArgumentException("blockSizeBytes must be >= 64");
        }
        if (bloomBitsPerKey < 1 || bloomBitsPerKey > 32) {
            throw new IllegalArgumentException("bloomBitsPerKey must be between 1 and 32");
        }
        this.memTableFlushBytes = memTableFlushBytes;
        this.blockSizeBytes = blockSizeBytes;
        this.bloomBitsPerKey = bloomBitsPerKey;
    }

    public int memTableFlushBytes() {
        return memTableFlushBytes;
    }

    public int blockSizeBytes() {
        return blockSizeBytes;
    }

    public int bloomBitsPerKey() {
        return bloomBitsPerKey;
    }
}
