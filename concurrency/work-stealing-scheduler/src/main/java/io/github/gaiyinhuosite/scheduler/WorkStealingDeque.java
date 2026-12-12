package io.github.gaiyinhuosite.scheduler;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReferenceArray;

/**
 * Single-owner, multi-thief deque in the Chase–Lev style (SPAA 2005).
 *
 * <p>The owner pushes and pops at {@code bottom} (LIFO). Any thread may steal at {@code top}
 * (FIFO). {@code top} and {@code bottom} are monotonic indexes. The live range is the half-open
 * interval {@code [top, bottom)}. Empty is {@code bottom == top}. Because the indexes are not
 * masked before the comparison, a full buffer ({@code bottom - top == capacity}) is distinct from
 * empty, and every slot may be occupied. The array grows by doubling before a push would make the
 * range longer than the array.
 *
 * <p>Only the thread that constructed the deque may call {@link #pushBottom} or {@link #popBottom}.
 * {@link #stealTop} is safe from any thread, including the owner. The deque object must be safely
 * published before another thread steals (thread start, a lock, or a volatile write).
 *
 * <h2>Memory order</h2>
 *
 * Indexes and slots use sequential consistency or release/acquire, which is what the corrected
 * algorithm needs on the Java Memory Model ("Correct and Efficient Work-Stealing for Weak Memory
 * Models", PPoPP 2013). The operations below are the fences; do not weaken them independently.
 *
 * <ul>
 *   <li><b>push</b> writes the slot with {@code setRelease}, then publishes {@code bottom} with a
 *       volatile store. A thief that sees the new {@code bottom} also sees the slot write.</li>
 *   <li><b>pop</b> publishes {@code bottom - 1} with a volatile store <em>before</em> it reads
 *       {@code top}. Java volatile accesses are sequentially consistent, so that store/load pair
 *       is the StoreLoad fence that stops a thief from missing the reserved bottom slot. If the
 *       range collapses to one element, owner and thief CAS {@code top}. Exactly one wins.</li>
 *   <li><b>steal</b> reads {@code top}, then {@code bottom}, then the array reference, then the
 *       slot. Those are volatile accesses in program order, so the slot load cannot float above
 *       the {@code bottom} load, and a volatile slot load cannot sink below the volatile CAS on
 *       {@code top}. A CAS that loses is retried. {@code null} means the deque was observed empty,
 *       not that a race was lost.</li>
 *   <li><b>grow</b> copies {@code [top, bottom)} into a doubled array with release stores, then
 *       publishes the new array with a volatile write, then the push publishes {@code bottom}.
 *       The old array is never written again, so a thief that still holds it can finish its CAS
 *       on a stable slot. The copy range is at most the old length, and the new length is double
 *       that, so two live indexes cannot land on the same new slot.</li>
 * </ul>
 *
 * <p>A volatile read of {@code top} can lag a concurrent steal. The true size never exceeds the
 * array length, so a larger observation is stale and the push spins until {@code top} catches up.
 * {@code top} only moves forward, so the CAS has no ABA problem. Overflow of the indexes is not
 * handled; a deque would have to push on the order of 2^63 times.
 *
 * <p>{@link #size()} and {@link #isEmpty()} are racy hints. After this thread is quiescent and
 * every thief has been joined, {@link #size()} is exact.
 *
 * @param <T> element type, never null
 */
public final class WorkStealingDeque<T> {

    static final int MAX_CAPACITY = 1 << 28;

    private final Thread owner = Thread.currentThread();
    private final AtomicLong top = new AtomicLong();

    private volatile long bottom;
    private volatile AtomicReferenceArray<Object> slots;

    public WorkStealingDeque() {
        this(16);
    }

    /**
     * @param initialCapacity power of two, from 2 through 2^28 inclusive
     */
    public WorkStealingDeque(int initialCapacity) {
        if (initialCapacity < 2 || initialCapacity > MAX_CAPACITY || !isPowerOfTwo(initialCapacity)) {
            throw new IllegalArgumentException(
                    "initialCapacity must be a power of two in [2, " + MAX_CAPACITY + "]");
        }
        this.slots = new AtomicReferenceArray<>(initialCapacity);
    }

    public void pushBottom(T item) {
        Objects.requireNonNull(item, "item");
        checkOwner();
        long b = bottom;
        AtomicReferenceArray<Object> array = slots;
        long t = top.get();
        while (b - t > array.length()) {
            Thread.onSpinWait();
            t = top.get();
        }
        if (b - t == array.length()) {
            array = grow(array, t, b);
            slots = array;
        }
        array.setRelease(index(array, b), item);
        bottom = b + 1L;
    }

    public T popBottom() {
        checkOwner();
        long b = bottom - 1L;
        AtomicReferenceArray<Object> array = slots;
        bottom = b;
        long t = top.get();
        if (b < t) {
            bottom = t;
            return null;
        }
        Object value = array.get(index(array, b));
        if (b > t) {
            return requireSlot(value);
        }
        if (!top.compareAndSet(t, t + 1L)) {
            value = null;
        }
        bottom = t + 1L;
        return value == null ? null : requireSlot(value);
    }

    /**
     * Takes the oldest element, retrying while another thief wins the race. Returns {@code null}
     * when the deque is observed empty. A concurrent {@link #pushBottom} may publish an element
     * immediately afterwards.
     */
    public T stealTop() {
        while (true) {
            long t = top.get();
            long b = bottom;
            if (b - t <= 0L) {
                return null;
            }
            AtomicReferenceArray<Object> array = slots;
            int slot = index(array, t);
            Object value = array.get(slot);
            if (!top.compareAndSet(t, t + 1L)) {
                Thread.onSpinWait();
                continue;
            }
            return requireSlot(value);
        }
    }

    /**
     * Racy size. Negative observations (a pop that has reserved an already-stolen slot) report 0.
     */
    public int size() {
        long n = bottom - top.get();
        if (n <= 0L) {
            return 0;
        }
        if (n > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        return (int) n;
    }

    /** Racy emptiness test. See {@link #size()}. */
    public boolean isEmpty() {
        return bottom <= top.get();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("pushBottom and popBottom belong to " + owner.getName());
        }
    }

    private AtomicReferenceArray<Object> grow(AtomicReferenceArray<Object> old, long t, long b) {
        int next = old.length() << 1;
        if (next <= 0 || next > MAX_CAPACITY) {
            throw new IllegalStateException("work-stealing deque capacity exceeded");
        }
        AtomicReferenceArray<Object> fresh = new AtomicReferenceArray<>(next);
        for (long i = t; i < b; i++) {
            fresh.setRelease(index(fresh, i), old.getAcquire(index(old, i)));
        }
        return fresh;
    }

    private static int index(AtomicReferenceArray<Object> array, long i) {
        return (int) (i & (array.length() - 1L));
    }

    private static boolean isPowerOfTwo(int value) {
        return (value & (value - 1)) == 0;
    }

    private T requireSlot(Object value) {
        if (value == null) {
            throw new IllegalStateException("missing deque slot");
        }
        return cast(value);
    }

    @SuppressWarnings("unchecked")
    private static <T> T cast(Object value) {
        return (T) value;
    }
}
