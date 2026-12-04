# M3 G5 修复轮自测证据：LLM 解释异步缓存 + 熔断慢调用（MAJ-01/MAJ-02）

> 状态：**自测通过，待 G4 独立验证 / G5 复审**（2026-12-04，未 git commit）。
> 依据：`docs/reviews/M3-review.md`（MAJ-01/MAJ-02）、`docs/spec/M3-recommend.md` §7.1/§7.3、`docs/plan/M3-tdd.md` T3.4/T3.6、`Implements.md` v1.5.2 §7/§7.1/§11.2/§18、`AGENTS.md` §6/§7。
> 基线：HEAD `771973a`（工作区另含用户未提交 PRD/resume，未触碰）。

---

## 1. 修复目标与结论

| 审查项 | 问题（M3-review） | 本轮修复 | 结论 |
| --- | --- | --- | --- |
| **MAJ-01** | 600ms 预算 < 真实重排 ≈1.5s：每次推荐固定等 ≈600ms、解释恒不可用 | 主响应**不再同步等待 LLM**；解释改为**异步 + Redis 缓存**（首次 miss 立即返回规则结果，后台重排成功后写缓存，后续同参数请求命中 `explainAvailable=true`） | ✅ 首次 31ms/explainAvailable=false；第二次 24ms/cache hit（E2E-C） |
| **MAJ-02** | 业务 CB 无慢调用阈值 → “慢而成功”永不计数、CB 永不开闸；`cancel` 不中断在途调用 | 业务 CB `aiServiceRecommend` 增加 **slowCallDurationThreshold=1200ms / slowCallRateThreshold=50%**；异步预算超时抛异常**计入 CB 失败**；CB OPEN 时**跳过 AI 调用**；ai-service `dashscope-rerank` 慢调用阈值 15s → **1200ms/50%** | ✅ 单测证明慢调用计数→OPEN→不再调用 AI；配置断言（业务+ai-service） |

**可判定：MAJ-01/MAJ-02 均已修复（含测试与 E2E 证据），建议 G5 关闭两项 major。**

---

## 2. 实现方式

### 2.1 MAJ-01：解释异步 + Redis 缓存（主响应不等待）

- 新增 `recommend/service/RecommendExplainCache`：key =
  `recommend:explain:{userId}:{scene}:{courseId|0}:{sha256(排序后的 item courseId 列表)}`（候选顺序无关）；
  value = `{ranking, explanation}` JSON；TTL `app.ai.recommend.explain-cache-ttl-seconds`（默认 **300s**）；
  读/写/序列化异常一律 **fail-open**（返回未命中/false，不报错）。
- 新增 `recommend/service/RecommendExplainAsyncService`：缓存 miss 时 Redis `SETNX` 防抖
  （key 后缀 `:submit`，TTL `dedupe-seconds` 默认 **10s**）→ 提交到**专用有界线程池**
  （pool 4 / queue 64，满则丢弃并 warn）→ 调 `RecommendReranker`（独立 CB + 后台预算）
  → 成功且合法才写缓存；失败/降级/截断只日志、不写缓存、不影响主响应；traceId 经 MDC 透传。
- `RecommendServiceImpl`：只做规则召回 + 缓存查询；命中 → 应用缓存 ranking + `explainText`
  （校验 ranking 为当前 items 的完整排列，非法则 evict 并按 miss 处理）；未命中 → **立即返回规则 items**
  （`explainAvailable=false`、`fallback=false`）并异步提交。
- `fallback` 语义收窄：**仅无候选/空结果时 true**（LLM 解释未就绪/失败不再置 true），已写入契约。
- 配置（`campuslearn-core/src/main/resources/application.yml`）：`app.ai.recommend.*` →
  `async-budget-ms=3000`、`explain-cache-ttl-seconds=300`、`dedupe-seconds=10`、
  `async-executor.pool-size=4 / queue-capacity=64`（全部可环境变量覆盖）。

### 2.2 MAJ-02：熔断对“慢而成功/超时”有效

