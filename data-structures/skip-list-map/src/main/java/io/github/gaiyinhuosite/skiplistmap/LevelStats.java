package io.github.gaiyinhuosite.skiplistmap;

import java.util.Arrays;
import java.util.Locale;
import java.util.Objects;

/**
 * How many towers of each height a skip list currently holds.
 *
 * <p>Height {@code 1} is the bottom lane that stores every key. A node of height {@code h} also
 * appears on lanes {@code 1} through {@code h}. {@link #averageHeight()} is the mean tower height;
 * with the usual coin-flip probability of one half it stays a little under {@code 2}.
 */
public final class LevelStats {

    private final int size;
    private final int height;
    private final int maxLevel;
    private final int[] exactCounts;
    private final double averageHeight;

    LevelStats(int height, int maxLevel, int[] countsByHeight) {
        Objects.requireNonNull(countsByHeight, "countsByHeight");
        if (maxLevel < 1) {
            throw new IllegalArgumentException("maxLevel " + maxLevel);
        }
        if (countsByHeight.length != maxLevel + 1) {
            throw new IllegalArgumentException("counts length " + countsByHeight.length);
        }
        if (countsByHeight[0] != 0) {
            throw new IllegalStateException("a tower cannot have height 0");
        }
        int total = 0;
        long weighted = 0L;
        int observed = 0;
        for (int tower = 1; tower <= maxLevel; tower++) {
            int count = countsByHeight[tower];
            if (count < 0) {
                throw new IllegalStateException("negative count at height " + tower);
            }
            total += count;
            weighted += (long) tower * count;
            if (count > 0) {
                observed = tower;
            }
        }
        if (total == 0) {
            if (height != 1) {
                throw new IllegalStateException("empty height " + height);
            }
        } else if (height != observed) {
            throw new IllegalStateException("height " + height + " but tallest tower is " + observed);
        }
        this.exactCounts = Arrays.copyOf(countsByHeight, countsByHeight.length);
        this.size = total;
        this.height = height;
        this.maxLevel = maxLevel;
        this.averageHeight = total == 0 ? 0.0d : (double) weighted / total;
    }

    /** Number of keys. */
    public int size() {
        return size;
    }

    /**
     * Highest lane that currently holds a node. An empty map reports {@code 1}, the same value as
     * {@link SkipListMap#height()}.
     */
    public int height() {
        return height;
    }

    /** Inclusive cap on a single tower. */
    public int maxLevel() {
        return maxLevel;
    }

    /** Mean tower height. An empty map reports {@code 0}. */
    public double averageHeight() {
        return averageHeight;
    }

    /** Nodes whose tower height is exactly {@code towerHeight} (1-based). */
    public int count(int towerHeight) {
        checkLevel(towerHeight);
        return exactCounts[towerHeight];
    }

    /** Nodes that appear on lane {@code level}, i.e. whose tower is at least that tall. */
    public int reaching(int level) {
        checkLevel(level);
        int total = 0;
        for (int tower = level; tower <= maxLevel; tower++) {
            total += exactCounts[tower];
        }
        return total;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof LevelStats stats)) {
            return false;
        }
        return size == stats.size
                && height == stats.height
                && maxLevel == stats.maxLevel
                && Double.doubleToLongBits(averageHeight) == Double.doubleToLongBits(stats.averageHeight)
                && Arrays.equals(exactCounts, stats.exactCounts);
    }

    @Override
    public int hashCode() {
        return 31 * Objects.hash(size, height, maxLevel, averageHeight) + Arrays.hashCode(exactCounts);
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder();
        text.append("size=").append(size);
        text.append(" height=").append(height);
        text.append(" maxLevel=").append(maxLevel);
        text.append(" averageHeight=");
        text.append(String.format(Locale.ROOT, "%.3f", averageHeight));
        text.append(" counts=");
        for (int tower = 1; tower <= height; tower++) {
            if (tower > 1) {
                text.append(',');
            }
            text.append(tower).append(':').append(exactCounts[tower]);
        }
        return text.toString();
    }

    private void checkLevel(int level) {
        if (level < 1 || level > maxLevel) {
            throw new IllegalArgumentException("level " + level + " is outside 1.." + maxLevel);
        }
    }
}
