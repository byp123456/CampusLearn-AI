# M4 可观测清单（T4.10 / AC-M4-09）

> 依据：`docs/spec/M4-hardening.md` §3.1（可观测）/§7 AC-M4-09、`AGENTS.md` §5.3（traceId/脱敏）、§9（不把 Prometheus 作为起步强依赖）、`Implements.md` §11（内部接口/健康）、§12.1–§12.2（健康/指标口径）。
> 方式：**从代码与配置逐项整理**（不新增 Prometheus 强依赖、不改后端产品代码），并附 2026-12-05 在本机真实启动业务 18080 / ai-service 18081 后的端点抽查结果（原始抓取 `C:\Users\byp\AppData\Local\Temp\m4-e2e-run\observability-checks2.txt`）。
> 关联证据：`docs/evidence/M4-perf.md`（压测 + AI 降级时延）、`docs/evidence/M4-drills.md`（AI 停机/恢复演练 + traceId 日志串联）、`docs/evidence/M4-e2e.md`（Playwright 关键路径）。

## 1. 总览

| 层 | 业务单体（campuslearn-core） | ai-service | 读取方式 |
| --- | --- | --- | --- |
| Health | `/actuator/health`（含 liveness/readiness 分组） | `/actuator/health` + 内部签名 `/internal/v1/health`（组件级） | HTTP，无需登录（health 白名单） |
| Metrics | Actuator 默认 Micrometer（JVM/HTTP/DataSource 等）+ 手动 Resilience4j 熔断（无自定义指标、未暴露 HTTP） | 4 个冻结命名业务指标 + Resilience4j 熔断状态 gauge（未暴露 HTTP） | 进程内 MeterRegistry；对外走质量台聚合接口（近似口径） |
| Log | `logback-spring.xml` 控制台 + `%X{traceId}`；local=DEBUG | `logging.pattern.level` 注入 `[traceId:%X{traceId:-}]`；local=DEBUG | 控制台（脚本重定向到 `$env:TEMP\*`；生产需采集 stdout） |
| Trace | `TraceIdFilter` → MDC/响应头/`ApiResponse.traceId` | 同左（复用入站 `X-Trace-Id`）；内部调用带 `X-Trace-Id` + body `traceId` | 响应头 `X-Trace-Id`、响应体 `traceId`、两侧日志按 traceId grep |
| AI/推荐/质量 | 质量台 `GET /api/v1/admin/ai/quality/metrics`、`low-confidence`；推荐主响应 `fallback/explainAvailable` | `ai_chat_*` 指标、`dashscope` 组件健康/circuitState、低置信 query 落库 | 管理端 API / 审计与日志 |

原则：**不引入 Prometheus/Zipkin 作为强依赖**（AGENTS §9）；本轮只交付清单、现有端点与演示步骤，指标通过 Micrometer 已在进程内注册，未来接 Prometheus 只需加 registry 依赖 + 暴露端点（见 §7 建议）。

## 2. Health（健康检查）清单

### 2.1 业务单体（18080）

配置（`campuslearn-core/src/main/resources/application.yml`）：

```yaml
management:
  endpoints.web.exposure.include: health,info      # 仅暴露 health/info
  endpoint.health:
    probes.enabled: true                            # 注册 liveness/readiness 组
    show-details: never                             # 默认不展示组件细节
    group.readiness.show-details: always            # readiness 失败时返回失败组件名
```

| 端点 | 认证 | 2026-12-05 实测 | 说明 |
| --- | --- | --- | --- |
| `GET /actuator/health` | 匿名 | HTTP 200 `{"status":"UP","groups":["liveness","readiness"]}` | 总览 |
| `GET /actuator/health/liveness` | 匿名 | HTTP 200 `{"status":"UP"}` | 存活探针 |
| `GET /actuator/health/readiness` | 匿名 | HTTP 200 `{"status":"UP","components":{"db":{"status":"UP","details":{"database":"MySQL",...}},"redis":{"status":"UP","details":{"version":"3.2.100"}},"diskSpace":{...},"ping":{"status":"UP"},"livenessState":"UP","readinessState":"UP"}}` | 就绪探针；DB/Redis/磁盘失败时**返回失败组件名**（不泄露连接串） |
| `GET /actuator/info` | 需登录（实测 401/2001） | HTTP 401 `{"code":2001,...}` | health 之外端点被安全链拦截（安全默认） |
| `GET /actuator/metrics` | — | 实测 HTTP 401（未暴露/被安全拦截） | **指标未对外暴露**（见 §3） |

