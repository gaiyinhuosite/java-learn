# 日志分析

逐行读取 JSONL 和 HTTP 访问日志，统计请求数、错误率、状态码分布，按接口汇总次数、平均耗时和 QPS，并给出 P50/P95/P99 和最慢的若干个接口。纯 JDK，参数和 JSON 都自己解析。

## 做什么

- 从标准输入，或一个、多个文件读。文件名以 `.gz` 结尾时用 `GZIPInputStream` 边解压边读，不先落地成明文。
- 一行可以是 JSONL，也可以是下面两种访问日志。解析不了就计入 `bad_lines`，继续下一行。空行忽略，不算坏行。
- 按时间、状态码、路径前缀、路径正则、最小耗时过滤。被滤掉的行计入 `filtered`，不算坏行。
- 输出对齐的文本表，或 `--format json`。

## 怎么跑

```bash
mvn test
```

`samples/access.log` 里有 12 条有效记录和 2 条坏行，时间从 `00:00:00Z` 到 `00:00:59Z`。

```bash
mvn -q -DskipTests compile exec:java -Dexec.args="samples/access.log"
```

```
requests    12
filtered    0
bad_lines   2
errors      3
error_rate  25.00%
from        2026-12-12T00:00:00Z
to          2026-12-12T00:00:59Z
qps         0.203390

latency_ms
p50         18
p95         900
p99         900

status
200         7
201         1
404         1
500         3

endpoints
method  path              count   avg_ms       qps  p50  p95  p99
GET     /api/users/{id}       4   12.500  0.067797   12   18   18
POST    /api/orders           3  406.667  0.050847  240  900  900
GET     /health               2    1.500  0.033898    1    2    2
DELETE  /api/users/{id}       1  100.000  0.016949  100  100  100
GET     /api/orders/{id}      1   30.000  0.016949   30   30   30
GET     /api/search           1   40.000  0.016949   40   40   40

slowest
method  path              count   avg_ms       qps  p50  p95  p99
POST    /api/orders           3  406.667  0.050847  240  900  900
DELETE  /api/users/{id}       1  100.000  0.016949  100  100  100
GET     /api/search           1   40.000  0.016949   40   40   40
GET     /api/orders/{id}      1   30.000  0.016949   30   30   30
GET     /api/users/{id}       4   12.500  0.067797   12   18   18
```