- 业务 CB（`ai/config/RecommendRerankConfig`）：新增 `slowCallDurationThreshold(1200ms)` +
  `slowCallRateThreshold(50%)`；`RecommendReranker` 把 `CompletableFuture.get(async-budget-ms)`
  包进 `circuitBreaker.executeSupplier(...)`：**超时抛 `RerankTimeoutException`（CB 记失败）**、
  **慢成功按真实耗时记慢调用**；CB OPEN（`CallNotPermittedException`）直接快速降级、不调 AI。
- 异步任务有界：`recommendRerankExecutor`（ThreadPoolExecutor 4/64，拒绝策略 warn）承载后台任务；
  `recommendRerankCallExecutor`（虚拟线程）承载远程调用，超时后 `cancel(true)`（JDK 不保证中断
  HTTP，但已移出主响应链路；靠异步预算 + CB 打开 + 内部 AI 客户端 read timeout 收敛）。
- ai-service（`ai-service/src/main/resources/application.yml`）：`resilience4j.circuitbreaker.instances.dashscope-rerank`
  覆盖 `slow-call-duration-threshold: 1200ms`、`slow-call-rate-threshold: 50`；
  default 15s 仅保留给答疑 `dashscope-chat`（真实 P95≈10.2s，不可收紧）。
- 可观测：业务日志 `recommend rerank timeout/skipped: circuit open/applied`、`recommend explain async cached/not cached`；
  ai-service 日志 `recommend rerank completed/degraded/fallback`（latencyMs/circuitState）。

---

## 3. 测试与验证结果（实际运行回显）

### 3.1 业务单体

```text
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core clean test
[INFO] Tests run: 558, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

基线 542 → **558（+16）**；无 skip/H2，真实 MySQL/Redis（test profile database=1）。新增/更新：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `recommend.service.RecommendRerankerTest` | 13 | 重排成功/部分 ranking/非法/兜底/异常/后台预算超时；**慢调用计数→CB OPEN→不再调用 AI；超时计入 CB 失败并 OPEN** |
| `recommend.service.RecommendExplainCacheTest` | 6 | key 按 userId/scene/courseId/items 隔离（顺序无关）、JSON 读写/TTL、Redis 故障 fail-open、SETNX 防抖、ranking 集合校验 |
| `recommend.service.RecommendExplainAsyncServiceTest` | 4 | 成功写缓存、防抖/开关/空候选跳过、降级/异常不写缓存、执行器拒绝不抛错 |
| `recommend.service.RecommendServiceImplTest` | 13 | 缓存命中应用 ranking+解释、非法缓存按 miss、miss 立即返回（<300ms 断言）并提交异步、无候选 fallback/不提交 |
| `recommend.config.RecommendRerankConfigTest` | 3 | 异步预算 3000ms/缓存 TTL 300s/防抖 10s/执行器 4·64/越界收敛；CB 慢调用 1200ms/50% 装配 |
| `recommend.RecommendApiContractTest`（真实 MySQL+Redis+安全链） | 13 | **首次 GET <1s 且 explainAvailable=false/fallback=false；异步成功后第二次命中 explainAvailable=true/explainText 非空并应用 ranking**；key 按 scene/courseId 隔离；AI 异常/慢调用不阻塞主响应、不 5xx；原规则/埋点用例保持 |
| `recommend.RecommendExplainCacheTtlContractTest`（真实 Redis，TTL=1s） | 1 | 命中 → TTL 过期重新 miss → 异步再生成 → 再次命中 |

### 3.2 ai-service

```text
cd ai-service
.\mvnw.cmd clean verify
[INFO] Tests run: 319, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

基线 316 → **319（+3）**：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `recommend.RecommendResilienceSlowCallTest`（新增） | 2 | 慢而成功（150ms > 阈值 100ms）2 次后 CB OPEN，OPEN 后 200 兜底且 ChatModel 调用次数不再增加；低于阈值保持 CLOSED 且慢调用计数 0 |
| `recommend.RecommendRerankApiContractTest`（+1） | 8 | 新增配置断言：`dashscope-rerank` 慢调用 1200ms/50%、`dashscope-chat` 仍 15s（独立实例） |

