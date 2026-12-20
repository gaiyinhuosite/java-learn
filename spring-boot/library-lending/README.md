# 图书借阅

Spring Boot 借还书接口。书有副本数，会员有借阅上限。到期按天计罚金，单位是分。H2、JPA、校验。默认端口 8080。

Library lending API with copies, due dates, fines in cents, and locked checkout.

## 做什么

- 建书：ISBN 10 或 13 位数字，副本 1 到 1000。可借副本一开始等于总副本。
- 建会员：编号 4 到 16 位大写字母或数字。不填 `maxLoans` 时默认 3，最大 10。
- 借书：会员和书都在、这本书该会员没有未还记录、未还数量低于上限、还有可借副本。借期 14 天。
- 还书：可借副本加回。到期日当天还，罚金 0。每逾期一天 50 分。已经还过再还是冲突。

两个请求同时借最后一本时，只会有一个成功。借书先锁会员行，再锁书行（`SELECT ... FOR UPDATE`），在锁里面看上限和副本。还书锁借阅行和书行。副本不会变成负数。

## 怎么跑

```bash
mvn -B -ntp verify
```

起服务：

```bash
mvn spring-boot:run
```

端口 8080。数据库是内存 H2，进程停了数据就没了。

```bash
curl -s localhost:8080/api/books -H 'content-type: application/json' \
  -d '{"isbn":"9780000000001","title":"航海学","author":"周航","copies":1}'

curl -s localhost:8080/api/members -H 'content-type: application/json' \
  -d '{"memberNo":"M1001","name":"林夏","maxLoans":2}'

curl -s localhost:8080/api/loans -H 'content-type: application/json' \
  -d '{"memberId":1,"bookId":1}'

curl -s localhost:8080/api/books/1
curl -s localhost:8080/api/members/1
curl -s localhost:8080/api/members/1/loans
curl -s -X POST localhost:8080/api/loans/1/return
```

## 接口

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/api/books` | 建书，201 |
| GET | `/api/books` | 按 ISBN 列出 |
| GET | `/api/books/{id}` | 一本书和可借副本 |
| POST | `/api/members` | 建会员，201 |
| GET | `/api/members/{id}` | 会员和未还数量 |
| GET | `/api/members/{id}/loans` | 这个会员的借阅 |
| POST | `/api/loans` | 借书，201 |
| GET | `/api/loans/{id}` | 一笔借阅 |
| POST | `/api/loans/{id}/return` | 还书 |

冲突时 HTTP 409，`error` 是 `NO_COPIES`、`LOAN_LIMIT`、`ALREADY_BORROWED`、`ALREADY_RETURNED` 或 `DUPLICATE`。没有这个 id 是 404 `NOT_FOUND`。字段不合法是 400 `VALIDATION`，`fields` 里是每个字段的原因。

## 技术点

- Spring Data JPA 映射书、会员、借阅。`open-in-view` 关掉，借阅查询用 join fetch。
- 借还在一个事务里完成。悲观写锁固定先会员后书，避免交叉等待。
- 罚金用 `long` 分，不用浮点。日期按注入的 `Clock`，测试里可以拨到逾期那天。
- Bean Validation 挡非法 ISBN、空书名、超范围的副本和上限。

## 测试

`LibraryLendingTest` 用 MockMvc 覆盖建档、借还、到期罚金 150 分、没副本、上限、重复借同一本、重复还书、校验和 404。并发用例让 8 个会员同时借只剩 1 本的书，断言只有一次 201，可借副本是 0。
