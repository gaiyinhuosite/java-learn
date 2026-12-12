# 规则引擎 DSL

手写词法和递归下降解析器，把表达式编成不可变语法树再解释执行。没有第三方依赖。规则集放在 `AtomicReference` 里，热更新不会把正在跑的求值拆成两半。

A zero-dependency business rule engine and expression DSL.

## 表达式

优先级从高到低：`!`（以及一元 `+` `-`）、`* / %`、`+ -`、`< <= > >=`、`== !=`、`in` `contains` `matches`、`&&`、`||`。同一层从左结合，括号可以改组合。`&&` 和 `||` 短路，右边不求值。

字面量是数字（`BigDecimal`）、字符串、`true` / `false`、`null` 和列表，例如 `["CN", "US"]`。标识符可以写成点路径：`user.vipLevel`、`order.amount`。`//` 和 `/* */` 是注释。

事实里的 `int`、`long`、`double` 会转成 `BigDecimal` 再运算。除法保留 16 位小数，四舍五入。缺失的路径是 `null`，不抛异常：算术结果变成 `null`，比较和 `in` / `contains` / `matches` 为 false，布尔位置上的 `null` 当作 false。

`in` 判断元素是否在列表里。`contains` 左边是列表时查元素，左边是字符串时查子串。`matches` 用正则，匹配整段文本。

语法错误带行号、列号，以及指向出错位置的 `^`：

```
line 1, column 4: expected expression, found end of input
1 +
   ^
```

## 规则

`Rule` 有优先级（数字大的先跑）、分组和标签。优先级相同则保持加入顺序。

- `stopOnFirstMatch`：选中的规则里，第一条命中的执行动作，后面的记为 `SKIPPED`，条件不再算。
- `evaluateAll`：命中的全部执行，前面动作写进上下文的值，后面的条件可以读到。

`ExecutionTrace` 记下每条被选中的规则、条件结果、执行的动作名，以及耗时（纳秒）。按分组或标签过滤时，没选中的规则不会出现在轨迹里。

`reload` 整体换上新的 `RuleSet`。一次求值只使用它读到的那份快照。`FactContext` 不要跨线程共用。

## 怎么跑

```bash
mvn -q -DskipTests compile exec:java
```

金卡用户，订单 520 元，券是 `SAVE10`，下单国家和 IP 国家不一致，备注里有 `password`。折扣规则互斥，所以金卡 15% 命中后，满减和券不再执行。风控规则全部计算，命中的标记叠在一起。随后热更新插入一条更高优先级的闪购 30%，再跑一遍折扣。

```
shopper vip=GOLD country=CN chargebacks=1
order amount=520.00 coupon=SAVE10 ipCountry=RU category=digital note=please send the password
discount mode=STOP_ON_FIRST_MATCH generation=1
  NOT_MATCHED platinum-20 p=400 matched=false actions=-
  MATCHED gold-15 p=300 matched=true actions=apply-gold-15
  SKIPPED coupon-10 p=200 matched=skipped actions=-
  SKIPPED new-user-8 p=100 matched=skipped actions=-
  SKIPPED threshold-5 p=50 matched=skipped actions=-
  fired [gold-15]
quote code=GOLD15 percent=15 amount=78.00
risk mode=EVALUATE_ALL generation=1
  NOT_MATCHED high-amount p=80 matched=false actions=-
  NOT_MATCHED chargeback p=70 matched=false actions=-
  MATCHED geo-ip p=60 matched=true actions=flag-geo
  MATCHED country-mismatch p=50 matched=true actions=flag-country-mismatch
  NOT_MATCHED giftcard p=40 matched=false actions=-
  MATCHED suspicious-note p=30 matched=true actions=flag-suspicious-note
  fired [geo-ip, country-mismatch, suspicious-note]
riskFlags [geo, country-mismatch, suspicious-note]
discount after reload mode=STOP_ON_FIRST_MATCH generation=2
  MATCHED flash-30 p=500 matched=true actions=apply-flash-30
  SKIPPED platinum-20 p=400 matched=skipped actions=-
  SKIPPED gold-15 p=300 matched=skipped actions=-
  SKIPPED coupon-10 p=200 matched=skipped actions=-
  SKIPPED new-user-8 p=100 matched=skipped actions=-
  SKIPPED threshold-5 p=50 matched=skipped actions=-
  fired [flash-30]
quote code=FLASH30 percent=30 amount=156.00
```

轨迹里的耗时在 `ExecutionTrace` 上，示例不打印，避免每次运行数字不一样。

测试：

```bash
mvn test
```

## 用法

```java
RuleEngine engine = new RuleEngine();
engine.reload(List.of(Rule.builder("gold")
        .priority(100)
        .group("discount")
        .tags("pricing")
        .when("user.vipLevel == \"GOLD\" && order.amount >= 100")
        .then(Action.named("gold-15", ctx -> ctx.set("discountPercent", new BigDecimal("15"))))
        .build()));

FactContext facts = FactContext.of(Map.of(
        "user", Map.of("vipLevel", "GOLD"),
        "order", Map.of("amount", new BigDecimal("520"))));
EvaluationResult result = engine.stopOnFirstMatch(facts, "discount");
```

路径会先查动作写进去的输出，再顺着 `Map`、公开的无参方法（`getX`、`isX`，或记录的访问器）和公开字段往下找。
