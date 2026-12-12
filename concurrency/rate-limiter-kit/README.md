# 四种算法的限流器

Zero-dependency rate limiters: token bucket, leaky bucket, sliding-window log, and sliding-window counter.

## 做什么

一次调用给出一个决定：放不放行、还剩几个整许可、多久可以重试、上限是多少、什么时候恢复满额。四个实现都是线程安全的。时间从 `NanoClock` 读。测试和演示用 `ManualNanoClock` 把时间往前拨，不靠 `Thread.sleep` 判断对错。

`tryAcquire()` 取 1 个许可，`tryAcquire(int)` 要么拿满，要么一个都不拿。许可数必须是正数，而且不能超过这一档的上限。

按 key 限流用 `KeyedRateLimiterRegistry`。键第一次出现才创建限流器。超过空闲时间没人碰的键会被丢掉，键空间不会无限涨。全局计数在键被删掉之后还在；单个键的计数只看当前还活着的那条。

## 怎么跑

```bash
mvn test
mvn -B -ntp verify
```

对照四种算法在突发、恢复、稳态、窗口边界上的放行数：

```bash
mvn -q -DskipTests compile exec:java
```

也可以直接跑主类：

```bash
mvn -q -DskipTests package
java -cp target/classes io.github.gaiyinhuosite.ratelimit.RateLimiterDemo
```

演示用的是手动时钟，输出是固定的，不睡线程。同一组参数：突发上限 10，速率 10 次/秒，窗口 1 秒。

```
algorithm               cold/50    next-ms  steady/20  skewed/10
token-bucket                 10        100         20          6
leaky-bucket                 10        100         20          6
sliding-window-log           10       1000         20          0
sliding-window-counter       10       1100         19          5
```

- `cold/50`：t=0 一次打进 50 个请求，数放行了几个。
- `next-ms`：打满之后，再放行 1 个要等多久。
- `steady/20`：每 100ms 一个，共 20 个，正好 10 个/秒。
- `skewed/10`：先在 900ms 打满 10 个，再在 1500ms 尝试 10 个。这一列是第二次的放行数。

## 用法

```java
NanoClock clock = NanoClock.SYSTEM;
RateLimiter limiter = TokenBucketRateLimiter.create(50, 10, Duration.ofSeconds(1), clock);
RateLimitDecision decision = limiter.tryAcquire();
if (!decision.allowed()) {
    long waitNanos = decision.retryAfterNanos();
}

KeyedRateLimiterRegistry<String> registry = KeyedRateLimiterRegistry.create(
        () -> SlidingWindowLogRateLimiter.create(100, Duration.ofSeconds(1)),
        Duration.ofMinutes(10));
registry.tryAcquire("alice");
registry.cleanUp();
double rejectionRate = registry.metrics().rejectionRate();
```

`TokenBucketRateLimiter.create(capacity, permits, per)` 表示桶容量是 `capacity`，每过 `per` 补充 `permits` 个。漏桶用同一组数字：容量是最高水位，`permits/per` 是排水速度。两个滑动窗口是 `create(limit, window)`，窗口里最多 `limit` 个许可。

## 四种算法

| 算法 | 内存 | 边界突发 | 精度 | 满额之后怎么恢复 |
| --- | --- | --- | --- | --- |
| 令牌桶 | O(1) | 安静一段时间可以一次拿走整个容量 | 连续补充，时间可整除时是精确的 | 令牌一个一个回来，100ms 就能再拿 1 个 |
| 漏桶 | O(1) | 桶是空的时候同样可以一次灌满 | 连续排水，和令牌桶对偶 | 水一个一个排掉，100ms 腾出 1 个位子 |
| 滑动窗口日志 | O(上限)，环形数组按上限预分配 | 窗口内严格不超过上限，不会在边界上多放 | 每个时间戳都记着，精确 | 要等最早那条滑出窗口，中间不零星放行 |
| 滑动窗口计数 | O(1)，只留上一窗和本窗两个计数 | 权重近似，可能比日志多放 | 不均匀流量会算少或算多 | 本窗计数不衰减，要等窗口滚动再按权重下降 |

