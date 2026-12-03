# self-M2-T2.9 编码自证 — 业务侧 `POST /api/v1/ai/chat` + 降级

> 任务：M2 **T2.9 业务侧 `/api/v1/ai/chat` + 降级**（范围仅 `campuslearn-core/**` + 本证据文件）。
> 依据：`docs/spec/M2-ai-chat.md` §4/§8.2/§8.3/§8.5/§8.6/§10（AC-M2-05/08/09）；`Implements.md` v1.4 §6.1（请求/响应/fallbackType/circuitState/错误码 1001/6001/7002）、§11.1 内部答疑、§15 权限矩阵、§1.7 限流；`AGENTS.md` §5/§6；`docs/plan/M2-tdd.md` T2.9。
> 执行：编码 Agent（2026-12-03，Windows PowerShell 7 / JDK 21.0.12.1 / DSH danger-full-access）；**未 git commit**；**未启动/重启服务、未用 Test-NetConnection**。
> 环境：`. .\scripts\mvn-env.ps1`（JDK21 + `.env.local`：MySQL 3306 / Redis 6379 / `INTERNAL_SIGN_SECRET`）；测试不依赖 ai-service/外网。

---

## 1. 交付文件清单（仅写作用域内）

`git status --porcelain=v1 -uall -- campuslearn-core`（13 新增 + 9 修改 = 22 项，另有本文件）：

```text
 M campuslearn-core/pom.xml
 M campuslearn-core/src/main/java/com/campuslearn/ai/client/InternalAiClient.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/client/InternalAiClientImpl.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/package-info.java
 M campuslearn-core/src/main/java/com/campuslearn/course/api/CourseQueryApi.java
 M campuslearn-core/src/main/java/com/campuslearn/course/service/CourseQueryService.java
 M campuslearn-core/src/main/resources/application.yml
 M campuslearn-core/src/test/java/com/campuslearn/ai/client/InternalAiClientTest.java
 M campuslearn-core/src/test/java/com/campuslearn/course/service/CourseQueryServiceTest.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/config/AiChatProperties.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/config/AiChatResilienceConfig.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/controller/AiChatController.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/AiChatCommand.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/AiChatRequest.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/dto/AiChatResult.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/service/AiChatService.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/service/AiChatServiceImpl.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/vo/AiChatResponseVO.java
?? campuslearn-core/src/main/java/com/campuslearn/learning/api/LearningAccessApi.java
?? campuslearn-core/src/main/java/com/campuslearn/learning/service/LearningAccessServiceImpl.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/config/AiChatPropertiesTest.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/config/AiChatResilienceConfigTest.java
?? campuslearn-core/src/test/java/com/campuslearn/ai/service/AiChatServiceImplTest.java
?? campuslearn-core/src/test/java/com/campuslearn/contract/AiChatApiContractTest.java
?? campuslearn-core/src/test/java/com/campuslearn/learning/service/LearningAccessServiceImplTest.java
```

- **未触碰**：`ai-service/**`（执行期间存在 T2.7/T2.8 并行任务改动，非本任务）、`frontend/**`（T2.13 并行任务）、`Implements.md`、`docs/spec/M2-*`、`docs/openapi/v1.yaml`（**禁改，见 §7.1 未决项**）、根 `pom.xml`、`order/**`。
- 新增外部依赖：`io.github.resilience4j:resilience4j-circuitbreaker:2.2.0`（在 `campuslearn-core/pom.xml` 模块级声明；业务模块此前无 Resilience4j，版本对齐 `TECH_STACK` 与 ai-service 2.2.0；**未修改 parent/JDK/既有组件主版本**）。
- 命名遵循 AGENTS §3.1：`AiChatService`/`AiChatServiceImpl`、`AiChatController`、跨模块 API 放 `learning/api`、`course/api`。

---

## 2. 实现说明

### 2.1 内部签名客户端 `InternalAiClient.chat`（Implements.md §11.1）

