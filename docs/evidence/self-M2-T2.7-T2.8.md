# self-M2-T2.7-T2.8 编码自证 — 低置信缓存/质量落库 + 韧性（超时/熔断/降级演练）

> 任务：M2 **T2.7 低置信 Redis 缓存 + `low_confidence_queries` 质量落库** 与 **T2.8 韧性（DashScope 超时/Resilience4j 熔断/降级演练 + 健康/指标）**。
> 依据：`docs/spec/M2-ai-chat.md` v0.2 §8.3/§8.4/§8.5/§8.6/§9/§10（AC-M2-02/05/06）；`docs/plan/M2-tdd.md` T2.7/T2.8；`Implements.md` v1.4 §6.1（熔断响应 `circuitState=OPEN`）/§11.3（健康组件只加不删）/§12.2（指标命名冻结）；`AGENTS.md` §5/§6/§8。
> 执行：编码 Agent（2026-12-03，Windows PowerShell 7，DSH danger-full-access）；**未 git add / 未 git commit**；写作用域仅 `ai-service/**` + 本证据文件。
> 环境：`. .\scripts\mvn-env.ps1`（JDK 21.0.12.1 + `.env.local` 20 键），PostgreSQL 18.7 + pgvector 0.8.7（`campuslearn_ai_test`，Flyway V1/V2/V3）、Redis 3.2.100（db1）；测试全部 Fake ChatModel/EmbeddingModel（**不调用外网、不用 H2**）。

---

## 1. 交付结论（TL;DR）

- **T2.7 低置信缓存**：新增 `LowConfidenceCache`（Redis `StringRedisTemplate`，仅 GET/SETEX）：
  - key = `ai:lowconf:{courseId|global}:{sha256(normalized question)}`；TTL = `app.ai.lowconf-cache-ttl-seconds`（默认 **600s**，yml 可配）；值为 `LowConfidenceCacheEntry` JSON（fallbackType/answer/confidence/faqs）；
  - `ChatService` 在**参数校验后、embedding/检索之前**查缓存，命中直接返回兜底（`fallback=true`、缓存 fallbackType/faqs/answer/confidence、新 traceId、latencyMs 按本次计时），**不调用 RagRetriever/ChatModel**（Fake 计数断言 0）；
  - **只缓存低置信兜底**（阈值失败/依赖健康时的检索失败导致的 FAQ/NONE），正常回答/模型故障/无引用/熔断降级不缓存；
  - 问题归一化（trim→折叠空白→小写）与缓存 key 由测试固化；Redis 连接/序列化异常只 warn、答疑不中断（单测用抛异常 fake 断言）；
  - 开关 `app.ai.lowconf-cache-enabled`（默认 true，测试可关，关闭后不触达 Redis）。
- **T2.7 质量落库**：新增 `LowConfidenceQueryRepository`（JDBC，PreparedStatement）写 `low_confidence_queries`：`trace_id`、`user_id`、`course_id`（可空）、`query_hash`（**原问题**裸 64 位小写 hex sha256）、`query_preview`（邮箱/手机号/身份证脱敏 + 空白折叠 + **截断 200**）、`top_similarity`（4 位小数）、`fallback_type`（FAQ/NONE）；失败只 warn。**缓存命中路径不重复落库**（首次低置信才写；单测+集成断言行数不变）。
- **T2.8 熔断/超时**：新增 `AiResilience`（注入 `CircuitBreakerRegistry`），实例名 **`dashscope-chat`**（ChatModel）与 **`dashscope-embedding`**（query embedding）；参数全部 `application.yml` 可配：failureRate **50%**、slidingWindow **20**、minimumCalls **10**、open **30s**、halfOpen **3**、slowCall **5s/50%**；远程调用统一 `CircuitBreaker.executeSupplier`（**无 synchronized**，不违反 RED-07）；超时沿用 `spring.ai.dashscope.read-timeout=10s`（env 可配）。
- **T2.8 降级**：chat/embedding 熔断或模型/依赖异常 → `ChatService` 走现成 FAQ/NONE 兜底，**HTTP 200 不抛裸异常**；`ChatAnswerResponse` 新增**可空** `circuitState`（仅熔断降级为 `OPEN`/`HALF_OPEN`，正常/普通 fallback 为 null，契约 §6.1）；`/internal/v1/health` 的 dashscope 组件**只加不删**补 `circuitState` / `embeddingCircuitState`（CLOSED/OPEN/HALF_OPEN）。
- **T2.8 指标**：Micrometer `ai_chat_fallback_total{fallback_type}`、`ai_chat_latency_seconds` 在正常/兜底/缓存命中路径打点（测试断言计数变化）；保留 Resilience4j 自带 `resilience4j.circuitbreaker.state`（测试断言 gauge 含 `name=dashscope-chat/embedding`、`state=open/closed/half_open`）。
- **测试**：`ai-service` 最终 **218 tests，0 fail / 0 error / 0 skip，BUILD SUCCESS**（基线 **161 不回归**，新增 **57**：新测试类 44 + 既有类扩展 13）；全量 `clean verify` 回显见 §7。
- 未决项：T2.9 业务接口 / T2.14 评测不在本轮；真实 DashScope smoke 未执行（测试全 Fake，禁外网）；已知限制见 §9。

