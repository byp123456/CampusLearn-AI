# M3 T3.7/T3.8 自测证据：AI 质量台后端（ai-service §11.9 + 业务 admin §9.1/§9.2 代理 + 契约）

> 状态：**自测通过，待 G4 独立验证 / G5 审查**（2026-12-04；**未 git commit**）
> 依据：`docs/spec/M3-recommend.md` v0.1（G1 已批准）§7.4/§8/§10、D-M3-06；`docs/plan/M3-tdd.md` T3.7/T3.8；`Implements.md` v1.5.1 §9.1/§9.2/§11.9.1/§11.9.2/§12.2/§15/§14；M2 数据表 `low_confidence_queries`（ai-service PG V1）与 `AiChatMetrics`/Resilience4j 现状。
> 说明：前端质量台/FAQ 页面（T3.9/T3.10）不在本证据范围；「加入 FAQ」不新增接口，由前端用 M2 `POST /api/v1/admin/ai/faq` 组合完成（D-M3-06）。

---

## 1. 交付范围与写作用域

| 作用域 | 实际写入 |
| --- | --- |
| ai-service 内部质量台 | 新建 `ai-service/src/main/java/com/campuslearn/ai/quality/**`：`api/QualityController`、`api/dto/LowConfidenceQueryItem|LowConfidenceQueryPageResponse|QualityMetricsResponse`、`QualityQueryService`、`LowConfidenceQualityRepository`、`LowConfidenceQueryFilter|LowConfidenceQueryRow`、`QualityTimeRange` |
| ai-service 指标增强（最小） | `chat/AiChatMetrics`：新增 `ai_chat_total`、`ai_chat_dashscope_failure_total` 计数器 + latency timer 发布 P95 分位；`chat/ChatService`：进入 `chat()` +1、ChatModel 失败 +1 打点 |
| 业务 AI 适配层 | `ai/client/InternalAiClient(+Impl)` 新增 `lowConfidenceQueries`/`qualityMetrics`；新增 `ai/dto/LowConfidenceQueryCommand|LowConfidenceQueryPageResult|QualityMetricsCommand|QualityMetricsResult`、`ai/vo/LowConfidenceQueryVO|QualityMetricsVO` |
| 业务公网质量台 | 新建 `ai/controller/AiQualityAdminController`、`ai/service/AiQualityAdminService(+Impl)`（`GET /api/v1/admin/ai/quality/low-confidence`、`GET /api/v1/admin/ai/quality/metrics`，OPERATOR/ADMIN） |
| 契约 | `Implements.md` → **v1.5.1**（§9.1/§9.2 实现状态 + 诚实口径表 + note、§11.9 实现状态/数据源、§12.2 指标追加、§16 用例、§18 CHANGELOG）；`docs/openapi/v1.yaml` → **v1.5.1**（新增 2 条公网路径；内部 `/internal/v1/quality/**` 不进入） |
| 测试 | `ai-service/src/test/java/com/campuslearn/ai/quality/**`（6 类 40 例）；`campuslearn-core/src/test/java/com/campuslearn/ai/client/QualityClientTest`、`ai/service/AiQualityAdminServiceImplTest`、`contract/AiQualityAdminApiContractTest`（3 类 19 例） |
| 证据 | 本文件 |

**未触碰**：`frontend/**`（并行任务 T3.9/T3.10 的改动非本 Agent）、M3 Spec/Plan/决策、M2 证据/审查、`order`/学习链路、用户未提交文件（`CampusLearn_AI_PRD.md`、`docs/resume/...`）、根 `pom.xml`。**未 git commit。**

---

## 2. 功能实现要点

### 2.1 ai-service 内部 §11.9.1 `GET /internal/v1/quality/low-confidence`

