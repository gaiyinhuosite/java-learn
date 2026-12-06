# 跳表

Skip list map. Expected O(log n) search, checked against `TreeMap`.

## 做什么

按 key 有序的映射。每个节点有一座随机高度的指针塔，查找从最高层往下跳。层高按 1/2 的概率往上长，最高 16 层。空表的高度记为 1。

不保证线程安全。key 和 value 都不能是 null，`get` 返回 null 就是没有这个 key。`ceiling` / `floor` / `higher` / `lower` 的含义和 `NavigableMap` 一样。

## 怎么跑

```bash
mvn test
```

## 实现要点

- 插入、删除、查找共用一段“每一层走到严格小于 key 的最后一个节点”。存在就改值，不存在就掷层高，把新节点接到这些前驱后面。
- 层高是几何分布。测试里可以塞一个固定的 `RandomGenerator`：永远返回 0 就是每座塔都到顶，永远返回 0.99 就退化成单链表。两种形状都要和手写的顺序对得上。
- 正确性主要靠和 `TreeMap` 对拍。同一条随机操作序列（put / remove / get，再查四个邻键）两边结果必须一致，最后键的顺序也必须一致。另外检查每一层有序、高层节点一定出现在第 0 层、节点的高度不会超过当前表高。

## 复杂度

查找、插入、删除的期望时间是 O(log n)，最坏是 O(n)。每个节点的指针个数期望是 2，空间期望 O(n)。JDK 里的 `ConcurrentSkipListMap` 是并发版本，这里把结构调整到能单线程讲清楚，并用来对拍。
