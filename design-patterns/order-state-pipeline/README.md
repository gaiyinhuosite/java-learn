# 订单履约

下单、计价、风控、占库存，再把订单从创建推到签收。金额是 `long`，单位是分。不用 Spring。

Order placement, pricing, and the fulfillment state machine.

## 做什么

一笔订单先计价，再走过一条校验链，通过之后才建单。之后每次状态变化都要落在转移表的一条边上，边上还可以有守卫。成功的变化写进审计，并在锁放开之后发领域事件。

状态：

```
CREATED -> PAID -> ALLOCATED -> SHIPPED -> DELIVERED
   |         |          |          |           |
   v         v          v          v           v
CANCELLED  REFUNDED  REFUNDED   REFUNDED    REFUNDED
```

取消只发生在支付前。付了款再往外走，走退款，不再标成取消。已发货或已签收的退款不把库存加回去，当日额度也不退；支付后、发货前的退款会释放预占并把额度退回。

金额计算：

- 会员折扣打在当前应付上。金卡 10%（1000 个基点），银卡 5%，白金 15%
- 店铺满减只取一条：门槛不超过当时应付的规则里，减得最多的那条
- 优惠券按满减、百分比、定额的顺序扣。满减门槛看的是进入优惠券这一步时的应付，后面的百分比和定额打在剩余应付上
- 百分比按基点，四舍五入到分（一半进位）。1 分的 50% 是 1 分，1 分的 49% 是 0
- 同一互斥组里有两张券，直接拒绝，不替用户挑一张。折扣不会把应付减成负数
- 0 元订单可以支付，支付金额必须等于应付，包括 0

## 怎么跑

```bash
mvn -q -DskipTests compile exec:java
```

演示用固定时钟，方便对输出。金卡，两本书加一个杯子，满 100 元减 20 元，再叠加 10% 券。黑名单用户单独被拒。

```
placed ord-1 payable=14400 replayed=false
subtotal 20000
discount member-tier GOLD 2000
discount threshold 10000 2000
discount coupon OFF10 1600
event OrderPaidEvent ord-1 amount=14400 key=pay-1
paid ord-1 CREATED -> PAID replayed=false
paid ord-1 CREATED -> PAID replayed=true
event OrderAllocatedEvent ord-1 warehouse=WH-1 key=alloc-1
allocated ord-1 PAID -> ALLOCATED replayed=false
event OrderShippedEvent ord-1 carrier=SF tracking=SF1234567890 key=ship-1
shipped ord-1 ALLOCATED -> SHIPPED replayed=false
event OrderDeliveredEvent ord-1 signedBy=Sam key=deliver-1
delivered ord-1 SHIPPED -> DELIVERED replayed=false
audit 1 - -> CREATED at 2026-12-12T00:00:00Z by alice reason=place key=place-1
audit 2 CREATED -> PAID at 2026-12-12T00:00:01Z by alice reason=pay key=pay-1
audit 3 PAID -> ALLOCATED at 2026-12-12T00:00:02Z by bob reason=allocate key=alloc-1
audit 4 ALLOCATED -> SHIPPED at 2026-12-12T00:00:03Z by bob reason=ship key=ship-1
audit 5 SHIPPED -> DELIVERED at 2026-12-12T00:00:04Z by cara reason=deliver key=deliver-1
book onHand=8 reserved=0 available=8
rejected: risk_blacklisted buyer fraud-user
```

测试：

```bash
mvn test
```

## 用法

```java
Inventory inventory = new Inventory();
inventory.add("book", 10);
RiskBook risk = new RiskBook(Set.of("fraud-user"), 50_000, 200_000);
PricingEngine pricing = PricingEngine.standard(List.of(new ThresholdRule(10_000, 2_000)));
OrderService orders = new OrderService(
        CheckPipeline.standard(pricing),
        inventory,
        risk,
        new DomainEventPublisher(List.of(), PublishPolicy.ISOLATE),
        Clock.systemUTC());

PlaceResult placed = orders.place(new PlaceOrder(
        "place-1", "alice", MemberTier.GOLD,
        List.of(new OrderLine("book", 2, 8_000)),
        List.of(new Coupon("OFF10", CouponKind.PERCENT, 0, 0, 1_000, 0, "")),
        "alice"));
orders.pay(new PayCommand(placed.orderId(), "pay-1", placed.quote().payableCents(), "alice", "pay"));
```