---

## 2. 交付文件清单（写作用域：仅 `ai-service/**` + 本证据）

`git status --porcelain=v1 -uall -- ai-service`：**32 项 = 16 新增 + 16 修改**（`target/**` 被忽略）。未修改 `campuslearn-core/**`、`Implements.md`、`docs/spec/M2-*`、`docs/plan/M2-tdd.md`、`docs/openapi/v1.yaml`、`pom.xml`（**未新增 external 依赖**：Resilience4j 2.2.0 由既有 `resilience4j-spring-boot3` 传递提供 circuitbreaker/micrometer）。
> 说明：执行期间工作区存在并行任务产出（`campuslearn-core/**`、`frontend/**`、T2.9/T2.13 证据等），**非本任务**；本任务未读写这些路径。

**新增（16）**：

| 分类 | 文件 |
| --- | --- |
| 缓存（T2.7） | `chat/cache/LowConfidenceCache.java`、`chat/cache/LowConfidenceCacheEntry.java` |
| 质量数据（T2.7） | `chat/quality/QuerySanitizer.java`、`chat/quality/LowConfidenceQueryRecord.java`、`chat/quality/LowConfidenceQueryRepository.java` |
| 韧性（T2.8） | `resilience/AiResilience.java` |
| 指标（T2.8） | `chat/AiChatMetrics.java` |
| 单测 | `chat/cache/LowConfidenceCacheTest.java`、`chat/quality/QuerySanitizerTest.java`、`chat/quality/LowConfidenceQueryRepositoryTest.java`、`chat/AiChatMetricsTest.java`、`resilience/AiResilienceTest.java` |
| 集成测试 | `chat/LowConfidenceCacheIntegrationTest.java`、`chat/LowConfidenceQualityIntegrationTest.java`、`chat/LowConfidenceCacheDisabledIntegrationTest.java`、`chat/ChatResilienceIntegrationTest.java` |

**修改（16）**：`chat/ChatService.java`（缓存→检索→阈值→模型(CB)→引用→兜底+落库/缓存+circuitState）、`chat/api/dto/ChatAnswerResponse.java`（+`circuitState`）、`config/AiProperties.java`（+`lowconfCacheEnabled`）、`internal/health/HealthService.java`（+熔断状态）、`rag/retrieval/RagRetriever.java`（embedding 经熔断器）、`resources/application.yml`（+`lowconf-cache-enabled`、+`resilience4j.*`）；测试基座 `support/ChatTestBase.java`（flush `ai:lowconf:*` + 重置熔断器）、`support/RagTestBase.java`（重置 embedding 熔断器）、`support/RagDataFixtures.java`（清理质量数据表）；以及 7 个既有测试类的扩展/适配（`AiServiceApplicationTests`、`ChatApiContractTest`、`ChatOrchestrationIntegrationTest`、`ChatServiceTest`、`HealthControllerTest`、`HealthServiceTest`、`RagRetrieverTest`）。

---

## 3. TDD 过程（先红后绿）

**RED（2026-12-03）**：先写 T2.7/T2.8 全部测试（新类 + 既有类扩展），`.\mvnw.cmd -B test-compile` **编译失败 26 errors**（生产类尚不存在），日志 `logs/t27-t28-red-compile.log`：

