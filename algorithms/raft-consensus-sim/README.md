# Raft 共识模拟

In-memory deterministic Raft simulator. Five servers elect a leader, replicate a log, and keep a single committed history across crashes and network partitions.

## 做什么

在内存里跑一套 Raft（Ongaro & Ousterhout）。没有磁盘、没有线程、没有墙钟。时间是 `LogicalClock` 上的整数 tick，网络是 `SimulatedNetwork`。同一个种子把选举超时、丢包和延迟重放成同一条轨迹，测试不会抖。

每个 `RaftNode` 是一台服务器：

- 角色是 Follower、Candidate 或 Leader。角色、`commitIndex`、Leader 的 `nextIndex` / `matchIndex` 是易失状态，宕机就丢。
- `PersistentState` 跨重启保留：`currentTerm`、`votedFor`、日志。下标 0 是 term 0 的哨兵，真正的条目从 1 开始。
- 已提交前缀交给 `KvStateMachine`：`Put` 写入，`Delete` 删除，`NoOp` 不改 map。重启后 map 清空，等 `commitIndex` 再推进时按日志重放。

客户端只能向当前 Leader 提议 `Put` 或 `Delete`。`propose` 返回日志下标；条目复制到多数派之后才算提交。Follower 上的提议直接返回 -1。

## 原理

Raft 把复制状态机拆成选举和日志两段。集群任意时刻，**同一个 term 里最多一个 Leader**。已经提交的前缀在所有节点上相同，宕机和分区都不能把它改掉。没提交的尾巴可以丢。

### 选举

Follower 在选举超时内没收到当前 Leader 的 `AppendEntries`，也没有给别人投出票，就变成 Candidate：

1. `currentTerm` 加 1，投票给自己，重开选举计时器。
2. 向其他节点发 `RequestVote`，带上自己最后一条日志的下标和 term。
3. 收到多数票就当选。单节点集群自己就是多数派。
4. 超时仍没当选就再开一轮，term 再加 1。

投票有两个限制。Candidate 的 term 更低，或者这一 term 已经投给别人，就拒绝。日志更旧也拒绝：先比最后一条的 term，term 相同再比长度。这样当选的节点至少和多数派一样新，已经提交的条目不会在选举里丢掉。

收到更高 term 的 RPC，节点把 `currentTerm` 抬上去，清空 `votedFor`，回到 Follower。Candidate 若收到当前 term 的 `AppendEntries`，承认对方是 Leader，也回到 Follower。

### 日志复制

Leader 当选后先追加一条当前 term 的 `NoOp`，再向每个 Follower 发 `AppendEntries`。心跳是空的 `AppendEntries`。参数里的 `prevLogIndex` / `prevLogTerm` 用来做一致性检查：Follower 在该下标上没有相同 term，就拒绝。

拒绝时 Follower 带回一个 hint。日志太短，hint 是「第一条缺失下标」；term 冲突，hint 是这段冲突 term 的起点。Leader 把该 Follower 的 `nextIndex` 退到 hint，再立刻重发。hint 没有真正后退时，Leader 再减 1，保证每一轮都有进展。匹配之后，冲突后缀被删掉，Leader 的条目接上来。同一下标、同一 term 的条目命令必须相同。

`matchIndex` 记录每个节点已经对齐到哪里。Leader 只把**当前 term** 的条目标成提交：存在下标 N，多数派的 `matchIndex >= N`，且 `log[N].term == currentTerm`，就把 `commitIndex` 抬到 N。更早的条目跟着变成已提交，包括上一任 Leader 留下、但当时没提交的前缀。这是论文 Figure 8 的规则；当选时追加的 `NoOp` 就是用来把这个前缀提交掉的。

Follower 用 Leader 捎来的 `leaderCommit` 推进自己的 `commitIndex`，但不会超过自己日志的末尾。`commitIndex` 每往前一步，状态机就 apply 一条。

### 分区和旧 Leader

分区两侧可以同时相信自己有 Leader，但它们的 term 不同。少数派凑不齐多数票，也凑不齐 `matchIndex` 的多数，所以**不能提交新条目**。多数派超时后选出更高 term 的 Leader，正常提交。

