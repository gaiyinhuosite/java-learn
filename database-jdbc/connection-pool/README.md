# 轻量 JDBC 连接池

一个线程安全的 JDBC 连接池。借出去的是动态代理，`close()` 把连接还回池里。后台有一条守护线程做空闲淘汰、寿命淘汰、补齐 `minIdle`，以及泄漏检测。

## 做什么

`MiniDataSource` 实现 `javax.sql.DataSource` 和 `AutoCloseable`。物理连接只创建到 `maxPoolSize` 为止。借出时用 `Connection.isValid`，或者跑一条 `validationQuery`。坏连接丢掉，换一条新的。

调用方拿到的 `Connection` 上，`close()` 不会关掉物理连接。它先回滚没提交的事务，把 auto-commit 打开，把 read-only 清掉，隔离级别放回 read committed，然后放回空闲队列。归还之后，`isClosed()` 为 true，再调用 `close()` 不会还第二次；其他方法抛 `SQLException`。

管家线程是 daemon。它做三件事：

- 空闲超过 `idleTimeoutMs` 的连接，在闲置数高于 `minIdle` 时淘汰
- 创建时间超过 `maxLifetimeMs` 的连接淘汰，哪怕因此低于 `minIdle`，然后再补到 `minIdle`
- 借出超过 `leakDetectionThresholdMs` 的连接记一条日志，并回调 `LeakListener`。回调里带有借出时的线程名和栈。同一次借出只报一次

这三个时间写成 0 就是关掉对应检查。`validationQuery` 留空则用 `isValid`。

## 怎么跑

```bash
mvn test
```

检查编译警告和测试：

```bash
mvn -B -ntp verify
```

演示对比「每次新建一条 H2 连接」和「从池里借」。池子顺序借 200 次，物理连接只开 1 条。耗时随机器变化。

```bash
mvn -q -DskipTests compile exec:java
```

```
raw  checkouts=200 elapsedMs=153
pool checkouts=200 elapsedMs=16 created=1 borrowed=200 idle=1 active=0 total=1
```

上面的毫秒数是一次运行的结果。`created=1` 表示 200 次借出复用了同一条物理连接。

## 用法

```java
PoolConfig config = PoolConfig.builder("jdbc:h2:mem:app;DB_CLOSE_DELAY=-1")
        .username("sa")
        .password("")
        .minIdle(1)
        .maxPoolSize(8)
        .connectionTimeoutMs(5_000)
        .idleTimeoutMs(600_000)
        .maxLifetimeMs(1_800_000)
        .leakDetectionThresholdMs(0)
        .validationQuery("SELECT 1")
        .leakListener(leak -> System.out.println(leak.threadName()))
        .build();
try (MiniDataSource pool = MiniDataSource.open(config)) {
    try (Connection connection = pool.getConnection()) {
        // connection.close() 归还，不关闭物理连接
    }
    PoolStats stats = pool.stats();
}
```

池子满了再借，等到 `connectionTimeoutMs` 后抛 `SQLTimeoutException`。`getConnection(username, password)` 只接受配置里的那一组账号。

`PoolStats` 的 `total` 是池子还握着的物理连接（空闲、借出、正在打开）。稳定之后 `total == active + idle`。`totalCreated` 只算校验通过并收进池子的连接。`totalEvicted` 统计空闲超时、寿命到期、校验失败和重置失败。`leakCount` 是已经上报过的泄漏次数。

## 配置

| 字段 | 默认 | 含义 |
| --- | --- | --- |
| `jdbcUrl` | 必填 | JDBC URL |
| `username` | `sa` | 用户名 |
| `password` | 空字符串 | 密码 |
| `minIdle` | 0 | 启动时预热，管家负责补齐。空闲淘汰不会低于这个数 |
| `maxPoolSize` | 8 | 物理连接上限 |
| `connectionTimeoutMs` | 30000 | 借不到连接时最多等这么久 |
| `idleTimeoutMs` | 600000 | 空闲超过这么久且数量高于 `minIdle` 才淘汰。0 关闭 |
| `maxLifetimeMs` | 1800000 | 从创建算起的寿命。0 关闭 |
| `leakDetectionThresholdMs` | 0 | 借出超过这么久就报泄漏。0 关闭 |
| `validationQuery` | 空 | 空则 `isValid(1)`，否则执行这条语句 |
| `housekeepingPeriodMs` | 0 | 管家间隔。0 表示按上面的超时自动选，最短 50 毫秒，最长 30 秒 |
| `leakListener` | 无 | 泄漏回调，在管家线程上执行，不要再去抢池子的锁 |

内存库建议带上 `DB_CLOSE_DELAY=-1`。H2 会在最后一条连接关掉时丢掉内存库，池子刚好一条都不拿着的时候需要把它留住。
