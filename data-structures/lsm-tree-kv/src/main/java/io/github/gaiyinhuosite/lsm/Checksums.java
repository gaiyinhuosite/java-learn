package io.github.gaiyinhuosite.lsm;

import java.util.zip.CRC32;

/** ISO-HDLC CRC-32, the same polynomial as {@link CRC32}. */
final class Checksums {

    private Checksums() {
    }

    static int crc32(byte[] data, int offset, int length) {
        CRC32 crc = new CRC32();
        crc.update(data, offset, length);
        return (int) crc.getValue();
    }
}
