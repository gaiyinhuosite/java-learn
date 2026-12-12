# RESP2 迷你 Redis

用 Java NIO 写的内存 Redis。一个线程跑 `Selector`，协议是 RESP2。不依赖 Netty。

## 做什么

监听 TCP，按 RESP2 切出命令，在内存里执行，再把回复写回去。一条连接上的读和写都是非阻塞的，半包会留在这个连接自己的缓冲区里，一次读到的多条命令会按顺序执行（pipeline）。

支持的类型是字符串、列表、哈希。键可以带过期时间。过期有两条路径：读到这个键时删（被动），事件循环每一轮再抽样删（主动）。可选的 AOF 把会改数据的命令按 RESP2 追加到文件，启动时重放；文件末尾被截断的半条记录会丢掉。

下面这些不做：事务、发布订阅、复制、RESP3、RDB、集合、流。命令名不区分大小写，键和值区分，并且按原始字节比较。

## 架构

```
客户端 TCP
    |
    v
+----------------------------------+
| 线程 redis-nio                   |
| Selector                         |
|   accept  ServerSocketChannel    |
|   read    每连接一个 RespDecoder |
|   write   每连接一个写缓冲       |
+----------------+-----------------+
                 |
                 v
          CommandExecutor
            /          \
     RedisStore        AofLog
  string / list / hash   变更写成 RESP2
  过期键的下标           启动时重放
            |
     每轮抽样 activeExpire
     碰到键时 passive expire
```

命令执行和过期扫描都在这条线程上，字典不加锁。并发来自多路复用：很多个 `SocketChannel` 同时挂在一个 `Selector` 上。写不完就留在该连接的写缓冲里，`OP_WRITE` 下次再写，慢客户端不会卡住别人。写缓冲超过 1 MiB 时暂停这条连接的读。

## 协议

客户端发的每条命令是一个 RESP2 数组，元素是 bulk string。服务端按类型回复。

| 类型 | 线上格式 |
| --- | --- |
| 简单字符串 | `+OK\r\n` |
| 错误 | `-ERR ...\r\n` |
| 整数 | `:1\r\n` |
| bulk string | `$6\r\nfoobar\r\n` |
| 空 bulk | `$0\r\n\r\n` |
| null bulk | `$-1\r\n` |
| 数组 | `*2\r\n$3\r\nGET\r\n$3\r\nkey\r\n` |
| 空数组 | `*0\r\n` |
| null 数组 | `*-1\r\n` |

解码器是增量的。`\r\n` 拆在两次 `read` 里、bulk 正文只到了一半，都先返回“还不够”，不把半条当成一条命令。一个 `read` 里有多条完整命令，就逐条执行。数组最多嵌套 32 层。

单行（简单字符串、错误、整数、长度行）默认不超过 64 KiB。单个 bulk 默认不超过 16 MiB。一整条命令默认不超过 32 MiB。超限、类型字节不对、bulk 后面的 CRLF 不对，回复 `-ERR Protocol error` 并关掉这条连接。边界已经不可信。

## 命令

| 命令 | 回复 |
| --- | --- |
| `PING [msg]` | 无参数 `+PONG`，有参数则把参数当 bulk 原样返回 |
| `ECHO msg` | bulk |
| `QUIT` | `+OK`，写完后关连接。缓冲里排在后面的字节不再执行 |
| `INFO` | bulk。`keys`、`total_commands_processed`、`connected_clients` |
| `SET key value [EX seconds \| PX millis] [NX \| XX]` | 成功 `+OK`。`NX`/`XX` 条件不满足是 null bulk |
| `GET key` | bulk，没有则 null bulk |
| `DEL key [key ...]` | 实际删掉的个数。同一个键出现两次只算一次 |
| `EXISTS key [key ...]` | 还在的个数。同一个键出现两次会算两次 |
| `INCR key` / `DECR key` | 64 位整数。键不存在时 `INCR` 得到 1，`DECR` 得到 -1 |
| `EXPIRE key seconds` / `PEXPIRE key millis` | 设上了是 1，键不存在是 0。时间是 0 表示立刻删掉 |
| `TTL key` / `PTTL key` | 剩余秒 / 毫秒。没有过期时间是 -1，键不存在是 -2 |
| `PERSIST key` | 拆掉过期时间是 1，否则 0 |
| `LPUSH` / `RPUSH key val [val ...]` | 新长度。参数从左到右依次压入 |
| `LPOP` / `RPOP key` | bulk，空了是 null bulk。列表空了这个键就删掉 |
| `LRANGE key start stop` | bulk 数组，两端都包含。负下标从尾部数，`-1` 是最后一个 |
| `LLEN key` | 长度，键不存在是 0 |
| `HSET key field val [field val ...]` | 这次新出现的字段个数。已有字段被覆盖时不算 |
| `HGET key field` | bulk，没有是 null bulk |
| `HDEL key field [field ...]` | 删掉的字段个数。哈希空了这个键就删掉 |
| `HGETALL key` | `field, value, field, value, ...`，按写入顺序。键不存在是空数组 |
| `PEXPIREAT key unix-millis` | 绝对过期时间。AOF 用它重放过期；客户端也可以发 |

