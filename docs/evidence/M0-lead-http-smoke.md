# M0 真实容器 HTTP 冒烟（Lead 补充证据）

> 目的：补足 G5 审查指出的盲区——MockMvc 与真实 Tomcat 在 404 转发、`/error` 落点、traceId 响应头上可能不同。
> 执行人：Lead（非独立验证，仅补充；门禁仍以 `docs/evidence/M0-verification.md` 为准）。
> 环境：JDK 21.0.12.1 / `java -jar campuslearn-core-0.1.0-SNAPSHOT.jar --server.port=18080` / 2026-11-30

## 结果

| 场景 | 请求 | HTTP | 响应体 | traceId 响应头 |
| --- | --- | --- | --- | --- |
| 健康检查 | `GET /actuator/health/liveness` | 200 | `{"status":"UP"}` | 生成值（与请求链路一致） |
| 未知路径 | `GET /api/v1/not-exists` | 404 | `{"code":3001,"message":"资源不存在","data":null,"traceId":"6c9ea9799ce84d6a"}` | `6c9ea9799ce84d6a`（与 body 一致） |
| 统一错误出口 | `GET /error` | 500 | `{"code":7001,"message":"服务内部异常，请稍后重试","data":null,"traceId":"779157e3914946c1"}` | `779157e3914946c1`（与 body 一致） |
| traceId 透传 | `GET /api/v1/not-exists` + `X-Trace-Id: abcdef1234567890` | 404 | `{"code":3001,...,"traceId":"abcdef1234567890"}` | `abcdef1234567890` |

## 结论

- 未知路径在真实容器下返回统一体 3001/404（非 Spring 默认 HTML/空体），无 `spring.mvc.throw-exception-if-no-handler-found` 也成立。
- `/error` **端点级**请求返回统一体 7001/500 且 traceId 非空。**注意：这是直接 GET `/error`（REQUEST dispatch），并非容器 ERROR dispatch**；真实 sendError → ERROR dispatch 复用 request attribute 的链路**未在本冒烟中构造**，已登记 D-M0-10 → M1 T1.0 R-1。
- 入站 traceId 复用与响应头/响应体一致。
- 未覆盖：真实容器 ERROR dispatch（需测试过滤器 `sendError`）、JVM 虚拟线程压测、`Accept` 不可满足的内容协商边界（R-4）。

