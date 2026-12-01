# M0 编码 Agent 自测记录（self-evidence）

> 由编码 Agent（Lead 本轮兼任）填写，**不作为门禁证据**；门禁以 `docs/evidence/M0-verification.md`（验证 Agent 独立重跑）为准。本文保留 M0 首轮自测记录，后续轮次以验证/复检报告为准。
> 环境：JDK 21.0.12.1 / Maven 3.9.9 / Windows 11 / 无 Docker。
> 环境注入：`. .\scripts\mvn-env.ps1`（见 `docs/00-environment.md` §1.2）。

## 1. 命令与结果

```powershell
PS> .\mvnw.cmd clean compile
[INFO] Compiling 15 source files with javac [debug parameters release 21] to target\classes
[INFO] CampusLearn AI ..................................... SUCCESS [  1.213 s]
[INFO] campuslearn-core ................................... SUCCESS [ 47.562 s]
[INFO] BUILD SUCCESS
[exit code: 0]

PS> .\mvnw.cmd test
[INFO] Tests run: 43, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[exit code: 0]

PS> .\mvnw.cmd verify
[INFO] BUILD SUCCESS
[exit code: 0]

PS> .\mvnw.cmd clean package
[INFO] Replacing main artifact ... with repackaged archive
[INFO] BUILD SUCCESS
[exit code: 0]
campuslearn-core-0.1.0-SNAPSHOT.jar 23.17MB
```

## 2. 测试清单（首轮 43 个，0 skipped；G4 最终轮 60 个，见 `M0-verification.md` Round 3）

| 测试类 | 测试数 | 覆盖 |
| --- | --- | --- |
| `ErrorCodeTest` | 2 | 契约 §14 错误码 ↔ HTTP 映射逐行 |
| `ApiResponseTest` | 3 | 统一响应四字段、errors[] 序列化、traceId |
| `BizExceptionTest` | 2 | 业务异常携带 ErrorCode |
| `LogMaskerTest` | 4 | 手机/邮箱/身份证/自动识别脱敏 |
| `TraceContextTest` | 3 | 入站复用、非法生成、MDC 生命周期 |
| `TraceIdFilterTest` | 3 | 响应头、MDC 清理、异常路径清理 |
| `AsyncConfigTest` | 2 | 虚拟线程执行器、MDC 跨线程传递 |
| `GlobalExceptionHandlerTest` | 3 | 1001+errors[]、3001、7001 不泄露 |
| `ApiSmokeTest` | 6 | 响应体、traceId 透传、校验、业务、未知异常、未知路径 |
| `HealthEndpointTest` | 2 | liveness/readiness |
| `JacksonTimeTest` | 1 | ISO-8601 带偏移 |
| `ApplicationContextTest` | 3 | 虚拟线程开关、执行器、过滤器注册 |
| `ArchitectureTest` | 8 | controller/mapper/entity/service/common 边界 |
| `ModuleStructureTest` | 1 | 5 个模块 package-info 存在 |

## 3. 过程中修复的问题（供审查 Agent 复核）

1. **Maven 仓库不可写**（沙箱外路径）→ 工作区 `.m2repo` + 短路径 + `MAVEN_OPTS`。
2. **wrapper only-script 下载失败**（PowerShell TLS）→ 改 `bin` 版 wrapper。
3. **ArchUnit 空规则判失败**（M0 无 controller/mapper 类）→ 4 条规则显式 `allowEmptyShould(true)`，语义为“暂无类可检”；新增类后自动生效。
4. **Mockito self-attach 被沙箱阻断** → 测试类路径 `mock-maker-subclass`（仅测试）。
5. `ErrorCodeTest` 断言类型误用（`hasSameSizeAs(Map)` → `hasSize`）。

## 4. 未验证 / 待补

| 项 | 原因 | 处置 |
| --- | --- | --- |
| Testcontainers 链路 | 无 Docker | 红色门禁项登记；Docker 就绪后补跑 `verify` |
| G5 修复后复跑 | 由验证 Agent 独立执行 | 见 `docs/evidence/M0-verification.md` 最新一轮 |

