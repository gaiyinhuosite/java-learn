package io.github.gaiyinhuosite.bplustree;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInput;
import java.io.DataInputStream;
import java.io.DataOutput;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.zip.CRC32;

/**
 * Full-snapshot persistence for a {@link BPlusTree}.
 *
 * <p>The file is big-endian. It starts with the magic integer {@code 0x42505431} ({@code BPT1}),
 * a version, a format id, {@code maxKeys}, the entry count, and the node count. Nodes follow in
 * preorder. The last four bytes are the ISO-HDLC CRC32 of everything before them. A bad magic,
 * version, format, or checksum is rejected, and so is a tree that fails
 * {@link BPlusTree#validateInvariants()}.
 *
 * <p>{@link #LONG_STRING} stores {@code long} keys and UTF-8 strings. {@link #STRING_BYTES}
 * stores UTF-8 string keys and raw {@code byte[]} values. A string or byte array is a 32-bit
 * length plus that many bytes. Malformed UTF-8 is rejected.
 */
public final class BPlusTreeCodec {

    /** {@code Long} keys and {@code String} values. Format id 1. */
    public static final IndexFormat<Long, String> LONG_STRING = new LongStringFormat();

    /** {@code String} keys and {@code byte[]} values. Format id 2. */
    public static final IndexFormat<String, byte[]> STRING_BYTES = new StringBytesFormat();

    private static final int MAGIC = 0x42505431;
    private static final int VERSION = 1;
    private static final int MAX_FILE_BYTES = 64 * 1024 * 1024;
    private static final int MAX_PAYLOAD_BYTES = 16 * 1024 * 1024;
    private static final int MAX_NODES = 1_000_000;
    private static final byte KIND_LEAF = 1;
    private static final byte KIND_INTERNAL = 2;

    private BPlusTreeCodec() {
    }

    public static <K extends Comparable<? super K>, V> void saveTo(
            BPlusTree<K, V> tree, Path path, IndexFormat<K, V> format) {
        Objects.requireNonNull(tree, "tree");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(format, "format");
        tree.validateInvariants();
        byte[] body = writeBody(tree, format);
        CRC32 crc = new CRC32();
        crc.update(body);
        byte[] bytes = new byte[body.length + 4];
        System.arraycopy(body, 0, bytes, 0, body.length);
        writeInt(bytes, body.length, (int) crc.getValue());
        writeAtomically(path, bytes);
    }

