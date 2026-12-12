# 布隆过滤器工具包

Bloom filter, counting Bloom filter, HyperLogLog, and Count-Min sketch. JDK only.

## 做什么

四个概率结构，没有第三方依赖。键都是 `byte[]`，调用期间不保留调用方的数组；需要把键留下来时会自己拷贝。不保证线程安全。

`BloomFilter` 用期望插入量 `n` 和目标误判率 `p` 计算位数组长度 `m = ceil(-n ln p / (ln 2)^2)` 和哈希个数 `k = round((m / n) ln 2)`。`mightContain` 返回 false 就一定没插入过。`union` 是按位或，两边的 `m`、`k` 必须相同，不修改原过滤器。元素个数用置位数 `X` 估计：`n ≈ -m / k · ln(1 - X / m)`；位数组被写满时返回 `Long.MAX_VALUE`。

`CountingBloomFilter` 用同样的 `m` 和 `k`，每个槽是 1 到 8 位的饱和计数器，默认 4 位。`add` 对每个不重复的槽加一，到 `2^b - 1` 停下；`remove` 减一，到 0 停下，都不会绕回。计数器还没顶满时，删掉一个键不会让仍然存在的键变成 false。某个槽顶满之后，多出来的次数已经丢了，再删可能出现假阴性。期望每个槽大约 `ln 2`，离 15 很远。

`HyperLogLog` 的精度 `p` 取 4 到 16，寄存器个数 `m = 2^p`。64 位哈希的高 `p` 位选寄存器，剩下的前导零个数加一记进寄存器。估计值是 `α_m · m^2 / Σ 2^(-M_j)`。它不超过 `2.5 m` 并且还有空寄存器时，改用线性计数 `m · ln(m / V)`。`merge` 取寄存器的最大值。相对标准误差大约 `1.04 / sqrt(m)`。

`CountMinSketch` 可以用 `(epsilon, delta)` 建表：`width = ceil(e / ε)`，`depth = ceil(ln(1 / δ))`，也可以直接给 `width` 和 `depth`。估计值是各行的最小值，所以不会低于真实次数。误差超过 `ε · N` 的概率不超过 `δ`。传入 `heavyHitterFraction`（记作 φ，范围 `[0, 1)`）后，插入时如果估计值已经达到 `φ · N`，就把这个键记下来；`heavyHitters()` 再按当前总量过滤，最重的排在前面。

哈希都是 MurmurHash3 128-bit。布隆过滤器和 Count-Min 的多个位置用 Kirsch–Mitzenmacher：`g_i = (h1 + i · h2) mod m`，取和的时候先去掉符号位。

二进制格式只给 `BloomFilter`：大端的 magic `BLM1`、version `1`、`k`、`m`、位图（按 long）、以及前面所有字节的 CRC32。校验不对、长度不对、版本不对，`fromBytes` 抛 `IllegalArgumentException`。

## 怎么跑

```bash
mvn test
```

和 CI 一样：

```bash
mvn -B -ntp verify
```

演示对比内存、误判率、基数误差和重键。不接受参数。

```bash
mvn -q -DskipTests compile exec:java
```

```
== bloom ==
insertions=100000
targetFalsePositiveRate=0.010000
bits=958506
hashes=7
payloadBytes=119816
hashSetEntries=100000
hashSetEstimatedBytes=5600000
hashSetModel=node32+byte[8]=24
falseNegatives=0
probes=100000
falsePositives=989
empiricalRate=0.009890
expectedRate=0.010039
approximateElementCount=100045
== counting ==
insertions=20000
bitsPerCounter=4
counters=191702
payloadBytes=95851
hashSetEstimatedBytes=1120000
removed=10000
kept=10000
keptFalseNegatives=0
== hyperloglog ==
precision=14
registers=16384
payloadBytes=16384
standardError=0.008125
truth=100000
estimate=99895
relativeError=0.001050
mergedTruth=200000
mergedEstimate=198202
mergedRelativeError=0.008990
== count-min ==
epsilon=0.005000
delta=0.001000
width=544
depth=7
payloadBytes=30464
events=100000
domain=50000
distinct=9839
hashMapEstimatedBytes=708408
hashMapModel=node32+byte[8]=24+Long16
underestimates=0
maxOverestimate=110
heavyFraction=0.010000
heavyMinCount=1000
trueHeavyHitters=12
reportedHeavyHitters=12
missedHeavyHitters=0
heavy key=0 true=19897 estimate=19926
heavy key=1 true=8754 estimate=8764
heavy key=2 true=5362 estimate=5386
heavy key=3 true=3720 estimate=3743
heavy key=4 true=2829 estimate=2850
heavy key=5 true=2353 estimate=2374
heavy key=6 true=1947 estimate=1967
heavy key=7 true=1647 estimate=1671
heavy key=8 true=1445 estimate=1473
heavy key=9 true=1275 estimate=1322
heavy key=10 true=1129 estimate=1144
heavy key=11 true=1020 estimate=1052
```

10 万个 8 字节键，布隆过滤器的位图是 119816 字节，按压缩普通对象指针估算，`HashSet<byte[]>` 大约 560 万字节。10 万次探测里有 989 次误判，比例 0.989%，公式给出的期望是 1.004%。计数布隆过滤器删掉一半键之后，留下来的 1 万个键没有假阴性，载荷 95851 字节，对应的 `HashSet` 大约 112 万字节。

HyperLogLog 用 16384 字节估计 10 万个键，相对误差 0.105%。两段互不相交的 10 万个键合并后，相对误差 0.899%，标准误差是 0.8125%。Count-Min 的表是 30464 字节，精确 `HashMap` 要留下 9839 个不同的键，大约 70 万字节。估计值没有低于真实次数，最大高估 110，而 `ε · N = 500`。占比至少 1% 的 12 个重键全部出现，估计值和真实次数贴在一起。

内存数字是布局估算，不是 `Runtime` 测出来的堆大小：`byte[8]` 按 24 字节，`HashMap.Node` 按 32 字节，没进缓存的 `Long` 按 16 字节。`HashSet` 共用一个占位 value，所以每个元素按 56 字节算。

## 用法

```java
BloomFilter bloom = BloomFilter.create(100_000, 0.01);
bloom.add(key);
boolean possible = bloom.mightContain(key);
BloomFilter both = bloom.union(other);
long roughly = bloom.approximateElementCount();
byte[] bytes = bloom.toBytes();
BloomFilter restored = BloomFilter.fromBytes(bytes);

CountingBloomFilter counting = CountingBloomFilter.create(100_000, 0.01, 4);
counting.add(key);
counting.remove(key);

HyperLogLog hll = HyperLogLog.create(14);
hll.add(key);
long cardinality = hll.estimateCardinality();
hll.merge(other);

CountMinSketch sketch = CountMinSketch.create(0.005, 0.001, 0.01);
sketch.add(key, 1);
long count = sketch.estimate(key);
List<CountMinSketch.HeavyHitter> heavy = sketch.heavyHitters();
sketch.merge(other);
```

`heavyHitters()` 只有在创建时传入了大于 0 的比例时才能调用，否则抛 `IllegalStateException`。比例设得太小，候选集会接近精确映射，省不下内存。
