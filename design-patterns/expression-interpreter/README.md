# 表达式解释器

手写词法和递归下降解析，把算术和布尔表达式编成语法树。每个节点自己求值，也自己打印带括号的规范形式。解释器模式负责求值，组合模式负责把子表达式嵌进一元、二元和函数调用节点。没有第三方运行时依赖。

这和仓库里的规则引擎不是同一件事：这里没有事实路径、规则优先级或热更新，只解释一条表达式。

## 语言

优先级从低到高：`||`、`&&`、`==` `!=`、`<` `<=` `>` `>=`、`+` `-`、`*` `/` `%`、一元 `-` 和 `!`。同一层二元运算从左结合。一元运算从右结合，所以 `--1` 是 `-(-1)`。括号改变组合。

字面量是数字、`true`、`false`。数字可以带小数和指数，例如 `10.50`、`1e2`、`.5`。标识符是变量。内置函数：

| 函数 | 参数 | 结果 |
| --- | --- | --- |
| `abs(x)` | 1 个数字 | 绝对值 |
| `min(...)` / `max(...)` | 至少 1 个数字 | 最小 / 最大 |
| `sqrt(x)` | 1 个非负数字 | 平方根，16 位有效数字 |
| `pow(x, n)` | 数字和整数指数 | 幂 |
| `floor(x)` / `ceil(x)` / `round(x)` | 1 个数字 | 向下、向上、四舍五入到整数 |

`&&` 和 `||` 短路。左边已经能决定结果时，右边不求值，未定义的变量也不会被碰到。

算术和比较（相等除外）要求两边都是数字。`!`、`&&`、`||` 要求布尔。`==` 和 `!=` 在类型不同时分别得到 `false` 和 `true`。除数或模数为 0 是错误。

数字用 `BigDecimal`。`0.1 + 0.2` 得到 `0.3`。除法保留 16 位有效数字，四舍五入。

## 规范形式

打印时每个二元和一元运算都带括号，函数参数按原顺序展开，数字去掉多余的尾零：

```
1 + 2 * 3     ->  (1 + (2 * 3))
10 - 3 - 2    ->  ((10 - 3) - 2)
min(1, 2+3)   ->  min(1, (2 + 3))
abs(-4)       ->  abs((-4))
```

## 错误位置

词法、语法和求值错误都带行号、列号，以及指向出错位置的 `^`。列号从 1 开始。

```
line 1, column 4: expected expression, found end of input
1 +
   ^
```

## 怎么跑

```bash
mvn -B -ntp verify
```

没有参数时跑内置示例：`a=4`、`b=9`、`ready=true`，表达式是 `min(a, b) + abs(-3) * 2 >= 10 && ready`。

```bash
mvn -q -DskipTests compile exec:java
```

```
expr  min(a, b) + abs(-3) * 2 >= 10 && ready
canon (((min(a, b) + (abs((-3)) * 2)) >= 10) && ready)
value true
```

求值、只打印规范形式、两者都打印：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--var x=4 "x * 3 + 1"'
mvn -q -DskipTests compile exec:java -Dexec.args='--print "1+2*3"'
mvn -q -DskipTests compile exec:java -Dexec.args='--both "1+2*3"'
```

```
13
```

```
(1 + (2 * 3))
```

```
(1 + (2 * 3))
7
```

`--help` 退出码是 0。参数错误、语法错误、求值错误退出码是 2。

## 用法

```java
Context context = Context.empty().set("x", 2).set("ok", true);
Expr expr = Interpreter.parse("x * 3 + 1 > 5 && ok");
String canon = expr.canonical();
Value value = expr.interpret(context, "x * 3 + 1 > 5 && ok");
```

## 实现要点

- 词法一次扫完整份输入，解析器只看 token。位置记在 token 上，错误信息能指回原文。
- `Expr` 是组合接口。`NumberExpr`、`BooleanExpr`、`VariableExpr` 是叶子；`UnaryExpr`、`BinaryExpr`、`CallExpr` 持有子节点。
- 求值走 `interpret`，打印走 `printCanonical`。解析阶段不计算，所以 `--print` 不需要变量。
- 函数名在求值时按小写查找。未知函数、参数个数不对、参数类型不对，都在调用处报错。

## 测试覆盖

- 行列号、双字符运算符、数字和关键字
- 优先级、左结合、一元右结合、括号
- 短路、变量、内置函数、小数精度
- 缺操作数、未闭合括号、类型错误、除零，以及错误位置上的 `^`
- 命令行的 `--var`、`--print`、`--both`、示例和退出码
