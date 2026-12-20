# 网络

Socket、HTTP 客户端、简单的应用层协议。默认测试在本机完成。必须访问外网的用例单独放，不进日常 `mvn test`。

Networking. Default tests stay on localhost.

当前项目：[http11-server](http11-server/)（自己解析报文的 HTTP/1.1 服务器）、[mini-http-server](mini-http-server/)（基于 NIO 的 HTTP/1.1 服务器）、[mini-redis-resp](mini-redis-resp/)（RESP2 协议的内存 Redis）、[dns-resolver](dns-resolver/)（按 RFC 1035 编解码的最小 DNS 客户端）。
