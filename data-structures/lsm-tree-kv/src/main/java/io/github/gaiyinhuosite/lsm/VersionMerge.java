package io.github.gaiyinhuosite.lsm;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * K-way merge by key. The row with the highest sequence wins; a winning tombstone drops the key.
 * Sequences are unique, so the heap order among equal keys does not change the result.
 */
final class VersionMerge {

    private VersionMerge() {
    }

    interface ScanCursor {
        boolean valid();

        byte[] key();

        long sequence();

        /** Null when the current row is a tombstone. */
        byte[] value();

        void next();
    }

    static List<SstEntry> merge(List<ScanCursor> cursors) {
        PriorityQueue<ScanCursor> heap = new PriorityQueue<>(new KeyThenNewest());
        for (ScanCursor cursor : cursors) {
            if (cursor.valid()) {
                heap.add(cursor);
            }
        }
        List<SstEntry> merged = new ArrayList<>();
        while (!heap.isEmpty()) {
            ScanCursor first = heap.poll();
            byte[] key = Bytes.copy(first.key());
            long bestSequence = first.sequence();
            byte[] bestValue = copyValue(first.value());
            pushNext(heap, first);
            while (!heap.isEmpty() && Bytes.compare(heap.peek().key(), key) == 0) {
                ScanCursor other = heap.poll();
                if (other.sequence() > bestSequence) {
                    bestSequence = other.sequence();
                    bestValue = copyValue(other.value());
                }
                pushNext(heap, other);
            }
            if (bestValue != null) {
                merged.add(new SstEntry(key, bestSequence, bestValue));
            }
        }
        return merged;
    }

    private static void pushNext(PriorityQueue<ScanCursor> heap, ScanCursor cursor) {
        cursor.next();
        if (cursor.valid()) {
            heap.add(cursor);
        }
    }

    private static byte[] copyValue(byte[] value) {
        return value == null ? null : Bytes.copy(value);
    }

    private static final class KeyThenNewest implements Comparator<ScanCursor> {
        @Override
        public int compare(ScanCursor left, ScanCursor right) {
            int byKey = Bytes.compare(left.key(), right.key());
            if (byKey != 0) {
                return byKey;
            }
            return Long.compare(right.sequence(), left.sequence());
        }
    }
}
