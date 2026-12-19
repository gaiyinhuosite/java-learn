# 正则引擎

纯 Java 17 的小型正则引擎。模式先解析成语法树，再用 Thompson 构造编成 NFA，匹配走 Pike VM。没有第三方运行时依赖。

A small Thompson NFA regex engine with linear-time matching.

## 做什么

支持的语法：

- 字面量、`.`（不匹配换行）
- `*`、`+`、`?`，默认贪婪
- `|` 选择
- `()` 捕获分组
- 字符类：`[abc]`、`[a-z]`、`[^0-9]`，类里可以写 `]` 和 `-`
- 转义：`\n` `\t` `\r` `\f`，以及把 `.*+?|()[]{}^$-/\` 当成普通字符
- `^` 行首、`$` 行尾

优先级从低到高：`|`、连接、后缀量词、原子。括号改变组合。

`Regex.matches` 要求整段输入都被吃掉。`Regex.find` 返回最左匹配，以及每个捕获组在原文里的起止下标。组 0 是整段匹配。可选组没有参与匹配时，起止是 `-1`。

语法错误带 0 起始的位置，并在模式下面标出 `^`：

```
position 0: unclosed group
(ab
^
```

## 怎么跑

```bash
mvn -B -ntp verify
```

命令行读一个模式，再按行匹配。默认是 `find`，命中的行原样打印。`--full` 要求整行匹配。`--groups` 在行后面打印捕获组。

```bash
printf 'abc\nzzz\naXc\n' | mvn -q -DskipTests compile exec:java -Dexec.args='a.c'
```

```
abc
aXc
```

```bash
printf 'aaabb\n' | mvn -q -DskipTests compile exec:java -Dexec.args='--groups "(a+)(b+)"'
```

```
aaabb
  0: aaabb [0,5)
  1: aaa [0,3)
  2: bb [3,5)
```

不经过 exec 插件时：

```bash
mvn -q -DskipTests package
java -cp target/classes io.github.gaiyinhuosite.regex.Main '^[A-Z][a-z]+$' names.txt
```

参数错误或模式非法时退出码是 2。

## 技术点

- 递归下降解析。空的选择分支合法，`a|` 可以匹配空串。
- Thompson 构造：连接是片段首尾相接，选择和量词插入 `SPLIT`。贪婪量词把继续循环的分支放在 `SPLIT` 的第一出口。
- Pike VM 按优先级保存线程列表。同一输入位置上，每个程序计数器最多进入一次，所以时间是 O(程序长度 × 输入长度)。`(a*)*b` 这类模式不会按回溯指数展开。
- 捕获用 `SAVE` 指令把当前下标写进线程自己的槽位。分裂时复制槽位数组。同一位置上先到达的高优先级线程留下，这是线性时间捕获的常见取舍，个别分组结果可以和回溯引擎不同。
- 匹配按 UTF-16 代码单元进行，不处理 Unicode 属性类。

## 测试

- 连接、选择、量词的优先级，以及括号
- 字符类、范围、否定、锚点、转义
- 捕获组下标，包括可选组未匹配
- 非法模式的位置
- `(a*)*b` 对两万个 `a` 在超时内结束
- 命令行的 find、full、groups 和语法错误