```
[ERROR] .../chat/ChatServiceTest.java:[9,37] 程序包 com.campuslearn.ai.chat.cache 不存在
[ERROR] .../chat/ChatResilienceIntegrationTest.java:[6,37] 程序包 com.campuslearn.ai.resilience 不存在
[ERROR] .../chat/AiChatMetricsTest.java:[22,13] 找不到符号 类 AiChatMetrics
[ERROR] .../internal/health/HealthControllerTest.java:[4,37] 程序包 com.campuslearn.ai.resilience 不存在
[ERROR] .../resilience/AiResilienceTest.java:[29,13] 找不到符号 类 AiResilience
[ERROR] /C:/Users/byp/.../ai-service/src/test/java 26 errors
[INFO] BUILD FAILURE
```

**GREEN（2026-12-03）**：实现后逐轮修红，最终 `clean verify` **218 tests / 0 fail / 0 error / 0 skip / BUILD SUCCESS**（§7）。真实问题与修复（供 G4/G5 复核）：

| # | 现象 | 根因 | 修复 |
| --- | --- | --- | --- |
| R-1 | `CircuitBreakerConfig.getWaitDurationInOpenState()` 不存在 | Resilience4j 2.x 用 `IntervalFunction` 表达 open 等待时长 | 断言改为 `getWaitIntervalFunctionInOpenState().apply(1) == 30_000ms` |
| R-2 | `resilience4j.circuitbreaker.state` 找不到 `state=OPEN` gauge | 非 legacy Tagged 指标 state 标签为**小写枚举**（`open/closed/half_open`） | 断言 `tag("state","open")`；且保留 `name=dashscope-chat/embedding` 断言 |
| R-3 | `HealthControllerTest` `CLOSED → HALF_OPEN` 抛 `IllegalStateTransitionException` | Resilience4j 状态机只允许 OPEN→HALF_OPEN | 测试先 `transitionToOpenState()` 再 `transitionToHalfOpenState()` |
| R-4 | 韧性测试「低置信兜底」实际返回正常答案 | 测试 request helper 复用同一 question 文本 | 低置信用例使用不同 question 文本（检索分数 < 阈值） |
| R-5 | 既有 `ChatOrchestrationIntegrationTest` 第二个低置信断言受新缓存命中影响（返回旧 FAQ） | T2.7 行为变化：同 query 10min 内命中缓存 | 测试中显式 `evictLowConfidenceCache()`（模拟缓存过期）后再断言 FAQ 删除后的 NONE 兜底，并注释说明 |
| R-6 | `LowConfidenceQueryRepositoryTest` 对 JDBC 异常断言方向写反 | 设计为仓储上抛、ChatService 捕获 warn | 单测改断言 `assertThrows`，ChatService 单测覆盖「落库失败仍 200」 |

---

## 4. T2.7 低置信缓存 + 质量数据

### 4.1 `LowConfidenceCache`（`chat/cache/LowConfidenceCache.java`）

| 项 | 实现 / 口径 |
| --- | --- |
| Key | `ai:lowconf:{courseId\|global}:{sha256(normalized question)}`；`courseId=null` → `global`（Spec §8.4 固定格式） |
| 归一化 | `QuerySanitizer.normalize`：trim → 所有空白（空格/制表/换行）折叠为单空格 → 小写（`Locale.ROOT`）；单测固化（含幂等、大小写/空白变体共享 key） |
| 哈希口径 | 缓存 key 用 **sha256(归一化问题)**；质量数据 `query_hash` 用 **sha256(原问题)**（`QuerySanitizerTest.hashDoesNotNormalize` 锁定两者不混用） |
| TTL | `app.ai.lowconf-cache-ttl-seconds`（默认 600s，yml/env 可配）；`opsForValue().set(key, json, Duration.ofSeconds(ttl))` = **SETEX**，读只用 GET（Redis 3.2 兼容，D-M1-20） |
| 值 | `LowConfidenceCacheEntry` JSON（Jackson record）：`fallbackType/answer/confidence/faqs[]`；**不含** userId/traceId/sessionId/query 明文（跨用户共享，防敏感信息扩散） |
| 写入范围 | **只由 ChatService 低置信首次路径写入**（阈值失败；检索失败且熔断未开）；正常回答/模型故障/引用失败/熔断降级不写 |
| 故障降级 | Redis `RedisConnectionFailureException`、缓存值损坏 JSON、序列化异常 → 只 `warn`：读=未命中、写=忽略；答疑照常（`LowConfidenceCacheTest` 4 个异常用例 + `ChatServiceTest.cacheLookupFailureDoesNotBreakChat`） |
| 开关 | `app.ai.lowconf-cache-enabled`（默认 true）；关闭后 get/put 均不触达 Redis（`LowConfidenceCacheTest.disabledSwitchSkipsRedis`、`LowConfidenceCacheDisabledIntegrationTest`） |