健康项说明：`db`（MySQL DataSource 校验 `isValid()`）、`redis`（Redis 3.2.100，D-04 已批准开发偏离；交付目标 7.x）、`diskSpace`、`ping`、`livenessState/readinessState`。DB 或 Redis 不可用时 readiness 会 DOWN 并点名组件，可用于容器编排摘流。

### 2.2 ai-service（18081）

配置（`ai-service/src/main/resources/application.yml`）：`management.endpoints.web.exposure.include: health,info`；`endpoint.health.show-details: always`。

| 端点 | 认证 | 2026-12-05 实测 | 说明 |
| --- | --- | --- | --- |
| `GET /actuator/health` | 匿名 | HTTP 200 `{"status":"UP","components":{"db":{"status":"UP","details":{"database":"PostgreSQL"}},"redis":{...},"diskSpace":{...},"ping":{...}}}` | 进程级（PG/Redis/磁盘） |
| `GET /actuator/info` | 匿名 | HTTP 200 `{}` | 空 info（未配置 git/build info） |
| `GET /actuator/metrics` | 匿名 | HTTP 500 `{"code":7001,...}`（未暴露，统一错误出口兜底） | **指标未对外暴露** |
| `GET /internal/v1/health`（无签名） | 内部签名 | HTTP 401 `{"code":2010,"message":"内部调用签名校验失败"}` | 签名强制（fail-fast，不泄露失败细节） |
| `GET /internal/v1/health`（签名） | 内部签名 | HTTP 200，见下 | 业务/运维探测用组件级健康 |

签名实测响应（2026-12-05，`X-Trace-Id: m4obs-health-0001` 被原样复用，响应头/体 traceId 一致）：

```json
{"code":0,"message":"OK","data":{"status":"UP","components":{
  "postgres":{"status":"UP","pgvector":"0.8.7"},
  "postgres.pgvector":{"status":"UP"},
  "pgvector":{"status":"UP","version":"0.8.7"},
  "redis":{"status":"UP"},
  "dashscope":{"configured":true,"status":"UP","circuitState":"CLOSED","embeddingCircuitState":"CLOSED"}
}},"traceId":"m4obs-health-0001"}
```

聚合规则（`HealthService`）：PG 或 Redis DOWN → 整体 DOWN；PG/Redis 正常但 DashScope 未配置 → 整体 DEGRADED（`dashscope.status=UNCONFIGURED`）；全部正常 → UP。**熔断 OPEN 不改变健康语义**（答疑自动兜底），仅通过 `dashscope.circuitState/embeddingCircuitState` 暴露（`AiResilience` 状态；事件迁移日志 `circuit breaker ... state transition`）。

### 2.3 AI / 推荐 / 质量健康项

| 能力 | 健康/可用性观测点 | 降级语义 |
| --- | --- | --- |
| AI 答疑 | ai-service `components.dashscope.circuitState`（CLOSED/OPEN/HALF_OPEN）、业务响应 `circuitState`、`ai_chat_dashscope_failure_total` | ai-service 停机/超时/熔断 → 业务 HTTP 200 + `fallback=true` + `fallbackType=AI_BUSY`（不 5xx）；ai-service 侧低置信 → FAQ/NONE 兜底 |
| 推荐 | 业务响应 `items/explainAvailable/fallback`；质量台 `p95LatencyMs`；ai-service `dashscope-rerank` 熔断状态（慢调用阈值 4000ms/50%） | 主响应**不依赖 LLM**：解释失败只 `explainAvailable=false`/`fallback=true`，items 仍非空；Redis 缓存 fail-open |
| 质量台 | `GET /api/v1/admin/ai/quality/metrics` 字段：`chatTotal/fallbackCount/noCitationCount/dashscopeFailureCount/circuitOpenCount/p95LatencyMs` + 口径 note | P0 近似口径（`chatTotal` 自启动累计、`noCitationCount` 恒 0、`p95LatencyMs` 客户端分位非区间），页面固定展示口径提示，不伪造区间 BI |
| FAQ | `FAQ 管理` 页面/接口；FAQ 注入后低置信问题返回 `fallbackType=FAQ` + `faqs[]` | 运营可增删改（OPERATOR/ADMIN） |

