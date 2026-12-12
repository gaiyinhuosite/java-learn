# java-learn

按类别整理的 Java 项目。每个项目单独构建、单独测试，用来练习，也用来在面试里把实现讲清楚。

Categorized Java projects. Each one builds and tests on its own.

## 项目索引

| 类别 | 项目 | 说明 | 技术点 | 代码 |
| --- | --- | --- | --- | --- | --- |
| 并发 | [ttl-lru-cache](concurrency/ttl-lru-cache/) | 固定容量、可过期的线程安全 LRU 缓存 | 双向链表、过期堆、锁外回调、并发测试 | `concurrency/ttl-lru-cache` |
| 数据结构 | [skip-list](data-structures/skip-list/) | 跳表实现的有序映射 | 随机层高、邻键查询、和 TreeMap 对拍 | `data-structures/skip-list` |
| 数据结构 | [lsm-tree-kv](data-structures/lsm-tree-kv/) | 可落盘的 LSM-Tree 键值引擎 | WAL、MemTable、SSTable、Bloom Filter、合并压缩 | `data-structures/lsm-tree-kv` |
| 算法 | [consistent-hashing](algorithms/consistent-hashing/) | 带虚拟节点的一致性哈希环 | 环上顺时针查找、扩容少搬家、副本顺序 | `algorithms/consistent-hashing` |
| Spring Boot | [course-selection](spring-boot/course-selection/) | 选课接口：容量、学分、时间冲突 | H2、JPA、校验、行锁、并发占座 | `spring-boot/course-selection` |
| 数据库/JDBC | [jdbc-ledger](database-jdbc/jdbc-ledger/) | 复式记账的转账，余额用分 | 单事务、按 id 加锁、幂等键、有界连接池 | `database-jdbc/jdbc-ledger` |
| 网络 | [http11-server](network/http11-server/) | 基于 ServerSocket 的 HTTP/1.1 服务器 | 字节流切报文、有界线程池、keep-alive、停机 | `network/http11-server` |
| 设计模式 | [order-state-pipeline](design-patterns/order-state-pipeline/) | 订单从下单到签收的状态、校验和计价 | 转移表、守卫、责任链、折扣策略、领域事件 | `design-patterns/order-state-pipeline` |
| 命令行 | [log-analyzer-cli](tools-cli/log-analyzer-cli/) | 流式分析 JSONL 和 HTTP 访问日志 | 逐行读取、gzip、分位直方图、Top-K | `tools-cli/log-analyzer-cli` |

## 目录

| 路径 | 放什么 |
| --- | --- |
| [algorithms](algorithms/) | 算法。排序、查找、图、动态规划，一题一个目录，用测试固定结果 |
| [data-structures](data-structures/) | 自己实现的数据结构，设计上要有可讲的地方 |
| [concurrency](concurrency/) | 并发。线程安全容器、同步、线程池，测试里包含多线程 |
| [spring-boot](spring-boot/) | Spring Boot 小应用，README 写明端口和启动方式 |
| [database-jdbc](database-jdbc/) | JDBC、事务、SQL。账号和 URL 从环境变量读 |
| [design-patterns](design-patterns/) | 设计模式。用能跑的代码说明它解决什么问题 |
| [network](network/) | Socket、HTTP、简单协议。默认测试在本地完成，访问外网的用例单独放 |
| [tools-cli](tools-cli/) | 命令行工具。README 给出示例命令和预期输出 |

## 构建

JDK 17 或以上，Maven。CI 使用 Temurin 21。

```bash
cd concurrency/ttl-lru-cache && mvn test
cd data-structures/skip-list && mvn test
cd data-structures/lsm-tree-kv && mvn test
cd algorithms/consistent-hashing && mvn test
cd spring-boot/course-selection && mvn test
cd database-jdbc/jdbc-ledger && mvn test
cd network/http11-server && mvn test
cd design-patterns/order-state-pipeline && mvn test
cd tools-cli/log-analyzer-cli && mvn test
```

GitHub Actions 会找出仓库里所有 `pom.xml`（跳过 `target/`），对每个目录执行 `mvn -B -ntp verify`。解析插件或依赖时如果中央仓库返回 429 这类暂时错误，会按退避多试几次；测试已经开始之后的失败不会重试。新项目只要自带 `pom.xml`，就会进 CI，不用改工作流。

## 加一个项目

1. 放到上表对应的目录里，一个项目一个文件夹
2. 带上构建文件、JUnit 5 测试和 `README.md`（做什么、怎么跑、技术点）
3. 在上面的索引表加一行
