# JSON 查询

手写的 RFC 8259 解析器和格式化输出，加上一份 JSONPath 子集。从文件或标准输入读一份 JSON，按路径取出值，再打印。纯 JDK，没有第三方 JSON 库。

## 怎么跑

```bash
mvn -B -ntp verify
```

`samples/store.json` 是一家书店。列出每本书的作者：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--query $..author --raw samples/store.json'
```

```
Nigel Rees
Evelyn Waugh
Herman Melville
J. R. R. Tolkien
```

价格大于 10 并且还在售的书名。查询里有空格时，用单引号包住表达式，再放进 `exec.args`：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args="--query '$.store.book[?(@.price > 10 && @.active == true)].title' --raw samples/store.json"
```

```
Sword of Honour
The Lord of the Rings
```

命中条数：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--count --query $.store.book[*] samples/store.json'
```

```
4
```

`samples/numbers.json` 按键名排序后漂亮打印。数字字面量原样保留，`1.50` 不会变成 `1.5`，`1e+2` 也不会变成 `100`：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--pretty --sort-keys samples/numbers.json'
```

```
{
  "big": 100000000000000000000,
  "exponent": 1e+2,
  "fraction": 1.50,
  "negZero": -0,
  "zero": 0
}
```

标准输入用 `-`。切片含起点、不含终点：

```bash
printf '%s' '[0,1,2,3,4,5]' | java -cp target/classes io.github.gaiyinhuosite.jsonq.Main --query '$[1:4]' -
```

```
1
2
3
```

没有文件参数时也读标准输入。`"--"` 后面的参数都当成文件名。`--help` 退出码是 0，说明打到 stdout。参数错误退出码是 2，错误信息和说明打到 stderr。JSON 或查询语法错误、读文件失败也是 2，只打错误行，不附带说明。`--exit-status` 且一条都没选中时退出码是 1，stdout 为空。

## JSONPath

从 `$` 开始，选择器从左往右套在上一步的每个结果上。多个结果按文档顺序各占一行，不包成数组。

| 写法 | 含义 |
| --- | --- |
| `$` | 整份文档 |
| `$.a.b` | 点号字段。名字是字母、数字、下划线，可以是 Unicode 字母 |
| `$['a.b']`、`$["a.b"]` | 引号字段，转义和 JSON 字符串一样。单引号里可以用 `\'` |
| `$.*`、`$[*]` | 对象的全部值，或数组的全部元素，保持原顺序 |
| `$[0]`、`$[-1]` | 下标。负数从末尾数，越界得到空结果 |
| `$[1:4]`、`$[1:4:2]`、`$[::-1]` | 切片。含起点、不含终点，省略和负数的规则与 Python 一样。步长不能为 0 |
| `$..id` | 从当前节点往下，按文档顺序收集叫这个名字的字段 |
| `$[?(@.price > 10 && @.active == true)]` | 过滤数组元素或对象的值 |

过滤表达式里 `@` 是当前元素，`$` 仍是整份文档，所以 `$.store.book[?(@.price < $.store.bicycle.price)]` 可以和另一支比较。比较符是 `==`、`!=`、`<`、`<=`、`>`、`>=`。`&&` 比 `||` 紧，可以用括号。字面量可以是数字、单引号或双引号字符串、`true`、`false`、`null`。

数字用 `BigDecimal` 比，`1.0`、`1` 和 `1e0` 相等。字符串按 UTF-16 码元比。类型不同时 `==` 为假、`!=` 为真，大小比较为假。对象比内容，不比键的顺序；数组比顺序。路径一条都没选中叫“缺失”：缺失和任何值（包括 `null`）做 `==` 都是假，做 `!=` 都是真。一边选出多项时，`==` 和大小比较只要有一对成立即可，`!=` 是 `==` 的否定。

过滤条件如果不是比较，只有 `false`、`null` 和缺失算假。`0`、`""` 和 `[]` 都算真，所以 `$[?(@.active)]` 只看这个布尔字段，`$[?(0)]` 会留下全部元素。

## 参数

```
--query, -q <expr>     不写就输出整份文档
--raw, -r              字符串去掉引号，和 jq -r 一样。别的类型仍是 JSON
--pretty               换行并缩进。空的 {} 和 [] 仍写在一行
--compact              紧凑输出。这是默认
--indent <n>           每一层几个空格，0 到 128。写出这个就等于带上 --pretty，默认 2
--sort-keys            打印时每一层对象按键的 UTF-16 码元排序。查询顺序不变
--count                只打印命中条数
--exit-status, -e      没有命中时退出码 1。null、false、0 都算命中
--max-depth <n>        最大嵌套层数，1 到 4096，默认 512
--help, -h
```

`--pretty` 和 `--compact` 不能一起用。`--indent` 不能和 `--compact` 一起用。

退出码：0 成功，1 是 `--exit-status` 且没有命中，2 是参数、语法或读失败。

## 解析

一份输入只能有一个值，前后可以有空格、制表符、LF、CR。`\r\n` 算一行。列号从 1 开始，按 Java 的 `char`（UTF-16 码元）计。语法错误是 `行:列: 原因`。

- 对象、数组、字符串、数字、`true`、`false`、`null`。
- 字符串支持 `\" \\ \/ \b \f \n \r \t` 和 `\uXXXX`。高位代理项紧接着低位代理项时合成一个增补字符。落单的代理项保留，写回去时用 `\uXXXX`，避免输出非法 UTF-8。
- 数字按 RFC 8259 扫描，字面量原样保存。`01`、`-01`、`1.`、`1e`、`+1` 都拒绝。比较和过滤用 `BigDecimal`，所以很长的整数不会丢精度。
- 对象里重复的键是错误，`{"a":1,"\u0061":2}` 也算重复。
- 每个 `{` 或 `[` 算一层，顶层是第 1 层。标量不再加层。超过 `--max-depth` 就在那个括号上报错。

## 实现要点

词法分析和递归下降是分开的。解析器只看 token，字符串和数字的扫描两边共用，所以文档里的 `\uD83D\uDE00` 和路径里的 `$['a.b']` 用同一套转义。

对象用插入顺序保存。`Map.copyOf` 的遍历顺序不稳定，这里用 `LinkedHashMap`。`--sort-keys` 只影响打印。

`$..id` 沿着文档顺序走：先遇到的字段先输出。`{"book":{"id":1},"id":2}` 得到 `1` 再得到 `2`。后代上的过滤也一样，`$..[?(@.price > 10)]` 先是书，后是自行车。

## 测试覆盖

- Unicode 转义、代理项对、落单代理项、非法转义、未转义的控制字符
- 尾随逗号、前导零、残缺指数、深度上限，以及 `行:列` 是否指在出错的那个字符
- 数字字面量往返，`1.0` 和 `1` 相等但打印仍是原来的写法
- 漂亮打印、缩进、递归排序
- 点号、引号字段、通配、正负下标、切片、步长、递归下降、六种比较和 `&&` / `||`
- 文件、标准输入、`-`、退出码 0/1/2
