# 跳表有序映射

Generic skip list map. Natural order or a comparator, range queries, level statistics, and a read-write lock wrapper.

## 做什么

内存里的有序映射。每个节点一座随机高度的指针塔，查找从最高层往下跳，期望 O(log n)。底层（`L1`）是包含全部键的有序链表，上面的层是快速通道。

`SkipListMap` 不保证线程安全。键和值都不能是 `null`，所以 `get` / `remove` 返回 `null` 就是没有这个键。比较用构造时传入的 `Comparator`；传入 `null` 就是键的自然顺序，键这时必须实现 `Comparable`。`compare` 返回 0 就当成同一个键，覆盖时保留原来的键对象，只换值。这和 `TreeMap` 一样，不要求比较器和 `equals` 一致。

层高从 1 开始，还没到上限时以概率 `1/2` 再加一层，上限是 32。只在插入新键时掷骰子。同一个种子、同一串新键的插入顺序，塔的形状可以复现。覆盖和删除不消耗随机数。

`ConcurrentSkipListMapLite` 用一把非公平的 `ReentrantReadWriteLock` 包住同一份结构。查询走读锁，插入、删除、清空走写锁。单次调用相对其他调用是原子的；先查再改这种跨多次调用的动作不是一个临界区。

## 结构

空表只有头节点，高度记为 1，`L1` 上没有任何键。插入 `1..16`、种子 `42` 时，一次运行的形状是：

```
L4: HEAD -> 5
L3: HEAD -> 3 -> 5 -> 8 -> 15
L2: HEAD -> 3 -> 5 -> 7 -> 8 -> 9 -> 10 -> 15 -> 16
L1: HEAD -> 1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8 -> 9 -> 10 -> 11 -> 12 -> 13 -> 14 -> 15 -> 16
```

`5` 的塔高是 4，所以四层都能看见它。`4` 的塔高是 1，只出现在 `L1`。查找 `9` 从最高层的头节点出发：`L4` 只有 `5`，`5 < 9`，右边没有了，落到 `L3` 并停在 `5`。`L3` 上继续向右，经过 `8`，下一个是 `15`，`15 > 9`，落到 `L2` 并停在 `8`。`L2` 的下一个就是 `9`。

层高 `H` 满足 `P(H >= 1) = 1`，`P(H >= k) = 2^(1-k)`（碰到 32 层之前）。因此 `P(H = k) = 2^(-k)`。第 `k` 层大约有 `n / 2^(k-1)` 个节点。每个节点的指针个数期望小于 2，平均塔高也小于 2。上面那张图的统计是 `counts=1:8,2:4,3:3,4:1`，平均高度 `1.813`。

## 怎么跑

```bash
mvn test
```

和 CI 一样，编译打开 `-Xlint:all -Werror`：

```bash
mvn -B -ntp verify
```

演示会打印层级图、邻键、开闭区间、和 `TreeMap` 的小规模耗时，以及 4 个线程分片插入。不接受参数。层级图和区间由种子固定；毫秒数随机器变化。

```bash
mvn -q -DskipTests compile exec:java
```

```
structure seed=42 size=16 height=4
L4: HEAD -> 5
L3: HEAD -> 3 -> 5 -> 8 -> 15
L2: HEAD -> 3 -> 5 -> 7 -> 8 -> 9 -> 10 -> 15 -> 16
L1: HEAD -> 1 -> 2 -> 3 -> 4 -> 5 -> 6 -> 7 -> 8 -> 9 -> 10 -> 11 -> 12 -> 13 -> 14 -> 15 -> 16
stats size=16 height=4 maxLevel=32 averageHeight=1.813 counts=1:8,2:4,3:3,4:1
navigation
first 1=v1
last 16=v16
floor(8) 8=v8
ceiling(8) 8=v8
lower(8) 7=v7
higher(8) 9=v9
floor(0) null
ceiling(17) null
lower(1) null
higher(16) null
subMap [4, 8)
4=v4
5=v5
6=v6
7=v7
subMap (4, 8]
5=v5
6=v6
7=v7
8=v8
compare keys=20000 warmup=2000 range=[5000, 15000) hits=10000
skip put 18.801 ms
tree put 9.182 ms
skip get 11.552 ms
tree get 4.653 ms
skip subMap 2.103 ms hits=10000
tree subMap 3.733 ms hits=10000
concurrent writers=4 keysEach=100 size=400 get(0)=v0 get(399)=v399
```

`[4, 8)` 含 4、不含 8。`(4, 8]` 不含 4、含 8。上面这次跑，跳表的 `put` / `get` 比 `TreeMap` 慢，`subMap` 比 `TreeMap` 快。毫秒数换一台机器就会变，不要把它当成性能结论。预热的 2000 个键不计入打印出来的时间。

