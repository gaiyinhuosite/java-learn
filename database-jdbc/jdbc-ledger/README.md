# 复式记账

Double-entry account ledger on plain JDBC and embedded H2.

## 做什么

账户之间转账。一笔转账在一个事务里做完：两个余额一起改，`transfers` 记一笔，`ledger_entries` 记两条，`idempotency_keys` 记下这次请求的键。转出那条分录是负数，转入那条是正数，两条相加为 0。

金额是 `long`，单位是分，列类型是 `BIGINT`。二进制浮点表达不了十进制的分，舍入之后账会对不上。

`TransferService.transfer(from, to, amountCents, idempotencyKey)` 会拒绝这些调用：金额不是正数、转出和转入是同一个账户、余额不够、这个键已经用来转过别的账户或别的金额。同一个键再调一次，返回原来那笔，`replayed` 为 true，余额不动。余额不够会回滚，键不落库，账户有钱之后可以用同一个键重试。

全部账户的余额之和等于开户金额之和。`checkInvariant()` 按 id 从小到大锁住所有账户，然后核对三件事：余额之和等于开户之和，全部分录相加为 0，每个账户的余额等于开户金额加上它自己的分录。

## 怎么跑

```bash
mvn test
```

演示。不设环境变量时用内存里的 H2，进程结束数据就没了。

```bash
mvn -q -DskipTests compile exec:java
```

```
cash -> rent 2500 key=rent-2026-12 id=1 replayed=false
cash -> rent 2500 key=rent-2026-12 id=1 replayed=true
cash -> food 1800 key=groceries id=2 replayed=false
rejected: food has 2300 cents, need 10000
cash 5700
rent 2500
food 2300
total 10500
cash -2500 transfer 1
cash -1800 transfer 2
invariant ok
```

换成文件库时，工作目录下会生成 `ledger-data.mv.db`。演示假定这个库是空的，第二次再跑会因为账户已经在而失败。

```bash
JDBC_URL='jdbc:h2:file:./ledger-data;LOCK_TIMEOUT=10000' \
JDBC_USER=sa \
JDBC_PASSWORD= \
mvn -q -DskipTests compile exec:java
```

`JDBC_URL` 和 `JDBC_USER` 没设或者是空白时用默认值。`JDBC_PASSWORD` 没设时是空密码；设成空字符串会保留，不会再填默认值。

默认 URL 是 `jdbc:h2:mem:ledger;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000`，用户 `sa`。H2 会在最后一条连接关掉时丢掉内存库，`DB_CLOSE_DELAY=-1` 用来盖住池子刚好一条连接都不拿着的那一下。`LOCK_TIMEOUT` 的单位是毫秒，行锁等太久就失败。

## 用法

```java
try (Ledger ledger = Ledger.open(JdbcSettings.fromEnvironment())) {
    ledger.openAccount("cash", 10_000);
    ledger.openAccount("rent", 0);
    TransferResult result = ledger.transfer("cash", "rent", 2_500, "rent-2026-12");
    List<Account> balances = ledger.balances();
    List<LedgerEntry> cash = ledger.entries("cash");
    ledger.checkInvariant();
}
```

`Ledger.open` 建连接池，并执行 classpath 上的 `db/migration/V1__ledger.sql`。池子默认 8 条连接，获取超时 5 秒。

## 实现要点

- 事务在 `TransferService` 里手写。`setAutoCommit(false)`，隔离级别设成 `READ_COMMITTED`，成功走 `commit`，失败走 `rollback`。连接还回池子时，如果事务还开着，池子再 `rollback` 一次，把自动提交设回 true，隔离级别设回 read committed。下一次借出不会带上半截事务。
- 加锁顺序固定。先 `SELECT ... FOR UPDATE` id 较小的账户，再锁较大的。A 转给 B 和 B 转给 A 都先拿小 id，不会互相握着对方正在等的那把锁。`checkInvariant()` 也按 id 从小到大锁完全部账户，和转账的顺序一致，核对的时候不会和转账交叉死等。
- 幂等键是 `idempotency_keys` 的主键。事务里先读一遍；锁上两行之后再读一遍，这样同一个键的重放会看到已经提交的那笔。两组互不相干的账户用同一个键时，行锁挡不住它们同时往下走，后插入的那个撞上唯一约束（SQLState `23505`），回滚自己改过的余额，再把已经提交的那笔读出来。参数对不上就拒绝。
- 余额加减用 `Math.addExact` / `Math.subtractExact`。溢出抛 `ArithmeticException`，这笔转账回滚。核对总和时用 `BigInteger`：两个接近 `Long.MAX_VALUE` 的开户金额加起来放不进 `long`，逐笔账仍然是对的。`totalBalanceCents()` 要求这个和本身放得进 `long`，放不下就失败。
- 连接池是手写的，有上界，获取会超时，锁是公平的 `ReentrantLock`。HikariCP 另外做了这些事：空闲连接回收、最大寿命、心跳、借出前校验、泄漏探测、语句缓存、JMX。这里的连接开到 `maxSize` 就留到 `close()`。忘记归还会占住名额，别的调用方等到超时。这个账本够用；连接数上去之后换 HikariCP。
- 建表脚本用 `Statement` 执行，脚本在 classpath 上，不拼接用户输入。账户、转账、分录、幂等键的读写都是 `PreparedStatement`。一笔转账的两条分录用一次 batch 写进去。

## 测试覆盖

- 转账之后两边余额、一负一正两条分录、总额不变
- 余额不足时余额和分录都不变；同一个键把金额改小后可以成功
- 写入之后、提交之前失败，余额回到转账前，同一个键可以重试
- 同一个键不重复扣款；键相同但金额或账户不同则拒绝
- 非正金额、同一账户、不存在的账户、空白或过长的键、重复开户
- 账户名里带引号和分号，SQL 仍按名字查找
- 贷方加完会超出 `long` 时不入账
- 两个方向同时对转，不发生死锁，分录条数对得上
- 8 个线程在 4 个账户之间随机转账，总额守恒；测试带超时
- 8 个线程用同一个键，只入账一次
- 同一个键打在两组互不相干的账户上，只有一组入账
- 池子拿满之后获取超时，归还后可以继续拿；归还时回滚未提交的写入，自动提交和隔离级别复位