分区恢复后，旧 Leader 会收到更高 term，降为 Follower。它日志里没提交的尾巴如果和多数派冲突，会被删掉。已经提交的前缀还在。

## 设计

| 类型 | 职责 |
| --- | --- |
| `LogicalClock` | 逻辑时钟。只有 `RaftCluster.tick()` 把它加 1 |
| `SimulatedNetwork` | 内存网络。固定种子决定延迟和丢包；另外可以隔离节点、把集群切成两组、再 `heal()` |
| `SimConfig` | 节点数、种子、心跳间隔、选举超时、延迟区间、丢包概率 |
| `RaftCluster` | 把节点接到网络上，按 tick 投递消息、跑计时器，并检查安全性 |
| `Main` | 5 节点演示：选主、复制、分区、恢复 |

一次 tick 的顺序是固定的：先把到期消息按发送顺序交给目标节点，再按节点编号检查计时器。延迟为 0 的消息会在下一个节点看计时器之前投递完，所以同一 tick 里可以走完一轮请求和应答。

选举超时按节点编号分车道。节点 `i` 的超时是

```
electionTimeoutMin + i * electionSeparation + jitter
```

`jitter` 来自该节点自己的 `Random`，范围是 `[0, electionJitter)`。车道宽度是 `electionJitter + 3 * maxDelay`，比「请求 + 投票 + 心跳」三次最大延迟更宽，所以编号更小的健康节点能在下一个节点超时之前完成选举。心跳间隔小于最短选举超时，Leader 活着时 Follower 不会抢选举。

竞选失败会把下一次超时加上 `failedElectionBackoff()`。这个增量比任何一条正常超时都大，连续失败还有上限。一个日志落后、term 被抬得很高的节点不能靠更短的超时一直打断别人。

丢包有两种。配置里的 `dropProbability` 用网络自己的 `Random(seed)` 决定。`dropNext(n)` 无条件丢掉接下来 n 条本来会入队的消息，测试用它制造确定的缺口。延迟是闭区间 `[minDelay, maxDelay]` 上的整数 tick。分区或宕机时，消息在发送处就丢掉；已经在途、送达时两端已经不连通的，送达时丢掉，不会在 `heal()` 之后补投。

`RaftCluster` 每个 tick 记录两件事。同一个 term 不能出现两个 Leader，一个 term 的 Leader 也不能中途换成另一个节点。凡是节点已经提交的下标，条目必须逐字相同。违反会留在 `safetyViolations()` 里。

## 怎么跑

在 `algorithms/raft-consensus-sim` 下。编译和测试把警告当错误：

```bash
mvn -B -ntp verify
```

只跑测试：

```bash
mvn -B -ntp test
```

演示默认种子 42、5 个节点：选出 n0，提交 `alpha=9` 并删掉 `beta`，再把 `{n0,n1}` 和 `{n2,n3,n4}` 切开。少数派写下 `lost=x` 但提交不了；多数派选出 n2，提交 `kept=1`。愈合以后 `lost` 被删掉，五台机器的日志和 map 一致。

```bash
mvn -q -DskipTests compile exec:java
```

不经过 exec 插件时：

```bash
mvn -q -DskipTests package
java -cp target/classes io.github.gaiyinhuosite.raft.Main
java -cp target/classes io.github.gaiyinhuosite.raft.Main 42 5
```

参数是 `Main [seed] [nodes]`。`nodes` 至少是 3。少数派大小是 `(nodes - 1) / 2`，剩下的一侧是严格多数。

种子 42、5 节点的输出：