## 3. Metrics（指标）清单

### 3.1 ai-service（冻结命名，`Implements.md` §12.2；生产代码 `AiChatMetrics`/`QualityQueryService`）

| 指标名 | 类型/标签 | 含义 | 可用性 |
| --- | --- | --- | --- |
| `ai_chat_total` | Counter | 进入 `ChatService.chat` 次数（含参数校验失败）；自进程启动累计，非区间 | 进程内注册 |
| `ai_chat_latency_seconds` | Timer（`publishPercentiles(0.95)`） | 答疑端到端时延；显式发布客户端 P95 供质量台读取（自启动累计，非严格区间分位） | 进程内注册 |
| `ai_chat_fallback_total` | Counter，`fallback_type=NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY` | 兜底次数（含缓存命中的兜底响应） | 进程内注册 |
| `ai_chat_dashscope_failure_total` | Counter | 答疑链路 ChatModel 调用失败次数（异常/超时/熔断短路；空答案/无引用不计） | 进程内注册 |
| `resilience4j.circuitbreaker.state` | Gauge，`name=dashscope-chat` / `dashscope-embedding` / `dashscope-rerank` | 熔断状态（0=CLOSED/1=OPEN/2=HALF_OPEN 类语义由 starter 提供），`Resilience4j` starter 自动注册 | 进程内注册（健康接口另报 circuitState 字符串） |

业务侧可见聚合视图：`GET /api/v1/admin/ai/quality/metrics?from=&to=&granularity=hour|day`（OPERATOR/ADMIN），由上述指标 + `low_confidence_queries` 聚合（近似口径，见 §2.3）。

### 3.2 业务单体

- 依赖 `spring-boot-starter-actuator`：Micrometer `MeterRegistry` 存在，Boot 自动注册 JVM/系统/HTTP/DataSource 等默认指标；**没有业务自定义指标**（`campuslearn-core` 主代码无 `MeterRegistry`/`Counter`/`Timer` 注册）。
- 熔断：`aiServiceChat`（业务→ai-service 答疑，`AiChatResilienceConfig`）与 `aiServiceRecommend`（推荐重排异步，`RecommendRerankConfig`）为**手动 Resilience4j core CircuitBreaker**（不引入 spring-boot 自动装配），因此**不注册 Micrometer 指标**；其状态通过：① AI 答疑响应 `circuitState` 字段；② 推荐日志 `circuitState=`；③ 熔断 OPEN 时降级行为（AI_BUSY / 解释缺失）观测。
- 对外暴露：`/actuator/metrics` 未 include（见 §2.1），当前无 HTTP 指标读取口；质量台接口是**业务可读的 AI 指标唯一稳定出口**。

### 3.3 读取方式

- 当前交付基线：**不要求** Prometheus/Grafana；指标在进程内已注册，验证用质量台接口 + 压测/演练脚本（真实采样）。
- 排障临时需要时，可用环境变量覆盖暴露（不改代码/不引入依赖）：`MANAGEMENT_ENDPOINTS_WEB_EXPOSURE_INCLUDE=health,info,metrics` 重启后 `GET /actuator/metrics/{name}` 查看（ai-service 同理）。**不要**在交付包默认开启。

## 4. Log（日志）清单与脱敏

### 4.1 配置

