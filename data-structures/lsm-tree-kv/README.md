# LSM-Tree 键值引擎

Mini LSM-tree key-value store. WAL, memtable, SSTable, bloom filter, compaction.

## 做什么

一个目录就是一个库。键和值都是 `byte[]`，按无符号字节序排列。`put` / `delete` 先把记录追加到 WAL 并 `fsync`，再写进 MemTable。MemTable 超过阈值，或者调用 `flush()`，就刷成一张不可变的 SSTable。`close()` 不刷盘；下次打开同一个目录时重放 WAL，把还没进 SSTable 的写找回来。

`delete` 写的是墓碑，不是把旧值抠掉。`get` 返回 `null` 时，可能是从来没有这个键，也可能是最新版本是墓碑。`scan(fromInclusive, toExclusive)` 是半开区间，任一端传 `null` 表示不设界。返回的 `Entry` 里是拷贝，改它不会碰到库里的数据。

同一个目录不能同时打开两次。方法之间有一把锁，调用会排队，没有并发压实。

## 怎么跑

```bash
mvn test
```

演示写在临时目录里：写入、覆盖、删除、刷盘、范围查询、合并，然后关掉再打开，最后两条没刷盘的记录从 WAL 回来。传入一个路径就用那个目录。

```bash
mvn -q -DskipTests compile exec:java
```

```
dir /tmp/lsm-tree-kv-...
flushed sst=1 apple=red banana=green cherry=null
unflushed sst=1
scan [apricot, elderberry)
apricot orange
banana green
date brown
compacted sst=1
reopen
apple red
apricot orange
banana green
cherry null
date brown
elderberry purple
scan
apple red
apricot orange
banana green
date brown
elderberry purple
```

`cherry` 在刷盘前删掉了，所以是 `null`。`date` 和 `elderberry` 当时还在 MemTable 里，重启后仍在。

## 用法

```java
try (LsmStore store = LsmStore.open(directory)) {
    store.put(key, value);
    store.delete(key);
    byte[] found = store.get(key);
    List<Entry> range = store.scan(fromInclusive, toExclusive);
    store.flush();
    store.compact();
}
```

`Options` 的默认值是 MemTable 1 MiB、数据块 4 KiB、每个键 10 个 Bloom 位。块大小和 Bloom 参数写进 SSTable，已经落盘的表不会跟着新的 `Options` 变。

## 目录里的文件

| 文件 | 作用 |
| --- | --- |
| `WAL` | 当前 MemTable 还没刷下去的 put / delete |
| `MANIFEST` | 已刷盘的序号水位、下一张表的编号、SSTable 列表（旧到新） |
| `sst-000001.sst` | 一张不可变的有序表 |
| `LOCK` | 防止另一个进程打开同一目录 |

SSTable 和 MANIFEST 都是先写 `*.tmp`，`fsync`，再原子改名。打开时，清单里没有的 `sst-*.sst` 和残留的 `*.tmp` 会删掉。

## WAL

一条记录是 `int32 长度 + 载荷 + int32 CRC32(载荷)`。载荷里是 `int64` 序号、`uint8` 操作（1 是 put，2 是 delete）、键，put 再带上值。长度非法、后面字节不够、或者校验和不对，都从这条记录的起点把文件截断，不再往后找下一条。前面完整的记录照常重放。

序号全局递增。MANIFEST 里的 `flushedSequence` 表示小于它的记录已经在某张 SSTable 里，重放时跳过。合并压缩不会推进这个水位，否则 MemTable 里还没刷的删除会被跳过，旧值会从 SSTable 里冒出来。

## SSTable

文件从前往后是数据块、Bloom Filter、稀疏索引，最后 44 字节是页脚。页脚里是 Bloom 和索引的偏移与长度、这 32 字节的 CRC32，以及魔数 `LSMSST01`。数据块、Bloom、索引各自再带 CRC32。

