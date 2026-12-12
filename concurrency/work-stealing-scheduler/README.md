# 工作窃取线程池与 DAG 调度

Chase–Lev 双端队列、工作窃取线程池，以及跑在它上面的有向无环图调度器。没有第三方依赖。

## 做什么

`WorkStealingDeque` 是单所有者、多窃取者的双端队列。所有者在底端后进先出：`pushBottom` / `popBottom`。其他线程在顶端先进先出：`stealTop`。`top` 和 `bottom` 只增不减，活着的元素是区间 `[top, bottom)`。空和满靠这两个下标本身区分，不靠槽位里的空值，所以数组可以装满。快满时把数组加倍。

`WorkStealingPool` 有 N 个工作线程，每人一把自己的队列。外面的 `submit` 进注入队列。工作线程里的 `submitLocal` 压进自己的队列底端，空闲线程从别人的队列顶端偷。没有活就停放（`LockSupport.park`），有新任务再 `unpark`。`shutdown` 之后不再接收任务，已经接进来的会跑完，不打断正在跑的任务。`awaitTermination` 等到工作线程都退出。

`DagScheduler` 用 `addTask(id, deps, supplier)` 组图。边是「依赖先跑」。加边时如果成环，立刻抛出 `CycleDetectedException`，路径只包含环本身，第一个 id 和最后一个相同。缺的依赖可以先写着，`execute` 在任何任务开始前检查。没有依赖关系的分支并行；一个任务抛异常后，还没开始的下游全部取消，不调用它们的 supplier。不依赖这次失败的分支照常跑完。`execute` 最后用 `DagExecutionException` 带上每个节点的遥测：耗时、工作线程编号、窃取次数。

工作线程是守护线程。`close()` 和 `awaitTermination` 仍会等已提交的任务；池被丢掉时不会把 JVM 挂住。不要在这个池的工作线程里调用 `execute`，它要等整张图，那个线程就没法再干活。

## 怎么跑

```bash
mvn test
```

演示是一条分片 ETL：发现数据源，8 路抽取、清洗、审计，再合并后发布。打印每个任务的状态、线程、是否被偷、耗时，以及每个工作线程执行了多少、偷了多少、停放了几次。

```bash
mvn -q -DskipTests compile exec:java
```

可选参数是并行度，默认至少 2，否则用 CPU 核数。

```bash
mvn -q -DskipTests compile exec:java -Dexec.args=4
```

## 用法

```java
try (WorkStealingPool pool = WorkStealingPool.create(4)) {
    TaskFuture<Integer> future = pool.submit(() -> 1 + 1);
    Integer value = future.get();

    DagScheduler dag = new DagScheduler(pool);
    dag.addTask("extract", List.of(), () -> "rows");
    dag.addTask("clean", List.of("extract"), () -> "clean");
    dag.addTask("audit", List.of("extract"), () -> "audit");
    dag.addTask("publish", List.of("clean", "audit"), () -> "ok");
    DagResult result = dag.execute();
    result.task("publish").workerId();
    result.task("publish").stealCount();
}
```

`stealCount` 为 1 表示这个任务是从别的工作线程队列里偷来的。外部 `submit` 进的是注入队列，不算窃取。`workerId` 为 -1 表示任务没开始就取消了。

## 结构

```
外部 submit ──► 注入队列 ──► 空闲工作线程 poll
                    ▲
工作线程自己的 deque：底端 LIFO push/pop，顶端 FIFO steal
完成一个 DAG 节点后，新就绪的后继 pushBottom 到自己的队列
```

## 实现要点

双端队列的内存顺序按 Chase–Lev（SPAA 2005）以及 Lê 等人对弱内存模型的修正（PPoPP 2013）来，用 JDK 的原子类表达，没有 `Unsafe`。

- **push**：槽位 `setRelease`，然后用 volatile 写发布 `bottom`。窃取者读到新的 `bottom`，就能看见槽位里的引用。
- **pop**：先用 volatile 写把 `bottom` 减一，再读 `top`。Java 的 volatile 是顺序一致的，这一对写/读就是算法要的 StoreLoad 栅栏，避免窃取者看不见刚被所有者占住的底端。只剩一个元素时，所有者和窃取者对 `top` 做 CAS，只有一个成功。
- **steal**：按 `top`、`bottom`、数组引用、槽位的顺序做 volatile 读，再 CAS `top`。读槽位不能漂到读 `bottom` 之前，也不能沉到 CAS 之后，否则可能看见一个已经被复用的槽。CAS 失败就重试。返回 `null` 只表示当时看到队列是空的，不表示抢输了。
- **扩容**：把 `[top, bottom)` 复制到两倍长的新数组里，用 release 写槽，再用 volatile 发布数组引用。旧数组之后不再写。复制区间最长不超过旧长度，新长度是两倍，两个还活着的下标不会落到同一个新槽。`top` 只增不减，CAS 没有 ABA。volatile 读可能暂时落后；真实长度不会超过数组，观察到更大就说明 `top` 过时，push 会空转再读。

停放协议：工作线程先把 `parked` 设为 true，再扫一遍队列。提交方先把任务放进队列，再 `unpark` 一个已经停放的线程。`LockSupport` 的许可不会丢，所以 unpark 发生在第二次扫描期间也醒得来。`shutdown` 和接收任务共用一把锁，置位后叫醒所有人。标志已置位且接纳过的任务都结束，线程才退出。

环检测是顺着「依赖 → 任务」的深度优先。灰节点上的回边就是环。路径从回边指向的那个节点截起，不带走进环之前的前缀。

失败传播：前驱成功才把后继的剩余依赖数减一，减到 0 才入队。前驱失败则把所有还处于 PENDING 的传递后继 CAS 成取消，并计入完成数，调度器不会一直等。已经成功的前驱和取消并发时，入队的 CAS 会失败，任务不会跑第二次，也不会把完成数减两次。

## 复杂度

队列的 push、pop、steal 在不分摊扩容时是 O(1)。扩容时按当前区间复制，O(容量)。DAG 的建图和环检测是 O(V + E)。调度本身每个节点、每条边各处理一次。

## 测试覆盖

- 所有者 LIFO、窃取者 FIFO、扩容后一个不丢
- 单所有者加多个窃取者：每个元素恰好被弹出或偷走一次，包括容量为 2 时的连续扩容
- 非所有者调用底端操作会失败；空队列返回 null
- 本地提交在单线程上是 LIFO；多线程时空闲线程能偷到扇出的任务
- 取消未开始的任务不会跑 callable；正在跑的任务不会被打断
- `shutdown` 拒绝新任务，队列里的任务会跑完；超时返回 false，放开之后能等到结束；空闲线程会停放，关闭时被叫醒
- 链和菱形的依赖顺序；菱形的两条中支能同时跑；单工作线程也能跑完菱形
- 自环、二元环、带入口前缀的环，路径精确到环本身；拒绝环之后原来的任务还在
- 未知依赖不会跑任何 supplier；下游在异常后取消；失败的那一侧不会挡住菱形的另一侧；互不依赖的两个失败都会记下