### 4.2 `ChatService` 编排顺序（T2.7 变更点）

```
chat(): 参数校验 → [低置信缓存 GET] → 命中? 直接返回兜底(新 traceId/latencyMs，不检索/不调模型)
                 → 检索（embedding 经 dashscope-embedding CB）→ 阈值判定
                 → 低置信/检索失败：FAQ 兜底 → 首次写 low_confidence_queries + Redis
                 → prompt → ChatModel（经 dashscope-chat CB）→ 引用强制 → 正常返回
                 → 模型异常/熔断：FAQ/NONE 兜底 + circuitState（不写缓存/不写质量数据）
```

**缓存/质量数据写入矩阵（规则写清）**：

| 兜底原因 | 写 Redis 缓存 | 写 `low_confidence_queries` | `circuitState` |
| --- | --- | --- | --- |
| 阈值低置信（top1<阈值/检索为空） | ✅ | ✅ | null |
| 检索失败且 embedding 熔断 CLOSED | ✅ | ✅（top_similarity=0.0000） | null |
| 检索失败且 embedding 熔断 OPEN/HALF_OPEN | ❌（否则熔断恢复前被缓存挡住） | ❌（可用性故障不污染质量数据） | `OPEN`/`HALF_OPEN` |
| 模型异常/熔断短路 | ❌（否则恢复期缓存遮蔽模型恢复） | ❌ | 熔断打开时 `OPEN`，否则 null |
| 模型空答案 / 无有效引用 | ❌ | ❌ | null |
| 缓存命中 | —（不重复写） | —（**不重复落库**） | null |

### 4.3 `low_confidence_queries` 落库（`chat/quality/*`）

- `LowConfidenceQueryRepository.insert`：`INSERT INTO low_confidence_queries (trace_id,user_id,course_id,query_hash,query_preview,top_similarity,fallback_type) VALUES (?,?,?,?,?,?,?)`，全部 PreparedStatement 绑定（`userId/courseId` 按 `Types.BIGINT` 可空绑定），不拼 SQL。
- 脱敏规则（`QuerySanitizer.preview`）：邮箱 → `[email]`、手机号 → `[phone]`、18 位身份证 → `[id]`；控制字符替换为空格；空白折叠；**截断 200 字符**（`VARCHAR(200)`）。
- 失败降级：JDBC 异常由 ChatService 捕获只 `warn`（`ChatServiceTest.qualityPersistenceFailureDoesNotBreakChat`）。
- 去重口径：缓存命中路径不落库；并发首达可能各落一条（无唯一约束，质量数据允许 at-least-once，见 §9）。

### 4.4 T2.7 测试清单

| 用例类 | 数量 | 覆盖 |
| --- | --- | --- |
| `QuerySanitizerTest`（单测） | 8 | 归一化 trim/折叠/小写/幂等；sha256 原问题（JDK 标准向量）不归一化；preview 邮箱/手机/身份证脱敏、控制字符、200 截断、null |
| `LowConfidenceCacheTest`（单测） | 8 | key 格式/作用域/归一化共享；JSON 往返；SETEX TTL=600；损坏 JSON→miss；连接异常读写降级；开关关闭不触达 Redis；缓存值仅兜底字段 |
| `LowConfidenceQueryRepositoryTest`（单测） | 3 | 7 列绑定顺序；可空列按 NULL 绑定；JDBC 异常上抛（职责边界） |
| `ChatServiceTest`（单测，扩展） | 15（+7） | 缓存命中不调 retriever/model/FAQ；缓存读故障继续兜底；低置信写缓存+落库字段；落库/写缓存失败仍 200；正常/模型故障/无引用不写；熔断 OPEN 时 `circuitState=OPEN`；embedding OPEN 检索短路 |
| `LowConfidenceCacheIntegrationTest`（真实 PG+Redis+Redis db1） | 5 | 首次写缓存+落库、TTL∈(0,600]；重复问命中 → embedding/模型计数不增、不重复落库、回显缓存内容/新 sessionId；正常不缓存；归一化变体命中；课程作用域隔离；global 作用域；缓存命中与熔断器无耦合 |
| `LowConfidenceQualityIntegrationTest`（真实 PG） | 5 | 落库 7 字段正确（含 4 位小数、64 hex 原问题 hash、preview 脱敏）；长问题 preview 精确 200；NONE 记录；缓存命中不重复落库；模型故障不写质量数据；检索失败 top_similarity=0.0000 |
| `LowConfidenceCacheDisabledIntegrationTest`（开关=false） | 1 | 不写/不命中缓存、两次均重新检索+落库 |

