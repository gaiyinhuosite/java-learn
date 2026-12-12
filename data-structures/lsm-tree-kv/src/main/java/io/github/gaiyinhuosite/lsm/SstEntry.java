package io.github.gaiyinhuosite.lsm;

/** One row about to be written into an SSTable. A null value is a tombstone. */
record SstEntry(byte[] key, long sequence, byte[] value) {
}