| 项 | 实现 |
| --- | --- |
| 方法 | `AiChatResult chat(AiChatCommand)` → `POST /internal/v1/chat`（复用现有 `execute` 管线） |
| 请求 DTO | `AiChatCommand(userId, question, courseId, accessibleCourseIds, model, sessionId)`；**traceId 由客户端统一从 MDC 注入 body 顶层**（与 RagIngest 同管线），可选字段 null 不序列化 |
| 签名/超时 | 复用 `InternalSigner`（四件套 `X-Internal-*`，签名覆盖线上原始字节）与 JDK HttpClient connect 2s / read 5s |
| 响应 DTO | `AiChatResult(answer, citations[], confidence, fallback, fallbackType, faqs[], circuitState, model, latencyMs, sessionId)`；`@JsonIgnoreProperties` 兼容 ai-service 演进；`circuitState` 可空（ai-service T2.6 当前不返回，解析为 null） |
| 错误映射 | 非 2xx/业务 code≠0 → `AiServiceException`（内部 code/httpStatus 仅日志）；网络/超时/密钥缺失 → `AiServiceUnavailableException`；上层统一降级，不向前端暴露 |
| 重试 | 不做自动重试（契约 §11 通用约定；降级由 CB 承担） |

### 2.2 公网接口 `POST /api/v1/ai/chat`（Implements.md §6.1）

**Controller**（`AiChatController`）：只做 Bean Validation + 路由，返回 `ApiResponse<AiChatResponseVO>`；安全链保证仅登录用户可访问（§15：AI 答疑 STUDENT/TEACHER/OPERATOR/ADMIN）。

**请求校验**（`AiChatRequest` + Service 业务规则）：

- `question`：`@NotBlank` + 1–1000 → 1001；
- `courseId` 可选正整数；`sessionId` ≤64；`stream` 默认 false；
- `stream=true`：P1 SSE 未实现 → 1001（Service 业务规则，避免占用限流令牌/远程调用）；
- 匿名 → 401/2001（现有安全链模式，见 §7.2 说明）。

**Service 编排顺序**（`AiChatServiceImpl.chat`，**无 `@Transactional`**）：

1. `CurrentUser.get()`（鉴权）；
2. stream=true → 1001；
3. 限流（§1.7）；
4. 可访问课程校验（§2.3），构造 `AiChatCommand`（可访问 ID 集合必传、模型名不硬编码）；
5. `CircuitBreaker("aiServiceChat").executeSupplier(() -> internalAiClient.chat(command))`（事务外）；
6. 正常/ai-service 兜底 → 映射透传；`AiServiceException`（含 Unavailable）/`CallNotPermittedException` → AI_BUSY 降级；
7. 日志只含 traceId/fallbackType/latencyMs/questionHash/questionLength。

**响应字段（§6.1 冻结结构）**：`answer / citations[] / confidence / fallback / fallbackType / faqs[] / circuitState（可空）/ model / latencyMs / sessionId`；业务侧降级额外 `hotCourses[]`（仅该场景序列化，normal/FAQ/NONE 透传时不出现，不扩大冻结字段集）。`traceId` 在统一包裹外层并由 `TraceIdFilter` 回写响应头。

**降级矩阵落地**：

| 触发 | 行为 | fallbackType |
| --- | --- | --- |
| ai-service 不可达/超时/7002/7003/签名失败/熔断 OPEN | HTTP **200** + `fallback=true` + 配置文案 + `citations=[]` + `faqs=[]` + `hotCourses[]`（上架热门 ≤5）+ `circuitState=CLOSED/OPEN` | `AI_BUSY` |
| ai-service 低置信 FAQ | 原样透传 `answer/faqs[]` | `FAQ`（ai-service 返回） |
| ai-service 未找到 | 原样透传文案 | `NONE`（ai-service 返回） |
| 热门课程查询也失败（DB 不可用，极端） | 7002 → 403/503，由全局处理器统一映射（不泄露堆栈） | — |

### 2.3 可访问课程规则（任务要求）