**缓存命中日志证据**（最终 `clean verify` 运行）：

```
INFO ChatService : chat lowconf cache hit traceId=trace-lowconf-cache-hit queryHash=11883c41... courseId=20001 fallbackType=FAQ faqCount=1 latencyMs=2
INFO ChatService : chat lowconf cache hit traceId=trace-lowconf-cache-norm-2 queryHash=7286773f... courseId=20001 fallbackType=FAQ faqCount=1 latencyMs=0
INFO ChatService : chat lowconf cache hit traceId=trace-lowconf-cache-global-2 ... courseId=null fallbackType=FAQ faqCount=1 latencyMs=0
```

**低置信落库字段样例**（真实 PG test 库；由临时证据采集测试打印后删除，最终树不含该测试）：

```
id            = 82
trace_id      = trace-evidence-dump
user_id       = 10001
course_id     = 20001
query_hash    = 5dc4a69bfec6100ca81e2c9805df169765c9ea1a0ff0a7cc77c8bd862d78a7c6   -- 原问题 sha256（64 hex）
query_preview = 我的邮箱 [email]，Spring Boot 自动配置怎么排查？                        -- 邮箱已脱敏，长度≤200
top_similarity= 0.0410 (scale=4)                                                   -- round4(top1)
fallback_type = FAQ
```

**Redis 缓存样例**（同一首问后）：

```
key         = ai:lowconf:20001:9841ea0fe2f383d352f3672cd5c455f25092e88bf0162043672e61b5c0ee488d
              -- 9841ea0f... = sha256("我的邮箱 student@example.com，Spring Boot 自动配置怎么排查？" 归一化后)
ttlSeconds  = 600
valueJson   = {"fallbackType":"FAQ","answer":"未找到可靠内容，建议联系教师。","confidence":0.04,
               "faqs":[{"faqId":1749,"question":"课程 FAQ 问题","answer":"课程 FAQ 回答"}]}
响应        = fallback=true fallbackType=FAQ circuitState=null confidence=0.04 model=null latencyMs=24 faqCount=1
```

---

## 5. T2.8 韧性（熔断/超时/降级演练）

### 5.1 `AiResilience` + 配置（`application.yml`，全部可配）

```yaml
resilience4j:
  circuitbreaker:
    metrics:
      enabled: true
    configs:
      default:
        failure-rate-threshold: 50
        sliding-window-size: 20
        minimum-number-of-calls: 10
        wait-duration-in-open-state: 30s
        permitted-number-of-calls-in-half-open-state: 3
        slow-call-duration-threshold: 5s
        slow-call-rate-threshold: 50
        register-health-indicator: false   # OPEN 不拖垮 actuator health；/internal/v1/health 报 circuitState
    instances:
      dashscope-chat:
        base-config: default
      dashscope-embedding:
        base-config: default
```

- `AiResilience`：构造注入 starter 的 `CircuitBreakerRegistry`（实例在 yml 定义，启动即初始化）；`executeChat(Supplier)` / `executeEmbedding(Supplier)` 统一 `CircuitBreaker.executeSupplier`（**无 synchronized / RED-07**）；`chatState()/embeddingState()/chatStateName()/embeddingStateName()`；`reset()` 供降级演练恢复/测试隔离；状态迁移 `WARN` 日志（CLOSED→OPEN→HALF_OPEN→CLOSED）。
- **接线**：`ChatService` 模型调用经 `aiResilience.executeChat(() -> chatModel.call(prompt))`；`RagRetriever.embedQuery` 经 `aiResilience.executeEmbedding(() -> embeddingModel.embed(text))`（T2.4 入库 embedding 不在本任务范围，未接入熔断）。
- **超时**：DashScope 读超时沿用 `spring.ai.dashscope.read-timeout=${AI_DASHSCOPE_READ_TIMEOUT_SECONDS:10}`（10s，env 可配）；业务→ai-service connect/read 超时属 T2.9。注入故障用 Fake ChatModel 抛超时异常模拟，验证降级链路。
- **配置锁定测试**（`AiServiceApplicationTests.resilienceCircuitBreakerConfigurationLocked`）：两个实例 7 项参数逐项断言 = 上表；`resilienceCircuitBreakerStateMetricExposed` 断言自带指标存在。