1. 内部签名强制（`/internal/v1/**` 过滤器，§2）：未签名 → `401/2010`；GET 无 body，响应 traceId 与 `X-Trace-Id` 一致。
2. 参数：`page` 默认 1（<1 → `1001`）、`pageSize` 1–100 默认 10（越界 → `1001`）、深翻页 `page*pageSize>10000` → `1002`（§1.5）；`courseId>0`；`fallbackType` ∈ §6.1 枚举（大小写不敏感归一，非法 → `1001`）；`from`/`to` 为 **ISO-8601 带时区偏移**（§1.9），换算 Asia/Shanghai 后按 `created_at` 闭区间过滤，`from>to` → `1001`。
3. SQL：`low_confidence_queries` 动态 WHERE（固定片段 + PreparedStatement 绑定），`ORDER BY id DESC LIMIT ? OFFSET ?`；count 与 page 同过滤条件；`queryPreview` 只返回脱敏/截断值、`queryHash` 为 sha256（不含明文）。
4. 响应 `data` 按 §11.9.1：`records[]`（id/traceId/userId/courseId/queryHash/queryPreview/topSimilarity/fallbackType/createdAt）+ `page/pageSize/total/totalPages`；`topSimilarity` 保留 4 位小数、`createdAt` ISO-8601 +08:00。

### 2.2 ai-service 内部 §11.9.2 `GET /internal/v1/quality/metrics`

- `from`/`to` **必填**（缺失/非法/倒置 → `1001`）；`granularity` ∈ {hour,day} 默认 day（非法 → `1001`；**P0 仅契约兼容，不分组**）。
- 字段与 §9.2 同名同义：`chatTotal`、`fallbackCount`、`noCitationCount`、`dashscopeFailureCount`、`circuitOpenCount`、`p95LatencyMs`；追加 `note`（只加不删，前端 tooltip 直接展示）。
- 数据源（P0 诚实口径，不伪造 BI）：见 §5 口径表。

### 2.3 业务公网 §9.1/§9.2（代理 + 鉴权）

- `AiQualityAdminController`：类级 `@PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")`；未登录 `401/2001`、角色不足 `403/2002`；Controller 只路由，Service 做参数守门/转发/VO 组装。
- 参数守门：`PageGuard`（§1.5，非法 → `1002`）、`courseId>0`、`fallbackType` 枚举、`from`/`to` ISO-8601 带偏移（指标必填）、`granularity` hour/day（默认 day）；非法 → `400/1001`。
- 转发：`InternalAiClient.lowConfidenceQueries/qualityMetrics`（GET，四件套内部签名头 + X-Trace-Id，query 按编码后 key 排序参与签名；可选参数缺省不发送）。
- 错误映射：沿用 `AiForwardErrors`（内部 3001→404/3001、1001→400/1001、1002→400/1002、5001→422/5001、7003→503/7003，网络不可达/签名失败/其他→503/7002；非 AI 编程异常原样抛 500）。
- **不新增「加入 FAQ」接口**：前端用 M2 §9.3 `POST /api/v1/admin/ai/faq` 组合（预填 question + 人工 answer）。
- 不做 `courseId` 存在性校验：过滤维度不存在时返回空列表（§9.1 未定义 3001；区别于 FAQ 管理）。

### 2.4 契约

- `Implements.md` **v1.5.1**：§9.1/§9.2 标注已实现并补响应字段/约束/错误码；§9.2 新增 P0 诚实口径表与 `note`；§11.9 标注 M3 实现状态、数据源与 ISO/深翻页约束；§12.2 追加 `ai_chat_total`、`ai_chat_dashscope_failure_total` 与 `ai_chat_latency_seconds` P95 分位说明；§16 补 M3 质量台契约用例；§18 新增 v1.5.1 CHANGELOG。**只增不删、未新增错误码、公网既有字段/枚举不变**。
- `docs/openapi/v1.yaml` **v1.5.1**：新增 `GET /api/v1/admin/ai/quality/low-confidence`、`GET /api/v1/admin/ai/quality/metrics`；`OpenApiConsistencyTest` 双向一致（见 §7.4）。内部 `/internal/v1/quality/**` 不写入 OpenAPI。

