package io.github.gaiyinhuosite.bplustree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;

/**
 * In-memory B+ tree map.
 *
 * <p>Every key and value lives in a leaf. Internal nodes store separator keys only: the key at
 * index {@code i} is the smallest key in child {@code i + 1}, and a search for an equal key goes
 * to that right child. Leaves are doubly linked, so {@link #rangeScan} finds the first leaf in
 * O(log n) and then walks K matches, O(log n + K).
 *
 * <p>{@code maxKeys} is the most keys a node may hold, at least 3. Every node except the root
 * keeps at least {@code maxKeys / 2} keys. A full node splits and may promote a new root.
 * Deletion borrows from a sibling when that sibling can spare a key, otherwise merges, then
 * drops the root when an internal root has no keys left.
 *
 * <p>Not thread-safe. Null keys and values are rejected, so null from {@link #get} or
 * {@link #delete} means the key is absent. Order is {@link Comparable#compareTo}.
 */
public final class BPlusTree<K extends Comparable<? super K>, V> {

    private final int maxKeys;
    private final int minimumKeys;
    private Node<K, V> root;
    private int size;

    public BPlusTree(int maxKeys) {
        if (maxKeys < 3) {
            throw new IllegalArgumentException("maxKeys must be >= 3");
        }
        this.maxKeys = maxKeys;
        this.minimumKeys = maxKeys / 2;
        this.root = new Leaf<>();
    }

    /** Maximum keys in one node. */
    public int maxKeys() {
        return maxKeys;
    }

    /** Minimum keys in a non-root node: {@code maxKeys / 2}. */
    public int minKeys() {
        return minimumKeys;
    }

    public int size() {
        return size;
    }

    public boolean isEmpty() {
        return size == 0;
    }

    /** Leaf depth of the leftmost path. An empty tree is a single leaf and reports 1. */
    public int height() {
        int height = 1;
        Node<K, V> node = root;
        for (int guard = 0; node instanceof Internal<K, V> internal; guard++) {
            if (internal.children.isEmpty() || guard > 128) {
                throw new IllegalStateException("corrupt internal path");
            }
            node = internal.children.get(0);
            height++;
        }
        return height;
    }

    public int nodeCount() {
        return countNodes(root);
    }

    public int leafCount() {
        return countLeaves(root);
    }

    public Stats stats() {
        return new Stats(size, height(), maxKeys, minimumKeys, nodeCount(), leafCount());
    }

    public V get(K key) {
        Objects.requireNonNull(key, "key");
        Leaf<K, V> leaf = findLeaf(key);
        int found = Collections.binarySearch(leaf.keys, key);
        if (found < 0) {
            return null;
        }
        return leaf.values.get(found);
    }