### 令牌桶

桶一开始是满的。请求扣令牌，时间把令牌补回来，补到容量就停。适合允许短突发、然后压到平均速率的接口。

状态是「当前令牌 + 上次计算的时间」，放在一个不可变对象里，用 `AtomicReference.compareAndSet` 整个换掉。两个字段不会撕开。拒绝的时候不写回状态：如果每次拒绝都把不足一格的时间截掉，很多小间隔加起来就补不出令牌。

### 漏桶

桶一开始是空的。请求往里倒水，水按固定速率漏掉，倒满就拒绝。水位 = 容量 − 令牌。容量和速率一样时，放行次数和令牌桶相同，所以上面那张表前两行数字一样。不一样的是 `resetAtNanos`：令牌桶是「再次攒满」，漏桶是「水排干」。

同样是 `AtomicReference` 交换水位和时间戳，拒绝路径不写回。

### 滑动窗口日志

每个放行的请求在环形数组里留时间戳和许可数。年龄落在 `[0, window)` 里的才算数，正好等于窗口长度的那一纳秒已经过期。多许可的一次调用占一个槽；槽里至少 1 个许可，所以有活记录的槽不会超过上限。

要改头尾下标和占用数，所以用一把 `ReentrantLock`。锁里不做分配。内存是 O(上限)，热路径不再分配槽。代价是上限很大时，这个数组一开始就占那么多。

日志不会在窗口中段把许可还回来。演示里 900ms 的 10 次到了 1500ms 还都算数，第二次是 0。

### 滑动窗口计数

只存上一窗计数、本窗计数、本窗起点。估计值是

```
previous * (window - elapsed) / window + current
```

窗口从创建那一刻对齐，不是从墙上时钟的整分整秒对齐。内存 O(1)，和上限无关。

近似会在两种情况下偏离日志：

- 请求堆在上一窗末尾。到了下一窗中段，权重只剩一半，估计值小于真实还在窗口里的数量，于是多放行。演示里 900ms 打满、1500ms 再打，日志放 0，计数放 5。
- 请求均匀铺满上一窗。刚跨进下一窗时上一窗权重仍是 1，本该放行的那一次会被拒绝。每 100ms 一次、共 20 次，日志全过，计数过 19。

同一窗里、上一窗是 0 的时候，计数就是硬上限。并发测试把时钟冻住，核对的是这个上限，不是跨窗近似。

## 实现要点

- 时钟要单调。往回拨不会补充令牌，也不会把漏桶排空；时间追上上次写入的时间戳之后才继续算。
- 注册表用 `ConcurrentHashMap.compute` 创建或续期。工厂在这把分段锁里执行，不能再回调这个注册表。空闲判断是「现在 − 上次使用 ≥ idleAfter」。`cleanUp()` 只删空闲键；下一次访问到空闲键时也会换成一个新的限流器，旧的每键计数随之丢掉。
- 全局 `metrics()` 是两次原子读，不是同一瞬间的快照。
- 时钟不动时，四种实现都不会放出超过上限的许可。滑动计数跨窗口多放，是权重公式的结果，不是竞争把计数加穿了。

## 测试覆盖

- 手动时钟推进到补充 / 过期的前 1 纳秒仍拒绝，再推进 1 纳秒就放行
- 冷启动突发、多许可要么全拿要么不拿、剩余许可和后续单次获取一致
- 令牌桶时钟回拨不造出新令牌
- 滑动日志按时间戳逐出；一次多许可只释放已经过期的前缀
- 滑动计数在倾斜边界上比日志多放，稳态在整秒边界上少放 1 次
- 空闲键删除、空闲后重建预算、每键计数和全局计数、非法配置
- 多线程把时钟冻住，放行总数等于上限；1 和 3 两种许可混在一起，总数仍然等于上限
- 时钟往前走时，令牌桶和漏桶的放行数不超过「容量 + 这段时间能补充的量」
