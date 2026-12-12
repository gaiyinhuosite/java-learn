# 任务队列

内存里的异步任务队列。提交之后由线程池执行，失败按指数退避重试，次数用尽进入死信队列。

## 做什么

`POST /api/tasks` 提交一条任务。`type` 决定用哪个 `TaskHandler`，`payload` 是给处理器的 JSON 对象。`delayMs` 是第一次执行前的等待。`maxAttempts` 用尽后状态变成 `DEAD_LETTER`。带上 `idempotencyKey` 时，同一个键再次提交会返回原来的任务；键相同但 `type`、`payload`、`maxAttempts` 或 `delayMs` 不同，返回 409。

内置三个处理器，也可以再写一个 `TaskHandler` 交给 Spring 注册：

| type | 行为 |
| --- | --- |
| `echo` | 把 payload 原样放进 `result.echo`。可选 `sleepMs`（0 到 5000）用来占住工作线程 |
| `webhook-sim` | 不访问网络。`url` 必须是 `http` 或 `https`。成功时 `result.status` 是 202。`fail: true` 时这次执行失败 |
| `fail-n-times` | `failTimes` 表示这个任务 id 上前几次执行要失败。计数挂在任务 id 上，重新入队不会清掉，所以死信之后可以接着成功 |

## 架构

- `TaskController` 暴露 REST。参数不合法、任务不存在、状态冲突分别由 `@RestControllerAdvice` 收成 400、404、409 的 problem JSON。
- `TaskHandlerRegistry` 按 `type` 找处理器。
- `TaskQueueEngine` 用 `ConcurrentHashMap` 存任务，用 `DelayQueue` 按到期时间排序。先到期的先被取走，后提交但延迟更短的任务会排到前面。
- 工作线程数是 `queue.workers`。线程从 `DelayQueue` 取到任务后才执行，执行过程不占队列的锁。
- 某次执行失败且还有剩余次数时，状态变为 `FAILED`，等待 `baseDelayMs * 2^(attempt-1)`，并且不超过 `maxDelayMs`。`attempt` 从 1 开始，是刚刚失败的那一次。例如 `baseDelayMs=200`、`maxDelayMs=30000` 时，三次失败之间的等待是 200ms、400ms、800ms。
- 等待初次执行（`PENDING`）或等待退避（`FAILED`）时可以取消。`RUNNING`、`SUCCEEDED`、`DEAD_LETTER`、`CANCELLED` 再取消会 409。
- 只有 `DEAD_LETTER` 可以 `requeue`。重新入队沿用原来的 id、幂等键和 `maxAttempts`，`attemptCount` 从 0 再计。

状态：`PENDING` 等待首次执行，`RUNNING` 正在执行，`FAILED` 失败后等待下一次，`SUCCEEDED` 成功，`DEAD_LETTER` 次数用尽，`CANCELLED` 已取消。

进程退出后队列里的数据就没了。

## 怎么跑

在 `spring-boot/mini-task-queue` 目录：

```bash
mvn -B -ntp test
mvn -B -ntp verify
mvn spring-boot:run
```

默认端口 8080。`verify` 打开 `-Xlint:all -Werror`（去掉注解处理那一项），有编译警告就会失败。

## 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/tasks` | 提交。新建 201，幂等命中 200，响应头 `X-Idempotent-Replay: true` |
| GET | `/api/tasks/{id}` | 状态、次数、最近一次错误、时间、结果、每次尝试 |
| GET | `/api/tasks?status=&type=` | 列表，两个条件都可省略 |
| POST | `/api/tasks/{id}/cancel` | 取消还没开始跑的任务 |
| GET | `/api/tasks/dlq` | 死信列表 |
| POST | `/api/tasks/{id}/requeue` | 把死信再放回队列 |
| GET | `/api/tasks/stats` | `total` 和每个状态的数量 |

```bash
curl -s localhost:8080/api/tasks -H 'content-type: application/json' \
  -d '{"type":"echo","payload":{"message":"hello"},"maxAttempts":3,"delayMs":0}'

curl -s localhost:8080/api/tasks -H 'content-type: application/json' \
  -d '{"type":"fail-n-times","payload":{"failTimes":2},"maxAttempts":4,"delayMs":0,"idempotencyKey":"demo-1"}'

curl -s localhost:8080/api/tasks -H 'content-type: application/json' \
  -d '{"type":"webhook-sim","payload":{"url":"https://example.com/hook"},"maxAttempts":2,"delayMs":0}'

curl -s localhost:8080/api/tasks/{id}
curl -s 'localhost:8080/api/tasks?status=SUCCEEDED&type=echo'
curl -s localhost:8080/api/tasks/stats
curl -s localhost:8080/api/tasks/dlq
curl -s -X POST localhost:8080/api/tasks/{id}/cancel
curl -s -X POST localhost:8080/api/tasks/{id}/requeue
```

错误正文是 `application/problem+json`，`code` 为 `VALIDATION`（400）、`NOT_FOUND`（404）或 `CONFLICT`（409）。字段不合法时还有 `fields`。

## 配置

```yaml
queue:
  workers: 4
  base-delay-ms: 200
  max-delay-ms: 30000
```

`base-delay-ms` 不能大于 `max-delay-ms`。测试配置把退避改成 10ms，上限 40ms。

## 测试

`RetryPolicyTest` 只算退避公式，包括进位、封顶和溢出。

`TaskQueueEngineTest` 不启动 Spring。覆盖执行、幂等键、第 3 次成功时的 10ms/20ms 退避、封顶、死信和重新入队、取消等待中的任务、取消正在退避的任务、运行中取消被拒绝、延迟更短的任务先执行、并发提交同一个幂等键、四个工作线程同时占住。

`MiniTaskQueueApiTest` 用 MockMvc 走同一批 HTTP 路径，并检查 400、404、409 的 JSON。