    /** Inserts or overwrites. Returns the previous value, or null if the key is new. */
    public V put(K key, V value) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        return insert(root, key, value);
    }

    /** Removes {@code key}. Returns the old value, or null if it was absent. */
    public V delete(K key) {
        Objects.requireNonNull(key, "key");
        return deleteFrom(root, key);
    }

    /**
     * Inclusive range, in key order, O(log n + K). Empty when {@code fromInclusive}
     * compares greater than {@code toInclusive}. The list is a new snapshot; values are the
     * references stored in the tree.
     */
    public List<Entry<K, V>> rangeScan(K fromInclusive, K toInclusive) {
        Objects.requireNonNull(fromInclusive, "fromInclusive");
        Objects.requireNonNull(toInclusive, "toInclusive");
        if (fromInclusive.compareTo(toInclusive) > 0) {
            return List.of();
        }
        List<Entry<K, V>> result = new ArrayList<>();
        Leaf<K, V> leaf = findLeaf(fromInclusive);
        while (leaf != null) {
            for (int i = 0; i < leaf.keys.size(); i++) {
                K key = leaf.keys.get(i);
                if (key.compareTo(fromInclusive) < 0) {
                    continue;
                }
                if (key.compareTo(toInclusive) > 0) {
                    return List.copyOf(result);
                }
                result.add(new Entry<>(key, leaf.values.get(i)));
            }
            leaf = leaf.next;
        }
        return List.copyOf(result);
    }

    /**
     * Checks sorted keys, fill bounds, one shared leaf depth, separator keys equal to the
     * minimum of the subtree on their right, and the doubly linked leaf chain.
     */
    public void validateInvariants() {
        CheckState<K, V> state = new CheckState<>();
        K minimum = check(root, null, 1, null, null, state);
        if (state.leaves.isEmpty()) {
            fail("no leaves");
        }
        if (size == 0) {
            if (minimum != null || state.entries != 0) {
                fail("empty tree still has keys");
            }
        } else if (minimum == null || state.entries != size) {
            fail("size " + size + " but leaves hold " + state.entries);
        }
        Leaf<K, V> previous = null;
        K previousKey = null;
        for (int i = 0; i < state.leaves.size(); i++) {
            Leaf<K, V> leaf = state.leaves.get(i);
            if (leaf.prev != previous) {
                fail("leaf prev");
            }
            if (previous != null && previous.next != leaf) {
                fail("leaf next");
            }
            if (!leaf.keys.isEmpty()) {
                if (previousKey != null && previousKey.compareTo(leaf.keys.get(0)) >= 0) {
                    fail("leaf chain out of order");
                }
                previousKey = leaf.keys.get(leaf.keys.size() - 1);
            }
            previous = leaf;
        }
        if (previous.next != null) {
            fail("last leaf next");
        }
    }

    private V insert(Node<K, V> node, K key, V value) {
        if (node instanceof Leaf<K, V> leaf) {
            return insertLeaf(leaf, key, value);
        }
        if (node instanceof Internal<K, V> internal) {
            return insert(internal.children.get(childSlot(internal, key)), key, value);
        }
        return fail("unknown node");
    }

    private V insertLeaf(Leaf<K, V> leaf, K key, V value) {
        int found = Collections.binarySearch(leaf.keys, key);
        if (found >= 0) {
            return leaf.values.set(found, value);
        }
        int index = -found - 1;
        leaf.keys.add(index, key);
        leaf.values.add(index, value);
        size++;
        if (leaf.keys.size() > maxKeys) {
            splitLeaf(leaf);
        } else if (index == 0) {
            updateMinAbove(leaf);
        }
        return null;
    }

    private void splitLeaf(Leaf<K, V> leaf) {
        int mid = leaf.keys.size() / 2;
        Leaf<K, V> right = new Leaf<>();
        for (int i = mid; i < leaf.keys.size(); i++) {
            right.keys.add(leaf.keys.get(i));
            right.values.add(leaf.values.get(i));
        }
        int extra = leaf.keys.size() - mid;
        for (int i = 0; i < extra; i++) {
            leaf.keys.remove(leaf.keys.size() - 1);
            leaf.values.remove(leaf.values.size() - 1);
        }
        right.next = leaf.next;
        if (right.next != null) {
            right.next.prev = right;
        }
        right.prev = leaf;
        leaf.next = right;
        if (leaf.keys.size() < minimumKeys || right.keys.isEmpty()) {
            throw new IllegalStateException("leaf split underflow");
        }
        updateMinAbove(leaf);
        insertIntoParent(leaf, right.keys.get(0), right);
    }

    private void insertIntoParent(Node<K, V> left, K key, Node<K, V> right) {
        Internal<K, V> parent = left.parent;
        if (parent == null) {
            Internal<K, V> created = new Internal<>();
            created.keys.add(key);
            created.children.add(left);
            created.children.add(right);
            left.parent = created;
            right.parent = created;
            root = created;
            return;
        }
        int index = childIndex(parent, left);
        parent.keys.add(index, key);
        parent.children.add(index + 1, right);
        right.parent = parent;
        if (parent.keys.size() > maxKeys) {
            splitInternal(parent);
        }
    }

    private void splitInternal(Internal<K, V> node) {
        int promoteIndex = (node.keys.size() - 1) / 2;
        K promote = node.keys.get(promoteIndex);
        Internal<K, V> right = new Internal<>();
        for (int i = promoteIndex + 1; i < node.keys.size(); i++) {
            right.keys.add(node.keys.get(i));
        }
        for (int i = promoteIndex + 1; i < node.children.size(); i++) {
            Node<K, V> child = node.children.get(i);
            child.parent = right;
            right.children.add(child);
        }
        while (node.keys.size() > promoteIndex) {
            node.keys.remove(node.keys.size() - 1);
        }
        while (node.children.size() > promoteIndex + 1) {
            node.children.remove(node.children.size() - 1);
        }
        if (node.keys.size() < minimumKeys
                || right.keys.size() < minimumKeys
                || node.children.size() != node.keys.size() + 1
                || right.children.size() != right.keys.size() + 1) {
            throw new IllegalStateException("internal split broke the node shape");
        }
        insertIntoParent(node, promote, right);
    }

    private V deleteFrom(Node<K, V> node, K key) {
        if (node instanceof Leaf<K, V> leaf) {
            int found = Collections.binarySearch(leaf.keys, key);
            if (found < 0) {
                return null;
            }
            V removed = leaf.values.remove(found);
            leaf.keys.remove(found);
            size--;
            if (leaf != root && leaf.keys.size() < minimumKeys) {
                rebalanceLeaf(leaf);
            } else if (found == 0) {
                updateMinAbove(leaf);
            }
            return removed;
        }
        if (node instanceof Internal<K, V> internal) {
            return deleteFrom(internal.children.get(childSlot(internal, key)), key);
        }
        return fail("unknown node");
    }

    private void rebalanceLeaf(Leaf<K, V> leaf) {
        Internal<K, V> parent = leaf.parent;
        int index = childIndex(parent, leaf);
        Leaf<K, V> left = index > 0 ? leafChild(parent, index - 1) : null;
        Leaf<K, V> right = index + 1 < parent.children.size() ? leafChild(parent, index + 1) : null;
        if (left != null && left.keys.size() > minimumKeys) {
            int last = left.keys.size() - 1;
            leaf.keys.add(0, left.keys.remove(last));
            leaf.values.add(0, left.values.remove(last));
            parent.keys.set(index - 1, leaf.keys.get(0));
            checkFilled(left);
            checkFilled(leaf);
            return;
        }
        if (right != null && right.keys.size() > minimumKeys) {
            leaf.keys.add(right.keys.remove(0));
            leaf.values.add(right.values.remove(0));
            parent.keys.set(index, right.keys.get(0));
            updateMinAbove(leaf);
            checkFilled(right);
            checkFilled(leaf);
            return;
        }
        if (left != null) {
            left.keys.addAll(leaf.keys);
            left.values.addAll(leaf.values);
            Leaf<K, V> following = leaf.next;
            left.next = following;
            if (following != null) {
                following.prev = left;
            }
            leaf.next = null;
            leaf.prev = null;
            leaf.keys.clear();
            leaf.values.clear();
            parent.keys.remove(index - 1);
            parent.children.remove(index);
            leaf.parent = null;
            checkFilled(left);
            repairUpward(parent);
            return;
        }
        if (right == null) {
            throw new IllegalStateException("underfull leaf without a sibling");
        }
        leaf.keys.addAll(right.keys);
        leaf.values.addAll(right.values);
        Leaf<K, V> following = right.next;
        leaf.next = following;
        if (following != null) {
            following.prev = leaf;
        }
        right.next = null;
        right.prev = null;
        right.keys.clear();
        right.values.clear();
        parent.keys.remove(index);
        parent.children.remove(index + 1);
        right.parent = null;
        updateMinAbove(leaf);
        checkFilled(leaf);
        repairUpward(parent);
    }

    private void rebalanceInternal(Internal<K, V> node) {
        Internal<K, V> parent = node.parent;
        if (parent == null) {
            throw new IllegalStateException("cannot rebalance the root");
        }
        int index = childIndex(parent, node);
        Internal<K, V> left = index > 0 ? internalChild(parent, index - 1) : null;
        Internal<K, V> right = index + 1 < parent.children.size() ? internalChild(parent, index + 1) : null;
        if (left != null && left.keys.size() > minimumKeys) {
            K down = parent.keys.get(index - 1);
            K up = left.keys.remove(left.keys.size() - 1);
            Node<K, V> moved = left.children.remove(left.children.size() - 1);
            node.keys.add(0, down);
            node.children.add(0, moved);
            moved.parent = node;
            parent.keys.set(index - 1, up);
            checkFilled(left);
            checkFilled(node);
            return;
        }
        if (right != null && right.keys.size() > minimumKeys) {
            K down = parent.keys.get(index);
            K up = right.keys.remove(0);
            Node<K, V> moved = right.children.remove(0);
            node.keys.add(down);
            node.children.add(moved);
            moved.parent = node;
            parent.keys.set(index, up);
            checkFilled(right);
            checkFilled(node);
            return;
        }
        if (left != null) {
            left.keys.add(parent.keys.remove(index - 1));
            left.keys.addAll(node.keys);
            for (int i = 0; i < node.children.size(); i++) {
                Node<K, V> child = node.children.get(i);
                child.parent = left;
                left.children.add(child);
            }
            node.keys.clear();
            node.children.clear();
            parent.children.remove(index);
            node.parent = null;
            checkFilled(left);
            repairUpward(parent);
            return;
        }
        if (right == null) {
            throw new IllegalStateException("underfull internal node without a sibling");
        }
        node.keys.add(parent.keys.remove(index));
        node.keys.addAll(right.keys);
        for (int i = 0; i < right.children.size(); i++) {
            Node<K, V> child = right.children.get(i);
            child.parent = node;
            node.children.add(child);
        }
        right.keys.clear();
        right.children.clear();
        parent.children.remove(index + 1);
        right.parent = null;
        checkFilled(node);
        repairUpward(parent);
    }

    /** Drops a level when the root has one child, or rebalances a non-root that is too empty. */
    private void repairUpward(Internal<K, V> node) {
        if (node.keys.isEmpty()) {
            if (node == root) {
                if (node.children.size() != 1) {
                    throw new IllegalStateException("empty root has " + node.children.size() + " children");
                }
                root = node.children.get(0);
                root.parent = null;
                return;
            }
            rebalanceInternal(node);
            return;
        }
        if (node != root && node.keys.size() < minimumKeys) {
            rebalanceInternal(node);
        }
    }

    /**
     * The separator stored above this leaf is the leaf's minimum key. After that minimum
     * changes, walk up while this subtree is the leftmost child and refresh the first
     * separator that actually points at it.
     */
    private void updateMinAbove(Leaf<K, V> leaf) {
        if (leaf.keys.isEmpty()) {
            return;
        }
        K minimum = leaf.keys.get(0);
        Node<K, V> node = leaf;
        while (node.parent != null) {
            Internal<K, V> parent = node.parent;
            int index = childIndex(parent, node);
            if (index > 0) {
                parent.keys.set(index - 1, minimum);
                return;
            }
            node = parent;
        }
    }

    private void checkFilled(Node<K, V> node) {
        int keys = keyCount(node);
        if (keys < minimumKeys || keys > maxKeys) {
            throw new IllegalStateException("node has " + keys + " keys after rebalance");
        }
    }

    private static <K, V> int keyCount(Node<K, V> node) {
        if (node instanceof Leaf<K, V> leaf) {
            return leaf.keys.size();
        }
        if (node instanceof Internal<K, V> internal) {
            return internal.keys.size();
        }
        throw new IllegalStateException("unknown node");
    }

    private Leaf<K, V> findLeaf(K key) {
        Node<K, V> node = root;
        while (node instanceof Internal<K, V> internal) {
            node = internal.children.get(childSlot(internal, key));
        }
        if (node instanceof Leaf<K, V> leaf) {
            return leaf;
        }
        return fail("unknown node");
    }

    /** Child that holds {@code key}. An equal separator belongs to the right child. */
    private int childSlot(Internal<K, V> node, K key) {
        int low = 0;
        int high = node.keys.size();
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (key.compareTo(node.keys.get(mid)) < 0) {
                high = mid;
            } else {
                low = mid + 1;
            }
        }
        return low;
    }

    /** Identity match. Nodes do not override {@code equals}. */
    private int childIndex(Internal<K, V> parent, Node<K, V> child) {
        int index = parent.children.indexOf(child);
        if (index < 0) {
            throw new IllegalStateException("child missing from parent");
        }
        return index;
    }

    private Leaf<K, V> leafChild(Internal<K, V> parent, int index) {
        Node<K, V> child = parent.children.get(index);
        if (child instanceof Leaf<K, V> leaf) {
            return leaf;
        }
        throw new IllegalStateException("expected a leaf sibling");
    }

    private Internal<K, V> internalChild(Internal<K, V> parent, int index) {
        Node<K, V> child = parent.children.get(index);
        if (child instanceof Internal<K, V> internal) {
            return internal;
        }
        throw new IllegalStateException("expected an internal sibling");
    }

    private K check(
            Node<K, V> node,
            Internal<K, V> parent,
            int depth,
            K lower,
            K upper,
            CheckState<K, V> state) {
        if (depth > 128) {
            return fail("tree is too tall");
        }
        if (state.seen.put(node, Boolean.TRUE) != null) {
            return fail("cycle");
        }
        if (node.parent != parent) {
            return fail("parent link");
        }
        if (node instanceof Leaf<K, V> leaf) {
            return checkLeaf(leaf, depth, lower, upper, state);
        }
        if (node instanceof Internal<K, V> internal) {
            return checkInternal(internal, depth, lower, upper, state);
        }
        return fail("unknown node");
    }

    private K checkLeaf(Leaf<K, V> leaf, int depth, K lower, K upper, CheckState<K, V> state) {
        if (leaf.keys.size() != leaf.values.size()) {
            return fail("leaf key/value size");
        }
        checkFill(leaf, leaf.keys.size());
        if (state.leafDepth < 0) {
            state.leafDepth = depth;
        } else if (state.leafDepth != depth) {
            return fail("uneven leaf depth");
        }
        K previous = null;
        for (int i = 0; i < leaf.keys.size(); i++) {
            K key = leaf.keys.get(i);
            if (key == null || leaf.values.get(i) == null) {
                return fail("null entry");
            }
            if (previous != null && previous.compareTo(key) >= 0) {
                return fail("leaf keys out of order");
            }
            if (!aboveLower(key, lower) || !belowUpper(key, upper)) {
                return fail("key " + key + " outside [" + lower + ", " + upper + ")");
            }
            previous = key;
        }
        state.entries += leaf.keys.size();
        state.leaves.add(leaf);
        if (leaf.keys.isEmpty()) {
            return null;
        }
        return leaf.keys.get(0);
    }

    private K checkInternal(Internal<K, V> node, int depth, K lower, K upper, CheckState<K, V> state) {
        checkFill(node, node.keys.size());
        if (node.keys.isEmpty()) {
            return fail("internal node has no keys");
        }
        if (node.children.size() != node.keys.size() + 1) {
            return fail("child count");
        }
        K subtreeMin = null;
        for (int i = 0; i < node.children.size(); i++) {
            Node<K, V> child = node.children.get(i);
            if (child == null) {
                return fail("null child");
            }
            K childLower = i == 0 ? lower : node.keys.get(i - 1);
            K childUpper = i == node.keys.size() ? upper : node.keys.get(i);
            K childMin = check(child, node, depth + 1, childLower, childUpper, state);
            if (i == 0) {
                subtreeMin = childMin;
            } else {
                K separator = node.keys.get(i - 1);
                if (separator == null) {
                    return fail("null separator");
                }
                if (i > 1 && node.keys.get(i - 2).compareTo(separator) >= 0) {
                    return fail("internal keys out of order");
                }
                if (!aboveLower(separator, lower) || !belowUpper(separator, upper)) {
                    return fail("separator out of range");
                }
                if (childMin == null || childMin.compareTo(separator) != 0) {
                    return fail("separator " + separator + " != subtree min " + childMin);
                }
            }
        }
        return subtreeMin;
    }

    private void checkFill(Node<K, V> node, int keys) {
        if (keys > maxKeys) {
            fail("overfull");
        }
        if (node != root && keys < minimumKeys) {
            fail("underfull");
        }
    }

    private boolean aboveLower(K key, K lower) {
        return lower == null || key.compareTo(lower) >= 0;
    }

    private boolean belowUpper(K key, K upper) {
        return upper == null || key.compareTo(upper) < 0;
    }

    private int countNodes(Node<K, V> node) {
        if (node instanceof Internal<K, V> internal) {
            int count = 1;
            for (int i = 0; i < internal.children.size(); i++) {
                count += countNodes(internal.children.get(i));
            }
            return count;
        }
        return 1;
    }

    private int countLeaves(Node<K, V> node) {
        if (node instanceof Internal<K, V> internal) {
            int count = 0;
            for (int i = 0; i < internal.children.size(); i++) {
                count += countLeaves(internal.children.get(i));
            }
            return count;
        }
        return 1;
    }

    private <T> T fail(String message) {
        throw new IllegalStateException(message + " :: " + snapshot());
    }

    private String snapshot() {
        StringBuilder text = new StringBuilder();
        int[] budget = {24};
        IdentityHashMap<Node<K, V>, Boolean> seen = new IdentityHashMap<>();
        append(root, text, seen, budget);
        if (budget[0] == 0) {
            text.append("...");
        }
        return text.toString();
    }

    private void append(
            Node<K, V> node,
            StringBuilder text,
            IdentityHashMap<Node<K, V>, Boolean> seen,
            int[] budget) {
        if (node == null) {
            text.append("null");
            return;
        }
        if (budget[0] <= 0) {
            return;
        }
        if (seen.put(node, Boolean.TRUE) != null) {
            text.append("cycle");
            return;
        }
        budget[0]--;
        if (node instanceof Leaf<K, V> leaf) {
            text.append("L").append(leaf.keys);
            return;
        }
        if (node instanceof Internal<K, V> internal) {
            text.append("I").append(internal.keys).append('(');
            for (int i = 0; i < internal.children.size(); i++) {
                if (i > 0) {
                    text.append('|');
                }
                append(internal.children.get(i), text, seen, budget);
            }
            text.append(')');
        }
    }

    Node<K, V> rootNode() {
        return root;
    }

    static <K extends Comparable<? super K>, V> BPlusTree<K, V> restore(int maxKeys, Node<K, V> root, int size) {
        BPlusTree<K, V> tree = new BPlusTree<>(maxKeys);
        tree.root = Objects.requireNonNull(root, "root");
        if (size < 0) {
            throw new IllegalArgumentException("size");
        }
        tree.size = size;
        return tree;
    }

    /** One stored mapping. Equality uses the value's {@code equals}. */
    public record Entry<K, V>(K key, V value) {
    }

    /** A point-in-time summary. {@code height} is 1 for a single leaf, including an empty tree. */
    public record Stats(int size, int height, int maxKeys, int minKeys, int nodeCount, int leafCount) {
    }

    /** Package-private so the codec can write the bytes. Not a public type. */
    abstract static class Node<K, V> {
        Internal<K, V> parent;
    }

    static final class Leaf<K, V> extends Node<K, V> {
        final ArrayList<K> keys = new ArrayList<>();
        final ArrayList<V> values = new ArrayList<>();
        Leaf<K, V> prev;
        Leaf<K, V> next;
    }

    static final class Internal<K, V> extends Node<K, V> {
        final ArrayList<K> keys = new ArrayList<>();
        final ArrayList<Node<K, V>> children = new ArrayList<>();
    }

    private static final class CheckState<K, V> {
        final IdentityHashMap<Node<K, V>, Boolean> seen = new IdentityHashMap<>();
        final List<Leaf<K, V>> leaves = new ArrayList<>();
        int leafDepth = -1;
        int entries;
    }
}
