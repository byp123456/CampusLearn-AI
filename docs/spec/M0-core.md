# M0 底座 — 阶段规格（Spec）

> 依据：`AGENTS.md`（宪法）、`TECH_STACK.md`、`CampusLearn_AI_PRD.md`（v1.0，里程碑 M0）、`Implements.md`（v1.1 契约）。
> 本文是 M0 的唯一验收口径；文档未写的需求，M0 不实现。

- 阶段：M0 底座
- 状态：**待人类审批**
- 起草：Lead（2026-11-30）
- 审批后冻结；变更需记录到 §10 变更记录

---

## 1. 阶段目标

交付一个**可编译、可启动、可测试、边界可机械检查**的工程底座，让 M1 的业务模块有落点：

1. Java 21 + Spring Boot 3.3.x 多模块 Maven 骨架（`campuslearn-core`），Maven Wrapper 可离线/镜像拉取。
2. 统一响应/异常体系，字段级对齐 `Implements.md` §1.2/§1.3/§14。
3. `traceId` 贯穿：入站 Header → MDC → 日志 → 响应体/响应头。
4. Actuator liveness/readiness 最小可用。
5. 模块边界（user/course/order/common/config）以包结构固化，并用 ArchUnit 机械验证。
6. 五条验证命令全绿，证据留档。

## 2. 输入决策

| 编号 | 决策 | 状态 | 说明 |
| --- | --- | --- | --- |
| D-M0-01 | 仓库根 = Maven 聚合工程，只含 `campuslearn-core`；`ai-service` 到 M2 引入，作为独立 Maven 工程（自带 wrapper），符合 PRD §12 `cd ai-service && ./mvnw clean verify` | 已批准 | 避免 M0 引入无代码模块 |
| D-M0-02 | Spring Boot 版本锁 `3.3.x` 最新可用补丁，实际落地 **3.3.13**；不追 3.4/4.x | 已批准 | 版本锁定，禁止擅自升级 |
| D-M0-03 | M0 不引入 MyBatis-Plus / Redis / Spring AI / Resilience4j，**到首个使用它的里程碑再引入**（M1 数据层、M2 AI 层） | 已批准 | 避免空依赖与虚假覆盖；AGENTS 版本锁定在引入时严格执行 |
| D-M0-04 | M0 无 Testcontainers 测试（无 DAO/中间件交互）；Testcontainers 在 M1 首次 DAO 集成测试时引入，D-01 策略不变 | 已批准 | `./mvnw verify` 在 M0 可绿；容器链路仍为最终验证目标 |
| D-M0-05 | 时间字段契约 = ISO-8601 带偏移（`+08:00`），JSON 序列化由 Jackson 统一配置，任何 DTO 不自拼格式 | 已批准 | 对齐契约 §1.9 |
| D-M0-06 | 未知路径统一返回 `3001 / HTTP 404` 统一错误体，而非 Spring 默认 HTML | 已批准 | 契约未定义，需要显式决定 |
| D-M0-07 | 契约未定义错误码的协议级 4xx（405/415）统一映射 `1001 / HTTP 400`，禁止落到 500/7001；**406 由 D-M0-09 取代** | 已批准（G5 修复） | 契约留白；G5 审查阻断项 B-1 |
| D-M0-08 | 时间契约：对外 DTO/VO 只允许带偏移时间类型；ArchUnit 守卫 + JVM 默认时区 `Asia/Shanghai` | 已批准（G5 修复） | G5 审查阻断项 B-2 |
| D-M0-09 | 406 Not Acceptable 返回空 406 体（Accept 不可满足时 JSON 二次协商会失败）；`UnifiedErrorController` 405/422 状态口径对齐转 M1 T1.0 | 已批准（G5 Round 3） | 契约留白 |
| D-M0-10 | B-1/B-2 残余（R-1～R-5）转 M1 T1.0 并在 G7 由人类确认：真实 ERROR dispatch、multipart 等未处理 4xx、时间守卫空集与序列化断言、内容协商边界、HMVE 嵌套路径/零测试项 | 待人类 G7 确认 | 终审给出"接受残余后通过"路径 |

## 3. 范围

### 3.1 In Scope（M0 必须交付）