| 服务 | 配置 | 格式 | 级别 |
| --- | --- | --- | --- |
| 业务单体 | `logback-spring.xml`（ConsoleAppender，UTF-8） | `%d{yyyy-MM-dd HH:mm:ss.SSS} %-5level [%X{traceId:-}] %logger{36} - %msg%n` | root INFO；local profile `com.campuslearn=DEBUG`、`org.springframework.web=DEBUG` |
| ai-service | `application.yml logging.pattern.level` | `%5p [traceId:%X{traceId:-}]` + Spring Boot 默认时间/进程/线程/logger 布局 | `com.campuslearn.ai=INFO`；local profile DEBUG |

- 均为**控制台输出**，无文件 appender：交付/演练由脚本重定向到 `$env:TEMP\<run>\*.out.log`（如 `C:\Users\byp\AppData\Local\Temp\m4-drill\`、`m4-perf\`）；生产部署需由容器/进程管理器采集 stdout（不引入新依赖）。
- 关键日志均带 traceId：业务示例 `2026-12-05 20:37:37 DEBUG [<traceId>] ... RequestResponseBodyMethodProcessor`；ai-service 示例 `2026-12-05T20:37:36.987+08:00 INFO [traceId:<traceId>] ... ChatService : chat answered traceId=... queryHash=... citationCount=...`（完整证据见 `M4-drills.md` §7）。

### 4.2 脱敏点（RED-06 / AGENTS §5.3）

| 位置 | 做法 | 证据 |
| --- | --- | --- |
| 通用工具 `common/util/LogMasker` | 邮箱保留前 2 位（`al***@example.com`）、手机号前 3 后 4（`138****5678`）、身份证前 6 后 4 | 纯函数 + 单测；`UserConverter`（MapStruct）对 email/phone 使用 `maskEmail/maskPhone` |
| 全局异常 `GlobalExceptionHandler` | 字段错误值写日志前统一 `LogMasker.mask(String.valueOf(value))` | 代码核对（`GlobalExceptionHandler:290`） |
| AI 问题文本 | **不打印明文**：`QuerySanitizer.hash(question)`（sha256 64 hex）+ `low_confidence_queries.query_preview`（≤200，先邮箱/手机/身份证脱敏再截断）；日志只记 `queryHash/preview` | `ChatService`、`QuerySanitizer`、质量台 `queryPreview` |
| Token/密码/密钥 | 不打印：登录只回 token；`InternalAiClient` 只记 method/path/traceId/耗时/状态，**不记请求/响应 body、secret、完整签名**；`.env.local` gitignored | 代码核对 + M4 基线审计 §3 |
| 推荐解释缓存 debug | `RecommendExplainCache` debug 日志含缓存 key 前缀（user/scene/course 维度），属内部 ID、非敏感明文；root 默认 INFO，debug 不输出 | 残留风险，见 §7 |
| 管理端质量台 | `low-confidence` 只返回 `queryPreview`（脱敏截断）、`queryHash`、traceId、userId（页面不展示 userId） | `AiQualityAdminController`/`LowConfidenceQueryItem` 契约 |

### 4.3 日志文件/采集现状

- 本次 M4 证据运行日志目录：压测 `C:\Users\byp\AppData\Local\Temp\m4-perf\`、演练 `m4-drill\`、E2E `campuslearn-playwright\`。
- 交付风险：日志只落 stdout，若部署环境不采集则无法回溯；列为已知限制（§7），交付 README/启动脚本需说明重定向。

## 5. TraceId 传递路径（关键链路）

```
浏览器/前端 SPA
  │  (axios；未主动注入 X-Trace-Id —— 服务端生成，M4 现状)
  ▼
业务单体 TraceIdFilter (HIGHEST_PRECEDENCE)
  ├─ 读取 X-Trace-Id（合法 8–64 位 [A-Za-z0-9_-] 复用，否则生成 16 位小写 hex）
  ├─ MDC["traceId"]=id；响应头 X-Trace-Id=id
  ├─ ApiResponse.traceId = TraceContext.currentTraceId()（成功/失败/统一错误出口均带）
  │
  ├─(AI 答疑/推荐重排)REST POST → ai-service InternalAiClient
  │   ├─ Header: X-Trace-Id + X-Internal-Sign/Timestamp/Nonce/Caller（HMAC-SHA256）
  │   └─ Body 顶层 traceId 字段（POST/PUT）
  ▼