只留 5xx，打成 JSON：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args="--status 5xx --format json samples/access.log"
```

```
{
  "requests": 3,
  "filtered": 9,
  "badLines": 2,
  "errors": 3,
  "errorRate": 1.000000,
  "from": "2026-12-12T00:00:03Z",
  "to": "2026-12-12T00:00:50Z",
  "qps": 0.063830,
  "latencyMs": {
    "p50": 240,
    "p95": 900,
    "p99": 900
  },
  "status": {
    "500": 3
  },
  "endpoints": [
    {
      "method": "POST",
      "path": "/api/orders",
      "count": 2,
      "avgMs": 570.000,
      "qps": 0.042553,
      "p50": 240,
      "p95": 900,
      "p99": 900
    },
    {
      "method": "DELETE",
      "path": "/api/users/{id}",
      "count": 1,
      "avgMs": 100.000,
      "qps": 0.021277,
      "p50": 100,
      "p95": 100,
      "p99": 100
    }
  ],
  "slowest": [
    {
      "method": "POST",
      "path": "/api/orders",
      "count": 2,
      "avgMs": 570.000,
      "qps": 0.042553,
      "p50": 240,
      "p95": 900,
      "p99": 900
    },
    {
      "method": "DELETE",
      "path": "/api/users/{id}",
      "count": 1,
      "avgMs": 100.000,
      "qps": 0.021277,
      "p50": 100,
      "p95": 100,
      "p99": 100
    }
  ]
}
```

没有文件参数时读标准输入。`"-"` 也是标准输入，`"--"` 后面的参数都当成文件名。参数错误退出码是 2，错误信息和使用说明打到 stderr。`--help` 退出码是 0，使用说明打到 stdout。读文件失败退出码是 1。

## 日志格式

JSONL，一行一个对象。同一类字段按下面的顺序取第一个出现的：

- 时间：`timestamp`、`time`、`ts`、`@timestamp`。字符串用 ISO-8601。整数 `>= 1e11` 当毫秒，`>= 1e9` 当秒。
- 方法：`method`、`httpMethod`、`http_method`
- 路径：`path`、`uri`、`url`。`http` 或 `https` 的 URL 只取 path。
- 状态码：`status`、`statusCode`、`status_code`，必须在 100 到 599。
- 耗时毫秒：`latency_ms`、`latencyMs`、`duration_ms`、`durationMs`、`elapsed_ms`、`elapsedMs`。小数四舍五入。
- 级别可选：`level`、`severity`。没有就按状态码推：5xx 是 `ERROR`，4xx 是 `WARN`，其余是 `INFO`。

普通行，耗时是整数毫秒，可以带 `ms`：

```
2026-12-12T00:00:15Z INFO GET /api/search 200 40
```

Nginx combined，最后一列是 `$request_time`，单位是秒，乘 1000 后四舍五入成毫秒。这种行没有级别，按状态码推。

```
10.0.0.1 - - [12/Dec/2026:00:00:40 +0000] "GET /api/users/9 HTTP/1.1" 200 100 "-" "curl/8.0" 0.015
```

路径先去掉 query 和 fragment，不做百分号解码。聚合前把纯数字段和 UUID 换成 `{id}`，所以 `/api/users/42` 和 `/api/users/7` 是同一个接口。过滤仍用去掉 query 之后的原路径，`--path-prefix /api/users/42` 可以命中这一条。

## 过滤和统计

- `--since` 含边界，`--until` 不含。两个都给时，since 必须早于 until。
- `--status` 可重复，也可用逗号写在一起：`5xx`、`404`、`500-599`。这些条件取并集。
- 多个 `--path-prefix` 取并集。`--path-regex` 是子串匹配。前缀、正则、状态码、最小耗时再取交集。`--min-latency` 含边界。
- `requests` 是留下来的请求。`errors` 是其中状态码 `>= 500` 的条数。`error_rate = errors / requests`。4xx 进状态码分布，不进错误率。
- QPS = 请求数 / (最晚时间 − 最早时间)。只有一条，或者所有时间相同，QPS 为空。不要求日志按时间有序。接口的 QPS 用同一段全局时间，不用这个接口自己的首尾。
- `endpoints` 按次数从高到低。`slowest` 取平均耗时最高的 `--top` 个，默认 5。平均耗时相同再比次数，然后比方法名和路径。
- P50/P95/P99 用 nearest-rank：延迟从小到大排，取第 `ceil(p/100 * N)` 个，位置从 1 开始。N=100 且延迟是 1 到 100 时，P50=50，P95=95，P99=99。全局一份，每个接口再各一份。

## 实现要点

一行解析完就丢掉。留下的是计数、状态码表，以及每个规范化接口一块固定大小的直方图。文件多大只影响耗时。内存随接口数增长，不随行数增长。

1024ms 以下每个毫秒一个桶，落在这里的分位和把样本排序之后取的值一样。1024ms 到 `2^30` ms，每个 2 的幂区间切成 64 个桶，报这个桶的上界。结果不会低于真实样本，绝对误差小于一个桶宽，相对误差小于 1/64（约 1.56%）。大于等于 `2^30` ms 的延迟进同一个溢出桶，报 `2^30`。

## 测试覆盖

- JSONL 的字段别名、epoch、小数耗时、URL 路径；普通行和 Nginx 的秒换毫秒
- 坏行、空行，以及坏行后面的有效行仍然计数
- `.gz` 和明文一起读；给了文件时不碰 stdin；损坏的 gzip 和缺失文件报错
- 时间、状态码、前缀、正则、最小耗时叠在一起
- P50/P95/P99 的 nearest-rank；粗桶的相对误差小于 1/64；Top-K 在平均耗时相同时按次数排
- 文本列对齐，JSON 能解析回去（路径里的引号会转义）；`--help` 退出码 0，非法参数退出码 2，读失败退出码 1
