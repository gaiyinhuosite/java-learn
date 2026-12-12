# B+树索引

In-memory B+ tree index. Point lookup, full deletion, leaf-linked range scan, checksummed snapshot.

## 做什么

内存里的有序索引。键和值都放在叶子上，内部节点只存分隔键。叶子串成双向链表，范围扫描先落到起始叶子，再顺着 `next` 走。

`maxKeys` 是一个节点最多放多少个键，至少 3。除了根，每个节点至少保留 `maxKeys / 2` 个键。根可以更空：叶子根可以一个键都没有，内部根至少 1 个键、2 个孩子。

不保证线程安全。键和值都不能是 `null`，所以 `get` / `delete` 返回 `null` 就是没有这个键。顺序用 `Comparable.compareTo`：`Long` 是有符号数值序，`String` 是 UTF-16 码元序，不是 UTF-8 字节序。

`put` 已有键就覆盖，返回旧值；新键返回 `null`。`delete` 删掉的是值，没有这个键也返回 `null`。`rangeScan(fromInclusive, toInclusive)` 是闭区间，`from` 比 `to` 大就返回空列表。返回的是新列表，里面的 value 仍是树里的引用；`byte[]` 被调用方改掉，树里的内容会跟着变。

## 怎么跑

```bash
mvn test
```

演示：顺序插入直到发生分裂，覆盖一个键，做范围扫描，删除一批键，把快照写到文件再读回来。不传参数就用临时文件，传一个路径就写到那里。

```bash
mvn -q -DskipTests compile exec:java
```

```
file /tmp/bplus-tree-....bpt
empty size=0 height=1 maxKeys=4 minKeys=2 nodes=1 leaves=1
split at 5 size=5 height=2 maxKeys=4 minKeys=2 nodes=3 leaves=2
split at 13 size=13 height=3 maxKeys=4 minKeys=2 nodes=9 leaves=6
inserted size=32 height=3 maxKeys=4 minKeys=2 nodes=21 leaves=15
overwrite 8 -> v8
range [8, 14]
8 v8-new
9 v9
10 v10
11 v11
12 v12
13 v13
14 v14
delete 1 -> v1
delete 2 -> v2
delete 3 -> v3
delete 4 -> v4
delete 16 -> v16
delete 17 -> v17
delete 18 -> v18
delete 32 -> v32
after deletes size=24 height=3 maxKeys=4 minKeys=2 nodes=15 leaves=11
reloaded size=24 height=3 maxKeys=4 minKeys=2 nodes=15 leaves=11
get 8 v8-new
get 1 null
range [10, 20]
10 v10
11 v11
12 v12
13 v13
14 v14
15 v15
19 v19
20 v20
```

`16`、`17`、`18` 已经删掉，所以 `[10, 20]` 里没有它们。这次删除之后高度还是 3，节点从 21 降到 15。测试里会把键全部删光，高度回到 1，根重新变成一棵空叶子。

和 CI 一样的检查：

```bash
mvn -B -ntp verify
```

## 用法

```java
BPlusTree<Long, String> index = new BPlusTree<>(16);
index.put(1L, "a");
String found = index.get(1L);
List<BPlusTree.Entry<Long, String>> range = index.rangeScan(1L, 20L);
index.delete(1L);
index.validateInvariants();

Path file = Path.of("users.bpt");
BPlusTreeCodec.saveTo(index, file, BPlusTreeCodec.LONG_STRING);
BPlusTree<Long, String> loaded = BPlusTreeCodec.loadFrom(file, BPlusTreeCodec.LONG_STRING);
```

`STRING_BYTES` 是 `String -> byte[]`。两种格式的 `id` 写在文件头里，用错格式加载会拒绝，不会把字节解成另一种类型。

## 实现要点

查找从根往下。内部节点的 `keys[i]` 等于 `child[i + 1]` 子树里的最小键，相等的键走右边。一层里用二分找第一个严格大于目标键的分隔键。

插入先落到叶子。叶子超过 `maxKeys` 就对半拆，右边第一键提升到父亲（叶子里仍留着这份键）。父亲也满了就再拆；拆到根，就新加一层。内部节点拆分时，中间那个分隔键是移上去的，不会留在右节点里。

删除要保持最小填充：

- 兄弟的键数大于 `minKeys` 时，从兄弟借一个键。叶子是直接搬键值；内部节点是把父亲的分隔键转下来，再从兄弟补一个分隔键上去。
- 否则和兄弟合并。内部节点合并时，父亲上那颗分隔键要拉下来，夹在两边的键中间。
- 父亲因此变空或低于最小填充，就继续往上修。根如果是内部节点并且没有键了，唯一的孩子变成新根，高度减一。

分隔键是子树最小键的副本。删掉或借走一棵子树的最小键之后，要沿着“自己是最左孩子”的链往上，改掉第一颗真正指向这棵子树的分隔键。

## 不变量

`validateInvariants()` 失败会抛 `IllegalStateException`。它检查：

- 每个节点的键严格递增，叶子链跨节点也严格递增
- 非根节点的键数在 `[maxKeys / 2, maxKeys]`，根不超过 `maxKeys`，内部根至少 1 个键
- 所有叶子在同一层
- `keys[i]` 正好等于右子树的最小键，左子树的键都小于这颗分隔键
- `prev` / `next` 和中序遍历看到的叶子顺序一致，`size` 等于叶子里的条目数

随机测试把 `put` / 覆盖 / `delete` / `rangeScan` 和 `TreeMap` 对拍，每一步都跑这个检查。阶用 3、4、5、16。

## 文件格式

大端。先写到同目录的 `*.tmp`，再原子改名，避免读到半截文件。

| 字段 | 内容 |
| --- | --- |
| `int32` | 魔数 `0x42505431`（`BPT1`） |
| `int32` | 版本，现在是 1 |
| `int32` | 格式：1 是 `Long -> String`，2 是 `String -> byte[]` |
| `int32` | `maxKeys` |
| `int32` | 条目数 |
| `int32` | 节点数 |
| 节点 | 先序。叶子是 `uint8 1`、键数、键值对、后继叶子下标（没有就是 -1）。内部节点是 `uint8 2`、分隔键、孩子下标 |
| `int32` | 前面全部字节的 CRC32（ISO-HDLC，和 `java.util.zip.CRC32` 相同） |

`long` 是 8 字节。字符串和 `byte[]` 都是 `int32` 长度加字节；字符串按 UTF-8 存，解码失败就拒绝。文件里的叶子链只存 `next`，`prev` 在加载时补上。

魔数、版本、格式、校验和任一不对，或者加载后过不了不变量检查，都抛 `BPlusTreeException`。校验和不对时不会继续往下解析。

## 复杂度

`maxKeys` 当成常数时，查找、插入、删除是 O(log n)：树高是 O(log n)，每一层二分是 O(log maxKeys)，节点里搬键是 O(maxKeys)。范围扫描是 O(log n + K)。空间是 O(n)。这是单机内存结构，快照是整棵树重写，不是 WAL。