### 3.3 E2E（真实构建 + 真实启动 + 真实 HTTP，端口 18080/18081，8080/8081 未触碰）

```text
. .\scripts\mvn-env.ps1
.\scripts\e2e-m3.ps1 -AiPort 18081 -ReportPath "$env:TEMP\m3-fix\e2e.md"
完成：用例 8/8 PASS，业务构建=True（Tests run: 558, Failures: 0, Errors: 0, Skipped: 0），
      ai-service 构建=True（Tests run: 319, Failures: 0, Errors: 0, Skipped: 0）；8080 全程未触碰，18080/18081 已释放。
```

- 报告：`%TEMP%\m3-fix\e2e.md`；日志目录 `%TEMP%\m3-e2e\`（build-*/ai-service-*/business-*）。
- **E2E-C（解释异步缓存，本轮语义）**：首次 `GET scene=COURSE_DETAIL&courseId=1&limit=5`
  HTTP 200、客户端 **31ms**、`explainAvailable=false`/`fallback=false`、items=5；
  后台重排 **2036ms** 完成并写缓存；第二次同参数请求（轮询 2 次）HTTP 200、客户端 **24ms**、
  `explainAvailable=true`、`explainText` 非空（“按规则分从高到低排序，优先推荐热门课程中得分更高的…”)。
  业务日志同 traceId 可见 `recommend rerank applied costMs=2047` → `recommend explain async cached written=true costMs=2048`；
  ai-service 同 traceId `recommend rerank completed latencyMs=2036`。
- **E2E-G（AI 停机）**：停 ai-service 后推荐 HTTP 200、items=5、非 5xx、`explainAvailable=true`
  （命中既有解释缓存）、`fallback=false`；`GET /api/v1/courses` 200；重启 10s 后恢复。说明 AI 停机只影响解释生成，
  不阻塞主响应/不空推荐（fallback 语义按新契约收窄）。
- 其余 A/B/D/E/F/H 均 PASS（冷启动、行为场景、埋点幂等、质量台、FAQ 闭环、权限）。

### 3.4 关键行为证据摘录

| 断言 | 证据 |
| --- | --- |
| 首次推荐不等待 LLM | `RecommendApiContractTest.asyncExplainCacheAppliedOnSecondRequest`（mock 慢 300ms，主响应 <1000ms）；E2E-C 首次 31ms |
| 第二次缓存命中 | `RecommendApiContractTest`（`explainAvailable=true`/`explainText` 非空/ranking 已应用）；E2E-C 24ms |
| 缓存 key 隔离/TTL | `RecommendExplainCacheTest`（userId/scene/courseId/items 变化 → key 不同）；`RecommendExplainCacheTtlContractTest`（1s TTL 过期后重新 miss→再命中） |
| Redis 故障 fail-open | `RecommendExplainCacheTest.getFailsOpen/put…FailsOpen/submitLock`；主响应仍规则结果（`RecommendServiceImplTest`） |
| 慢调用开闸 | `RecommendRerankerTest.rerank_slowSuccessfulCallsOpenCircuit`（2 次 150ms 慢成功 → OPEN，第三次 `verify(..., times(2))` 不再调用） |
| 超时计入 CB | `RecommendRerankerTest.rerank_timeoutFallsBackAndCountsCircuitFailure`（`getNumberOfFailedCalls()==1`）；`rerank_timeoutsOpenCircuitAndSkipAi`（2 次超时 → OPEN，不再调用） |
| ai-service 慢调用开闸 | `RecommendResilienceSlowCallTest.slowSuccessfulCallsOpenCircuit`（OPEN 后 `callCount` 停在 2）；配置断言 1200ms/50% |
| CB OPEN 不调 AI | 业务 `recommend rerank skipped: circuit open`（`RecommendRerankerTest.rerank_circuitOpenFallsBack`）；ai-service `RecommendRerankApiContractTest.circuitOpenFallsBackWithoutModelCall`（callCount=0） |

---

## 4. 契约/文档（只增不删、无 breaking change）

- `Implements.md` → **v1.5.2**：§7 状态块 LLM 重排改为异步+缓存语义；§7.1 新增“解释异步缓存语义”说明；
  §11.2 补业务侧异步调用语义（有界线程池/SETNX 防抖/异步预算 3000ms/成功才写缓存）与熔断语义
  （慢调用 1200ms/50%、超时计入 CB、OPEN 跳过调用、ai-service `dashscope-rerank` 独立慢调用阈值）；§18 CHANGELOG v1.5.2。
- `docs/openapi/v1.yaml` → **v1.5.2**：仅版本与描述更新（推荐路径/请求/响应字段、枚举、错误码均不变；
  `explainAvailable`/`fallback` 语义说明同步）。
- `scripts/e2e-m3.ps1`：用例 C 改为“首次不等待 + 二次缓存命中/降级”两步断言；用例 G 去掉 `fallback=true` 断言
  （解释异步缓存语义下 AI 停机只影响 explainAvailable），报告/R-1 风险措辞同步。
- **未触碰**：`frontend/**`、M3 Spec/Plan/决策文档、M1/M2 文档、order/学习模块、用户未提交 PRD/resume；不 git commit。

---

## 5. 残余风险（G7 知悉）

1. **异步在途调用无法被 JDK `CompletableFuture.cancel` 中断**（MAJ-02 原始问题的一半）：现已移出主响应链路，
   超时计入 CB、CB OPEN 后不再发起调用，且在途请求最终受内部 AI 客户端 read timeout（25s）约束；
   高并发下最多占用有界线程池/虚拟线程 + 连接，不会回压推荐主响应。
2. **首次请求仍拿不到解释**（explainAvailable=false）——这是异步语义的固有取舍；若需首次即有解释
   需改回同步（与 REC-03“不阻塞”冲突），本轮按审查建议选择异步缓存方案。
3. **缓存 key 含候选集合摘要**：items 变化（下架/换页/排序变化）自然 miss，属预期；
   缓存写失败/Redis 不可用时解释可用率下降，主响应不受影响。
4. **慢调用阈值 1200ms 为固定默认**：与真实 qwen-plus 重排 ≈1.5–2.0s 匹配；若后续换更快模型，
   可下调阈值（配置项已开放）；CB open 30s 在模型持续慢时解释可用率下降，属保护性降级。
5. 真实环境解释首次可用时间取决于 DashScope 延迟（本轮 E2E 实测 2036ms，异步预算 3000ms 内）。
6. ai-service 侧在途 DashScope 调用同样不可中断，但 CB + 独立实例隔离，不影响答疑。

---

## 6. 红线自查

| 红线/纪律 | 落点 |
| --- | --- |
| RED-01 | 未引入新组件/MQ/网关；Redis 缓存复用既有 `StringRedisTemplate` |
| RED-02/03 | ai-service 无业务库连接；重排候选仍由业务传入 |
| RED-04 | 未触碰 order/学习模块 |
| RED-05 | 全量测试实跑：业务 558、ai-service 319、E2E 8/8；无 skip/H2 |
| RED-06 | 无新增密钥；配置全部 `${ENV:}` 占位 |
| RED-07 | 异步任务无 `synchronized` 包裹远程调用（线程池/虚拟线程 + CompletableFuture） |
| AGENTS §5.1 | 推荐读路径无事务；AI 调用全部在事务外（异步线程） |
| AGENTS §6.3 | LLM 只做重排解释、不进入召回主链路、不阻塞主响应；失败只丢解释 |

---

## 7. G5 r2：慢调用阈值校准（业务 3000ms / rerank 4000ms）

> 触发：`docs/reviews/M3-review-r2.md` **NEW-MAJ-01**（major：配置矛盾/功能有效性，不构成契约违反）。
> 状态：**已修复并重跑验证**（2026-12-04，未 git commit）。**本节取代 §2.2 / §3 / §5.4 中的 1200ms 历史描述。**

### 7.1 原因（NEW-MAJ-01）

- 旧配置：业务 CB `aiServiceRecommend` `slow-call-duration-ms=1200`（`campuslearn-core/.../application.yml`），
  ai-service `dashscope-rerank` `slow-call-duration-threshold=1200ms`（`ai-service/.../application.yml`）。
- 真实重排延迟：G5 修复轮 E2E 实测业务 `costMs=1977/2248/2047`、ai-service `latencyMs=2036`（r1 E2E 1485ms），
  **均大于 1200ms 阈值**；而 minCalls=10 / 窗口 20 / 慢调用率 50%：正常流量下 ≥10 次“慢而成功”后慢调用率 100%
  → 业务 CB **OPEN**，ai-service `dashscope-rerank` 同样在 10 次后 OPEN。
- 后果（review 结论，Resilience4j 2.2.0 HALF_OPEN 语义）：HALF_OPEN 以 permitted=3 重建 metrics（minCalls=min(10,3)=3），
  3 次慢调用后立即回 OPEN → 稳态每 30s 最多放行 3 次重排；解释缓存长期“冷”，真实用户基本拿不到 `explainAvailable=true`。
- 本质：MAJ-02 引入的“慢而成功也开闸”保护动作，被低于真实延迟的阈值配置反向触发，**冻结了 MAJ-01 的解释缓存**。

### 7.2 新值与改动（仅配置/Properties + 对应测试）

| 端 | 配置项 | 旧值 | 新值 | 依据 |
| --- | --- | --- | --- | --- |
| 业务 CB `aiServiceRecommend` | `app.ai.recommend.circuit-breaker.slow-call-duration-ms`（`AI_RECOMMEND_CB_SLOW_CALL_MS` 可覆盖） | 1200ms | **3000ms** | 与异步预算 3000ms 对齐、高于实测真实重排 1852–2248ms；超时仍在 3000ms 预算处计 CB 失败，慢调用只兜 >3s 的异常慢响应 |
| ai-service `dashscope-rerank` | `resilience4j.circuitbreaker.instances.dashscope-rerank.slow-call-duration-threshold`（`AI_RERANK_CB_SLOW_CALL_MS` 可覆盖） | 1200ms | **4000ms** | 高于实测真实重排 P95，正常 ~2s rerank 不再被判慢调用；仍远低于答疑 `dashscope-chat` 15s |

- **不变**：业务 failureRate 50%/窗口 20/minCalls 10/open 30s/慢调用占比 50%，ai-service rerank 同口径；
  答疑 `dashscope-chat` 慢调用 15s 不动；异步预算 3000ms、缓存 TTL 300s、防抖 10s 不动。
- 文件：`campuslearn-core/src/main/java/com/campuslearn/ai/config/RecommendRerankProperties.java`（`DEFAULT_SLOW_CALL_DURATION_MS` 1_200→3_000）、
  `RecommendRerankConfig.java`、`campuslearn-core/src/main/resources/application.yml`、`ai-service/src/main/resources/application.yml`；
  对应测试 `RecommendRerankConfigTest`、`RecommendRerankApiContractTest`、`RecommendResilienceSlowCallTest`。
- **边界说明**：`RecommendReranker.java` 类注释仍有历史 1200ms 描述（本轮边界仅允许改 2 个 main 配置/Properties，
  运行期语义以配置为准；建议下轮同步注释）。

### 7.3 测试计数（实际运行回显）

```text
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 558, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS

cd ai-service
.\mvnw.cmd clean verify
[INFO] Tests run: 319, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

业务 558 / ai-service 319：**与修复前基线一致（未新增测试方法，更新现有断言，无回归）**。

- `RecommendRerankConfigTest`：默认值/越界收敛断言 1_200→**3_000**；装配断言 `slowCallDurationThreshold=3000ms`，
  并新增校准断言 `> 2248ms`（实测真实重排最大值）且 `= asyncBudgetMs`（3000ms）。
- `RecommendRerankApiContractTest`：`dashscope-rerank` 慢调用阈值 1200→**4000ms**，新增校准断言 `> 2248ms`
  （真实 ~2s rerank 不再判慢调用）；`dashscope-chat` 仍 15s（独立实例）。
- `RecommendResilienceSlowCallTest`：说明更新（生产 4000ms 高于真实延迟；慢调用开闸语义仍用 100ms 阈值独立验证）。

### 7.4 E2E 结果（真实构建 + 真实启动 + 真实 HTTP；端口 18081/18080，8080/8081 未触碰）

```text
. .\scripts\mvn-env.ps1
.\scripts\e2e-m3.ps1 -AiPort 18081 -BizPort 18080 -ReportPath "docs\evidence\M3-e2e.md" -FailOnCaseFailure
完成：用例 8/8 PASS，业务构建=True（Tests run: 558，Failures: 0，Errors: 0，Skipped: 0），
     ai-service 构建=True（Tests run: 319，Failures: 0，Errors: 0，Skipped: 0）；
     8080 全程未触碰，18080/18081 已释放（exit code 0）
```

- 报告：`docs/evidence/M3-e2e.md`（已刷新，执行时间 2026-12-04 22:49:24 → 22:53:26，总耗时 242s；HEAD `32da501`，未 commit）。
- **新阈值运行期已生效**（业务启动日志）：
  `推荐重排熔断器装配完成 name=aiServiceRecommend failureRate=50.0% window=20 minCalls=10 slowCall=3000ms/50.0% openState=30s asyncBudgetMs=3000 cacheTtl=300s`。
- **E2E-C（解释异步缓存）**：首次 `GET /api/v1/recommendations?scene=COURSE_DETAIL&courseId=1&limit=5` HTTP **200**、
  客户端 **123ms**（<1s）、`explainAvailable=false`/`fallback=false`、items=5；后台重排 **1829ms** 完成并写缓存
  （ai-service `latencyMs=1829`；业务 `costMs=1856 circuitState=CLOSED`）；
  二次同参数请求（轮询 2 次）HTTP **200**、客户端 **33ms**、`explainAvailable=true`、`explainText` 非空，
  结论 **cache_hit**，全程非 5xx。
  → 真实 1829ms rerank 低于新的业务 3000ms / rerank 4000ms 阈值，**未被判慢调用、CB 保持 CLOSED**
  （旧 1200ms 阈值下该延迟必计慢调用，10 次后即 OPEN）。
- **E2E-G（AI 停机）**：停 ai-service 后推荐 HTTP 200、items=5（规则结果）、`explainAvailable=true`（命中既有解释缓存）、
  `fallback=false`；`GET /api/v1/courses` 200；重启后恢复可用。
- 其余 A/B/D/E/F/H 均 PASS；报告已更新为“首次快速 `explainAvailable=false`、二次命中缓存/降级允许”的异步解释新语义。

### 7.5 结论

- **NEW-MAJ-01 关闭（已修复）**：慢调用阈值按“真实延迟 P95 之上、用户可接受预算”校准（业务 3000ms = 异步预算；
  rerank 4000ms > 实测 2248ms），双端 CB 不再因正常延迟稳态 OPEN；解释缓存可正常填充与命中，
  `explainAvailable=true` 在二次请求可得（E2E-C 实测 cache_hit）。
- 残余（G7 知悉）：① 阈值仍为固定默认（可环境变量覆盖，换模型需同步校准）；② 首次请求无解释的异步语义不变；
  ③ 本轮新增校准断言锁定配置，但未做“≥10 次真实延迟调用不 OPEN”的压测演练，建议 G7 登记为后续演练项。
- 红线：无 skip/H2（RED-05 未触碰）；未改契约/Spec/Plan/前端/其他模块/用户未提交文件；未 git commit。