- 新增跨模块只读 API `learning/api/LearningAccessApi#accessibleCourseIds(userId, limit)`，实现 `LearningAccessServiceImpl` 在 learning 模块内查 `learning_enrollments`（**未跨模块注入 Mapper**），按 `last_studied_at DESC, id DESC` 取前 N（硬上限 200，业务配置默认 100）。
- 规则：
  - `courseId` 指定但**不在**可访问集合 → `3003`；
  - 未指定且用户**无任何可访问课程** → `3003`（提示先选课/开通学习）；
  - 通过后把 `accessibleCourseIds` 传给 ai-service，限定检索范围（禁止跨课程）；
- 热门课程：`course/api/CourseQueryApi#hotCourses(limit)`（course 模块查询 `status=ON_SHELF`，按 `student_count DESC, id DESC`，硬上限 20/配置默认 5）。降级响应字段 `{courseId,title,coverUrl}`。

### 2.4 限流（Implements.md §1.7）

- 契约：**答疑 20 次/分钟/用户（令牌桶）**，超阈值 429/6001 + `Retry-After`/`X-RateLimit-*`。
- 复用 `common/ratelimit/RedisRateLimiter`（Redis Lua 原子脚本；Redis 3.2 兼容 `HMSET/PEXPIRE`，D-M1-20），key = `rate:ai:chat:{userId}`；**无 `synchronized` 包裹 Redis 调用**（RED-07）。
- 阈值/窗口配置化：`app.ai.chat.rate-limit-per-minute`（默认 20）、`app.ai.chat.rate-limit-window-seconds`（默认 60）；`RateLimitExceededException` 由现有 `GlobalExceptionHandler` 映射。

### 2.5 韧性（M2 Spec §8.5 / D-M2-06）

- `AiChatResilienceConfig` 手动装配 **Resilience4j CircuitBreaker（name=`aiServiceChat`）**，不使用 AOP 注解（避免代理侵入、便于单测 CallNotPermitted 路径）：
  - `failureRateThreshold=50%`、`slidingWindowSize=20`（计数窗口）、`minimumNumberOfCalls=10`、`slowCallDurationThreshold=5s`、`slowCallRateThreshold=50%`、`waitDurationInOpenState=30s`、`permittedNumberOfCallsInHalfOpenState=3`；
  - connect/read 超时仍由客户端 2s/5s 保证；
  - 全部参数 `app.ai.chat.circuit-breaker.*` 可配；非法值回退契约默认值。
- `circuitState` 回填实际 CB 状态（单实例内存态）。

### 2.6 配置（`app.ai.chat.*`，`application.yml`，全部可环境变量覆盖）

```yaml
app:
  ai:
    chat:
      rate-limit-per-minute: 20          # AI_CHAT_RATE_LIMIT_PER_MINUTE
      rate-limit-window-seconds: 60      # AI_CHAT_RATE_LIMIT_WINDOW_SECONDS
      max-accessible-courses: 100        # 硬上限 200
      hot-courses-size: 5                # 契约 §8.3 ≤5
      model: ""                          # 空=由 ai-service app.ai.model.chat 决定（禁止硬编码）
      fallback:
        ai-busy-answer: "AI 服务当前繁忙，本次未能生成可靠回答；已为你展示热门课程，请稍后重试。"
      circuit-breaker:
        failure-rate-threshold: 50
        sliding-window-size: 20
        minimum-number-of-calls: 10
        open-state-seconds: 30
        slow-call-duration-ms: 5000
        slow-call-rate-threshold: 50
        permitted-calls-in-half-open-state: 3
```

**未硬编码密钥/模型名**；`INTERNAL_SIGN_SECRET` 仍仅来自环境变量（RED-06）。

---

## 3. 测试矩阵（新增 43 例；`campuslearn-core` 363 → **406 tests**）

