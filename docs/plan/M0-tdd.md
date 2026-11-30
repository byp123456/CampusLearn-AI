# M0 底座 — TDD 执行计划

> 前置：`docs/spec/M0-core.md` 获批。本计划按 **失败测试 → 实现 → 通过** 推进，每个任务可独立验证。
> 角色：编码 Agent（按任务顺序执行）、验证 Agent（G4 全量独立重跑）、审查 Agent（G5 独立挑刺）、Lead（门禁汇总 + 交付）。

## 0. 执行环境（每条命令显式注入）

```powershell
$env:JAVA_HOME='D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1'
$env:Path="$env:JAVA_HOME\bin;D:\JAVA\apache-maven-3.9.9\bin;$env:Path"
```

工作目录：`C:\Users\byp\Desktop\CampusLearn AI`。项目内一律 `.\mvnw.cmd`，不裸调 `mvn`。

## 1. 任务总览与依赖

```
T0.1 构建骨架 ─┬─ T0.2 错误码/响应/异常基元 ─┬─ T0.4 traceId ─┬─ T0.6 应用配置 ─┬─ T0.8 冒烟测试 ─ T0.9 证据归档
               │                              ├─ T0.5 全局异常 ┘                └─ T0.7 模块骨架/ArchUnit
               └─ T0.3 脱敏工具（独立）
```

- 可并行：T0.2 与 T0.3；T0.7 与 T0.8。
- 串行硬依赖：T0.1 → 其余；T0.2 → T0.4/T0.5；T0.5+T0.4 → T0.6；T0.6 → T0.8。

## 2. 任务卡

### T0.1 构建骨架

| 项 | 内容 |
| --- | --- |
| 前置 | 无 |
| 红 | 无代码可测；判据为命令级：`.\mvnw.cmd -v` 输出版本、`clean compile` 成功 |
| 实现 | 根 `pom.xml`（`packaging=pom`，`<modules>campuslearn-core</modules>`，`java.version=21`，`spring-boot` parent 3.3.x 补丁、`dependencyManagement`、`maven.compiler.release`、UTF-8）、`campuslearn-core/pom.xml`（web、validation、actuator、lombok、test、archunit-junit5）、Maven Wrapper 3.9.9、`.gitignore`（target/、.idea/、*.iml、.env.local、logs/）、`.editorconfig`、`README.md`（启动+验证命令） |
| 验证 | `.\mvnw.cmd clean compile` |
| 完成判据 | exit 0；`target/` 不入库；wrapper 可执行 |
| 写作用域 | `pom.xml`、`campuslearn-core/pom.xml`、`mvnw`、`mvnw.cmd`、`.mvn/`、`.gitignore`、`.editorconfig`、`README.md` |

### T0.2 错误码 / 统一响应 / 业务异常

| 项 | 内容 |
| --- | --- |
| 前置 | T0.1 |
| 红 | `ApiResponseTest`：`ok()` 返回 `code=0`、四字段齐全、`traceId` 取自当前上下文；`ErrorCodeTest`：契约 §14 每行 code 与 HTTP 映射逐条断言；`BizExceptionTest`：携带 code 且 message 非空 |
| 实现 | `common/api/ApiResponse<T>`、`common/api/FieldError`、`common/error/ErrorCode`（枚举，含 0/1001/1002/7001/2001/2002/2003/3001/3002/4001/4002/4003/5001/6001/2010/2011/2012/7002/7003）、`common/exception/BizException` |
| 验证 | `.\mvnw.cmd test -Dtest='ApiResponseTest,ErrorCodeTest,BizExceptionTest'`（正式门禁用全量） |
| 完成判据 | 红→绿；错误码与契约表一一对应，禁止自造 code |
| 写作用域 | `campuslearn-core/src/main/java/com/campuslearn/common/{api,error,exception}/`、对应 `src/test/java/` |

### T0.3 日志脱敏工具

| 项 | 内容 |
| --- | --- |
| 前置 | T0.1（可并行） |
| 红 | `LogMaskerTest`：`13812345678` → `138****5678`；`alice@example.com` → `al***@example.com`；`null`/空串/异常格式原样或空安全返回；不抛异常 |
| 实现 | `common/util/LogMasker`（静态方法，纯函数，无依赖） |
| 验证 | `.\mvnw.cmd test -Dtest=LogMaskerTest` |
| 完成判据 | 覆盖正常/边界/异常输入；不记录明文 |
| 写作用域 | `.../common/util/LogMasker.java`、`.../common/util/LogMaskerTest.java` |

