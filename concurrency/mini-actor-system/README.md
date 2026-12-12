# 迷你 Actor 系统

一个没有第三方依赖的 Actor 运行时。每个 Actor 一次只处理一条消息，邮箱保证先进先出。外面用 `tell` 发后即忘，用 `ask` 拿一个带超时的 `CompletableFuture`。失败由 Actor 自己的监督策略决定是继续、换一个新实例，还是停掉。

## 做什么

`ActorSystem` 持有一组 Actor 和固定数量的调度线程。线程是守护线程，名字是 `actor-system-<系统名>-<序号>`，另有一条 `...-timeout` 线程负责 `ask` 超时。没有父子监督树：策略写在 `Props` 上，或者由 `Actor.supervisorStrategy()` 返回。`Props` 上的策略优先。

`Mailbox` 是不可变的队列配置，同一个值可以给很多 Actor 用。每个 Actor 有自己的队列。无界邮箱来者不拒。有界邮箱在**已经入队、还没开始处理**的用户消息达到容量时，按 `Backpressure` 处理：

| 策略 | `tell` | `ask` | 死信 |
| --- | --- | --- | --- |
| `REJECT` | 抛出 `MailboxFullException` | future 以这个异常完成 | 不发。调用方还拿着这条消息 |
| `DROP_NEW` | 正常返回 | future 以 `MailboxFullException` 完成 | 新来的这条，原因 `dropped newest` |
| `DROP_OLDEST` | 正常返回，新消息入队 | 被挤掉的那次 `ask` 以 `MailboxFullException` 完成 | 被挤掉的那条，原因 `dropped oldest` |

正在处理的消息不占容量。停止信号也不占容量，而且 `DROP_OLDEST` 会跳过它，不会把停机信号挤掉。

`tell` 是异步的。`ask` 把 future 放进信封，Actor 在 `onReceive` 里调用 `context.reply` 完成它。超时、邮箱拒绝、Actor 停止，都会让这个 future 失败，而且只会完成一次。超时赢了之后再 `reply`，回复变成死信，原因是 `late reply`。

生命周期：

- `actorOf` 在**调用线程**上同步跑 `preStart`，返回时 `preStart` 已经结束。这期间发给自己的消息会留在邮箱里，返回之后才由调度线程处理。
- 普通消息、以及重启时的 `postStop` / `preStart`，跑在调度线程上。
- 一次成功的 `preStart` 对应恰好一次 `postStop`。`preStart` 抛异常时，这一代不会再跑 `postStop`。初次 `actorOf` 因此抛出 `ActorInitializationException`。重启时 `preStart` 失败，则 Actor 停掉。
- `RESTART` 会再调用 `Props` 里的工厂。返回一个新实例，字段才会回到初值。失败的那条消息不会重试，它的 `ask` 带着原来的异常完成。
- `RESUME` 留着当前实例和字段，接着处理下一条。
- `STOP` 把邮箱里还没处理的消息打成死信（原因 `actor stopped`），跑 `postStop`，引用作废。

`context.stop()` 和 `system.stop(ref)` 往邮箱末尾放一个停止信号。排在它前面的消息照常处理，排在后面的变成死信。`shutdown()` 对每个还活着的 Actor 做同样的事，然后不再接受新 Actor。`awaitTermination` 等到调度线程退出。`close()` 就是停机再等最多 30 秒。

死信用 `DeadLetter` 记录。`subscribeDeadLetters` 的监听器在发现死信的那条线程上同步调用，不占着邮箱锁。某个监听器抛异常不会挡住后面的监听器。`deadLetters()` 是一个专门的信箱，发给它的每条消息都会变成死信。

## 怎么跑

```bash
mvn test
mvn -B -ntp verify
```

演示是四个人的账户。alice、cara、bob 同时各做一笔转账，三个人在 `onReceive` 里碰到同一道栅栏，所以报告里的 `workers=3`。余额不够的那笔被拒绝，账户 `RESUME`，总金额不变。

```bash
mvn -q -DskipTests compile exec:java
```

也可以直接跑主类：

```bash
mvn -q -DskipTests package
java -cp target/classes io.github.gaiyinhuosite.actor.demo.Main
```

输出是固定的：

```
mini-actor bank  parallelism=4  accounts=4  transfers=3  rejected=1
alice -> bob 60
cara -> dave 50
bob -> dave 30
rejected alice -> bob 1000
alice 100 -> 40
bob 100 -> 130
cara 100 -> 50
dave 100 -> 180
total 400 -> 400  conserved=true
workers=3
deadLetters=0
```

三笔成功的转账各自只从自己的期初余额里扣钱，扣款总额不超过期初，所以和入账谁先谁后无关，期末余额是确定的。超额转账发生在这三笔都完成之后。

## 用法

```java
try (ActorSystem system = ActorSystem.create("bank", 4)) {
    ActorRef<Account.Command> alice = system.actorOf(
            Props.create(() -> new Account(100))
                    .withMailbox(Mailbox.bounded(64, Backpressure.REJECT))
                    .withSupervisor(SupervisorStrategy.RESUME),
            "alice");
    ActorRef<Account.Command> bob = system.actorOf(
            Props.create(() -> new Account(100)), "bob");

    alice.tell(new Account.Deposit(20));
    Long left = alice.ask(new Account.Transfer(bob, 15, null, null), Duration.ofSeconds(1))
            .join();

    system.shutdown();
}
```

