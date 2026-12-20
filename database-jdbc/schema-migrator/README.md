# Schema 迁移

Flyway 风格的 JDBC 迁移工具。从目录或 classpath 找出 `V1__init.sql` 这种文件，按数字版本执行，并把版本和校验和记在 `schema_history` 里。测试用内存 H2。

Flyway-style JDBC migrator with checksums and one transaction per file.

## 做什么

文件名必须是 `V` + 正整数 + `__` + 描述 + `.sql`。版本从 1 起连续，中间缺号会拒绝。扫描结果按版本排序。

`migrate` 对每个尚未执行的文件开一个事务：拆开 SQL 语句并执行，再写入历史表，然后提交。中途失败就回滚，这个文件不会记成已执行。已经执行过的文件再跑一遍是空操作。H2 会在 DDL 语句上隐式提交，所以失败文件里已经执行过的 `CREATE TABLE` 可能留在库里；同一文件里尚未提交的 DML 会撤掉。

启动时核对两件事：

- 已经执行过的文件还在，并且 SHA-256 和历史表里的一样。内容改了就停。
- 历史里的版本都能在本次扫描里找到。缺文件、或者历史最大版本之前还留着没执行的文件，也停。

`info` 只列出已执行和待执行，不改业务表。历史表不存在时会建出来。

SQL 拆分会跳过单引号字符串、双引号标识符、`--` 行注释和 `/* */` 块注释里的分号。字符串里的 `''` 和标识符里的 `""` 算转义。

## 怎么跑

```bash
mvn -B -ntp verify
```

对自带的 `db/migration` 做一次 dry-run 风格的 `info`，再真正迁移。默认连内存 H2，进程结束库就没了，所以演示用文件库：

```bash
export JDBC_URL='jdbc:h2:file:./migrate-data'
export JDBC_USER=sa
export JDBC_PASSWORD=

mvn -q -DskipTests compile exec:java -Dexec.args='info --classpath db/migration'
mvn -q -DskipTests compile exec:java -Dexec.args='migrate --classpath db/migration'
mvn -q -DskipTests compile exec:java -Dexec.args='info --classpath db/migration'
```

第一次 `info` 会看到 3 个 pending。`migrate` 打印 `applied V1__init.sql` 等三行。再跑 `info` 时 pending 为 0。第二次 `migrate` 打印 `no pending migrations`。

目录方式：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='migrate --dir src/main/resources/db/migration'
```

`JDBC_URL`、`JDBC_USER` 没设或是空白时，用 `jdbc:h2:mem:schema_migrator;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=10000` 和用户 `sa`。`JDBC_PASSWORD` 没设时是空密码。

参数不对退出码 2，迁移失败退出码 1。

## 技术点

- 发现：目录用 `DirectoryStream`，classpath 同时处理 `file:` 目录和 `jar:` 里的条目。
- 校验和是文件 UTF-8 文本的 SHA-256，换行变化也会让校验失败。
- 每个迁移单独 `setAutoCommit(false)`，成功 `commit`，失败 `rollback`。
- 历史表用 `PreparedStatement` 写入。迁移文件里的 SQL 来自仓库或调用方指定的目录，按脚本执行。
- 语句拆分是手写扫描，不靠简单的 `split(";")`。

## 测试

- 空库一次执行完全部文件，带分号的字符串保持完整
- 先执行 V1，再补上 V2，只跑新增文件
- 改已执行文件的内容，校验和不匹配
- 第二条语句失败时，同一文件里的插入回滚，历史不增加，修好后可以重跑
- 连续跑两次，第二次是空操作
- 缺文件、版本空洞、历史中间缺号
- classpath 能扫到打包进去的三个文件
- `info` 不执行 pending 文件