一个数据块是 `int32` 条数，然后每条 `键 + int64 序号 + uint8 标志`。标志 0 是墓碑，1 后面再跟值。块满了就封上，第一条再大也会单独成块。稀疏索引每个块一条，记这个块的第一个键和块在文件中的位置。

Bloom 用 MurmurHash3 的双哈希。`mightContain` 为 false 就不用读块。10 位/键、7 个哈希时，误判大约 1%。已经插入的键不会被判成不存在。墓碑的键也要放进 Bloom，否则会漏掉墓碑、把更老的值读出来。

## 读写路径

写：分配序号，WAL 追加并 `fsync`，再放进 MemTable（`TreeMap`，一个键只留最新序号）。估算体积达到阈值就 `flush`。

刷盘：按键序写出 SSTable，把 `flushedSequence` 设成当前序号并原子替换 MANIFEST，清空 MemTable，把 WAL 截成 0。MANIFEST 成功、WAL 还没截断就崩溃的话，重放会跳过已经刷下去的序号。

读 `get`：先查 MemTable。没有再从新到旧查 SSTable：Bloom 否掉的文件记一笔并跳过，否则用稀疏索引二分到一个块，块内再二分。命中墓碑就返回 `null`，不再看更老的表。

`scan` 把 MemTable 和每张表的游标做归并。同一个键留序号最大的那条，赢的是墓碑就不输出。

`compact()` 只合并已经刷盘的表，归并后同样只留最大序号，墓碑直接丢掉，因为这次会换掉全部 SSTable，底下没有更老的层。空结果就不写新文件。新清单落盘之后再删旧文件。MemTable 里的墓碑不参与这次合并，读的时候仍然盖住刚合并出来的旧值。

## 设计取舍

- 只有一层 SSTable。`compact()` 总是全量合并，所以可以删墓碑。若只合并其中几张，墓碑必须留下，用来挡住没参与合并的更老的表。
- 每条 WAL 都 `fsync`，崩溃最多留下半条正在写的记录。没有组提交，吞吐换恢复语义。
- MemTable 用 `TreeMap`，范围扫描直接走有序迭代。单线程下够用，写放大比跳表大。
- Bloom 和稀疏索引常驻内存，数据块按需读。块内二分，不把整张表扫一遍。
- 键按无符号字节序比较。`get` 分不出“没有”和“被墓碑盖住”。
- `scan` 把区间收进 `List`，不是流式迭代器。
- 改名是原子的，但没有对目录本身做 `fsync`。掉电时极端情况下可能丢掉这次改名，文件内容已经 `fsync` 过。

## 测试覆盖

测试都用 `@TempDir`。

- put / get / 覆盖写 / 空值 / 墓碑删除，关掉再打开仍然一致
- 多次 flush 之后，新 SSTable 覆盖旧值，墓碑挡住更老的表
- 超过 MemTable 阈值自动刷盘
- 范围扫描跨 MemTable 和多张表，半开区间和墓碑都算进去
- 小数据块逼出多块稀疏索引，块边界和块内不存在的键
- Bloom 无假阴性；2000 个键、10 位/键时，2 万次缺席查询的误判率低于 3%；`get` 缺席键时拒绝次数上去
- 合并后只剩一张表，旧版本和墓碑消失，文件变小，旧文件被删
- 整张表都是墓碑时，合并后一张表都不留
- 只在 MemTable 里的墓碑，合并之后仍然挡住 SSTable 里的旧值
- 没刷盘的写在合并和重启之后都还在
- WAL 重放覆盖写和删除；末尾截断、最后一条 CRC 损坏、尾部垃圾字节都会截断到最后一条好记录，更早的记录还在
- 已刷盘的数据在 WAL 被截短之后还在
- 清单外的 `sst-*.sst` 和 `*.tmp` 打开时清掉
- 数据块 CRC 坏了，`get` 失败而不是返回错值
- 和 `TreeMap` 对同一条随机 put / delete / get / scan 序列，中途 flush 和 compact，重启后再对一次
