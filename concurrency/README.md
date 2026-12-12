# 并发

线程安全的容器、同步工具、线程池。共享的可变状态要写明不变量，测试里要有多线程，不能只靠单线程碰巧通过。

Concurrency. State the invariant, and include a multithreaded test.

当前项目：[mini-actor-system](mini-actor-system/)（邮箱串行处理的 Actor 运行时）、[rate-limiter-kit](rate-limiter-kit/)（令牌桶、漏桶和滑动窗口限流）、[ttl-lru-cache](ttl-lru-cache/)（带 TTL 的 LRU 缓存）、[work-stealing-scheduler](work-stealing-scheduler/)（工作窃取线程池和 DAG 调度）。