ai-service TraceIdFilter (HIGHEST_PRECEDENCE) → MDC → 日志
  ├─ 响应头 X-Trace-Id + ApiEnvelope.traceId（§1.2）
  └─ 低置信兜底时把 traceId 写入 low_confidence_queries（质量台可按 traceId 定位）
  ▼
业务单体把 ai-service 响应 traceId 回传给前端（同一 traceId 贯穿）
```

关键点：
1. **无效 traceId 不复用**：`TraceContext.normalizeOrGenerate` 只接受 `^[A-Za-z0-9_-]{8,64}$`，防日志注入；
2. **ERROR dispatch 复用同一 traceId**（`shouldNotFilterErrorDispatch=false` + request attribute），统一错误响应与日志不会断链；
3. **跨服务一致性**：业务侧日志、内部请求头/体、ai-service 日志与响应、最终 `ApiResponse.traceId` 全为同一值（M4 演练实测见下）；
4. **前端展示**：错误提示/质量台列表展示 traceId 供用户报障与运维检索（M2/M3 页面已实现）。

## 6. 关键链路 trace 演示步骤（不引入 Prometheus）

前置：本机 MySQL/Redis/PG 运行；`8080/8081` 为用户 IntelliJ 实例，**不占用**；业务/ai-service 用备用端口 18080/18081。

```powershell
# 1) 注入 JDK21 + .env.local（密码/密钥不打印）
. .\scripts\mvn-env.ps1

# 2) 启动服务（任选其一：复用 M4 脚本启动后 -KeepProcesses；或按 M3/M4 E2E 方式手工启动）
#    业务需指向本次 ai-service：$env:AI_SERVICE_BASE_URL='http://127.0.0.1:18081'
#    日志重定向到 $env:TEMP\m4-obs\business.out.log / ai-service.out.log

# 3) 自定义 traceId 访问普通读接口（验证「入站 traceId 复用 + 响应头/体一致」）
$r = Invoke-WebRequest -Uri 'http://127.0.0.1:18080/api/v1/courses?page=1&pageSize=10' `
     -Headers @{ 'X-Trace-Id' = 'm4trace-demo-0001' } -NoProxy -SkipHttpErrorCheck
$r.Headers['X-Trace-Id']     # 期望 m4trace-demo-0001
($r.Content | ConvertFrom-Json).traceId   # 期望 m4trace-demo-0001

# 4) AI 答疑链路（真实 AI 调用，需登录 token；只打印状态与 traceId，不打印 token/答案全文）
#    取 teacher_dev 登录 token（密码来自环境变量，不落盘/不打印）
$login = Invoke-RestMethod -Uri 'http://127.0.0.1:18080/api/v1/auth/login' -Method Post `
         -ContentType 'application/json' `
         -Body (@{ account='teacher_dev'; password=$env:DEV_TEACHER_PASSWORD } | ConvertTo-Json)
$chat = Invoke-RestMethod -Uri 'http://127.0.0.1:18080/api/v1/ai/chat' -Method Post `
        -Headers @{ Authorization = "Bearer $($login.data.token)" } -ContentType 'application/json' `
        -Body (@{ question='二叉树的层序遍历如何实现？'; courseId=2; stream=$false } | ConvertTo-Json)
$chat.traceId   # 期望与两侧日志中的 traceId 一致

# 5) 两侧日志按 traceId 串联（日志已由启动脚本重定向）
Select-String -Path "$env:TEMP\m4-obs\business.out.log"   -SimpleMatch '<traceId>' | Select-Object -Last 2
Select-String -Path "$env:TEMP\m4-obs\ai-service.out.log" -SimpleMatch '<traceId>' | Select-Object -Last 2

# 6) 质量台按 traceId 定位低置信/兜底记录（admin/operator 登录后）
#    GET /api/v1/admin/ai/quality/low-confidence?page=1&pageSize=20&from=...&to=...
```