    public static <K extends Comparable<? super K>, V> BPlusTree<K, V> loadFrom(
            Path path, IndexFormat<K, V> format) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(format, "format");
        byte[] file = readFile(path);
        if (file.length < 28) {
            throw new BPlusTreeException("truncated index " + path);
        }
        int stored = readInt(file, file.length - 4);
        CRC32 crc = new CRC32();
        crc.update(file, 0, file.length - 4);
        if (stored != (int) crc.getValue()) {
            throw new BPlusTreeException("checksum mismatch");
        }
        byte[] body = new byte[file.length - 4];
        System.arraycopy(file, 0, body, 0, body.length);
        try {
            return readBody(body, format);
        } catch (EOFException exception) {
            throw new BPlusTreeException("truncated index " + path, exception);
        } catch (IOException exception) {
            throw new BPlusTreeException("cannot read index " + path, exception);
        }
    }

    private static <K extends Comparable<? super K>, V> byte[] writeBody(
            BPlusTree<K, V> tree, IndexFormat<K, V> format) {
        List<BPlusTree.Node<K, V>> order = new ArrayList<>();
        collect(tree.rootNode(), order);
        IdentityHashMap<BPlusTree.Node<K, V>, Integer> ids = new IdentityHashMap<>();
        for (int i = 0; i < order.size(); i++) {
            ids.put(order.get(i), Integer.valueOf(i));
        }
        try (ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                DataOutputStream out = new DataOutputStream(buffer)) {
            out.writeInt(MAGIC);
            out.writeInt(VERSION);
            out.writeInt(format.id());
            out.writeInt(tree.maxKeys());
            out.writeInt(tree.size());
            out.writeInt(order.size());
            for (int n = 0; n < order.size(); n++) {
                writeNode(out, order.get(n), ids, format);
            }
            out.flush();
            return buffer.toByteArray();
        } catch (IOException exception) {
            throw new BPlusTreeException("cannot encode index", exception);
        }
    }

    private static <K extends Comparable<? super K>, V> void writeNode(
            DataOutput out,
            BPlusTree.Node<K, V> node,
            IdentityHashMap<BPlusTree.Node<K, V>, Integer> ids,
            IndexFormat<K, V> format) throws IOException {
        if (node instanceof BPlusTree.Leaf<K, V> leaf) {
            out.writeByte(KIND_LEAF);
            out.writeInt(leaf.keys.size());
            for (int i = 0; i < leaf.keys.size(); i++) {
                format.writeKey(out, leaf.keys.get(i));
                format.writeValue(out, leaf.values.get(i));
            }
            out.writeInt(linkId(leaf.next, ids));
            return;
        }
        if (node instanceof BPlusTree.Internal<K, V> internal) {
            out.writeByte(KIND_INTERNAL);
            out.writeInt(internal.keys.size());
            for (int i = 0; i < internal.keys.size(); i++) {
                format.writeKey(out, internal.keys.get(i));
            }
            out.writeInt(internal.children.size());
            for (int i = 0; i < internal.children.size(); i++) {
                out.writeInt(idOf(internal.children.get(i), ids));
            }
            return;
        }
        throw new BPlusTreeException("unknown node");
    }

    private static <K, V> int linkId(
            BPlusTree.Node<K, V> node, IdentityHashMap<BPlusTree.Node<K, V>, Integer> ids) {
        if (node == null) {
            return -1;
        }
        return idOf(node, ids);
    }

    private static <K, V> int idOf(
            BPlusTree.Node<K, V> node, IdentityHashMap<BPlusTree.Node<K, V>, Integer> ids) {
        Integer id = ids.get(node);
        if (id == null) {
            throw new BPlusTreeException("node is not in the tree");
        }
        return id.intValue();
    }

    private static <K extends Comparable<? super K>, V> void collect(
            BPlusTree.Node<K, V> node, List<BPlusTree.Node<K, V>> order) {
        order.add(node);
        if (node instanceof BPlusTree.Internal<K, V> internal) {
            for (int i = 0; i < internal.children.size(); i++) {
                collect(internal.children.get(i), order);
            }
        }
    }

    private static <K extends Comparable<? super K>, V> BPlusTree<K, V> readBody(
            byte[] body, IndexFormat<K, V> format) throws IOException {
        DataInputStream in = new DataInputStream(new ByteArrayInputStream(body));
        int magic = in.readInt();
        if (magic != MAGIC) {
            throw new BPlusTreeException("bad magic");
        }
        int version = in.readInt();
        if (version != VERSION) {
            throw new BPlusTreeException("unsupported version " + version);
        }
        int formatId = in.readInt();
        if (formatId != format.id()) {
            throw new BPlusTreeException("format mismatch");
        }
        int maxKeys = in.readInt();
        if (maxKeys < 3) {
            throw new BPlusTreeException("invalid maxKeys " + maxKeys);
        }
        int entryCount = in.readInt();
        int nodeCount = in.readInt();
        if (entryCount < 0) {
            throw new BPlusTreeException("invalid entry count " + entryCount);
        }
        if (nodeCount < 1 || nodeCount > MAX_NODES) {
            throw new BPlusTreeException("invalid node count " + nodeCount);
        }
        List<BPlusTree.Node<K, V>> nodes = new ArrayList<>(nodeCount);
        List<int[]> childLinks = new ArrayList<>(nodeCount);
        int[] nextIndexes = new int[nodeCount];
        int counted = 0;
        for (int i = 0; i < nodeCount; i++) {
            nextIndexes[i] = -1;
            int kind = in.readUnsignedByte();
            int keyCount = in.readInt();
            if (keyCount < 0 || keyCount > maxKeys) {
                throw new BPlusTreeException("invalid key count " + keyCount);
            }
            if (kind == KIND_LEAF) {
                BPlusTree.Leaf<K, V> leaf = new BPlusTree.Leaf<>();
                for (int k = 0; k < keyCount; k++) {
                    leaf.keys.add(format.readKey(in));
                    leaf.values.add(format.readValue(in));
                }
                int next = in.readInt();
                if (next < -1) {
                    throw new BPlusTreeException("invalid leaf link " + next);
                }
                nextIndexes[i] = next;
                nodes.add(leaf);
                childLinks.add(null);
                counted += keyCount;
            } else if (kind == KIND_INTERNAL) {
                BPlusTree.Internal<K, V> internal = new BPlusTree.Internal<>();
                for (int k = 0; k < keyCount; k++) {
                    internal.keys.add(format.readKey(in));
                }
                int childCount = in.readInt();
                if (childCount != keyCount + 1) {
                    throw new BPlusTreeException("invalid child count " + childCount);
                }
                int[] links = new int[childCount];
                for (int c = 0; c < childCount; c++) {
                    links[c] = in.readInt();
                }
                nodes.add(internal);
                childLinks.add(links);
            } else {
                throw new BPlusTreeException("unknown node kind " + kind);
            }
        }
        if (in.read() != -1) {
            throw new BPlusTreeException("trailing bytes");
        }
        if (counted != entryCount) {
            throw new BPlusTreeException("entry count mismatch");
        }
        link(nodes, childLinks, nextIndexes);
        BPlusTree<K, V> tree = BPlusTree.restore(maxKeys, nodes.get(0), entryCount);
        try {
            tree.validateInvariants();
        } catch (IllegalStateException exception) {
            throw new BPlusTreeException("corrupt index structure: " + exception.getMessage(), exception);
        }
        return tree;
    }

    private static <K extends Comparable<? super K>, V> void link(
            List<BPlusTree.Node<K, V>> nodes, List<int[]> childLinks, int[] nextIndexes) {
        boolean[] seen = new boolean[nodes.size()];
        seen[0] = true;
        for (int i = 0; i < nodes.size(); i++) {
            int[] links = childLinks.get(i);
            if (links == null) {
                continue;
            }
            if (!(nodes.get(i) instanceof BPlusTree.Internal<K, V> internal)) {
                throw new BPlusTreeException("internal links on a leaf");
            }
            for (int childIndex : links) {
                if (childIndex <= 0 || childIndex >= nodes.size() || seen[childIndex]) {
                    throw new BPlusTreeException("invalid child index " + childIndex);
                }
                seen[childIndex] = true;
                BPlusTree.Node<K, V> child = nodes.get(childIndex);
                child.parent = internal;
                internal.children.add(child);
            }
        }
        for (int i = 1; i < nodes.size(); i++) {
            if (!seen[i]) {
                throw new BPlusTreeException("orphan node");
            }
        }
        for (int i = 0; i < nodes.size(); i++) {
            if (!(nodes.get(i) instanceof BPlusTree.Leaf<K, V> leaf)) {
                continue;
            }
            int nextIndex = nextIndexes[i];
            if (nextIndex == -1) {
                continue;
            }
            if (nextIndex < 0 || nextIndex >= nodes.size()) {
                throw new BPlusTreeException("invalid leaf link " + nextIndex);
            }
            if (!(nodes.get(nextIndex) instanceof BPlusTree.Leaf<K, V> next)) {
                throw new BPlusTreeException("leaf link target is not a leaf");
            }
            if (next.prev != null) {
                throw new BPlusTreeException("conflicting leaf predecessors");
            }
            leaf.next = next;
            next.prev = leaf;
        }
    }

    private static void writeAtomically(Path path, byte[] bytes) {
        Path absolute = path.toAbsolutePath();
        Path parent = absolute.getParent();
        Path temporary = siblingTemp(absolute);
        try {
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(temporary, bytes);
            try {
                Files.move(
                        temporary,
                        absolute,
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException exception) {
                Files.move(temporary, absolute, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            deleteQuietly(temporary, exception);
            throw new BPlusTreeException("cannot write index " + path, exception);
        }
    }

    private static Path siblingTemp(Path absolute) {
        Path name = absolute.getFileName();
        if (name == null) {
            throw new BPlusTreeException("cannot write index " + absolute);
        }
        return absolute.resolveSibling(name.toString() + ".tmp");
    }

    private static void deleteQuietly(Path temporary, IOException exception) {
        try {
            Files.deleteIfExists(temporary);
        } catch (IOException cleanup) {
            exception.addSuppressed(cleanup);
        }
    }

    private static byte[] readFile(Path path) {
        try {
            long size = Files.size(path);
            if (size > MAX_FILE_BYTES) {
                throw new BPlusTreeException("index is too large");
            }
            return Files.readAllBytes(path);
        } catch (BPlusTreeException exception) {
            throw exception;
        } catch (IOException exception) {
            throw new BPlusTreeException("cannot read index " + path, exception);
        }
    }

    private static int readInt(byte[] data, int offset) {
        return ((data[offset] & 0xff) << 24)
                | ((data[offset + 1] & 0xff) << 16)
                | ((data[offset + 2] & 0xff) << 8)
                | (data[offset + 3] & 0xff);
    }

    private static void writeInt(byte[] data, int offset, int value) {
        data[offset] = (byte) (value >>> 24);
        data[offset + 1] = (byte) (value >>> 16);
        data[offset + 2] = (byte) (value >>> 8);
        data[offset + 3] = (byte) value;
    }

    private static void writePayload(DataOutput out, byte[] bytes) throws IOException {
        if (bytes.length > MAX_PAYLOAD_BYTES) {
            throw new BPlusTreeException("value exceeds " + MAX_PAYLOAD_BYTES + " bytes");
        }
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static byte[] readPayload(DataInput in) throws IOException {
        int length = in.readInt();
        if (length < 0 || length > MAX_PAYLOAD_BYTES) {
            throw new BPlusTreeException("invalid byte length " + length);
        }
        byte[] bytes = new byte[length];
        in.readFully(bytes);
        return bytes;
    }

    private static String decodeUtf8(byte[] bytes) {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        try {
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException exception) {
            throw new BPlusTreeException("invalid UTF-8", exception);
        }
    }

    /**
     * How keys and values of one index are written. The built-in constants are the supported
     * formats; the id is stored in the file and checked on load.
     */
    public abstract static class IndexFormat<K, V> {
        IndexFormat() {
        }

        public abstract int id();

        abstract void writeKey(DataOutput out, K key) throws IOException;

        abstract void writeValue(DataOutput out, V value) throws IOException;

        abstract K readKey(DataInput in) throws IOException;

        abstract V readValue(DataInput in) throws IOException;
    }

    private static final class LongStringFormat extends IndexFormat<Long, String> {
        @Override
        public int id() {
            return 1;
        }

        @Override
        void writeKey(DataOutput out, Long key) throws IOException {
            out.writeLong(key.longValue());
        }

        @Override
        void writeValue(DataOutput out, String value) throws IOException {
            writePayload(out, value.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        Long readKey(DataInput in) throws IOException {
            return Long.valueOf(in.readLong());
        }

        @Override
        String readValue(DataInput in) throws IOException {
            return decodeUtf8(readPayload(in));
        }
    }

    private static final class StringBytesFormat extends IndexFormat<String, byte[]> {
        @Override
        public int id() {
            return 2;
        }

        @Override
        void writeKey(DataOutput out, String key) throws IOException {
            writePayload(out, key.getBytes(StandardCharsets.UTF_8));
        }

        @Override
        void writeValue(DataOutput out, byte[] value) throws IOException {
            writePayload(out, value);
        }

        @Override
        String readKey(DataInput in) throws IOException {
            return decodeUtf8(readPayload(in));
        }

        @Override
        byte[] readValue(DataInput in) throws IOException {
            return readPayload(in);
        }
    }
}