| 测试类 | 新增/总数 | 覆盖 |
| --- | --- | --- |
| `ai/client/InternalAiClientTest`（扩展） | +6 / 28 | chat 签名四件套 + body 字段（traceId/userId/question/courseId/accessibleCourseIds/model/sessionId）+ 可选字段省略 + citations/faqs 解析 + 7002/7003/网络异常映射 |
| `ai/service/AiChatServiceImplTest`（新） | 13 | 正常字段透传/命令构造、FAQ→NONE 透传、stream→1001、限流→6001、课程未开通/无课程→3003、不可达→AI_BUSY、7003→AI_BUSY、**熔断连续失败→OPEN 快速降级**、极端 7002、**无 @Transactional 守门**、**日志不含 question 明文** |
| `ai/config/AiChatPropertiesTest`（新） | 5 | 契约默认值/显式覆盖/熔断边界/上限收敛/窗口收敛 |
| `ai/config/AiChatResilienceConfigTest`（新） | 2 | CB name=`aiServiceChat` + §8.5 参数 + 配置覆盖 |
| `learning/service/LearningAccessServiceImplTest`（新） | 4 | 可访问课程映射/去重/空集/null 防御/limit 收敛 |
| `contract/AiChatApiContractTest`（新，MockMvc） | 12 | 见 §4（成功/参数/权限/降级/透传/限流/traceId，真实安全链 + 真实 MySQL 热门课程） |
| `course/service/CourseQueryServiceTest`（扩展） | +1 / 11 | `hotCourses` 上架热门字段映射 |

**基线不回归**：除 §7.1 的 `OpenApiConsistencyTest`（禁改文档导致）外，原 363 tests 全部通过；`ArchitectureTest`（11）、`ModuleStructureTest`、安全/契约测试均通过。

---

## 4. 测试证据

### 4.1 全量命令与汇总（`.\mvnw.cmd -pl campuslearn-core test`）

```text
[INFO] Tests run: 13, Failures: 0, Errors: 0, Skipped: 0 -- in com.campuslearn.ai.service.AiChatServiceImplTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- in com.campuslearn.contract.AiChatApiContractTest
[INFO] Tests run: 28, Failures: 0, Errors: 0, Skipped: 0 -- in com.campuslearn.ai.client.InternalAiClientTest
[INFO] Tests run: 11, Failures: 0, Errors: 0, Skipped: 0 -- in com.campuslearn.course.service.CourseQueryServiceTest
[INFO] Tests run: 4, Failures: 0, Errors: 0, Skipped: 0 -- in com.campuslearn.learning.service.LearningAccessServiceImplTest
[INFO] Tests run: 11, Failures: 0, Errors: 0, Skipped: 0 -- in com.campuslearn.architecture.ArchitectureTest
...
[ERROR] Failures:
[ERROR]   OpenApiConsistencyTest.yamlShouldMatchControllerMappings:77 [存在未写入 OpenAPI 的接口]
Expecting empty but was: ["POST /api/v1/ai/chat"]
[ERROR] Tests run: 406, Failures: 1, Errors: 0, Skipped: 0
```

> 唯一失败 = `docs/openapi/v1.yaml` 未同步新增路由（该文件被本轮任务指令列为禁改）；**其余 405/406 全绿**，其中新增 43 例全部通过。契约定稿同步后预期 **406/406**（见 §7.1）。
>
> 排除被禁改文档导致的契约一致性用例后的全量回执（证明代码/测试本身全绿）：
>
> ```text
> .\mvnw.cmd -pl campuslearn-core test "-Dtest=!OpenApiConsistencyTest"
> [INFO] Tests run: 405, Failures: 0, Errors: 0, Skipped: 0
> [INFO] BUILD SUCCESS
> ```

### 4.2 降级演练（可执行，非空 fallback）

**A. ai-service 不可达 → 200 + AI_BUSY + 热门课程（`AiChatApiContractTest#aiServiceUnavailableShouldReturn200AiBusyAndHotCourses`）**

```text
when(internalAiClient.chat(any())).thenThrow(
    AiServiceUnavailableException.networkFailure("POST /internal/v1/chat", new ConnectException("Connection refused")));
POST /api/v1/ai/chat (Bearer, X-Trace-Id: trace-ai-chat-0001)
  → HTTP 200, code=0, traceId=trace-ai-chat-0001
  → data.fallback=true, data.fallbackType=AI_BUSY, data.answer 非空（配置文案）
  → data.citations=[], data.faqs=[], data.circuitState 非空
  → data.hotCourses 长度=5、[0].courseId=student_count 最高的上架课程
  → off-shelf 课程（student_count 最高）不在 hotCourses（jsonPath not(hasItem)）
  → verify(client, times(1)).chat(...)   // 恰好一次，无重试
```