---

## 3. 接口回显（MockMvc 实测响应，真实输出）

### 3.1 内部 §11.9.1（ai-service，签名 GET `page=1&pageSize=2`）

```json
{"code":0,"message":"OK","data":{"records":[
  {"id":3872,"traceId":"trace-quality-3","userId":10003,"courseId":20001,
   "queryHash":"0000000000000000000000000000000000000000000000000000000000000003",
   "queryPreview":"脱敏问题预览-3","topSimilarity":0.3000,"fallbackType":"FAQ",
   "createdAt":"2026-12-04T20:58:18.91+08:00"},
  {"id":3871,"traceId":"trace-quality-2","userId":10002,"courseId":20001,
   "queryHash":"0000000000000000000000000000000000000000000000000000000000000002",
   "queryPreview":"脱敏问题预览-2","topSimilarity":0.2000,"fallbackType":"NONE",
   "createdAt":"2026-12-04T20:57:18.91+08:00"}],
  "page":1,"pageSize":2,"total":3,"totalPages":2},"traceId":"trace-quality-contract"}
```

### 3.2 内部 §11.9.2（ai-service，签名 GET，含计数器 +N / 熔断 OPEN / 20×100ms 时延后）

```json
{"code":0,"message":"OK","data":{"chatTotal":4,"fallbackCount":2,"noCitationCount":0,
"dashscopeFailureCount":3,"circuitOpenCount":1,"p95LatencyMs":96,
"note":"P0 诚实口径（M3 Spec §8 / D-M3-06）：fallbackCount=low_confidence_queries 区间计数（仅低置信/检索失败兜底落库的 query，非全部兜底场景）；chatTotal=ai_chat_total 计数器（自进程启动累计，含参数校验失败，非区间）；noCitationCount 恒为 0（M2 已强制无引用→兜底，不落无引用回答）；dashscopeFailureCount=答疑 ChatModel 调用失败计数（异常/超时/熔断短路；自启动累计，embedding 检索失败不计入）；circuitOpenCount=当前 OPEN 状态熔断器数量（采样快照，非区间累计；含 dashscope-chat/dashscope-embedding/dashscope-rerank）；p95LatencyMs=ai_chat_latency_seconds 客户端 P95（自启动累计，非严格区间分位；不可得为 0）；granularity=hour 仅契约兼容，P0 返回单一汇总、不按时间分桶。"},
"traceId":"trace-quality-contract-metrics"}
```

> `p95LatencyMs=96` 是 Micrometer 客户端分位（指数直方图桶边界）对 20×100ms 的近似值，契约/文档已注明近似口径。

### 3.3 业务公网 §9.1（OPERATOR，`page=2&pageSize=5` + 筛选，内部客户端 Mock）

```json
{"code":0,"message":"OK","data":{"records":[
  {"id":42,"traceId":"trace-q-1","userId":10001,"courseId":20001,
   "queryHash":"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
   "queryPreview":"脱敏预览","topSimilarity":0.1234,"fallbackType":"FAQ",
   "createdAt":"2026-12-04T10:00:00+08:00"}],
  "page":2,"pageSize":5,"total":11,"totalPages":3},"traceId":"53ef490975f74e0b"}
```

### 3.4 业务公网 §9.2（OPERATOR，`granularity=hour`，note 口径原样透传）

```json
{"code":0,"message":"OK","data":{"chatTotal":100,"fallbackCount":7,"noCitationCount":0,
"dashscopeFailureCount":3,"circuitOpenCount":1,"p95LatencyMs":120,
"note":"fallbackCount=low_confidence_queries 区间计数；chatTotal 自进程启动累计"},
"traceId":"823eeb5f78754034"}
```

---