## 用法

```java
SkipListMap<Integer, String> map = new SkipListMap<>(42L);
map.put(1, "a");
String found = map.get(1);
SkipListMap.Entry<Integer, String> floor = map.floorEntry(1);
List<SkipListMap.Entry<Integer, String>> range = map.subMap(1, true, 20, false);
map.remove(1);
LevelStats stats = map.levelStats();
System.out.print(map.formatLevels());
map.checkInvariants();

SkipListMap<String, Integer> ignoreCase =
        new SkipListMap<>(String.CASE_INSENSITIVE_ORDER, 7L);

ConcurrentSkipListMapLite<Integer, String> concurrent = new ConcurrentSkipListMapLite<>(42L);
concurrent.put(1, "a");
```

`subMap(fromKey, fromInclusive, toKey, toInclusive)` 返回不可修改的快照。`fromKey` 比 `toKey` 大（按这张表的顺序）抛 `IllegalArgumentException`。两端相等时，有一端是开区间就得到空列表；两端都闭着，有这个键就返回那一条。

导航和 `NavigableMap` 的含义相同，空表返回 `null`，不抛异常：

| 方法 | 含义 |
| --- | --- |
| `floorEntry` | 小于等于 key 的最大条目 |
| `ceilingEntry` | 大于等于 key 的最小条目 |
| `lowerEntry` | 严格小于 key 的最大条目 |
| `higherEntry` | 严格大于 key 的最小条目 |
| `firstEntry` / `lastEntry` | 最小 / 最大条目 |

`SkipListMap` 的迭代器按键升序，支持 `remove`，结构或值被别的调用改过之后再 `next` / `hasNext` / `remove` 会抛 `ConcurrentModificationException`。删一个不存在的键不算修改，不会让迭代器失效。`ConcurrentSkipListMapLite.iterator()` 在读锁里复制一份再返回，之后的写入看不见，`remove` 抛 `UnsupportedOperationException`。

`LevelStats.count(h)` 是塔高正好为 `h` 的节点数，`reaching(level)` 是出现在第 `level` 层的节点数。空表的 `height()` 是 1，`averageHeight()` 是 0。`h` 必须在 `1..maxLevel`，否则抛 `IllegalArgumentException`。

## 实现要点

查找、插入、删除共用一段“每一层走到严格小于 key 的最后一个节点”。存在就改值，不重新掷层高；不存在就把新节点接到这些前驱后面。新塔比当前表更高时，多出来的层的前驱就是头节点，表高跟着抬上去。

删除时按该节点自己的塔高拆掉每一层的指针。最高层的头指针变空，表高就减，直到还有节点或者回到 1。

`clear` 只把头节点当前高度上的指针置空，不沿链表逐个拆。节点随后可以被回收，所以清空是 O(高度)，不是 O(n)。迭代器靠修改计数发现这次清空。

并发包装没有给每个节点单独加锁。一次插入或删除要同时改好几层指针，一把写锁让这次拼接保持原子，读操作仍然可以并行。JDK 的 `ConcurrentSkipListMap` 是无锁的，这里换成分享的读写锁，是为了把临界区读清楚。传给包装器的 `RandomGenerator` 只在写锁里、并且只在插入新键时使用；不要把同一个生成器同时交给两张表。

## 不变量

`checkInvariants()` 失败抛 `IllegalStateException`。它检查：

- 表高在 `1..32`，高于表高的头指针都是空的
- `L1` 严格有序，键和值都不是 `null`，节点个数等于 `size`
- 更高层是 `L1` 的子序列，并且严格有序
- 塔高为 `h` 的节点正好出现在第 `1..h` 层，不会缺一层，也不会出现在更高层
- 表高等于当前最高的塔；空表的表高是 1

随机测试把 `put` / 覆盖 / `remove` / `clear` / 四个邻键 / 开闭区间和 `TreeMap` 对拍，过程中调用这个检查。并发测试在线程汇合之后再查一遍，并且要求读线程看到的快照本身有序、落在查询区间里。

## 复杂度

层高按上面的几何分布时，查找、插入、删除、`floor` / `ceiling` / `lower` / `higher` 的期望时间是 O(log n)，最坏是 O(n)（例如所有塔都只有 1 层）。`subMap` 先用同样的查找落到起点，再沿 `L1` 走 k 个命中，期望 O(log n + k)。空间期望 O(n)。`ConcurrentSkipListMapLite` 每次调用在这之上再加一次锁的获取；它的迭代器在读锁里复制整张表，是 O(n)。

这是单机内存结构，没有持久化。