```
nodes=5 seed=42 heartbeat=2 electionMin=12 delay=1..1 drop=0.0
t=16 leader=n0 term=1
t=21 replicated
  n0 LEADER term=1 vote=0 leader=0 commit=5 applied=5 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1] kv={alpha=9}
  n1 FOLLOWER term=1 vote=0 leader=0 commit=5 applied=5 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1] kv={alpha=9}
  n2 FOLLOWER term=1 vote=0 leader=0 commit=5 applied=5 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1] kv={alpha=9}
  n3 FOLLOWER term=1 vote=0 leader=0 commit=5 applied=5 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1] kv={alpha=9}
  n4 FOLLOWER term=1 vote=0 leader=0 commit=5 applied=5 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1] kv={alpha=9}
t=21 partition minority=[0, 1] majority=[2, 3, 4] lostIndex=6
t=49 majority leader=n2 term=2 oldLeader=LEADER
t=54 majority committed keptIndex=7 minorityCommit=5
  minority n0 LEADER term=1 vote=0 leader=0 commit=5 applied=5 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:put lost=x@t1] kv={alpha=9}
  majority n2 LEADER term=2 vote=2 leader=2 commit=7 applied=7 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:nop@t2, 7:put kept=1@t2] kv={alpha=9, kept=1}
t=54 heal
t=56 converged leader=n2
  n0 FOLLOWER term=2 vote=-1 leader=2 commit=7 applied=7 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:nop@t2, 7:put kept=1@t2] kv={alpha=9, kept=1}
  n1 FOLLOWER term=2 vote=-1 leader=2 commit=7 applied=7 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:nop@t2, 7:put kept=1@t2] kv={alpha=9, kept=1}
  n2 LEADER term=2 vote=2 leader=2 commit=7 applied=7 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:nop@t2, 7:put kept=1@t2] kv={alpha=9, kept=1}
  n3 FOLLOWER term=2 vote=2 leader=2 commit=7 applied=7 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:nop@t2, 7:put kept=1@t2] kv={alpha=9, kept=1}
  n4 FOLLOWER term=2 vote=2 leader=2 commit=7 applied=7 log=[1:nop@t1, 2:put alpha=1@t1, 3:put beta=2@t1, 4:put alpha=9@t1, 5:del beta@t1, 6:nop@t2, 7:put kept=1@t2] kv={alpha=9, kept=1}
```

`vote=-1` 表示这一 term 还没投过票。`lost=x` 只出现在少数派的未提交尾巴上，愈合后被多数派的 `nop@t2` 盖掉。

## 测试

全部用逻辑时钟往前推，不 `sleep`。`SimConfig.stable` 的延迟是 1 tick，丢包率是 0；随机性只留在选举超时的车道内抖动上。

- 5 个节点选出唯一 Leader，并且在心跳期间 term 不再上涨。25 个种子都跑一遍。
- `Put` / `Delete` 复制并提交到每个节点；Follower 不能提议。
- 连续三次把当前 Leader 宕掉，每一 term 仍然只有一个 Leader。
- Leader 宕机后剩下的节点选出新 Leader；旧节点重启时 term、投票和日志还在，map 按提交前缀重放。
- `{Leader, 另一台}` 与其余节点分区：少数派的新写入停在 `commitIndex` 之外；多数派可以提交。愈合后日志一致，未提交写入消失。
- 分区期间旧 Leader 仍自称 Leader；愈合后降为 Follower，term 不小于多数派。
- 落后节点强制竞选会被拒绝，已提交前缀最后仍在它的状态机里。
- `dropNext` 丢掉一轮消息，以及延迟 0..2、20% 丢包的固定种子，最后仍能提交。
- 同一种子的集群描述字字相同。
- 单节点本地提交；重启后日志还在，重新当选再把 map 放回来。
- 40 步崩溃、重启、分区和提议穿插之后，曾经提交的前缀仍是最终日志的前缀。

某一步没在给定 tick 内完成，断言会带上 `describe()`：当前时间、每个节点的角色、term、提交点和日志。

## 不变量

- 一个 term 最多一个 Leader。分区时可以有两个 Leader，但 term 一定不同，少数派提交不了新条目。
- 若两个节点都把下标 `i` 标成已提交，那么该下标上的 term 和命令相同。
- Leader 不会用旧 term 的条目直接推进 `commitIndex`。
- Follower 拒绝截断已经提交的下标。
- 超时、退让和丢包只影响什么时候选出 Leader，不改变上面几条。