### T0.4 traceId 链路

| 项 | 内容 |
| --- | --- |
| 前置 | T0.2 |
| 红 | `TraceContextTest`：无请求上下文时返回空；`TraceIdFilterTest`（MockMvc 或 MockHttpServletRequest）：合法 `X-Trace-Id` 原样复用；非法/缺失 → 生成 `^[0-9a-f]{16}$`；响应头 `X-Trace-Id` 与响应体 `traceId` 一致；请求结束 MDC 已清理 |
| 实现 | `common/trace/TraceContext`（MDC 读写、常量 `traceId`）、`common/trace/TraceIdFilter`（`OncePerRequestFilter`，高优先级）、`config/AsyncConfig`（`TaskDecorator` 传递 MDC，虚拟线程执行器） |
| 验证 | `.\mvnw.cmd test -Dtest='TraceContextTest,TraceIdFilterTest'` |
| 完成判据 | 红→绿；响应头/体/日志三者一致；不吞异常 |
| 写作用域 | `.../common/trace/`、`.../config/AsyncConfig.java`、对应测试 |

### T0.5 全局异常处理

| 项 | 内容 |
| --- | --- |
| 前置 | T0.2 |
| 红 | `GlobalExceptionHandlerTest`：非法入参 → 400/`1001`/`errors[]` 含 `field`；敏感字段（password/phone/email/idCard）不返回 `rejectedValue`；`BizException(3001)` → 404/`3001`；未知 `RuntimeException` → 500/`7001`，body 不含 `java.`/`SQL`/堆栈；`NoResourceFoundException` → 404/`3001` |
| 实现 | `common/exception/GlobalExceptionHandler`（`@RestControllerAdvice`；`MethodArgumentNotValidException`、`ConstraintViolationException`、`BizException`、`NoResourceFoundException`、`Exception` 兜底并记日志含 traceId） |
| 验证 | `.\mvnw.cmd test -Dtest=GlobalExceptionHandlerTest` |
| 完成判据 | 每个分支有测试；日志含 traceId 与异常类名；不泄露内部细节 |
| 写作用域 | `.../common/exception/GlobalExceptionHandler.java`、对应测试（可加测试专用 Controller 于 `src/test/java`） |

### T0.6 应用配置与健康检查

| 项 | 内容 |
| --- | --- |
| 前置 | T0.4、T0.5 |
| 红 | `ApplicationContextTest`：上下文加载成功；`HealthEndpointTest`：`/actuator/health/liveness` 200 `UP`、`/readiness` 200；`JacksonTimeTest`：`OffsetDateTime` 序列化为 `+08:00`；`UnknownPathTest`：未知路径 404 + 统一体 `code=3001` |
| 实现 | `CampusLearnApplication`（`@SpringBootApplication`、`@EnableScheduling` 暂不启用）、`application.yml`、`application-local.yml`（虚拟线程、server 端口 8080、actuator 仅暴露 health/info、Jackson `time-zone: Asia/Shanghai`、日志 pattern 含 `%X{traceId}`）、`logback-spring.xml` |
| 验证 | `.\mvnw.cmd test -Dtest='ApplicationContextTest,HealthEndpointTest,JacksonTimeTest,UnknownPathTest'` |
| 完成判据 | 配置项与 Spec AC-M0-09/11/13 对齐；无硬编码密钥 |
| 写作用域 | `src/main/resources/**`、`.../CampusLearnApplication.java`、对应测试 |

### T0.7 模块骨架与边界测试

| 项 | 内容 |
| --- | --- |
| 前置 | T0.1（可与 T0.2 并行） |
| 红 | `ArchitectureTest`：controller 不依赖 mapper/entity；mapper 仅被同模块 service 依赖；common 不依赖 user/course/order；跨模块不注入 Mapper/Entity；`package-info.java` 存在于 5 个模块包（结构性断言先红） |
| 实现 | `user/course/order/common/config` 包 + `package-info.java`（写明允许依赖方向，引用 AGENTS.md §3.1） |
| 验证 | `.\mvnw.cmd test -Dtest=ArchitectureTest` |
| 完成判据 | 规则全绿；规则文本与 AGENTS.md 一致，不得擅自放宽 |
| 写作用域 | `.../user/`、`.../course/`、`.../order/`、`.../config/`、`.../common/` 下 `package-info.java`、`src/test/java/.../architecture/` |