`SET` 会换掉原来的类型，并且清掉旧的过期时间，除非这次自己带了 `EX`/`PX`。`INCR`、列表和哈希的修改保留原来的过期时间。类型不对时回复：

```
-WRONGTYPE Operation against a key holding the wrong kind of value
```

整数解析失败或加减溢出：

```
-ERR value is not an integer or out of range
```

值必须是可选的 `+`/`-` 再加数字，不接受空格。`Long.MIN_VALUE` 和 `Long.MAX_VALUE` 可以表示，再往外就是上面这条错误，键保持原样。

`SET` 的 `EX`/`PX` 必须是正整数，0 和负数是 `-ERR invalid expire time`。`EXPIRE`/`PEXPIRE` 接受 0（立刻删除），负数同样是这条错误。`NX` 和 `XX` 不能一起出现，`EX` 和 `PX` 也不能。

`TTL` 把剩余毫秒收成秒：`(remain + 500) / 1000`。不到半秒时结果是 0，键还在。只有 `expireAt <= now` 才当成没有这个键，回复 -2。

`INFO` 里的 `keys` 是字典里的条目数，含已经到点但还没被扫到的键。这和 Redis 的 keyspace 计数一样。`GET` / `EXISTS` / `TTL` 会先把这个键删掉，计数随后下降。

## 过期

时间来自 `Clock`。生产用 `Clock.SYSTEM`（`System.currentTimeMillis`）。测试传入自己的时钟，把时间往前拨，不靠 `Thread.sleep` 判断对错。

被动：`GET`、`EXISTS`、`DEL`、`TTL`、写入这个键的命令，发现 `expireAt <= now` 就先删掉，再按“没有这个键”继续。

主动：事件循环每次从 `select` 回来，如果开着主动过期，就从“带过期时间的键”里最多抽 20 个。这一轮里过期的不到四分之一就停；否则再来一轮，最多 16 轮。全是过期键时一轮删不完，下一轮接着删。活着的键占大多数时不会把整张表扫完。`RedisServerConfig.Builder.activeExpire(false)` 关掉主动扫描，被动仍然有效。

## AOF

`aofPath` 不为空时打开追加文件。`AofSync.ALWAYS`（默认）在每组命令写完后 `FileChannel.force`，回复发出去之前记录已经在盘上。`AofSync.NO` 只写进文件，刷盘交给操作系统。

会改数据的命令才追加。`SET` 带 `EX`/`PX`，以及 `EXPIRE`/`PEXPIRE`，记成 `SET`（如果是 SET）再加一条 `PEXPIREAT key 绝对毫秒`。相对时间如果按重放时的时钟再算一次，过期会被拉长。`EXPIRE 0` 记成 `DEL`。`GET` 这类只读命令不记。重放时不再往文件里写。

启动时从头解析。每条完整的 bulk 数组执行一次。文件在某条记录中间结束（长度不够、CRLF 还没到）时，把文件截到最后一条完整记录的末尾，前面的命令保留。一条已经完整、但不是 bulk 数组的值（例如 `+OK\r\n`）算损坏：启动失败，文件不动。

AOF 里的绝对时间用的是当时那个 `Clock` 的纪元。用假时钟写出的文件，要用同一个纪元的时钟重放。和 `System.currentTimeMillis` 混用的话，`PEXPIREAT` 会落在另一个时间轴上。

