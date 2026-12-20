# java-learn

按类别整理的 Java 项目。每个项目单独构建、单独测试，用来练习，也用来在面试里把实现讲清楚。

Categorized Java projects. Each one builds and tests on its own.

## 项目索引

共 34 个：算法 5、数据结构 5、并发 4、Spring Boot 4、数据库/JDBC 4、设计模式 4、网络 4、命令行 4。

| 类别 | 项目 | 说明 | 技术点 | 代码 |
| --- | --- | --- | --- | --- | --- |
| 算法 | [astar-pathfinder](algorithms/astar-pathfinder/) | 网格和有向图上的最短路 | Dijkstra、A*、双向 A*、可插拔启发式 | `algorithms/astar-pathfinder` |
| 算法 | [consistent-hashing](algorithms/consistent-hashing/) | 带虚拟节点的一致性哈希环 | 环上顺时针查找、扩容少搬家、副本顺序 | `algorithms/consistent-hashing` |
| 算法 | [consistent-hashing-ring](algorithms/consistent-hashing-ring/) | 带权重和有界负载的一致性哈希环 | 权重虚拟节点、有界负载、热点溢出、分布统计 | `algorithms/consistent-hashing-ring` |
| 算法 | [raft-consensus-sim](algorithms/raft-consensus-sim/) | 可重放的内存 Raft 模拟 | 领袖选举、日志复制、网络分区、逻辑时钟 | `algorithms/raft-consensus-sim` |
| 算法 | [regex-engine](algorithms/regex-engine/) | Thompson NFA 正则引擎 | 递归下降、Thompson 构造、Pike VM、捕获组 | `algorithms/regex-engine` |
| 数据结构 | [bloom-filter-kit](data-structures/bloom-filter-kit/) | 布隆过滤器、HyperLogLog 和 Count-Min | 定容布隆、计数删除、基数估计、重键 | `data-structures/bloom-filter-kit` |
| 数据结构 | [bplus-tree-index](data-structures/bplus-tree-index/) | 支持范围扫描和快照的内存 B+ 树 | 叶子链表、范围扫描、分裂合并、校验快照 | `data-structures/bplus-tree-index` |
| 数据结构 | [lsm-tree-kv](data-structures/lsm-tree-kv/) | 可落盘的 LSM-Tree 键值引擎 | WAL、MemTable、SSTable、Bloom Filter、合并压缩 | `data-structures/lsm-tree-kv` |
| 数据结构 | [skip-list](data-structures/skip-list/) | 跳表实现的有序映射 | 随机层高、邻键查询、和 TreeMap 对拍 | `data-structures/skip-list` |
| 数据结构 | [skip-list-map](data-structures/skip-list-map/) | 可指定比较器的跳表有序映射 | 随机层高、范围查询、层高统计、读写锁 | `data-structures/skip-list-map` |
| 并发 | [mini-actor-system](concurrency/mini-actor-system/) | 邮箱串行处理的 Actor 运行时 | tell 与 ask、有界邮箱、监督策略、死信 | `concurrency/mini-actor-system` |
| 并发 | [rate-limiter-kit](concurrency/rate-limiter-kit/) | 令牌桶、漏桶和滑动窗口限流 | 整额申请、手动时钟、按键注册、空闲淘汰 | `concurrency/rate-limiter-kit` |
| 并发 | [ttl-lru-cache](concurrency/ttl-lru-cache/) | 固定容量、可过期的线程安全 LRU 缓存 | 双向链表、过期堆、锁外回调、并发测试 | `concurrency/ttl-lru-cache` |
| 并发 | [work-stealing-scheduler](concurrency/work-stealing-scheduler/) | 工作窃取线程池和 DAG 调度 | Chase–Lev 双端队列、窃取、成环检测、取消下游 | `concurrency/work-stealing-scheduler` |
| Spring Boot | [course-selection](spring-boot/course-selection/) | 选课接口：容量、学分、时间冲突 | H2、JPA、校验、行锁、并发占座 | `spring-boot/course-selection` |
| Spring Boot | [mini-task-queue](spring-boot/mini-task-queue/) | 带退避重试和死信的内存任务队列 | 延迟队列、指数退避、死信、幂等键 | `spring-boot/mini-task-queue` |
| Spring Boot | [url-shortener](spring-boot/url-shortener/) | 短链、过期跳转和点击统计 | Snowflake、Base62、302 跳转、滑动窗口限流 | `spring-boot/url-shortener` |
| Spring Boot | [library-lending](spring-boot/library-lending/) | 借还书、到期日和逾期罚金 | H2、JPA、校验、行锁、并发借最后一本 | `spring-boot/library-lending` |
| 数据库/JDBC | [connection-pool](database-jdbc/connection-pool/) | 代理归还的线程安全 JDBC 连接池 | 动态代理、空闲淘汰、寿命淘汰、泄漏检测 | `database-jdbc/connection-pool` |
| 数据库/JDBC | [jdbc-ledger](database-jdbc/jdbc-ledger/) | 复式记账的转账，余额用分 | 单事务、按 id 加锁、幂等键、有界连接池 | `database-jdbc/jdbc-ledger` |
| 数据库/JDBC | [mini-orm](database-jdbc/mini-orm/) | 注解映射的迷你 ORM 和有界连接池 | 注解映射、参数化查询、savepoint、线程上的事务 | `database-jdbc/mini-orm` |
| 数据库/JDBC | [schema-migrator](database-jdbc/schema-migrator/) | 按版本执行 SQL 迁移 | 校验和、单文件事务、语句拆分、dry-run | `database-jdbc/schema-migrator` |
| 设计模式 | [mini-di-container](design-patterns/mini-di-container/) | 构造器注入和动态代理拦截的 IoC 容器 | 构造器注入、限定符、循环依赖、JDK 动态代理 | `design-patterns/mini-di-container` |
| 设计模式 | [order-state-pipeline](design-patterns/order-state-pipeline/) | 订单从下单到签收的状态、校验和计价 | 转移表、守卫、责任链、折扣策略、领域事件 | `design-patterns/order-state-pipeline` |
| 设计模式 | [rule-engine-dsl](design-patterns/rule-engine-dsl/) | 手写解析、可热更新的规则引擎 | 递归下降、短路求值、优先级、热更新 | `design-patterns/rule-engine-dsl` |
| 设计模式 | [expression-interpreter](design-patterns/expression-interpreter/) | 算术和布尔表达式的解释器 | 解释器、组合、递归下降、规范形式、错误位置 | `design-patterns/expression-interpreter` |
| 网络 | [http11-server](network/http11-server/) | 基于 ServerSocket 的 HTTP/1.1 服务器 | 字节流切报文、有界线程池、keep-alive、停机 | `network/http11-server` |
| 网络 | [mini-http-server](network/mini-http-server/) | 基于 NIO 的 HTTP/1.1 服务器 | Selector、请求流水线、中间件、静态文件 | `network/mini-http-server` |
| 网络 | [mini-redis-resp](network/mini-redis-resp/) | RESP2 协议的内存 Redis | 单线程 NIO、字符串列表哈希、过期淘汰、AOF | `network/mini-redis-resp` |
| 网络 | [dns-resolver](network/dns-resolver/) | 最小 DNS 客户端，按 RFC 1035 编解码 | 名字压缩、UDP 截断改 TCP、跟随 CNAME、本机假服务器 | `network/dns-resolver` |
| 命令行 | [json-query-cli](tools-cli/json-query-cli/) | JSON 解析和 JSONPath 查询 | RFC 8259、路径查询、过滤谓词、标准输入 | `tools-cli/json-query-cli` |
| 命令行 | [log-analyzer-cli](tools-cli/log-analyzer-cli/) | 流式分析 JSONL 和 HTTP 访问日志 | 逐行读取、gzip、分位直方图、Top-K | `tools-cli/log-analyzer-cli` |
| 命令行 | [mini-cron-scheduler](tools-cli/mini-cron-scheduler/) | Cron 解析和进程内定时调度 | 五字段与六字段、英文别名、下次触发、中文说明 | `tools-cli/mini-cron-scheduler` |
| 命令行 | [csv-toolkit](tools-cli/csv-toolkit/) | RFC 4180 的 CSV 选列、过滤、排序和聚合 | 引号字段、where、group by、对齐表格 | `tools-cli/csv-toolkit` |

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
cd algorithms/astar-pathfinder && mvn test
cd algorithms/consistent-hashing && mvn test
cd algorithms/consistent-hashing-ring && mvn test
cd algorithms/raft-consensus-sim && mvn test
cd algorithms/regex-engine && mvn test
cd data-structures/bloom-filter-kit && mvn test
cd data-structures/bplus-tree-index && mvn test
cd data-structures/lsm-tree-kv && mvn test
cd data-structures/skip-list && mvn test
cd data-structures/skip-list-map && mvn test
cd concurrency/mini-actor-system && mvn test
cd concurrency/rate-limiter-kit && mvn test
cd concurrency/ttl-lru-cache && mvn test
cd concurrency/work-stealing-scheduler && mvn test
cd spring-boot/course-selection && mvn test
cd spring-boot/mini-task-queue && mvn test
cd spring-boot/url-shortener && mvn test
cd spring-boot/library-lending && mvn test
cd database-jdbc/connection-pool && mvn test
cd database-jdbc/jdbc-ledger && mvn test
cd database-jdbc/mini-orm && mvn test
cd database-jdbc/schema-migrator && mvn test
cd design-patterns/mini-di-container && mvn test
cd design-patterns/order-state-pipeline && mvn test
cd design-patterns/rule-engine-dsl && mvn test
cd design-patterns/expression-interpreter && mvn test
cd network/http11-server && mvn test
cd network/mini-http-server && mvn test
cd network/mini-redis-resp && mvn test
cd network/dns-resolver && mvn test
cd tools-cli/json-query-cli && mvn test
cd tools-cli/log-analyzer-cli && mvn test
cd tools-cli/mini-cron-scheduler && mvn test
cd tools-cli/csv-toolkit && mvn test
```

GitHub Actions 会找出仓库里所有 `pom.xml`（跳过 `target/`），对每个目录执行 `mvn -B -ntp verify`。解析插件或依赖时如果中央仓库返回 429 这类暂时错误，会按退避多试几次；测试已经开始之后的失败不会重试。新项目只要自带 `pom.xml`，就会进 CI，不用改工作流。

## 加一个项目

1. 放到上表对应的目录里，一个项目一个文件夹
2. 带上构建文件、JUnit 5 测试和 `README.md`（做什么、怎么跑、技术点）
3. 在上面的索引表加一行，并改索引里的项目总数
