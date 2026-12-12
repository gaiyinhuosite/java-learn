# 短链

URL shortener and click analytics. H2, JPA, Snowflake ids, a sliding-window rate limit.

## 做什么

把一条 `http` 或 `https` 链接收成短码。不填短码时，用 Snowflake 生成 64 位 id，再编成 Base62。也可以指定 `customCode`。可以给 `ttlSeconds` 或 `expiresAt`，两个一起给会 400。都不给就不过期。

`GET /r/{code}` 在短码还有效时返回 302，`Location` 是原来的链接，并记一次点击：时间、Referer、User-Agent、客户端 IP 的哈希。短码没有，或者已经停用，是 404。过期是 410，这一次不记点击。

统计接口返回原始链接、创建时间、过期时间、总点击、按 IP 哈希去重后的访客数、来源前几名、最近的点击。停用之后统计也是 404。短码不回收，旧链接不会被改指到别的地址。

创建接口按客户端 IP 做滑动窗口限流。窗口和次数写在配置里，测试可以把次数改小。超限是 429，响应带 `Retry-After`。

## 怎么跑

```bash
mvn -B -ntp test
mvn -B -ntp verify
```

`verify` 会用 `-Xlint:all -Werror`、`--release 17` 编译，并跑全部测试。JDK 17 或以上。CI 用 Temurin 21，对每个带 `pom.xml` 的目录执行 `mvn -B -ntp verify`。

起服务：

```bash
mvn spring-boot:run
```

默认端口 8080。数据库是内存里的 H2，进程停了数据就没了。

```bash
curl -s -D - localhost:8080/api/v1/links \
  -H 'content-type: application/json' \
  -d '{"url":"https://example.com/docs?q=1","customCode":"docs","ttlSeconds":86400}'

curl -s -D - -o /dev/null localhost:8080/r/docs \
  -H 'Referer: https://news.example/item' \
  -H 'User-Agent: curl/8.0'

curl -s localhost:8080/api/v1/links/docs/stats

curl -s -D - -o /dev/null -X DELETE localhost:8080/api/v1/links/docs
```

## 接口

| 方法 | 路径 | 成功 | 失败 |
| --- | --- | --- | --- |
| POST | `/api/v1/links` | 201，`Location` 是短链 | 400 校验，409 短码已被占用，429 限流 |
| GET | `/r/{code}` | 302，`Location` 是原链接 | 404 没有或已停用，410 过期 |
| GET | `/api/v1/links/{code}/stats` | 200 | 404 |
| DELETE | `/api/v1/links/{code}` | 204 | 404。再删一次也是 404 |

错误正文是 RFC 7807 的 `ProblemDetail`（`application/problem+json`）。`code` 是 `VALIDATION`、`CODE_TAKEN`、`NOT_FOUND`、`GONE` 或 `RATE_LIMITED`。字段不合法时，`fields` 里是每个字段的原因。429 另外带 `Retry-After`，单位是秒。

`url` 必须是绝对的 `http` 或 `https`，最长 2048。`customCode` 是 3 到 32 位字母或数字，区分大小写。`ttlSeconds` 从 1 到 157680000（约 5 年）。`expiresAt` 必须晚于现在，并且不要和 `ttlSeconds` 一起传。

创建请求先过 Bean Validation，再检查 URL 和过期时间。这两步都通过之后，才按 IP 计入限流窗口，然后写库。字段格式不对是 400，不占名额。

默认每个 IP 在 60 秒内最多创建 30 条。改 `shortener.rate-limit.max-requests` 和 `shortener.rate-limit.window`。

## 实现要点

- Snowflake 的 64 位是 41 位毫秒（纪元 2024-01-01）、10 位 worker、12 位序列。`nextId()` 持有同一把锁。同一毫秒里序列加一，序列用尽就等到下一毫秒。时钟回拨会短等，等不到就失败，id 保持递增。worker 用 `shortener.snowflake-worker-id`。两个进程要配不同的 worker，否则 id 可能撞上。
- 生成的短码是这个 id 的 Base62。自定义短码直接写入 `code` 的唯一约束。并发抢同一个自定义短码时，一个 201，其余 409。
- 点击是追加插入，不在短链行上做 `+1`。统计时再 `count`、`count(distinct ip_hash)`、按 Referer 分组。跳转不用为了计数去锁短链那一行。
- 原始 IP 不入库。存的是 SHA-256（盐 + IP）的十六进制。盐是 `shortener.ip-hash-salt`。换盐之后，同一个 IP 的哈希会变。
- 限流是进程内的滑动窗口，每个 IP 一把锁。一次请求在 `now - t < window` 时还算在窗口里。被拒绝的那一次不写进窗口，客户端马上重试也不会把窗口往后推。窗口放在这个进程的内存里，适合单实例；多实例要把同一份时间戳放到共享存储。
- 停用把 `active` 设成 false。行还在，唯一约束还在。
- 时钟默认是 UTC。测试把 `shortener.clock` 设成 `mutable`，时间停在 2026-06-01，过期和限流不用 `sleep`。

## 配置

```yaml
shortener:
  public-base-url: http://localhost:8080
  ip-hash-salt: dev-salt-change-me
  snowflake-worker-id: 1
  top-referrers: 5
  recent-clicks: 20
  rate-limit:
    max-requests: 30
    window: 60s
```

`public-base-url` 用来拼响应里的 `shortUrl`。盐和 worker 上线前换成这次部署自己的值。

## 测试

`Base62Test`、`SnowflakeIdGeneratorTest`、`SlidingWindowRateLimiterTest` 不启动 Spring。覆盖 Base62 的往返和溢出，Snowflake 在同一毫秒里的序列、序列用尽后仍然递增、时钟回拨、多线程下不重复，以及滑动窗口的边界、不同 key、并发时不超过上限。

`UrlShortenerApiTest` 用 MockMvc。覆盖创建、302、自定义短码冲突、校验错误、410、统计聚合、停用，以及并发生成短码、并发抢同一个自定义短码。

`CreateLinkRateLimitTest` 把上限改成 2 次 / 30 秒，检查 429、`Retry-After`、另一个 IP 不受影响，以及窗口滑过之后可以再创建。
