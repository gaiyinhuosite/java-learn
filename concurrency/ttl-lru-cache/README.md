# 带 TTL 的线程安全 LRU 缓存

Thread-safe LRU cache with a per-entry time-to-live.

## 做什么

容量固定。满了以后淘汰最久没有被访问的那条。每条数据可以有自己的存活时间，到期后再读就没有了，也不再占容量。多个线程可以同时调。覆盖、过期、淘汰、主动删除都会通知监听器。

读取会把这条挪到“最近使用”，但不会把过期时间往后推。过期从写入或覆盖那一刻开始算。

key 和 value 都要非空。`get` 返回 `null` 表示没有这条数据：没写过，或者已经过期、被淘汰、被删掉。

## 怎么跑

```bash
mvn test
```

压测不在测试里，需要的话单独跑：

```bash
mvn -q -DskipTests package
java -cp target/classes io.github.gaiyinhuosite.cache.CacheBenchmark
```

第一个参数是测量秒数，默认 3。第二个是线程数，默认是 CPU 核数。它会和 `Collections.synchronizedMap` 包起来的 access-order `LinkedHashMap` 比一轮。两边都是整表一把锁，数字只说明这次机器上的吞吐，不代表分段锁那种结构。

## 用法

```java
ExpiringLruCache<String, String> cache = ExpiringLruCache.<String, String>builder()
        .capacity(1000)
        .defaultTtl(Duration.ofMinutes(10))
        .removalListener(n -> System.out.println(n.cause() + " " + n.key()))
        .build();

cache.put("a", "1");
cache.put("b", "2", Duration.ofSeconds(5));
String value = cache.get("a");
cache.close();
```

`put(key, value)` 走默认 TTL。构建时没设默认值，这条就一直留到被淘汰或被删除。三参数的 `put` 给这一条单独的 TTL。

设了 `cleanerInterval` 之后，后台线程会周期性调用 `cleanUp()`，没人访问也能丢掉过期数据。用完调用 `close()`。不设这个间隔就没有后台线程，过期数据在下一次 `get` / `put` / `remove` / `size` / `containsKey` / `cleanUp` 时清掉。`size()` 返回的是清完之后还活着的数量。

## 结构

```
head <-> 最近使用 <-> ... <-> 最久未用 <-> tail
              ^
              |
           HashMap
```

过期时间另外放一个小顶堆。

## 实现要点

- 哈希表负责定位，双向链表负责顺序。命中时把节点摘下来接到 `head` 后面。淘汰从 `tail` 前面拿。
- 每次读都要改链表，顺序只有一个写入者才立得住，所以表和链表共用一把 `ReentrantLock`。锁里只改指针和计数。
- 监听器在放锁之后调用。`ReentrantLock` 同线程可重入，持着锁回调再调 `get` 并不会死锁，所以“回调里调了 get 没卡住”证明不了锁已经放开。测试里是另起一个线程去抢这把锁。
- 改 TTL 时不从堆里删旧节点。`PriorityQueue` 做不到按节点 O(log n) 删除，旧记录留在堆里，弹出时发现节点已经换了过期时间，直接丢掉。堆里废记录太多时，按当前还活着的节点重建。
- 写入前先把已经到期的清掉，避免容量淘汰把还活着的数据挤出去。
- 时间来自 `Ticker`。测试用假时钟把时间往前拨，不靠 `Thread.sleep` 判断对错。

## 复杂度

`get` / `put` / `remove` 均摊 O(1)。如果堆顶有 k 条已过期或已作废的记录，这次调用再加 O(k log n)。空间是 O(容量)。同一个 key 被反复刷新时，过期堆会暂时大于容量，压缩之后回到 O(n)。

## 测试覆盖

- 淘汰谁、更新之后谁变热、`containsKey` 不改变顺序
- 到期边界、读不延长 TTL、默认 TTL 和单条 TTL
- 过期之后腾出容量；同一个 key 刷新很多次，只过期一次
- 监听器的原因；回调期间别的线程能拿到锁；回调抛异常之后锁不粘住
- 容量够的时候并发写入都能读回；容量不够时大小不超上限，读到的值必须是写进去过的
- 后台清理线程在没有访问时丢掉过期条目