## 4. EXPLAIN（真实 PG test 库；`EXPLAIN (ANALYZE, BUFFERS)`，归档自 Surefire system-out）

### 4.1 低置信列表分页（`created_at` 区间 + `course_id` + `fallback_type` + `ORDER BY id DESC LIMIT/OFFSET`）

```sql
SELECT id, trace_id, user_id, course_id, query_hash, query_preview,
       top_similarity, fallback_type, created_at
  FROM low_confidence_queries
 WHERE 1 = 1
   AND created_at >= ? AND created_at <= ?
   AND course_id = ? AND fallback_type = ?
 ORDER BY id DESC
 LIMIT ? OFFSET ?
```

```text
Limit  (cost=0.27..4.68 rows=10 width=138) (actual time=0.004..0.009 rows=10.00 loops=1)
  Buffers: shared hit=4
  ->  Index Scan Backward using low_confidence_queries_pkey on low_confidence_queries  (cost=0.27..59.27 rows=134 width=138) (actual time=0.003..0.007 rows=10.00 loops=1)
        Filter: ((created_at >= '2026-11-27 20:59:19.070559'::timestamp without time zone) AND (created_at <= '2026-12-05 20:59:19.070559'::timestamp without time zone) AND (course_id = '20001'::bigint) AND ((fallback_type)::text = 'FAQ'::text))
        Rows Removed by Filter: 17
        Index Searches: 1
Planning Time: 0.163 ms
Execution Time: 0.019 ms
```

结论：命中**主键反向索引扫描**（`ORDER BY id DESC` 稳定排序，无额外 Sort），过滤下推、无 Seq Scan；`test 库 400 行 + ANALYZE + enable_seqscan=off` 下执行时间 <1ms（《AGENTS §5.2 新增查询必须附 EXPLAIN》）。

### 4.2 指标 `fallbackCount` 区间计数（`created_at` 区间 COUNT）

```sql
SELECT COUNT(*) FROM low_confidence_queries
 WHERE 1 = 1 AND created_at >= ? AND created_at <= ?
```

```text
Aggregate  (cost=70.37..70.38 rows=1 width=8) (actual time=0.082..0.082 rows=1.00 loops=1)
  Buffers: shared hit=23
  ->  Bitmap Heap Scan on low_confidence_queries  (cost=44.37..69.37 rows=400 width=0) (actual time=0.044..0.067 rows=400.00 loops=1)
        Recheck Cond: ((created_at >= '2026-11-27 20:59:19.083077'::timestamp without time zone) AND (created_at <= '2026-12-05 20:59:19.083077'::timestamp without time zone))
        ->  Bitmap Index Scan on idx_low_confidence_queries_created_at  (cost=0.00..44.27 rows=400 width=0) (actual time=0.024..0.025 rows=808.00 loops=1)
              Index Cond: ((created_at >= '2026-11-27 20:59:19.083077'::timestamp without time zone) AND (created_at <= '2026-12-05 20:59:19.083077'::timestamp without time zone))
Planning Time: 0.119 ms
Execution Time: 0.097 ms
```

结论：命中 M2 V1 既有索引 `idx_low_confidence_queries_created_at`（Bitmap Index Scan），无 Seq Scan；**未新增数据表/索引**（复用 M2 V1）。

---

## 5. 指标口径说明（与 Implements.md v1.5.1 §9.2/§11.9.2 一致，响应用 `note` 回传）

