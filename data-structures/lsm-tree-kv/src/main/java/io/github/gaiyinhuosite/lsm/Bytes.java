package io.github.gaiyinhuosite.lsm;

import java.util.Arrays;

/** Unsigned lexicographic order on byte arrays. Shorter keys sort first when the shared prefix matches. */
final class Bytes {

    private Bytes() {
    }

    static int compare(byte[] left, byte[] right) {
        int length = Math.min(left.length, right.length);
        for (int i = 0; i < length; i++) {
            int difference = (left[i] & 0xff) - (right[i] & 0xff);
            if (difference != 0) {
                return difference;
            }
        }
        return left.length - right.length;
    }

    static byte[] copy(byte[] data) {
        return Arrays.copyOf(data, data.length);
    }
}