进程在 `SET` 和紧跟着的 `PEXPIREAT` 之间崩溃时，重放后键还在，但没有过期时间。两条记录不是一个原子写。

## 怎么跑

在本目录：

```bash
mvn -B -ntp verify
```

```bash
mvn -q -DskipTests compile exec:java
```

第二条在 `127.0.0.1` 的临时端口上起服务，自己发一轮命令，打印下面这些行，然后退出。

```
PONG
hello
OK
redis
1
2
3
a b c
1
ada
```

要挂住给 `redis-cli` 用：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args="--port 6379 --serve"
```

```bash
redis-cli -p 6379 ping
```

`redis-cli` 如果先发了 `COMMAND` 或 `HELLO`，会收到 `unknown command`。上面表里的命令可以照常发。`--aof data.aof` 打开追加文件。

## 用法

```java
RedisServer server = RedisServer.start(RedisServerConfig.builder()
        .port(6379)
        .aofPath(Path.of("data.aof"))
        .build());
try {
    System.out.println(server.port());
} finally {
    server.close();
}
```

默认绑 `127.0.0.1`，端口 `0`（系统分配），不写 AOF，主动过期开着，`select` 最多等 100 毫秒。`close()` 会停掉事件循环并放开端口。线程是守护线程，不调用 `close()` 的话端口会占到进程退出。`close()` 可以再调一次，第二次会等到第一次做完。

## 实现要点

- 接受、读、写、执行、主动过期都在 `redis-nio` 上。`SocketChannel` 是非阻塞的。内核发送缓冲写满时 `write` 返回 0，剩下的字节留在这个连接的 `OutboundBuffer`，兴趣集加上 `OP_WRITE`。
- 每个连接一个 `RespDecoder`。未消费的字节留在里面，所以半包和 pipeline 共用同一套解析。解析成功才移动读指针；字节已经够、但内容非法，才抛协议错误。
- 字典是 `HashMap`。带过期时间的键另外放在一个 `ArrayList` 里，抽样是 O(1) 按下标取，删除用和末尾交换。列表用 `ArrayDeque`，两头弹出是 O(1)。哈希用 `LinkedHashMap`，`HGETALL` 按第一次写入的顺序。
- 空列表、空哈希会删掉键，这样 `EXISTS` 和 `LLEN`、字段个数一致。
- `LPUSH key a b` 先压 `a` 再压 `b`，从左到右读是 `b a`。`RPUSH` 则保持参数顺序。`LRANGE` 的下标和 Redis 一样：先把负数加上长度，起点小于 0 就夹到 0，起点大于终点就是空数组。

## 测试覆盖

`mvn -B -ntp verify` 会编译（`-Xlint:all -Werror`）并跑测试。测试连的是 `127.0.0.1` 和端口 `0`，过期用假时钟。

- RESP2 各类型的编码再解码；CRLF 和 bulk 拆包；一次喂入两条；嵌套深度；超长行和超长 bulk
- 写缓冲在对端只收几个字节时留下尾巴，之后再写完
- `PING`/`ECHO`/`QUIT`、`SET` 的 `NX`/`XX`/`EX`/`PX`、二进制键值
- `INCR`/`DECR` 的创建、前导零、溢出后原值还在、类型错误
- `TTL` 四舍五入、到点边界、`SET` 清掉过期、`INCR` 保留过期、`EXPIRE 0` 立刻删除
- 列表的压入顺序、负下标、空了删键；哈希的新增计数、插入顺序、空了删键
- 主动过期：全部过期时跨轮删完；过期不足四分之一时只扫一轮
- `INFO` 在键到点但还没被访问时仍然计数；访问之后计数下降
- 真实套接字上的 pipeline、半包、逐字节写入
- 主动过期关掉时，时间拨过之后 `INFO` 的 `keys` 不变，`GET` 才删掉；开着时下一次循环就删
- 类型错误和未知命令之后连接还在；`QUIT` 和协议错误会关掉
- 8 个客户端同时 `INCR`，返回值正好是 `1..N` 各一次
- 一个客户端不读大回复时，另一个客户端的 `PING` 仍然能回来
- AOF 重放恢复字符串、列表、哈希、二进制和 `PEXPIREAT`；截掉最后一条的后半，前面的键还在，文件被收到完整记录的末尾；损坏的完整记录让启动失败且文件不变