### T0.8 冒烟测试（统一响应 + traceId 端到端）

| 项 | 内容 |
| --- | --- |
| 前置 | T0.6 |
| 红 | `ApiSmokeTest`（`@SpringBootTest` + `MockMvc`，测试专用回显 Controller）：成功响应四字段；`X-Trace-Id` 透传；参数校验 1001 + errors[]；`BizException` 映射；未知路径 3001 |
| 实现 | 仅测试代码（测试专用 Controller 放在 `src/test/java`，不进生产包） |
| 验证 | `.\mvnw.cmd test -Dtest=ApiSmokeTest` |
| 完成判据 | 覆盖 AC-M0-05/06/07/08/13；测试 Controller 不与生产代码混放 |
| 写作用域 | `src/test/java/com/campuslearn/smoke/` |

### T0.9 证据归档与提交

| 项 | 内容 |
| --- | --- |
| 前置 | T0.1～T0.8 全绿 |
| 内容 | 验证 Agent 写 `docs/evidence/M0-verification.md`（命令原文 + 原始回显 + 测试清单）；Lead 更新 `docs/01-process.md` 阶段状态；`git init` 与提交（`[AI]` 前缀，祈使句，首行 ≤50 字符） |
| 验证 | 五条命令全量重跑：`clean compile`、`test`、`verify`、`clean package` |
| 完成判据 | 证据文件存在且与末次运行一致；工作区干净；无未追踪的敏感文件 |
| 写作用域 | `docs/evidence/`、`docs/01-process.md` |

## 3. 编码 Agent 纪律

1. 每个任务**先提交失败测试**（红），确认失败原因正确后再实现；不得先写实现再补测试。
2. 每个 public 方法有对应测试；测试名说明行为，不写 `test1`。
3. 不修改 Spec/计划；发现 Spec 缺口 → 停下报告 Lead，不自行扩范围。
4. 不新增 Spec 未列依赖；版本改动视为"版本锁定变更"，需人类审批。
5. 不吞异常、不 `printStackTrace`、不硬编码密钥、不用 `BeanUtils.copyProperties`、不用 `javax.*`。
6. 自测回显写 `docs/evidence/self-M0.md`，**不覆盖**验证 Agent 的 `M0-verification.md`。

## 4. 验证 Agent 要求（G4）

- 干净 shell，重新注入 JAVA_HOME/PATH，**不读编码 Agent 的结论**，只跑命令。
- 顺序：`clean compile` → `test` → `verify` → `clean package`；记录 exit code。
- 核对：测试总数/失败/跳过；`git status`；`git diff --stat`；扫描 `-DskipTests`、`javax.`、`BeanUtils.copyProperties`、硬编码密钥。
- 任何失败：原样回显 + 首个错误栈，交回编码 Agent，修完**全量重跑**。

## 5. 审查 Agent 要求（G5）

只拿：`docs/spec/M0-core.md`、`git diff`、`docs/evidence/M0-verification.md`。按顺序挑刺：

1. 契约一致性（错误码/字段名/HTTP 状态是否与 `Implements.md` §1/§14 对齐）
2. 分层边界（controller 不碰 mapper；Entity 未泄露；包依赖方向）
3. 异常与日志（空吞、堆栈泄露、MDC 清理、敏感字段）
4. 测试有效性（是否只测 happy path；断言是否真断言）
5. 红线（RED-01～07 逐条）
6. 可维护性（重复代码、命名、配置硬编码）

输出 `docs/reviews/M0-review.md`：阻断项 / 建议项 / 逐条证据。阻断项 → 回编码；建议项 → 人类决定是否本阶段修。

## 6. 提交计划

| 序号 | Commit message |
| --- | --- |
| 1 | `[AI] chore: bootstrap maven skeleton for Java 21` |
| 2 | `[AI] feat: add api envelope and error code registry` |
| 3 | `[AI] feat: propagate trace id through http and logs` |
| 4 | `[AI] feat: unify exception handling and validation errors` |
| 5 | `[AI] feat: enable actuator health and app config` |
| 6 | `[AI] test: enforce module boundaries with archunit` |
| 7 | `[AI] docs: record M0 verification evidence` |

## 7. 本阶段不做（防蔓延）

- 不写任何业务 DTO/表/接口；不接 Redis/MySQL/MyBatis；不建 ai-service；不配 OpenAPI 文件；不加限流/鉴权/SSE；不接 Prometheus。