运行期日志（节选，含 traceId/fallbackType/latencyMs，无 question 明文）：

```text
WARN c.c.ai.service.AiChatServiceImpl - ai chat degraded traceId=trace-ai-chat-0001 userId=2754
  fallbackType=AI_BUSY circuitState=CLOSED latencyMs=0 questionHash=060042ade8a29513 questionLength=12
  errorType=AiServiceUnavailableException internalCode=0
```

**B. ai-service 7003 依赖超时 → 同样 200 + AI_BUSY（`AiChatApiContractTest#aiService7003ShouldAlsoDegradeToAiBusy`）**

```text
WARN ... ai chat degraded traceId=28c30a1b51a049fb userId=2750 fallbackType=AI_BUSY
  circuitState=CLOSED ... errorType=AiServiceException internalCode=7003
```

**C. 熔断可执行：连续失败 → OPEN → 快速降级，上游只被调用阈值次数（`AiChatServiceImplTest#chat_circuitBreakerOpensAndFastFails`）**

```text
WARN ... circuitState=OPEN errorType=AiServiceUnavailableException internalCode=0
WARN ... circuitState=OPEN errorType=CallNotPermittedException internalCode=null
assert third.circuitState() == "OPEN"; verify(client, times(2)).chat(...)
```

**D. ai-service FAQ/NONE 兜底原样透传（MockMvc + 单测）**

```text
fallbackType=FAQ, faqs[0].faqId=7/answer 原样；citations=[]；无 hotCourses
fallbackType=NONE, answer="未找到可靠内容" 原样
```

### 4.3 权限/限流/参数用例

| 用例 | 断言 | 位置 |
| --- | --- | --- |
| 匿名 | 401/2001（现有安全链；关闭 test permitAll） | `AiChatApiContractTest#anonymousChatShouldReturn401` |
| 指定未开通 courseId | 403/3003，client 未被调用 | `#courseIdNotAccessibleShouldReturn3003` |
| 无任何可访问课程 | 403/3003，client 未被调用 | `#noAccessibleCoursesShouldReturn3003` |
| question 空/超 1000/stream=true | 400/1001（空问题含 `errors[].field=question`） | `#blankQuestion/tooLongQuestion/streamTrue...` |
| 超限流阈值 | 429/6001 + `Retry-After` + `X-RateLimit-Limit:20`/`Remaining:0`，client 未被调用 | `#rateLimitedShouldReturn429And6001` |
| traceId | 响应体 `$.traceId` 与 `X-Trace-Id` 均为入站值；降级响应同样回传 | 成功/降级用例 |
| 正常成功 | 200 code=0，字段透传；`verify(client, times(1))`；捕获命令含 userId/question/可访问课程/sessionId，model 为空不发送 | `#successChatShouldPassThroughContractFieldsAndTraceId` |

### 4.4 事务边界（AGENTS §5.1）

- `AiChatServiceImpl` 类与 `chat` 方法均无 `@Transactional`（`AiChatServiceImplTest#chatMustNotOpenTransaction` 反射守门；`AiChatService` 接口亦无）；
- 远程调用通过 `internalAiClient.chat` 在 Service 方法内直接执行，查询可访问课程/热门课程为只读单表查询（无事务），满足「远程调用不在事务内」。

### 4.5 日志安全（AGENTS §5.3 / M2 §8.6）

- `ai chat completed/degraded` 日志只含 `traceId / fallback=true|false / fallbackType / latencyMs / serverLatencyMs / questionHash(sha256 前 16 hex) / questionLength / citationCount / faqCount / circuitState`；
- `AiChatServiceImplTest#logsContainTraceIdButNotQuestionPlaintext`：断言日志含 traceId、不含 question 明文、含 questionHash；
- 客户端层沿用 T2.3 策略：不打印 body/签名/密钥。