| # | 交付物 | 关键内容 |
| --- | --- | --- |
| 1 | 构建骨架 | 根 `pom.xml`（依赖管理、Java 21、UTF-8）、`campuslearn-core/pom.xml`、Maven Wrapper、`.gitignore`、`.editorconfig`、`README.md` |
| 2 | 统一响应 | `ApiResponse<T>`：`code/message/data/traceId`；成功工厂 `ok(data)`；失败工厂 `fail(code,message)`；`errors[]` 仅校验类错误 |
| 3 | 错误码 | `ErrorCode`（code + HTTP status + 默认文案），覆盖契约 §14 全部行，作为唯一错误码源 |
| 4 | 业务异常 | `BizException(code, message)`；禁止用 `RuntimeException` 传业务语义 |
| 5 | 全局异常处理 | `@RestControllerAdvice`：参数校验 → 1001 + `errors[]`；`BizException` → 对应 HTTP；未知异常 → 7001 且不泄露堆栈/SQL；未知路径 → 3001 |
| 6 | traceId | 过滤器：取 `X-Trace-Id`（合法则复用，否则生成 16 位小写 hex）→ MDC → 响应头 `X-Trace-Id` → 响应体 `traceId`；请求结束清理 MDC；异步/虚拟线程传递 |
| 7 | 脱敏工具 | `LogMasker`：手机号 `138****5678`、邮箱 `al***@example.com`；校验错误 `rejectedValue` 对敏感字段不返回 |
| 8 | 应用配置 | `application.yml` + `application-local.yml`：`spring.threads.virtual.enabled=true`、时区 `Asia/Shanghai`、Jackson ISO-8601、Actuator liveness/readiness 暴露、日志格式含 traceId |
| 9 | 模块骨架 | `com.campuslearn.{user,course,order,common,config}` 包结构 + `package-info.java` 说明边界；不写业务代码 |
| 10 | 边界测试 | ArchUnit：controller 不得依赖 mapper/entity；mapper 仅被同模块 service 调用；common 不得依赖业务模块；跨模块不得注入 Mapper/Entity |
| 11 | 冒烟测试 | `@SpringBootTest` + `MockMvc`：liveness 200；统一响应结构；traceId 透传；异常映射 |
| 12 | 证据 | `docs/evidence/M0-verification.md`（验证 Agent 填写） |

### 3.2 Out of Scope（M0 明确不做）

- 任何业务表、DDL、Mapper、MyBatis-Plus、分页实现、`EXPLAIN`（M1）。
- 注册/登录/鉴权/Redis 会话/限流（M1）。
- 课程/订单接口、支付回调、幂等键（M1）。
- `ai-service`、RAG、DashScope、Resilience4j、pgvector（M2）。
- 推荐、FAQ、质量台（M3）。
- OpenAPI 3.1 文件与 CI 一致性校验（M1 起按模块补，M0 只冻结通用响应语义）。
- SSE/流式（P1）、Micrometer 指标接入（可选）、Zipkin。
- 前端/管理端页面。
- 任何 `-DskipTests`、H2、mock 掉中间件的"集成测试"。

## 4. 契约落点（M0 只落通用层）

| 契约条目 | M0 落点 | 验证方式 |
| --- | --- | --- |
| §1.2 成功响应 | `ApiResponse` + `code=0` | MockMvc 断言 JSON 字段与顺序无关结构 |
| §1.3 错误响应 | `errors[]` 结构、`field/reason/rejectedValue` | 参数校验用例 |
| §1.4 鉴权 | **不实现**，仅预留 `ErrorCode` 2001/2002/2003 | 错误码表测试 |
| §1.5 分页 | **不实现**，仅预留 `1002` | 错误码表测试 |
| §1.7 限流 | **不实现**，仅预留 `6001` | 错误码表测试 |
| §1.9 时间 | Jackson 全局 ISO-8601 + Asia/Shanghai | 序列化单测 |
| §1.10 字段规则 | **不实现**（无业务 DTO） | — |
| §12.1 健康检查 | `/actuator/health/liveness`、`/readiness` 启用 | MockMvc |
| §14 错误码 | 全表入 `ErrorCode` | 逐行断言 code↔HTTP |
| §16 契约测试 | M0 只对通用层做单测/MockMvc；完整契约测试从 M1 起 | 见计划 |

## 5. 验收标准（机械可验证）