| 字段 | 数据源 | 口径/限制（诚实声明） |
| --- | --- | --- |
| `fallbackCount` | `low_confidence_queries` 区间 COUNT | 仅低置信/检索失败兜底落库的 query，非全部兜底场景 |
| `chatTotal` | Micrometer `ai_chat_total`（v1.5.1 新增） | **自进程启动累计**（含参数校验失败），非历史区间；重启清零 |
| `noCitationCount` | 恒 0 | M2 已强制「无引用→兜底」，不存在未引用回答被记录 |
| `dashscopeFailureCount` | Micrometer `ai_chat_dashscope_failure_total`（v1.5.1 新增） | 答疑 ChatModel 调用失败（异常/超时/熔断短路）；自启动累计；**embedding 检索失败、推荐 rerank 失败不计入** |
| `circuitOpenCount` | Resilience4j `CircuitBreakerRegistry` 状态采样 | **当前** OPEN 熔断器数量（dashscope-chat/embedding/rerank），非区间累计/非打开次数 |
| `p95LatencyMs` | Micrometer `ai_chat_latency_seconds` 客户端 0.95 分位 | 自启动累计、指数直方图**近似**（实测 100ms→96ms），非严格区间分位；不可得返回 0（本版已发布分位，可得） |
| `note` | 服务端口径文案 | 只加不删；前端质量台 tooltip 展示；`granularity` 仅契约兼容、P0 返回单一汇总 |

`ChatService` 打点位置：`chat()` 入口 `recordChat()`（含参数校验失败，先计数后校验）；ChatModel 异常/超时/熔断短路 catch 块 `recordDashscopeFailure()`；`finally` 统一 `recordLatency()`（M2 既有）。

---

## 6. 测试计数与验证命令（实际运行回显）

### 6.1 基线（改动前，2026-12-04）

```text
业务:    campuslearn-core test → Tests run: 523, Failures: 0, Errors: 0, Skipped: 0
ai-service: clean verify      → Tests run: 276, Failures: 0, Errors: 0, Skipped: 0
```

### 6.2 ai-service 全量构建（改动后）

```text
cd ai-service
.\mvnw.cmd clean verify
[INFO] Tests run: 316, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

基线 **276 → 316（+40）**，按类：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `quality.QualityQueryServiceTest` | 21 | 默认分页/行映射/ISO 换算/筛选参数/非法 1001/深翻页 1002/指标数据源与 note/指标参数校验/开放区间 |
| `quality.QualityApiContractTest` | 8 | 真实签名+Redis nonce+PG：分页 DESC/字段/4 位小数、from·to·courseId·fallbackType 过滤、1001/1002、2010、指标字段+增量+熔断采样+p95+note |
| `quality.LowConfidenceQualityRepositoryTest` | 4 | 动态 WHERE 仅固定片段、参数绑定顺序、COUNT 口径 |
| `quality.QualityChatMetricsTest` | 3 | 新计数器注册/累计、timer P95 客户端分位发布 |
| `quality.QualityChatServiceMetricsTest` | 2 | `ChatService` 打点：chatTotal 每次进入 +1（含参数校验失败）；dashscopeFailure 仅模型失败 +1 |
| `quality.QualityExplainTest` | 2 | 列表/区间计数 EXPLAIN 命中索引、无 Seq Scan（计划见 §4） |

### 6.3 业务全量测试（改动后）

```text
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 542, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

基线 **523 → 542（+19）**，按类：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `ai.client.QualityClientTest` | 4 | GET 路径/排序编码 query/四件套签名头/解析 records·分页/可选参数缺省/6 指标+note/内部 7003 映射 |
| `ai.service.AiQualityAdminServiceImplTest` | 7 | 转发命令字段/分页字段兜底/VO 映射/PageGuard 1002/参数 1001/内部 1001·3001·7002·7003 映射/非 AI 异常原样抛/指标 granularity 缺省 |
| `contract.AiQualityAdminApiContractTest` | 8 | 真实安全链：列表 200+转发、默认分页、参数错误 1001/1002、指标 200+note、granularity 缺省、TEACHER 403/2002、匿名 401/2001、内部不可用 503/7002·7003 |

### 6.4 契约/架构守门（业务全量内包含）

