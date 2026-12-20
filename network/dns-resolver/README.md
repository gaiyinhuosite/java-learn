# DNS 解析器

最小的 DNS 客户端。报文按 RFC 1035 自己编码和解码：12 字节头部、问题段、资源记录，以及名字压缩指针。查询走 UDP；响应带截断位时改用 TCP。答案是 CNAME、而查询类型不是 CNAME 时，再向同一台服务器查目标名字。测试在本机起假 DNS 服务，或直接喂固定字节，不访问外网。

## 做什么

支持向指定服务器查询 `A`、`AAAA`、`CNAME`、`MX`、`TXT`。默认端口 53，测试和演示用临时端口。

查询报文会设置 RD。响应必须带回同一个 ID，并且 QR 为 1。RCODE 为 NXDOMAIN 时返回空结果。其他非 0 的 RCODE 当成错误。

CNAME 跟随是迭代的：这一跳只拿当前名字的答案。如果响应里已经带了目标名字的目标类型记录，就直接用，不再发下一问。链最长 8 跳，名字绕回自己会报 CNAME loop。查询类型本身是 CNAME 时不跟随。

下面这些不做：从根开始的完整迭代、EDNS、DNSSEC、区域传送、缓存。

## 报文

头部字段按网络序读写。标志位包括 QR、OPCODE、AA、TC、RD、RA、RCODE。

名字是长度前缀标签，以 0 结束。单个标签最长 63 字节，整名线上最长 255 字节。解码时如果字节高两位是 `11`，后 14 位是指向报文内偏移的指针。指针必须落在报文里，不能成环，跳转次数有上限。问题段、记录所有者名字、CNAME 和 MX 的目标名字都走同一套解码。

资源记录按类型解释：

| 类型 | RDATA |
| --- | --- |
| A | 4 字节 IPv4 |
| AAAA | 16 字节 IPv6 |
| CNAME | 域名 |
| MX | 16 位优先级 + 域名 |
| TXT | 一段或多段长度前缀字符串 |

UDP 响应如果 TC 置位，客户端用同一份查询改走 TCP。TCP 报文前面有 2 字节长度。

## 怎么跑

```bash
mvn -B -ntp verify
```

`--demo` 在 `127.0.0.1` 的临时端口上起假服务器，查 `www.example.test` 的 A（会跟随 CNAME），再查 MX、TXT、AAAA：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--demo'
```

```
server 127.0.0.1:xxxxx
query www.example.test A
cname www.example.test -> example.test
example.test 60 A 192.0.2.10
query example.test MX
example.test 60 MX 10 mail.example.test
query example.test TXT
example.test 60 TXT "v=demo1" "lab"
query example.test AAAA
example.test 60 AAAA 2001:db8:0:0:0:0:0:10
```

端口每次不同。对已经在跑的服务器：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--server 127.0.0.1 --port 5353 example.test A'
```

`--help` 退出码是 0。参数或查询失败是 2。NXDOMAIN 或没有目标类型的记录是 1。

## 用法

```java
Resolver resolver = new Resolver(new DnsClient("127.0.0.1", 5353, Duration.ofSeconds(2)));
ResolveResult result = resolver.resolve("www.example.test", RecordType.A);
```

`FakeDnsServer` 给测试和演示用。`truncateUdp(true)` 让 UDP 只回截断响应，用来确认客户端会改走 TCP。`compress(true)` 让答案里的名字尽量写成指向问题段的指针。

## 实现要点

- `DnsCodec` 负责整包编解码。压缩指针解码后把读指针放回跳转前的位置，所以后面的 TYPE、CLASS 不会读错。
- 查询名字编码成小写。比较名字时忽略大小写，末尾的点会去掉。
- 假服务器在同一个端口上同时听 UDP 和 TCP。区数据按名字存放。查 A 但区里只有 CNAME 时，只回 CNAME，逼客户端自己跟随。
- 客户端每次查询用随机 ID，对不上就丢弃该响应。

## 测试覆盖

- 固定字节的查询布局，以及带压缩指针的 CNAME 样本
- A / AAAA / MX / TXT 往返，压缩后报文更短且能还原
- 指针成环、过短报文、空标签
- 本机 UDP 查询四种类型，两级 CNAME 跟随，CNAME 查询不跟随
- UDP 截断后改 TCP
- NXDOMAIN、无数据、CNAME 环
- `--demo` 和命令行参数
