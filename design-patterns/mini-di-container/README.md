# 迷你依赖注入容器

一个不依赖第三方库的 IoC 容器。构造器注入、字段注入、限定符、单例和原型、生命周期，以及基于 JDK 动态代理的方法拦截。

A zero-dependency annotation-driven container with constructor injection and JDK dynamic-proxy AOP.

## 做什么

`MiniContainer` 管理一组具体类。可以逐个 `register`，也可以 `scan` 一个包里的 `@Component`。`get` 按类型取出对象；同一个接口有多个实现时，用 `@Qualifier("name")` 分开。

- `@Inject` 标在构造器或字段上。有多个构造器时必须恰好标一个；只有一个构造器时可以不标。构造器参数先解析，字段后填，然后才跑 `@PostConstruct`
- 没标 `@Prototype` 就是单例，容器缓存这一份。`@Prototype` 每次 `get` 都新建。两者不能同时标
- 正在创建的 bean 又依赖回自己，抛 `CircularDependencyException`，消息里是完整环路，例如 `A -> B -> C -> A`
- 没有匹配的绑定抛 `MissingBindingException`，多个匹配抛 `AmbiguousBindingException`，候选按 `SimpleName#qualifier` 排序
- `@Timed` 把调用次数和总纳秒记在容器的 `TimingInterceptor` 上。`@Intercepted` 按声明顺序插入拦截器。容器上 `addInterceptor` 的拦截器在最外层，计时在最里层、目标方法之外
- `close()` 对容器创建过的 bean 按初始化的反序调用 `@PreDestroy`。某个回调抛异常不会拦住后面的 bean

动态代理只能代理 public 接口。用接口取出的是代理，用实现类取出的是原对象，原对象上的调用不进拦截链。

## 怎么跑

```bash
mvn -q -DskipTests compile exec:java
```

演示扫描 `io.github.gaiyinhuosite.di.demo`：结账依赖编号、目录、仓库，以及限定符为 `card` 的支付网关；审计日志走字段注入。`wallet` 也注册了，但这条路径不用它，所以不会创建。`place` 被跟踪并计时，扣款单独计时。两个 `RequestTrace` 是原型。

纳秒是某一次运行的测量值，次数和其余输出是稳定的。

```
init numbers
init catalog
init warehouse
init card
init audit
init checkout
intercept place
intercepted place
receipt id=1001 sku=book qty=2 total=4000 charge=ch_4000
intercept place
intercepted place
receipt id=1002 sku=mug qty=1 total=1500 charge=ch_1500
init request 1
init request 2
prototype same=false ids=1,2
timed CardPayment#charge(long) count=2 nanos=1670212
timed Checkout#place(String,int) count=2 nanos=6418021
audit book x2 =4000 ch_4000
audit mug x1 =1500 ch_1500
close request 2
close request 1
close checkout
close audit
close card
close warehouse
close catalog
close numbers
```

测试：

```bash
mvn test
```

## 用法

```java
try (MiniContainer container = new MiniContainer()) {
    container.scan("io.github.gaiyinhuosite.di.demo");
    CheckoutService checkout = container.get(CheckoutService.class);
    Receipt receipt = checkout.place("book", 2);
    for (MethodTiming timing : container.timings().snapshot()) {
        System.out.println(timing.method() + " " + timing.invocations());
    }
}
```

不扫描也可以直接注册。限定符可以写在类上，也可以在 `register` 时传入。传入的限定符必须和类上的 `@Qualifier` 一致。

```java
MiniContainer container = new MiniContainer();
container.register(PaymentGateway.class, "card", CardPayment.class);
container.register(PaymentGateway.class, "wallet", WalletPayment.class);
PaymentGateway cards = container.get(PaymentGateway.class, "card");
```

`instance` 放进一个已经建好的对象。容器不会再注入它，也不会在 `close` 时销毁它。

拦截器如果已经注册成 bean，`@Intercepted` 会复用那一个；否则这个类要有无参构造器。`proceed()` 才继续往下走，不调用就短路。

## 取舍

构造器注入发现环就失败，不把半初始化的对象提前交出去。字段注入同样算进创建栈，所以字段上的环也会报出路径。代价是互相依赖的两个单例没法拆开，调用方要改依赖方向。

单例的创建共用一把可重入锁。并发 `get` 同一个类型只会构造一次，对象也通过这把锁安全发布。构造器和生命周期回调跑在持锁的线程上，不能再去等另一个要使用同一容器的线程，否则会死锁。

`@PostConstruct` 在依赖已经初始化之后运行，超类先于子类，同一个类里按方法名排序。`@PreDestroy` 是这个顺序的反序，bean 之间则是后创建的先销毁。原型也记在这张表里，`close` 会销毁容器创建过的每一个。外部 `instance` 不进这张表。

AOP 只用 JDK 动态代理，所以被拦截的方法必须出现在 public 接口上。`Serializable` 和 `Cloneable` 不放进代理，避免序列化把代理当成业务接口。拦截链在 bean 创建时固定，之后再 `addInterceptor` 不会改已经发出去的代理。

扫描同时认目录和 jar。同一个二进制名在多个 classpath 根上只注册一次。抽象类、枚举、接口、非静态成员类即使标了 `@Component` 也会跳过。再次扫描同一个具体类会失败。

类上的名字优先用 `@Qualifier`。没有它时，`@Component("name")` 的非空值当作限定符。注入点不写限定符、且只有一个候选时，直接用那一个，哪怕它自己带限定符。

## 测试覆盖

- 构造器注入、字段注入、两者同时存在；`@Inject` 构造器优先于另一个构造器；private 构造器可用
- final 字段、两个 `@Inject` 构造器、多个未标记构造器，注册时拒绝
- 默认单例；显式单例缓存；原型每次新建；原型复用单例依赖并重建原型依赖；单例只抓住创建时的那一个原型
- `@Singleton` 和 `@Prototype` 同时存在时拒绝
- 构造器参数和字段上的 `@Qualifier`；限定符缺失时列出排序后的候选；完全没有绑定时写出类型、限定符和需求方
- `register(type, qualifier, impl)`、与类上限定符冲突、重复注册
- 两节点环 `Left -> Right -> Left`、三节点环 `A -> B -> C -> A`、自环 `Self -> Self`
- `@PostConstruct` 依赖先于被依赖者，且只跑一次；`@PreDestroy` 反序；超类包住子类；同一个类按方法名排序后关闭时反过来
- 依赖的 `@PostConstruct` 在被依赖者的构造器返回前结束
- 原型按创建反序销毁；`@PostConstruct` 失败的 bean 不留下，已创建的依赖仍会销毁
- 一个 `@PreDestroy` 抛异常后其余回调继续；第二次 `close` 不再调用；关闭后再 `get` 失败
- `instance` 不跑生命周期
- 拦截链外到内，计时在目标外侧、其余拦截器内侧；抛异常也计数
- 没标的方法不进链也不计时；接口取出的是代理，实现类取出的是同一单例的原对象，原对象调用不增加计数
- 全局拦截器在方法拦截器外面；`@Timed` 标在接口方法上也会记录
- 有 `@Timed` 但没有 public 接口时拒绝
- 包扫描：限定符、`@Component("name")`、`@Qualifier` 优先于组件名、子包、jar、重复扫描
- 抽象类、枚举、非组件、非静态内部类不注册；扫描本身不构造对象
- 8 个线程同时取一个尚未建好的单例，构造器里拦住时其余线程进不去，最终是同一个实例
- 已缓存的单例在 16 个线程下仍只构造一次；32 个并发原型彼此不同