- `OpenApiConsistencyTest`：`docs/openapi/v1.yaml` v1.5.1 的 2 条质量台路径与 Controller 映射**双向一致**（未文档化=空、悬空声明=空）。
- `ArchitectureTest`（11 例）通过：Controller 不依赖 Mapper/Entity；新增类均在 `ai/**` 边界内（AI 适配层），未跨模块直连 Mapper。
- `ApplicationContextTest` 正常装配（`InternalAiClient` 新方法不影响 Bean 装配）。

### 6.5 单独复核命令

```text
.\mvnw.cmd -pl campuslearn-core test "-Dtest=QualityClientTest,AiQualityAdminServiceImplTest,AiQualityAdminApiContractTest"
[INFO] Tests run: 19, Failures: 0, Errors: 0, Skipped: 0

cd ai-service; .\mvnw.cmd test "-Dtest=QualityQueryServiceTest,QualityChatMetricsTest,LowConfidenceQualityRepositoryTest,QualityApiContractTest,QualityExplainTest,QualityChatServiceMetricsTest"
[INFO] Tests run: 40, Failures: 0, Errors: 0, Skipped: 0
```

测试纪律：集成测试使用**真实 PG test 库 + 真实 Redis db1（nonce/缓存）+ 签名 MockMvc + Fake ChatModel/EmbeddingModel**，无 H2、无 `-DskipTests`、无外网（RED-05）。

---

## 7. 错误/降级路径证据（测试覆盖）

| 场景 | 证据 |
| --- | --- |
| 内部参数非法（page/pageSize/courseId/fallbackType/from/to/from>to） | `QualityApiContractTest.listInvalidParametersReturn1001` → 400/1001 |
| 内部深翻页 | `listDeepPaginationReturns1002` → 400/1002 |
| 内部未签名 | `unsignedRequestReturns2010` / `metricsUnsignedRequestReturns2010` → 401/2010 |
| 公网角色/鉴权 | `qualityEndpointsRequireOperatorOrAdmin` → TEACHER 403/2002、匿名 401/2001 |
| 公网参数非法 | `listRejectsInvalidParameters`/`metricsRejectsInvalidParameters` → 400/1001（分页 1002） |
| ai-service 不可达 | `mapsInternalFailures` → 503/7002（不泄露内部细节） |
| 依赖超时 | `mapsInternalFailures` → 503/7003 |
| 内部业务错误映射 | `AiQualityAdminServiceImplTest.listMapsInternalErrors`/`metricsMapsInternalErrors`（1001/3001/7002/7003；非 AI 异常原样抛 500） |
| 指标口径稳定性 | 计数器先 +N 再查（+4/+3）、`fallbackCount` 区间计数=2、`circuitOpenCount` 熔断 OPEN 采样≥1、p95 可读（≈96ms），测试内断言精确值/区间 |

---

## 8. 红线与编码纪律自查

| 红线/纪律 | 落点 |
| --- | --- |
| RED-01 | 未引入 Nacos/Gateway/Feign/Sentinel/Seata/MQ/ES；质量台仅本地只读查询 + 内部 HTTP |
| RED-02/03 | ai-service 只查询自身 PG（`low_confidence_queries`，M2 V1 表），不连业务 MySQL |
| RED-04 | 未触碰 order 唯一索引/幂等/支付链路 |
| RED-05 | 全量实跑：业务 542、ai-service 316，无 skip、无 H2 |
| RED-06 | 未新增任何密钥/凭据；内部签名沿用既有环境变量 |
| RED-07 | 无 `synchronized` 包裹阻塞调用；质量查询为短只读 JDBC，业务侧无事务内远程调用 |
| AGENTS §5.2 | 新增查询均有 LIMIT 上限/COUNT 聚合；EXPLAIN 见 §4；无循环 selectById |
| AGENTS §5.3 | 业务语义用 `BizException`；内部错误不直出公网；日志含 traceId，不打印 query 明文（只 queryHash/preview 落库） |
| AGENTS §5.5 | Controller 返回 VO/DTO；未用 `BeanUtils.copyProperties`；DTO 与内部客户端结果分离 |
| 事务纪律 | ai-service 质量查询 `@Transactional(readOnly=true)`；业务转发无 `@Transactional`（远程调用在事务外） |