`PricingEngine` 的策略列表可以换成自己的 `DiscountStrategy`。`CheckPipeline` 同样可以换成自己的检查顺序。标准链是参数、计价、风控、库存。

## 取舍

转移表，而不是每个状态一个类。订单状态是数据，合法边和守卫要能对着表读。`CREATED` 不能发货这种规则在表上缺一条边，支付金额对不上是边上的守卫没过，两种错误分开。类一多的话，新增「发货之后只能退款」要改好几个类。

责任链按固定顺序跑，第一个失败就停。参数错了不查风控，风控拒绝就不占库存。链上如果已经占了额度或库存，后面的检查失败会按相反顺序退回。校验没通过不记幂等键，请求改对之后可以用同一个键重试。

计价是一组策略，引擎按列表顺序调用。会员、店铺满减、优惠券各算各的，调用方不用改引擎就能插一步新的折扣。互斥组冲突直接失败：静默挑一张「更省」的券，审计对不上用户提交的券。

状态、审计、幂等键在订单锁里写完，放开锁再通知监听器。监听器抛异常默认记下来并继续后面的监听器，订单状态不动。`RECORD_AND_THROW` 也是先记完再抛，不回滚。同一个键的重放返回上一次的结果，不再发事件。监听器因此要自己按幂等键去重；这里保证的是转移只提交一次。进程在发出事件之前停掉，这份内存实现覆盖不了。

一个订单一把锁。支付和取消都只从 `CREATED` 出发，所以两个一起进来只有一个能写进去。库存和风控账本各自一把锁，下单时先占额度再占库存，失败再补偿。

## 测试覆盖

- 演示那一单的报价：金卡、满减、百分比券，应付 14400
- 银卡、白金、0 元、1 分的 50% 和 49%、10 分的 15% 和 14%
- 百分比封顶、定额超过应付时停在 0、两张百分比券按剩余金额折上折
- 两张满减券共用进入优惠券时的应付；互斥组和重复券码拒绝
- 多档满减取减得最多的一档；会员折完再看满减门槛
- 自定义策略按列表顺序插入；单价乘数量溢出
- 标准链的顺序；非法单价在黑名单之前停下；空行、空白买家不碰库存
- 黑名单不占库存也不扣额度；单笔限额和当日限额含边界，取消后退回额度
- 未知 sku、库存不足都会把已经扣的额度退回；失败的下单不占用幂等键
- 前面的检查失败时后面的不跑；后面失败时预占和额度都退回
- 没有报价的链不会建单；同一 sku 两行合并预占
- 相同下单键重放不重复占库存；键相同但数量不同则冲突
- 券冲突和金额溢出不占库存
- 支付金额不符、仓库、承运商、运单号、签收人缺失都是守卫拒绝，不写审计、不发事件
- 守卫拒绝不消耗幂等键，改对之后同一个键可以成功；成功之后改原因是冲突
- 完整链路的审计序号连续、前后状态相接、时间和操作人与当次调用一致，列表不能改
- 创建态不能发货、不能退款；支付后不能取消；终态不能再付
- 取消必须有原因，成功后释放预占和额度，重放不再发事件
- 支付后、分配后的退款释放预占和额度；金额不符不退
- 发货后退款，在途和签收都不回库存、不退当日额度
- 0 元订单可以支付
- 不存在的订单、空白操作人
- 8 个线程同时支付、8 个线程同时取消，只有一个成功
- 8 个线程用同一个支付键，只入账一次，只发一次事件
- 只剩 1 件库存时 8 个下单只有一个成功
- 8 个线程用同一个下单键，只建一单
- 监听器抛异常不回滚已支付的订单，后面的监听器仍会执行；重放不再通知
- `RECORD_AND_THROW` 抛给调用方时，订单仍是已支付
