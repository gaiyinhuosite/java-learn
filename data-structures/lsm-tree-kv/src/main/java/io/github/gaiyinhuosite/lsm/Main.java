package io.github.gaiyinhuosite.lsm;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Writes a few keys into a directory, flushes, scans, compacts, then reopens without flushing
 * the last two puts so they have to come back from the WAL.
 *
 * <p>With no argument the directory is a new temp directory. One argument uses that path.
 */
public final class Main {

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("usage: Main [directory]");
        }
        Path directory = args.length == 1 ? Path.of(args[0]) : Files.createTempDirectory("lsm-tree-kv-");
        System.out.println("dir " + directory.toAbsolutePath());
        try (LsmStore store = LsmStore.open(directory)) {
            store.put(utf8("apple"), utf8("red"));
            store.put(utf8("apricot"), utf8("orange"));
            store.put(utf8("banana"), utf8("yellow"));
            store.put(utf8("cherry"), utf8("red"));
            store.put(utf8("banana"), utf8("green"));
            store.delete(utf8("cherry"));
            store.flush();
            System.out.println("flushed sst=" + store.sstableCount()
                    + " apple=" + text(store.get(utf8("apple")))
                    + " banana=" + text(store.get(utf8("banana")))
                    + " cherry=" + text(store.get(utf8("cherry"))));
            store.put(utf8("date"), utf8("brown"));
            store.put(utf8("elderberry"), utf8("purple"));
            System.out.println("unflushed sst=" + store.sstableCount());
            System.out.println("scan [apricot, elderberry)");
            print(store.scan(utf8("apricot"), utf8("elderberry")));
            store.compact();
            System.out.println("compacted sst=" + store.sstableCount());
        }
        System.out.println("reopen");
        try (LsmStore store = LsmStore.open(directory)) {
            for (String key : List.of("apple", "apricot", "banana", "cherry", "date", "elderberry")) {
                System.out.println(key + " " + text(store.get(utf8(key))));
            }
            System.out.println("scan");
            print(store.scan(null, null));
        }
    }

    private static void print(List<Entry> entries) {
        for (Entry entry : entries) {
            System.out.println(text(entry.key()) + " " + text(entry.value()));
        }
    }

    private static byte[] utf8(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private static String text(byte[] data) {
        return data == null ? "null" : new String(data, StandardCharsets.UTF_8);
    }
}