---

## 9. 未决项 / 风险登记（不阻塞 T3.10 前端/E2E）

1. **`marked` 人工标记字段仍为 P1 未实现**：M2 `low_confidence_queries` 数据模型无该字段；§9.1 保持 P1 语义，前端质量台本版不展示「标记」；「加入 FAQ」用 M2 §9.3 组合完成。
2. **`circuitOpenCount` 语义**：契约 §9.2/§11.9.2 原列表述为「熔断打开次数」，M3 Spec §8 明确 P0 为「当前 CB 状态采样」。本实现按 Spec 取**当前 OPEN 数量（快照）**并在 §9.2/§11.9.2/`note` 注明；如后续需要「区间内打开次数」，需新增 Resilience4j 状态迁移计数器（只加不删）。
3. **`p95LatencyMs` 为近似值**：Micrometer 客户端分位基于指数直方图桶边界（实测 100ms→96ms）；自启动累计、非严格区间分位。前端必须展示 `note` 口径 tooltip，G7 书面接受「近似指标」。
4. **`dashscopeFailureCount` 范围**：仅统计答疑链路 ChatModel 失败；embedding 检索失败（有 `low_confidence_queries` RETRIEVAL_FAILED 兜底质量数据可旁证）与推荐 rerank 失败不计入。如需全量 DashScope 失败需要后续扩展。
5. **`chatTotal` 重启清零**：进程内 Micrometer 计数器口径；生产如需长期留存可接 Prometheus（PRD 4.1 可选），不在本任务扩展。
6. **内部质量接口 read 超时**：业务客户端沿用统一 `read-timeout-ms`（25s，与 FAQ 转发一致），未单独收敛为契约的 read 5s；GET 只读且数据量受 LIMIT/区间约束，实际耗时为毫秒级；登记为已知偏差，不阻塞。
7. **`courseId` 过滤无存在性校验**：不存在时返回空列表（§9.1 未定义 3001；不同于 FAQ 管理的课程校验），前端按空态展示。
8. **from/to 必须带时区偏移**（§1.9）：前端需传 `2026-12-04T00:00:00+08:00` 或 `Z`；`granularity` 暂不改变输出（P0 单汇总，note 已注明）。
9. **前端页面/权限路由**为 T3.10 范围：本任务未改 `frontend/**`（当前工作区 frontend 改动为并行任务），前端需按 `note` 展示口径、按 §9 字段渲染。
10. **`X-Trace-Id` 缺失不拒绝**：内部 GET 质量接口沿用既有 `TraceIdFilter` 行为（缺失/非法时归一化生成 16 位 hex 并回写响应头/响应体），未改为「缺失即 401」（与 M2 内部 GET 接口一致，业务客户端始终发送）；若后续要求严格「头必填」需统一调整过滤器（影响面大，登记在此）。

---

## 10. 结论

- T3.7/T3.8 **后端 + ai-service + 契约**交付完成：业务 **542 tests**（基线 523，+19）、ai-service **316 tests**（基线 276，+40）全绿；`OpenApiConsistencyTest` 双向一致（OpenAPI v1.5.1）；新增查询 EXPLAIN 命中索引且无 Seq Scan。
- 质量台 2 条公网路径与 2 条内部路径字段对齐 §9.1/§9.2/§11.9，指标为 **P0 诚实近似口径**（`note` + 文档 + 测试三方一致），无伪造 BI；OPERATOR/ADMIN 可用、STUDENT/TEACHER 403、内部签名强制。
- **可进入 T3.10（前端质量台/FAQ 页面）与 T3.11（E2E）**；发布前仍需 G4 独立验证与 G5 独立审查（写代码 Agent 不自审）。
