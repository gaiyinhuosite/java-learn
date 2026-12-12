# 迷你 HTTP/1.1 服务器

用 `java.nio` 写的非阻塞 HTTP/1.1 服务器。没有第三方依赖，也不用 `com.sun.net.httpserver`。请求从字节里自己切，响应自己拼。

## 架构

一条连接上的字节只在 **Selector 线程**里读和写。读满一份请求后，交给固定大小的工作线程池执行中间件和路由，避免慢处理器堵住事件循环。响应字节再交回 Selector，按提交顺序写出去。

```
accept / read / write          解析 + 中间件 + 路由
┌─────────────────────┐        ┌──────────────────┐
│ Selector 事件循环    │ ──请求─▶ │ 固定线程池        │
│ ServerSocketChannel │ ◀─响应── │ Router + Handler │
└─────────────────────┘        └──────────────────┘
```

一条 keep-alive 连接上，当前请求还在线程池里时，后面的字节可以继续进缓冲区。这就是流水线：两份请求可以一次写完，两份响应按顺序回来。`Connection: close` 写完这一份就关，缓冲区里剩下的字节不再解析。

`close()` 先停止 accept，等已经在跑的请求写完，再关套接字、停线程池。可以再调一次，第二次会等到第一次结束。不要在请求处理器里调用它，那样要等到停机超时才会返回。

## 能做什么

- `GET` `POST` `PUT` `DELETE`。路径参数写成 `/users/:id`。`/users/me` 这种字面量比 `/users/:id` 更优先
- 没有这个路径是 `404`。路径在、方法不对是 `405`，`Allow` 列出这个路径上注册过的方法
- 中间件按列表从外到内套起来。内置访问日志、`X-Response-Time`、异常转 `500`。推荐顺序是日志、异常、计时：日志才能看见最终状态码
- 静态文件挂在一个 URL 前缀上。路径段里的 `.` 和 `..` 直接拒绝；符号链接如果解析到目录外面，也是 `403`。按扩展名设置 `Content-Type`
- 绑定端口 `0` 时，`port()` 返回系统分配的端口

## 协议

- 只接受 origin-form（`/health`、`/echo?x=1`）。绝对 URL 和 `*` 是 `400`
- HTTP/1.1 必须有且只有一个非空的 `Host`，否则 `400`。HTTP/1.0 可以不带
- 没有 `Content-Length` 就没有正文，下一段字节是下一份请求。`Transfer-Encoding` 回 `501` 并关闭；它和 `Content-Length` 同时出现是 `400`
- 只认 CRLF。单独的 LF 是 `400`。解析失败、正文或头部超限时关闭连接，因为后面的边界已经不可信
- 请求行超过上限是 `400`，头部超过上限是 `431`，正文超过上限是 `413`。默认分别是 8 KiB、32 KiB、1 MiB
- 路径按段做百分号解码，`%2F` 和 NUL 拒绝。查询串里 `+` 是空格，路径里的 `+` 保持为加号。末尾的 `/` 去掉后再匹配，根路径仍是 `/`
- 响应的状态行和头部用 CRLF，总是带 `Content-Length` 和 `Connection`。HTTP/1.1 默认 `keep-alive`，HTTP/1.0 默认 `close`；两边都写了时 `close` 优先
- 方法区分大小写，注册时用大写。静态文件单文件最大 2 MiB，再大回 `413`

默认 4 个工作线程，队列 256。队列满了回 `503` 并关闭这条连接。

## 怎么跑

```bash
mvn -q -DskipTests compile exec:java
```

进程在 `127.0.0.1` 的临时端口上起服务，自己打几发请求，然后退出。标准输出类似：

```
listening 127.0.0.1:33221
GET /health 200 0ms
200 ok
GET /users/7 200 0ms
200 user=7
POST /echo 200 0ms
200 hello
GET /missing 404 0ms
404 not found
GET /static/hello.txt 200 0ms
200 hello-static
GET /boom 500 0ms
500 internal server error
```

`/boom` 会在标准错误打一行 `request failed`，正文仍然是固定的 `internal server error`，不带异常信息。耗时随机器变化。

要一直听着：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args="8080"
```

然后 `curl -s localhost:8080/health`。中断进程时会关掉端口。

全部测试：

```bash
mvn -B -ntp verify
```

## 用法

默认只绑 `127.0.0.1`。下面的列表里，日志在最外层。

```java
Router router = Router.builder()
        .get("/health", exchange -> exchange.response().text("ok"))
        .get("/users/:id", exchange ->
                exchange.response().text("user=" + exchange.pathParam("id")))
        .post("/echo", exchange -> exchange.response().body(exchange.request().body()))
        .files("/static", Path.of("public"))
        .build();

List<Middleware> middleware = List.of(
        Middlewares.logging(),
        Middlewares.exceptions(),
        Middlewares.timing());

try (MiniHttpServer server = MiniHttpServer.start(
        ServerConfig.builder().port(8080).build(), router, middleware)) {
    System.out.println(server.port());
}
```

`Middlewares.logging(Consumer)` 可以把访问日志接到自己的地方。计时中间件设置 `X-Response-Time`，单位是毫秒。异常中间件把处理器抛出的异常收成 `500`，已经写上的响应头还留着。

自己写一层时调用 `next`，否则链就断了：

```java
Middleware extra = (exchange, next) -> {
    next.handle(exchange);
    exchange.response().header("X-Node", "local");
};
```

## 测试

测试都绑 `127.0.0.1` 和端口 `0`，结束时 `close()`。解析、路由、中间件、静态文件有直接的单元测试。集成测试用 `java.net.http.HttpClient`，也用原始 `Socket`：

- keep-alive 上连续三份请求，以及一次写出两份请求的流水线（含没有 `Content-Length` 的 POST，避免把下一份请求吃进正文）
- 路径参数、查询参数、`%20`、`404` / `405` / `500`
- 静态文件的类型、目录下的 `index.html`、`..`、`%2e%2e`、编码斜杠、越界符号链接
- 坏请求、缺 `Host`、`HTTP/2.0`、`chunked`、头部和正文超限
- HTTP/1.0 默认关闭、`keep-alive` 复用、`Connection: close`
- 32 个并发请求，路径参数不会串
- 重复 `close()` 之后，原端口拒绝新连接