实测对照（2026-12-05 演练 `docs/evidence/M4-drills.md` §7，每次运行 traceId 不同）：同一次正常答疑的 traceId 同时出现在业务日志（`DEBUG [<traceId>] ... AiChatController`）与 ai-service 日志（`INFO [traceId:<traceId>] ... chat answered traceId=...`）；AI 停机时的 `AI_BUSY` 样本**只有业务日志、无 ai-service 日志**（降级由业务侧直接返回，未调用 ai-service），可据此区分「正常降级」与「ai-service 故障误报」。具体 traceId 与日志行原文见 `M4-drills.md` §7。

## 7. 缺口、风险与后续建议（不阻塞 M4）

| 项 | 现状 | 风险 | 建议（P1，非 M4 强依赖） |
| --- | --- | --- | --- |
| 指标未暴露 HTTP | `/actuator/metrics` 未 include；无 Prometheus registry | 只能通过质量台/日志间接看 AI 指标；JVM/HTTP 指标不可远程读 | 增加 `micrometer-registry-prometheus` + 暴露 health/info/prometheus，并在交付文档登记端口/鉴权 |
| 业务无自定义指标 | 业务侧只有默认 Micrometer | 课程/学习/推荐主链路无时延直方图 | 用 `@Timed`/`Timer` 包裹关键 Service（需产品代码改动，另行 G1） |
| 手动熔断无指标 | `aiServiceChat/aiServiceRecommend` 状态仅在响应/日志 | 无法直接报警熔断 OPEN | 注册 Gauge 或在响应/质量台增加字段（本轮已有 `circuitState`） |
| 无链路追踪后端 | 仅 traceId + 日志 | 无法可视化调用树/跨服务时延瀑布 | 可选接入 OTel/Zipkin（AGENTS §9 明确非强依赖） |
| 日志只落 stdout | 无文件 appender/滚动策略 | 部署未采集则无法回溯；本地脚本靠重定向 | 交付 README 说明；生产由容器日志采集（不引依赖） |
| Redis 3.2 偏离 | readiness 显示 3.2.100 | 交付目标 7.x（D-04 已接受） | 环境红门禁按 G7 接受项登记 |
| 前端不注入 traceId | 服务端生成；前端错误提示展示后端 traceId | 前端报障时无「客户端发起 id」串联 | axios 拦截器注入 `X-Trace-Id`（前端改动，P1） |
| 推荐解释缓存 debug 日志 | debug 含 user/scene/course 前缀 key | 低敏感（内部 ID），默认 INFO 不输出 | 保持 root INFO；如需长期 debug 需加开关 |

## 8. 可观测证据索引

| 证据 | 位置 |
| --- | --- |
| 端点抽查（本机 2026-12-05，业务 18080 / ai 18081） | `C:\Users\byp\AppData\Local\Temp\m4-e2e-run\observability-checks2.txt`（本文件 §2 已内联结果） |
| 压测（普通读 P95、AI 时延、AI_BUSY 降级） | `docs/evidence/M4-perf.md` |
| AI 停机/恢复演练 + traceId 日志串联 | `docs/evidence/M4-drills.md` §5–§7 |
| Playwright 关键路径（登录/课程/推荐/AI 答疑/管理端） | `docs/evidence/M4-e2e.md` |
| 代码位置 | `campuslearn-core/.../common/trace/TraceIdFilter.java`、`TraceContext.java`、`common/util/LogMasker.java`、`ai/client/InternalAiClientImpl.java`、`ai/config/AiChatResilienceConfig.java`、`recommend/service/RecommendReranker.java`、`ai-service/.../chat/AiChatMetrics.java`、`internal/health/HealthService.java`、`quality/QualityQueryService.java`、`common/trace/TraceIdFilter.java`（ai-service 同名类） |
