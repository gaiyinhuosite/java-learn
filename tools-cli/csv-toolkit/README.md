# CSV 工具

命令行处理 CSV。解析和写出按 RFC 4180 自己实现：字段可以带逗号、换行，引号里的引号写成两个。支持选列、过滤、排序、分组聚合，结果可以是 CSV，也可以是对齐的文本表。没有第三方 CSV 库。

## 怎么跑

```bash
mvn -B -ntp verify
```

`samples/people.csv`：

```
name,dept,age,salary,city
Ada,eng,36,120,London
Lin,eng,29,90,Shanghai
Bo,sales,41,80,London
Cy,sales,33,70,Paris
Dee,eng,36,110,Paris
```

选出姓名和城市：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='select --columns name,city samples/people.csv'
```

```
name,city
Ada,London
Lin,Shanghai
Bo,London
Cy,Paris
Dee,Paris
```

程序写出的换行是 CRLF。上面为了好看写成了普通换行。

年龄至少 36，并且城市是 London：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args="where --filter 'age >= 36 AND city = London' samples/people.csv"
```

按工资从高到低：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='sort --by salary --numeric --desc samples/people.csv'
```

按部门汇总人数、工资合计和平均工资、年龄最小最大：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='group --by dept --count --sum salary --avg salary --min age --max age samples/people.csv'
```

```
dept,count,sum_salary,avg_salary,min_age,max_age
eng,3,320,106.66666667,29,36
sales,2,150,75,33,41
```

对齐表格：

```bash
mvn -q -DskipTests compile exec:java -Dexec.args='--format table select --columns name,age samples/people.csv'
```

```
name  age
----  ---
Ada   36
Lin   29
Bo    41
Cy    33
Dee   36
```

文件省略或写成 `-` 时读标准输入，所以可以把子命令串起来：

```bash
java -cp target/classes io.github.gaiyinhuosite.csv.Main where --filter 'dept = eng' samples/people.csv \
  | java -cp target/classes io.github.gaiyinhuosite.csv.Main sort --by salary --numeric --desc -
```

`--help` 退出码是 0。参数、解析或命令错误退出码是 2，错误信息在 stderr。

## 解析

第一行是表头。表头不能空，列名不能重复。后面每一行的字段数必须和表头相同。

- 字段用逗号分开。记录用 CRLF 或 LF 结束。最后一行可以没有换行。
- 字段可以加双引号。引号里可以有逗号、CR、LF。引号本身写成 `""`。
- 未加引号的字段里不能出现单独的 `"`。
- 行尾逗号表示最后一个字段是空串。
- 空文件没有表头，算错误。

写出时，字段含逗号、引号、CR 或 LF 就加上引号，里面的引号加倍。记录以 CRLF 结束。

语法错误带行号和列号，从 1 开始。

## 子命令

`select --columns a,b` 按给出的顺序留列。缺列是错误。

`where --filter '...'` 留下条件为真的行。比较符是 `=` `==` `!=` `<>` `<` `<=` `>` `>=`。两边都能解析成数字时按数字比，否则按字符串比。`AND` 比 `OR` 紧，可以用括号。字符串可以加单引号或双引号。

`sort --by age,name` 按这些列稳定排序。`--numeric` 把能解析的值当数字，不能解析的排在后面。`--desc` 反转全部排序键。

`group --by dept` 按列分组，组的顺序是第一次出现的顺序。聚合：

| 选项 | 输出列 |
| --- | --- |
| `--count` | `count` |
| `--sum salary` | `sum_salary` |
| `--avg salary` | `avg_salary`，最多 8 位小数，去掉尾零 |
| `--min age` | `min_age` |
| `--max age` | `max_age` |

`--sum`、`--avg`、`--min`、`--max` 可以写多次。参与这些聚合的单元格必须是数字。

`--format csv` 是默认。`--format table` 按列的最长单元格对齐，表头下面一行是 `-`。

## 实现要点

- 解析是逐字符的状态机：普通字段、引号字段、记录结束。引号字段里的换行不会拆成新记录。
- `Table` 把表头映射到下标，子命令只通过列名取单元格。
- `where` 自己做词法和递归下降，和 CSV 解析分开。
- 分组用插入顺序的 map，所以输出顺序稳定，方便测试和管道。

## 测试覆盖

- LF / CRLF、引号逗号、加倍引号、字段内换行、行尾空字段、末行无换行
- 写出后再读回，未闭合引号、裸引号、重复表头、列数不一致
- select、where 的比较和 AND / OR / 括号、数字排序和降序、五种聚合
- 对齐表格、样例文件、标准输入、帮助和错误退出码