### 5.2 降级语义（HTTP 200，不抛裸异常）

| 触发 | ChatService 行为 | `circuitState` |
| --- | --- | --- |
| ChatModel 熔断 OPEN（CallNotPermittedException 短路） | 不调用模型 → FAQ/NONE 兜底 200 | `OPEN` |
| ChatModel 普通异常/超时（熔断未开） | FAQ/NONE 兜底 200 | null |
| embedding 熔断 OPEN（检索失败） | FAQ/NONE 兜底 200、不调用模型 | `OPEN` |
| embedding 普通异常（熔断未开） | FAQ/NONE 兜底 200 | null |
| 正常回答 / 普通低置信 / 缓存命中 | — | null |

- `ChatAnswerResponse` 末尾新增可空字段 `circuitState`（正常/普通 fallback 序列化为 `null`；契约 §6.1 熔断降级 `circuitState=OPEN`），`ChatApiContractTest` 契约断言。
- `/internal/v1/health` dashscope 组件**只加不删**：新增 `circuitState`（dashscope-chat）与 `embeddingCircuitState`（dashscope-embedding），取值 CLOSED/OPEN/HALF_OPEN；熔断 OPEN **不改变**整体健康状态（PG/Redis/凭据语义不变）。`HealthControllerTest` 断言 CLOSED/OPEN/HALF_OPEN 三态。

### 5.3 指标

| 指标 | 类型/标签 | 打点位置 |
| --- | --- | --- |
| `ai_chat_fallback_total` | counter，`fallback_type`（NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY 全量预注册） | 所有兜底响应（含缓存命中的兜底响应） |
| `ai_chat_latency_seconds` | timer | `ChatService.chat` finally（正常/兜底/异常/缓存命中统一记录） |
| `resilience4j.circuitbreaker.state` | Resilience4j 自带 gauge，`name`/`state`（open/closed/half_open…） | starter 自动注册，未改动 |

集成断言（`ChatResilienceIntegrationTest`）：正常路径 fallback 计数不变、timer +1；低置信 fallback `fallback_type=FAQ` +1、timer +1；CB 状态 gauge 含两个实例名。实测指标 ID：

```
MeterId{name='resilience4j.circuitbreaker.state', tags=[tag(name=dashscope-chat),tag(state=open)]}
MeterId{name='resilience4j.circuitbreaker.state', tags=[tag(name=dashscope-embedding),tag(state=closed)]}
```

### 5.4 降级演练证据（真实 PG + Redis，Fake ChatModel/EmbeddingModel，缓存关闭以聚焦熔断）

`ChatResilienceIntegrationTest`（4 tests）+ 最终 verify 日志：

**A. chat 熔断开门 + 短路 + 恢复**（`chatCircuitBreakerOpensThenShortCircuitsAndRecovers`）：

| 动作 | 断言/日志 |
| --- | --- |
| Fake ChatModel 连续失败第 1–9 次 | 200 兜底 FAQ、`circuitState=null`、CB=CLOSED、模型调用次数 1..9 |
| 第 10 次失败（minimumNumberOfCalls=10） | CB 转 OPEN；响应 `circuitState=OPEN`；模型调用次数=10；日志 `circuit breaker dashscope-chat state transition CLOSED -> OPEN` |
| 第 11 次 | `CallNotPermittedException` 短路：**模型调用次数仍=10**；200 + `fallbackType=FAQ` + `circuitState=OPEN`；日志 `error=CallNotPermittedException` |
| `aiResilience.reset()` 后 | CB 转 CLOSED；恢复带引用的正常回答（`fallback=false`、`circuitState=null`、模型调用=11）；日志 `chat answered ... fallbackType=NONE` |
| gauge | `resilience4j.circuitbreaker.state{name=dashscope-chat,state=open}` value=1.0 |

**B. embedding 熔断开门 + 短路 + 恢复**（`embeddingCircuitBreakerOpensAndFallsBack`）：连续 10 次 embedding 失败 → `dashscope-embedding` OPEN（日志 `CLOSED -> OPEN`）；第 11 次 embedding 调用次数**仍=10**（短路）、200 兜底 `circuitState=OPEN`；reset 后恢复正常回答。检索失败日志示例：