| 编号 | 验收项 | 判据（证据） |
| --- | --- | --- |
| AC-M0-01 | 构建通过 | `./mvnw clean compile` exit 0，回显入证 |
| AC-M0-02 | 单测通过 | `./mvnw test` 失败数 0、跳过数 0；测试类清单入证 |
| AC-M0-03 | 验证通过 | `./mvnw verify` exit 0；无 `-DskipTests` |
| AC-M0-04 | 可打包 | `./mvnw clean package` 生成 `campuslearn-core/target/*.jar` |
| AC-M0-05 | 统一响应 | MockMvc：成功体含 `code/message/data/traceId` 四字段且 `code=0` |
| AC-M0-06 | 参数校验 | 非法入参 → HTTP 400、`code=1001`、`errors[]` 含字段路径；敏感字段 `rejectedValue` 不出现 |
| AC-M0-07 | 异常映射 | `BizException` 按 `ErrorCode` 映射 HTTP；未知异常 → HTTP 500、`code=7001`、响应不含堆栈/`java.`/`SQL` 关键字 |
| AC-M0-08 | traceId 透传 | 传入合法 `X-Trace-Id` → 响应头与响应体一致；未传入 → 生成 16 位小写 hex 且两者一致；请求后 MDC 为空 |
| AC-M0-09 | 健康检查 | `GET /actuator/health/liveness` → 200 `UP`；`readiness` → 200 |
| AC-M0-10 | 模块边界 | ArchUnit 规则全绿；`package-info.java` 存在于 5 个模块包 |
| AC-M0-11 | 时间格式 | 含时间字段的对象序列化为 `2026-11-30T10:00:00+08:00`（带偏移，不出现 `Z` 除非 UTC） |
| AC-M0-12 | 无违规 | 仓库无硬编码密钥；无 `javax.servlet/javax.validation`；无 `BeanUtils.copyProperties`；无空 catch |
| AC-M0-13 | 未知路径 | `GET /api/v1/not-exists` → HTTP 404、统一错误体、`code=3001` |
| AC-M0-14 | 文档齐备 | `README.md` 含启动与验证命令；证据文件存在且含命令回显 |
| AC-M0-15 | 协议级 4xx 不落 500 | 缺失请求头/query、路径参数约束、405、415、`BindException`、`ResponseStatusException` → 统一体或保留原 4xx；406 → 空 406（D-M0-09） |
| AC-M0-16 | `/error` 统一出口 | 容器/过滤器层错误 → `/error` 返回统一体 `{code,message,data,traceId}`，traceId 非空 |
| AC-M0-17 | 残余项登记 | B-1/B-2 残余（真实容器 ERROR dispatch、其余绑定异常、四包外时间类型）已登记 M1 T1.0，人类在 G7 确认（D-M0-10） |

## 6. 红线自查（M0 编码前填写，发布审批时复核）

| 红线 | 是否触碰 | 证据/说明 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata | 否 | M0 依赖只有 web/validation/actuator/lombok/archunit |
| RED-02 MySQL 与 pgvector 不合并 | 否 | M0 无数据库 |
| RED-03 ai-service 不直连业务 MySQL | 不适用 | M0 无 ai-service |
| RED-04 订单唯一索引/幂等不擅改 | 不适用 | M0 无订单代码 |
| RED-05 不跳过测试 | 遵守 | 五条命令实跑；禁 `-DskipTests` |
| RED-06 不硬编码密钥 | 遵守 | M0 无密钥需求；配置一律 `${...:default}` 占位 |
| RED-07 synchronized 内不做远程调用 | 遵守 | M0 无远程调用；规范写入配置注释 |

## 7. 依赖与阻塞

| 编号 | 事项 | 影响 | 处置 |
| --- | --- | --- | --- |
| B-01 | 无 Docker（Testcontainers 不可执行） | M1 起的集成验证 | D-01：先用本地真实 MySQL；容器链路最终补跑 |
| B-02 | Redis 7.x 未就绪 | M1 会话 | M1 开始前必须提供 |
| B-03 | PostgreSQL + pgvector 未装 | M2 | M2 开始前必须提供 |
| B-04 | 本地 MySQL 凭据未提供 | M1 集成测试 | 需人类提供（见审批问题 Q2） |
| B-05 | 无 Docker 时 `./mvnw verify` 的 Testcontainers 项 | 门禁 | M0 展示为"未启用"，M1 起显式红色登记 |

## 8. 风险

| 风险 | 触发 | 应对 |
| --- | --- | --- |
| Maven 依赖下载失败（镜像/网络） | 首次构建超时 | 阿里云镜像已在 `~/.m2/settings.xml`；失败先排查网络，不改版本 |
| Spring Boot 3.3.x 具体补丁不可解析 | 依赖 404 | 降一个可用补丁并在决策记录登记，不跨小版本 |
| ArchUnit 规则过严阻碍后续开发 | M1 出现合理跨模块调用 | 规则调整属于"边界变更"，需人工审批，不得静默放宽 |
| 虚拟线程配置与 Tomcat 版本不兼容 | 启动/测试失败 | 断言配置生效即可，不测线程类型细节 |

## 9. 审批

- 人类审批：✅ 批准（2026-11-30，"先只批 M0"）；G5 修复后待发布审批
- 审批人 / 日期：用户 / 2026-11-30
- 备注：G4 独立验证 PASS；G5 审查提出 B-1/B-2 阻断项，已在 M0 内修复并重新验证（见 `docs/reviews/M0-review.md`、`docs/evidence/M0-verification.md`）

## 10. 变更记录

| 版本 | 日期 | 变更 | 审批 |
| --- | --- | --- | --- |
| v0.1 | 2026-11-30 | 初稿 | 待审批 |
| v0.2 | 2026-11-30 | 增补 D-M0-07/08、AC-M0-15/16（G5 B-1/B-2 修复） | 待发布审批 |
| v0.3 | 2026-11-30 | G5 复审：增补 D-M0-09/10、AC-M0-17；HandlerMethodValidation/BindException/ResponseStatusException/时区隔离测试补齐 | 待发布审批 |
