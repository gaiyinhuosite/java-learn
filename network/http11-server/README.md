# HTTP/1.1 服务器

用 `java.net.ServerSocket` 写的小型 HTTP/1.1 服务器。不用 Spring、Netty，也不用 `com.sun.net.httpserver`。请求从字节流里自己切。

## 做什么

接受 TCP 连接，解析请求行、头部和 `Content-Length` 正文，按方法 + 路径分发。

- `GET /health` 返回 `200`，正文是 `ok`
- `POST /echo` 返回 `200`，正文是请求体原样
- 没有这个路径返回 `404`
- 路径在、方法不对返回 `405`，`Allow` 列出这个路径上注册过的方法
- 出现 `Transfer-Encoding` 就返回 `501` 并关闭。`chunked` 不会被当成空正文
- 没有 `Content-Length`、也没有 `Transfer-Encoding`，这份请求没有正文。下一个字节是下一份请求
- HTTP/1.1 默认 keep-alive。`Connection: close` 写完响应就关。HTTP/1.0 默认关，除非带了 `keep-alive`。两个都有时 `close` 优先
- 空闲超过 `idleTimeout` 就关。这里的空闲是：缓冲区里没有还没解析的字节，正在等下一份请求的第一个字节

响应的状态行和头部用 CRLF，并且总是带 `Content-Length`。`Content-Length` 和 `Connection` 由服务器写，处理器设不了这两个头。

HTTP/1.1 必须有且只有一个非空的 `Host`，否则 `400`。只接受 origin-form（`/health`、`/echo?x=1`）。查询串不参与匹配，也不做百分号解码。方法区分大小写，路由要注册成大写。

## 怎么跑

```bash
mvn -q -DskipTests compile exec:java
```

进程在 `127.0.0.1` 的临时端口上起服务，自己发四次请求，然后退出。

```
200 ok
200 hello
404 not found
405 Allow: POST
```

## 用法

默认绑 `127.0.0.1`，端口 `0`（系统分配）。`Router.defaults()` 只有 `/health` 和 `/echo`。要加路径就自己组一个 `Router`，它不会在默认路由上追加。

```java
Router router = Router.builder()
        .withDefaults()
        .get("/time", request -> HttpResponse.text(200, "OK", "now"))
        .build();
HttpServer server = HttpServer.start(HttpServerConfig.builder().port(8080).build(), router);
try {
    System.out.println(server.port());
} finally {
    server.close();
}
```

`close()` 会停掉接受和线程池。工作线程是守护线程，不调用 `close()` 的话端口会占到进程退出。

## 实现要点

- 一个接受线程。连接交给 `ThreadPoolExecutor`，核心线程数和最大线程数相同，默认 4。队列是 `ArrayBlockingQueue`，默认 64，没有无界队列。工人都在忙、队列也满时，接受线程写 `503 Service Unavailable`（`Connection: close`，正文 `unavailable`）然后关掉这条连接。不用 `CallerRunsPolicy`：调用方执行会让接受线程去跑请求，后面的连接都得等它。这条 `503` 很短，写进发送缓冲就返回；对端把窗口收成 0 时，接受线程仍可能在这一下堵住。
- 一条连接占着一个工人，直到对端关掉、空闲超时，或者 `close()`。keep-alive 不是“请求结束就把线程还回去”。池子的大小是同时能挂着的连接数。
- 每个连接有一块 4 KiB 的读缓冲。一次 `read` 可能把下一份请求也带进来。正文只取 `Content-Length` 那么多字节，剩下的留在缓冲里给下一次解析。报文边界是字节计数，不是“读到连接没数据了”。
- 请求行、单个头部行、全部头部行各有上限，默认 8192、8192、32768 字节，正文默认 1 MiB。计数不含行尾 CRLF，头部总大小不含请求行和最后的空行。请求行超限是 `400`，头部超限是 `431`，正文超限是 `413`，写完就关。只认 CRLF，单独的 LF 是 `400`。头部名按 `Locale.ROOT` 转成小写再查。
- 读超时是单次 `read` 的上限，不是整份请求的总时限。还没读到这个请求的第一个字节时用 `idleTimeout`（默认 30 秒）；读到之后改用 `requestTimeout`（默认 10 秒）。中途超时回 `408` 并关闭。
- 404 和 405 的请求是完整的，可以继续 keep-alive。解析失败时边界已经不可信，所以关连接。关之前会把内核接收缓冲里已经到达的字节丢掉，最多 8 KiB，避免缓冲里还有未读数据时 `close` 发出 RST、对端看不到错误响应。已经在路上的字节，或者比这更大的正文，对端仍可能只看到连接被重置。
- `close()` 先停接受。正在等下一个请求的连接直接关。已经接受、但还排在队列里的连接，工人起来时发现正在停机，也不再读。已经读到字节、或正在跑路由的，等到 `shutdownGrace`（默认 5 秒）。到点还没结束就 `shutdownNow`，并关掉剩余的套接字。卡在 `sleep`、`wait` 或读套接字上的会回来。自己吞掉中断、又不碰套接字的循环停不掉。`close()` 可以再调一次，第二次会等到第一次做完。

## 测试覆盖

测试都连 `127.0.0.1` 和端口 `0`，用原始 `Socket` 写字节。每个测试有超时。

- `GET /health` 的状态行、`Content-Length`、正文 `ok`
- 查询串不参与路径匹配
- `POST /echo` 原样返回含 `0x00` 和 `0xFF` 的正文
- 头部名大小写不影响 `Host`、`Content-Length`、`Content-Type`、`Connection`
- 没有 `Content-Length` 的 POST 正文为空
- 未知路径 `404`；`GET /echo` 和 `POST /health` 得到 `405` 和对应的 `Allow`
- 请求行超限 `400`，单个头部超限和头部总大小超限 `431`，之后连接关掉
- `Content-Length` 超过上限时不读正文，直接 `413` 并关闭
- `Transfer-Encoding: chunked` 返回 `501`，正文不是请求体
- HTTP/1.1 缺少 `Host` 得到 `400`；HTTP/1.0 默认关闭；`HTTP/1.2` 得到 `505`
- 同一连接上一次写出两份请求（GET 然后 POST），两份响应都对，连接还在
- `Connection: close` 写完后读到 EOF
- keep-alive 之后不再发送，空闲超时断开
- 8 个客户端同时 POST 不同正文，各自拿回自己的字节
- 1 个工人、队列长度 1 时，第三个连接收到 `503` 并且被关掉，前两个请求仍能完成
- 停机时正在处理的请求能写完 `200`；宽限时间耗尽后 `close()` 会在时限内返回，卡住的客户端不再拿到 `200`