### 4.6 新增查询 EXPLAIN（AGENTS §5.2）

热门课程（`CourseQueryService#hotCourses`，`campuslearn_test` 实测，2808 行）：

```text
EXPLAIN SELECT * FROM courses WHERE status='ON_SHELF' ORDER BY student_count DESC, id DESC LIMIT 5;
id=1 SIMPLE courses type=range possible_keys=idx_courses_status_category_major,idx_courses_status_hot
key=idx_courses_status_hot key_len=66 rows=2808 filtered=100.00
Extra=Using index condition; Backward index scan        ← 无 filesort，索引覆盖过滤+排序
```

可访问课程（`LearningAccessServiceImpl#accessibleCourseIds`）：

```text
EXPLAIN SELECT * FROM learning_enrollments WHERE user_id=1 ORDER BY last_studied_at DESC, id DESC LIMIT 100;
id=1 SIMPLE learning_enrollments type=ref possible_keys=uk_learning_enrollments_user_course,idx_learning_enrollments_user_status
key=uk_learning_enrollments_user_course key_len=8 ref=const rows=1 filtered=100.00
Extra=Using filesort                                    ← 单用户档案数有界（≤200），filesort 成本可接受
```

结论：无全表扫描；若后续单用户档案规模增长，可追加 `(user_id, last_studied_at)` 索引（本轮不加迁移，避免扩面）。

### 4.7 红线自查

| 红线 | 落点 |
| --- | --- |
| RED-01 | 未引入 Feign/Nacos/Gateway/Sentinel/Seata；Resilience4j 仅为 core CB（非治理体系） |
| RED-03 | ai-service 未改；业务数据（可访问课程/热门课程）仍由业务单体查询后随请求传给 ai-service |
| RED-05 | 未 skip 测试；本任务全量实跑 |
| RED-06 | 未硬编码/打印密钥；model 名留空交给 ai-service 配置 |
| RED-07 | 无 `synchronized` 包裹 Redis/HTTP；限流走 Redis Lua 原子脚本 |
| 事务 | Service 无 `@Transactional`；远程调用事务外 |

---

## 5. 关键设计选择

1. **手动 Resilience4j CB**（`resilience4j-circuitbreaker` core）而非 `@CircuitBreaker`：不引入 Spring AOP 代理；降级与 `circuitState` 显式可见；`CallNotPermittedException` 路径可单测。
2. **业务降级附加 `hotCourses[]`，其余路径不增加字段**：保持 §6.1 冻结 `data` 字段集；前端 TS 接口可选字段可忽略，不破坏契约。
3. **业务侧 3003 前置**：可访问课程为空时不调用 ai-service（避免无效远程/检索），提示先选课/开通学习。
4. **业务侧 7002 仅极端**：仅当“降级兜底的热门课程查询也失败”时才抛 7002；ai-service 故障一律 200 fallback（AC-M2-08）。
5. **sessionId 只回显**（P1 会话历史未实现）：ai-service 回显请求值，业务侧不生成 UUID/不落库；M2 契约允许只回传。

---

