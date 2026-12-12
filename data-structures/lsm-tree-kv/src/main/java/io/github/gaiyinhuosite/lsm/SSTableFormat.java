package io.github.gaiyinhuosite.lsm;

import java.util.Locale;

/** Shared constants for the {@code sst-NNNNNN.sst} binary layout. */
final class SSTableFormat {

    static final byte[] MAGIC = {'L', 'S', 'M', 'S', 'S', 'T', '0', '1'};
    static final int FOOTER_LENGTH = 44;
    static final byte TOMBSTONE = 0;
    static final byte VALUE = 1;

    private SSTableFormat() {
    }

    static String fileName(long id) {
        return String.format(Locale.ROOT, "sst-%06d.sst", id);
    }
}
