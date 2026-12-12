# 一致性哈希环

带权重的虚拟节点，以及有界负载（Consistent Hashing with Bounded Loads，Mirrokni、Thorup、Zadimoghaddam）。运行时只依赖 JDK。

## 做什么

节点和 key 用同一个 64 位哈希映到环上。一个 key 归顺时针方向遇到的第一个虚拟节点；位置已经超过所有点时，回到环上最小的那个点。`addNode(node, weight)` 的权重就是这个物理节点占的虚拟节点个数，权重大，分到的 key 就多。`routeReplicas(key, n)` 从 key 继续顺时针走，给出 n 个不同的物理节点，用来排副本。

哈希可以换。内置三种：

- `Murmur3Hash64`：MurmurHash3 x64 128 的低 64 位
- `Md5Hash64`：MD5 的前 8 个字节，按大端读成 long
- `Fnv1aHash64`：FNV-1a 64

实现 `HashFunction` 就能接上自己的函数。

`BoundedLoadHashRing` 在环上记下每个节点正在处理的请求。`acquire(key)` 从首选节点起顺时针找第一个还没到上限的节点，`release(node)` 把对应计数减一。上限是

```text
ceil((1 + ε) * (totalLoad + 1) / nodeCount)
```

ε 是构造参数，论文里的常数 c = 1 + ε。`+ 1` 把这次还没计入的请求算进去。热点 key 把首选节点打满之后，会溢到后面的节点，单个节点的在途请求不会超过这个上限。

`DistributionStats` 给出每个节点的份额、总体标准差、最大负载和平均负载的比，以及加一个节点或删一个节点时 key 搬家的百分比。

定位加读锁，改成员或改负载加写锁，用的是 `ReentrantReadWriteLock`。

## 怎么跑

```bash
mvn test
```

比较 1、10、150 个虚拟节点的均匀程度和搬家比例，再看热点 key 在有界负载下怎么溢出：

```bash
mvn -q -DskipTests compile exec:java
```

```text
keys=20000 nodes=8 hash=Murmur3Hash64
ideal add move 11.11% (1/9); ideal remove move 12.50% (1/8)
  vnodes       cv  max/avg     addMove%    removeMove%
       1     0.92     2.90        36.14          13.37
      10     0.28     1.43        11.96          10.79
     150     0.10     1.13        11.52          14.17

bounded load epsilon=0.25 cap=626 formula=ceil((1+ε)*(totalLoad+1)/nodes)
hot-key acquires=4000 primary=n6
  n0 625
  n1 625
  n2 250
  n3 0
  n4 625
  n5 625
  n6 625
  n7 625
hot nodes used=7 primaryLoad=625 spilled=3375
spread acquires=4000 cap=626 maxLoad=596
```

虚拟节点从 1 加到 150，变异系数从 0.92 降到 0.10，加节点时搬家比例靠近 1/9。同一个热点 key 连续放 4000 次，首选节点停在上限附近，多出来的请求顺时针溢走；把 4000 个不同的 key 放上去时，最忙的节点是 596，还没顶到上限。

## 实现要点

- 环是 `TreeMap<Long, 节点>`。`long` 按有符号顺序排出来的圆，和无符号 64 位顺序是同一个圈，只是起点不同，所以顺时针后继是对的。
- 虚拟节点的位置是 `String.valueOf(节点) + "#" + 序号` 的哈希。哈希撞车就加盐重算，超过 64 次失败，并且不会把加到一半的节点留在环上。
- 节点用 `equals` 区分。再加一个已经在环上的节点会抛异常。删掉不存在的节点返回 false。
- 加一个节点时，只有落在它新虚拟节点上的 key 会搬家，旧节点之间不会互迁。删掉它之后，这些 key 回到原来的主人。虚拟节点够多时，搬家比例接近 1/N。
- 有界负载在 ε > 0 时一定找得到没满的节点。删掉一个还有在途请求的节点时，这些请求从总负载里去掉；之后再对它 `release` 会失败。

## 复杂度

定位是 O(log V)，V 是虚拟节点总数。加入或删除一个物理节点要写 weight 个点。有界负载最坏顺着环看过所有物理节点，节点没满时通常在首选节点停下。