`ask` 的超时必须是正数。消息不能是 null。Actor 名字在一个系统里唯一，不能是空白，也不能包含 `/`。路径是 `/系统名/Actor名`。

要让对方收到一条类型正确的消息，把 `ActorRef` 放进消息体，像 `Transfer` 那样。`context.sender()` 能看到 `tell` 时带上的发送方；没带发送方，以及 `ask`，看到的都是 `ActorRef.noSender()`。`context.reply` 只完成当前这次 `ask`。对普通 `tell` 调用 `reply`，会变成原因是 `no pending ask` 的死信。

## 结构

```
tell / ask
    |
    v
邮箱锁：容量、背压、停止信号、要不要调度
    |
    +-- 需要调度 --> 固定线程池（每个 Actor 同时最多一次 run）
                        |
                        v
                    preStart 已完成之后，按入队顺序 onReceive
                        |
            异常 --> RESUME | RESTART（工厂新实例）| STOP
            停止信号 --> 剩余消息进死信 --> postStop
```

## 实现要点

邮箱和「这条消息有没有人负责跑」共用一把锁。`scheduled` 只在这把锁里修改：入队时如果还没有人跑，就置上并让调用方把 `run` 提交给线程池；`take` 发现队列空了，就清掉标记，并在同一把锁里再看一眼。所以不会出现「消息已经在队列里，却没有调度」的窗口，也不会有两个线程同时跑同一个 Actor。

`actorOf` 在调用线程上跑 `preStart`，是为了返回时初始化一定已经结束，也避免创建子 Actor 时再占一条调度线程。`preStart` 期间邮箱是挂起的：消息可以入队，但不会开始处理。返回前如果队列不空，再提交一次调度。不要在 `preStart` 里等自己的下一条消息，那条消息要等 `preStart` 返回才会被处理。

`ask` 的超时任务在消息入队成功之后才登记。future 一旦完成（回复、失败、被挤出邮箱、Actor 停止），超时任务就被取消。谁先完成算谁的。

`shutdown` 和注册表共用一把锁。它给快照里的每个 Actor 排队一个停止信号。最后一个 Actor 结束时再关闭线程池。`awaitTermination` 如果跑在本系统的调度线程上会直接抛异常，避免线程等自己退出。

Actor 线程被占满时，不要在 `onReceive` 里阻塞等待另一个还没开始跑的 Actor。演示用 4 条线程，同时只有 3 个账户堵在栅栏上。账户之间转账用 `tell` 存入，不在 Actor 里面 `join` 别人的 `ask`。

## 不变量

- 一个 Actor 的 `onReceive` 同时只有一个线程。
- 成功进入邮箱的用户消息，按获得邮箱锁的顺序处理。
- 停止信号排在调用那一刻已经入队的消息之后。
- 每个 `ask` 的 future 最多完成一次。
- 背压只看排队中的用户消息。停止信号不占容量，也不会被 `DROP_OLDEST` 丢掉。
- 成功的 `preStart` 和 `postStop` 一一对应。

## 测试覆盖

测试用闩锁和 future 对齐时序，不用 `Thread.sleep` 判断对错。

- 单线程连续 `tell` 的顺序；Actor 堵住时先入队的消息，放开之后仍然按原顺序处理
- 处理中途 `self.tell` 排在当前消息之后
- `preStart` 跑在 `actorOf` 的调用线程上，期间发给自己的消息会在返回后送到
- 多个生产者并发 `tell`：每个生产者自己的序号不乱，`onReceive` 不重入
- 多线程同时 `ask`，每个 future 拿回自己的值
- 两个 Actor 可以同时停在 `onReceive` 里
- `ask` 正常返回、允许 null、`replyFailure`、超时、超时之后的迟到回复变成死信、重复 `reply` 只保留第一次
- 超时为 0 或负数在入队之前就被拒绝
- `RESUME` 留着字段；`RESTART` 换成新实例，失败消息不重放，后面的消息继续处理；`STOP` 把后面的 `ask` 变成 `ActorTerminatedException`
- `Props.withSupervisor` 盖过 Actor 自己的策略
- 重启时新的 `preStart` 失败：只有老的那一代跑 `postStop`，引用终止
- `postStop` 抛异常也不会让系统停不下来
- 有界邮箱的 `REJECT`、`DROP_NEW`、`DROP_OLDEST`；无界邮箱在 Actor 忙着的时候能收下一大批消息
- 邮箱已经满了，停止信号仍然进得去，排在它前面的消息会先处理
- 停掉之后的 `tell` / `ask`、`postStop` 里再发给自己、直接发给 `deadLetters()`
- 监听器抛异常不影响下一个；取消订阅后不再收到
- `shutdown` 会先处理已经入队的消息，再拒绝新的 `actorOf`；和并发 `tell` 一起发生时，处理数加上死信数等于发送数
- 初次 `preStart` 失败不调用 `postStop`，名字可以再用；工厂返回 null 会失败
- 空系统可以停机；没调用 `shutdown` 就 `awaitTermination` 会失败；在 Actor 线程里等停机会失败这次 `ask`
- 演示报告里的余额、拒绝次数、重叠线程数和死信数