## 6. 复现命令

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core test                                   # 全量（本文件 §4.1）
.\mvnw.cmd -pl campuslearn-core test -Dtest=AiChatApiContractTest      # 接口契约/降级/权限/限流
.\mvnw.cmd -pl campuslearn-core test -Dtest=AiChatServiceImplTest      # 单测（含熔断打开/事务/日志）
.\mvnw.cmd -pl campuslearn-core test -Dtest=InternalAiClientTest       # 客户端签名/body/解析/异常
```

---

## 7. 未决项与风险

### 7.1 OpenAPI v1.4.0 同步（**唯一未闭环门禁，需 Lead/契约同步任务处理**）

- `docs/openapi/v1.yaml` 当前 v1.3.1，不含 `POST /api/v1/ai/chat`；`OpenApiConsistencyTest` 因此 1 例失败（`Expecting empty but was: ["POST /api/v1/ai/chat"]`）。
- 本任务指令明确“禁止改 `docs/openapi/v1.yaml`”，故未落盘。**建议在契约同步任务中追加以下最小 path**（仅 path+method 即可让一致性测试转绿；建议同时补响应 schema）：

```yaml
  /api/v1/ai/chat:
    post:
      tags: [ai]
      summary: AI 课程答疑（非流式 P0；ai-service 故障时 200 + fallback/AI_BUSY + hotCourses）
      requestBody:
        required: true
        content:
          application/json:
            schema:
              type: object
              required: [question]
              properties:
                question: {type: string, minLength: 1, maxLength: 1000}
                courseId: {type: integer, format: int64, minimum: 1}
                sessionId: {type: string, maxLength: 64}
                stream: {type: boolean, default: false}
      responses:
        "200": {description: "OK（含 fallback/fallbackType/faqs/circuitState；降级附 hotCourses）"}
        "400": {description: 1001 参数校验失败 / stream=true（P1 未实现）}
        "401": {description: 2001 未登录}
        "403": {description: 3003 未开通学习 / 无可访问课程}
        "429": {description: 6001 限流（Retry-After）}
        "503": {description: 7002 AI 完全不可用且兜底失败（极少）}
```

> 应用后重跑 `.\mvnw.cmd -pl campuslearn-core test` 预期 **406/406 全绿**（本任务代码未改动文档断言之外的任何契约行为）。

### 7.2 匿名错误码口径说明

任务文字写“匿名 401/2002”，现有安全链（`SecurityConfig` + `SecurityErrorWriter`）对未认证请求统一返回 **401/2001**（与 `LearningApiContractTest` 等既有契约一致）；2002 用于“已登录但无权限”，而 AI 答疑按 §15 对所有登录角色开放，无 2002 路径。本任务按“现有安全模式”实现并测试 401/2001，未新增自定义安全出口。

### 7.3 其它风险/后续

| 项 | 说明 / 处置 |
| --- | --- |
| T2.11/T2.12 未开始 | 本任务未实现 RAG 管理转发与 FAQ 管理；`InternalAiClient` 已具备 `ragIngest/ragIngestStatus/ragSearch/deleteRagDocument/ragCourseStatus/listFaq` + `chat`，可直接复用签名/超时/错误映射；AI_BUSY 降级模式可复用于 admin 转发 |
| 前端 T2.13（并行） | 同工作区已有 `frontend/src/api/ai.ts` 等（非本任务改动）；其 `AiChatResponse` 未定义 `hotCourses` 可选字段。TS 结构可忽略额外字段不报错，但若前端要展示热门课程，建议 T2.13 补 `hotCourses?: {courseId,title,coverUrl}[]` |
| 熔断状态多实例 | `circuitState` 为单实例内存态，多副本各自独立；M2 可接受，生产可接 health/指标或统一观测（M2 Spec §8.6 指标命名 `ai_circuit_breaker_state{name=aiServiceChat}` 已留口） |
| sessionId | P1 会话历史未实现；当前仅回显，不生成 UUID/TTL |
| 热门课程条数 | 配置默认 5（契约 §8.3 ≤5）；硬上限 20 防误配置全表返回 |
| 可访问课程上限 | 默认 100、硬上限 200；超出时按最近学习倒序截断（检索范围仍限定已开通集合） |

---

## 8. 结论

- T2.9 业务侧 `/api/v1/ai/chat` + 内部签名 `chat` 客户端 + 可访问课程 3003 + 限流 6001 + 熔断/AI_BUSY 降级 + FAQ/NONE 透传 + 配置化 + 43 新增测试已交付；`campuslearn-core` 全量 **406 tests / 405 通过**，唯一失败为**被禁改的 OpenAPI 文档未同步**（§7.1，给出可直接应用的最小 patch）。
- 待 `docs/openapi/v1.yaml` 补 `POST /api/v1/ai/chat` 后，`OpenApiConsistencyTest` 预期转绿（406/406），即可进入 **T2.11（RAG 管理）与 T2.12（FAQ 最小版）**；二者可复用本任务的内部客户端与降级/签名/超时基建。
- 未 git commit（遵守指令）。