```
WARN  ChatService : chat retrieval failed, fallback traceId=trace-resilience-embed-10 ... circuitState=OPEN latencyMs=0 error=BizException
INFO  ChatService : chat fallback traceId=trace-resilience-embed-10 ... fallbackType=FAQ faqCount=1 cause=RETRIEVAL_FAILED circuitState=OPEN
```

**C. 半开恢复**（`halfOpenRecoversAfterPermittedSuccessfulCalls`）：`OPEN → HALF_OPEN` 后 3 次成功调用 → `HALF_OPEN -> CLOSED`；日志完整记录 `CLOSED -> OPEN`、`OPEN -> HALF_OPEN`、`HALF_OPEN -> CLOSED`。

**D. 正常/低置信路径**（`normalPathHasNullCircuitStateAndMetricsAreRecorded`）：正常 `circuitState=null` + fallback 计数不变；普通低置信 `circuitState=null` + `ai_chat_fallback_total{fallback_type=FAQ}` +1；timer 每次 +1。

**契约层**（`ChatApiContractTest.circuitOpenFallbackReturnsOpenState`）：MockMvc + 真实签名过滤器 + PG/Redis，CB OPEN 时 `POST /internal/v1/chat` → 200、`fallback=true`、`fallbackType=FAQ`、`circuitState=OPEN`、`citations=[]`。

---

## 6. 测试统计（最终 `clean verify`，按类）

| 测试类 | Tests | 说明 |
| --- | --- | --- |
| QuerySanitizerTest | 8 | 新增 |
| LowConfidenceCacheTest | 8 | 新增 |
| LowConfidenceQueryRepositoryTest | 3 | 新增 |
| AiChatMetricsTest | 4 | 新增 |
| AiResilienceTest | 6 | 新增 |
| LowConfidenceCacheIntegrationTest | 5 | 新增 |
| LowConfidenceQualityIntegrationTest | 5 | 新增 |
| LowConfidenceCacheDisabledIntegrationTest | 1 | 新增 |
| ChatResilienceIntegrationTest | 4 | 新增 |
| ChatServiceTest | 15 | 既有 8 → +7 |
| ChatApiContractTest | 5 | 既有 4 → +1 |
| ChatOrchestrationIntegrationTest | 11 | 既有 11（1 处适配缓存行为） |
| AiServiceApplicationTests | 7 | 既有 5 → +2（熔断配置/指标） |
| HealthServiceTest | 5 | 既有 4 → +1 |
| HealthControllerTest | 2 | 既有 1 → +1 |
| RagRetrieverTest | 5 | 既有 4 → +1（embedding 熔断短路） |
| 其余既有测试（RAG/签名/入库/迁移等） | 124 | 全部不回归 |
| **合计** | **218** | **Failures 0 / Errors 0 / Skipped 0**（基线 161，新增 57） |

---

## 7. 命令回显：`cd ai-service; .\mvnw.cmd clean verify`（EXIT=0）

```
[INFO] Tests run: 218, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  45.913 s
```

（命令前置 `. .\scripts\mvn-env.ps1`；JDK 21.0.12.1；真实 PostgreSQL 18.7 + pgvector 0.8.7 test 库、真实 Redis 3.2 db1；`-DskipTests`/`@Disabled` 均未使用，Skipped=0。）

---

## 8. AGENTS / 契约合规自检

| 项 | 结论 |
| --- | --- |
| 写作用域 | 仅 `ai-service/**` + 本证据；未改 `campuslearn-core/**`、契约/计划文档；未 git add/commit |
| RED-05（禁 skip） | 无 `-DskipTests` / `@Disabled`；Skipped=0 |
| RED-06（密钥） | 未新增任何密钥/连接串；DashScope 用 Fake，测试 profile 假 key；日志无明文 query/密钥 |
| RED-07（synchronized 远程调用） | 熔断统一 `executeSupplier`；主代码无 `synchronized`（grep 仅注释中出现） |
| §6.2 AI 降级可执行 | Fake ChatModel/EmbeddingModel 注入超时/异常 → CB OPEN → 200 FAQ/NONE + `circuitState=OPEN`，整链路可走通（§5.4） |
| 引用强制（AC-M2-01） | 既有逻辑未改动，回归全绿 |
| 低置信兜底（AC-M2-02） | FAQ/NONE + `low_confidence_queries` 落库（§4） |
| 低置信缓存（AC-M2-06） | 同 query 命中 Redis 不重复调模型（集成测试计数断言）；TTL/开关可配 |
| 契约 §6.1 | `circuitState` 可空、熔断降级 `OPEN`；`fallbackType` 枚举未改 |
| 契约 §11.3 | health 组件**只加不删**（新增 2 字段，原字段不变） |
| 指标 §12.2 | `ai_chat_fallback_total{fallback_type}`、`ai_chat_latency_seconds` 落地；Resilience4j 自带 `resilience4j.circuitbreaker.state` 保留 |
| 不新增外部依赖 | `pom.xml` 未改动；Resilience4j circuitbreaker/micrometer 由既有 starter 传递提供 |
| 事务 | 缓存/熔断/远程调用均在 JDBC 事务外；`low_confidence_queries` 单条 insert 无事务注解（自动提交），不持有跨 RPC 事务 |

