package io.github.gaiyinhuosite.bplustree;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Inserts keys until the root splits, scans a range, deletes, writes a snapshot, and reads it
 * back.
 *
 * <p>With no argument the file is a new temp file. One argument uses that path.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("usage: Main [file]");
        }
        Path file = args.length == 1
                ? Path.of(args[0])
                : Files.createTempFile("bplus-tree-", ".bpt");
        System.out.println("file " + file.toAbsolutePath());

        BPlusTree<Long, String> index = new BPlusTree<>(4);
        System.out.println("empty " + text(index.stats()));
        int height = index.height();
        for (long key = 1; key <= 32; key++) {
            index.put(Long.valueOf(key), "v" + key);
            if (index.height() != height) {
                height = index.height();
                System.out.println("split at " + key + " " + text(index.stats()));
            }
        }
        index.validateInvariants();
        System.out.println("inserted " + text(index.stats()));
        System.out.println("overwrite 8 -> " + index.put(Long.valueOf(8), "v8-new"));

        System.out.println("range [8, 14]");
        print(index.rangeScan(Long.valueOf(8), Long.valueOf(14)));

        for (long key : new long[] {1L, 2L, 3L, 4L, 16L, 17L, 18L, 32L}) {
            System.out.println("delete " + key + " -> " + index.delete(Long.valueOf(key)));
        }
        index.validateInvariants();
        System.out.println("after deletes " + text(index.stats()));

        BPlusTreeCodec.saveTo(index, file, BPlusTreeCodec.LONG_STRING);
        BPlusTree<Long, String> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING);
        loaded.validateInvariants();
        System.out.println("reloaded " + text(loaded.stats()));
        System.out.println("get 8 " + loaded.get(Long.valueOf(8)));
        System.out.println("get 1 " + loaded.get(Long.valueOf(1)));
        System.out.println("range [10, 20]");
        print(loaded.rangeScan(Long.valueOf(10), Long.valueOf(20)));
    }

    private static void print(List<BPlusTree.Entry<Long, String>> entries) {
        for (BPlusTree.Entry<Long, String> entry : entries) {
            System.out.println(entry.key() + " " + entry.value());
        }
    }

    private static String text(BPlusTree.Stats stats) {
        return "size=" + stats.size()
                + " height=" + stats.height()
                + " maxKeys=" + stats.maxKeys()
                + " minKeys=" + stats.minKeys()
                + " nodes=" + stats.nodeCount()
                + " leaves=" + stats.leafCount();
    }
}