---

## 9. 未决项 / 风险（交 Lead / G4/G5 / 后续任务）

1. **T2.9 业务接口 + 业务侧降级**（`/api/v1/ai/chat`、connect 2s/read 5s、AI_BUSY/热门课程）与 **T2.14 评测**不在本轮；本轮仅 ai-service。
2. **真实 DashScope API smoke 未执行**（环境 `DASHSCOPE_API_KEY` 为空占位；测试全部 Fake，禁外网）。建议 T2.17/G4 在具备凭据时按 Spec §11 显式跑一次并留证。
3. **全局缓存 key 的跨课程 FAQ 风险（已知限制，按 Spec §8.4 固定格式）**：`courseId=null` 时 key 为 `global`，而兜底 FAQ 实际按 `accessibleCourseIds` 选课程级 FAQ。同一问题被不同可访问范围用户命中时，理论上可能返回他人可访问课程的 FAQ 条目（FAQ 为课程级运营内容、非个人数据）。**建议 T2.9 业务侧答疑恒传 `courseId`，或后续版本在 global key 中纳入 accessibleScope 哈希**（需契约评审）。
4. **缓存 stale FAQ**：TTL 10min 内 FAQ 增删不会立即反映（Spec 设计如此）；`app.ai.lowconf-cache-enabled=false` 可快速关闭。
5. **并发首达重复质量数据**：无唯一约束，同一低置信 query 并发首达可能各落一条（质量数据 at-least-once）；如需严格去重可后续加 Redis SETNX/唯一索引。
6. **入库链路 embedding 未接熔断**：T2.4 `ChunkEmbeddingService` 不属本轮 T2.8「ChatModel 调用与 embedding 调用」答疑链路；入库失败已有 FAILED/retryable 语义。若要求入库也熔断，建议 T2.11/硬化阶段评估（注意 CB 状态被批处理影响面更大）。
7. **actuator `CircuitBreakersHealthIndicator`**：yml 设 `register-health-indicator: false`，避免 CB OPEN 时 `/actuator/health` 整体 DOWN；熔断状态通过 `/internal/v1/health` 与指标暴露（如需 readiness 联动再评审）。
8. **指标口径**：`ai_chat_fallback_total` 包含缓存命中的兜底响应（对调用方同为 fallback）；`ai_chat_latency_seconds` 覆盖校验失败（1001）在内的所有 `chat()` 调用（统一 finally 打点），若需仅统计成功/兜底可后续拆分标签。

---

## 10. 结论

- T2.7：低置信 Redis 缓存（key/TTL/归一化/开关/故障降级）与 `low_confidence_queries` 质量落库（字段/脱敏/截断/失败 warn/缓存命中不重复落库）**实现并通过真实 PG+Redis 集成测试**；缓存命中不调模型/检索、TTL 10min、可开关。
- T2.8：`dashscope-chat`/`dashscope-embedding` 双熔断器（50%/20/10/30s/3/5s/50% 全 yml 可配）、200 兜底 + 可空 `circuitState=OPEN`、health 熔断状态、fallback/latency 指标与自带 CB 指标**全部落地**；Fake 连续失败 → OPEN → 短路 → 200 兜底 → reset/半开恢复**全链路演练通过**。
- `cd ai-service; .\mvnw.cmd clean verify`：**218 tests 全绿（原 161 不回归）、0 skip、BUILD SUCCESS**。
- **可进入 T2.9**（业务侧 `/api/v1/ai/chat` 与降级接线）；T2.14 评测依赖 T2.10/T2.12，另行排期。
