# self-M2-T2.5-T2.6 编码自证 — RAG 检索 + 答疑编排（ai-service）

> 任务：M2 **T2.5 RAG 检索**（`POST /internal/v1/rag/search`：embed → pgvector topK/efSearch + 课程/上架过滤）与 **T2.6 答疑编排**（`POST /internal/v1/chat`：检索 → prompt → 模型 → 引用校验 → confidence/fallback）。
> 依据：`docs/spec/M2-ai-chat.md` v0.2 §8.2/§8.3/§8.5/§10/§11、§3.1（T2.5/T2.6）；`docs/plan/M2-tdd.md` T2.5/T2.6；`Implements.md` v1.4 §6.1/§11.1/§11.6/§11.7.2/§11.8.1；`AGENTS.md` §3.2/§5/§6/§8。
> 执行：编码 Agent（2026-12-03，Windows PowerShell 7，DSH danger-full-access）；**未 git commit / 未 git add**。
> 环境：`. .\scripts\mvn-env.ps1`（JDK 21.0.12.1 + `.env.local` 20 键），PostgreSQL 18.7 + pgvector 0.8.7（`campuslearn_ai_test`，Flyway V1/V2/V3），Redis 3.2.100（db1），Fake EmbeddingModel + Fake ChatModel（测试**不调用外网**）。

---

## 1. 交付结论（TL;DR）

- 新增内部接口 **`POST /internal/v1/rag/search`**（§11.6 字段：chunks[chunkId/documentId/courseId/title/chunkNo/content/similarity]，similarity 4 位小数；内部签名过滤器自动生效）。
- 新增内部接口 **`POST /internal/v1/chat`**（§11.1 = §6.1 data：answer/citations/confidence/fallback/fallbackType/faqs/model/latencyMs/sessionId）。链路固定 **检索 → prompt → 模型 → 引用校验 → confidence/兜底**，禁止裸调模型；低置信/检索失败/模型异常/空答案/**无有效引用**均返回 **HTTP 200 + 兜底结构**（FAQ 课程级→全局，否则 NONE + 通用文案），不向前抛裸异常。
- **引用强制**：answer 必须包含至少一个来自本次检索 chunks 的 `[documentId#chunkNo]`；citations 按 answer 出现顺序去重；无有效引用 → 兜底（**不返回无引用 answer**，无引用率 0）。
- **置信度**：`confidence = round(top1 similarity, 2)`；阈值 `app.ai.rag.similarity-threshold=0.5` 可配，top1 **严格小于**阈值才兜底（=0.5 正常生成，边界有单测）。
- **V3 Flyway**：`rag_course_status(course_id BIGINT PK, on_shelf BOOLEAN NOT NULL DEFAULT TRUE, updated_at TIMESTAMP(3))`；检索用 LEFT JOIN + `COALESCE(s.on_shelf, TRUE)`，**默认无记录视为上架**；T2.11 写接口未实现。
- **ef_search**：`set_config('hnsw.ef_search', ?::text, true)`（= SET LOCAL）与检索 SQL 在**同一只读事务/连接**执行，请求值/配置缺省值均生效，事务结束自动恢复（测试断言 `current_setting`）。
- 测试：**161 tests，0 fail / 0 error / 0 skip，BUILD SUCCESS**（原 **90 tests 不回归**，新增 **71**：检索 31 + 答疑与 FAQ 39 + V3 迁移 1 + 既有配置锁定扩展 4 断言并入既有用例 + 新增测试类统计见 §9）。
- 未决项见 §13：T2.7 低置信缓存/落库、T2.8 熔断、T2.9 业务接口、T2.12 FAQ 管理**不在本轮**；真实 DashScope smoke 未执行（测试全部 Fake，禁外网）。

---

## 2. 交付文件清单（写作用域内：仅 `ai-service/**` + 本证据）

`git status --porcelain=v1 -uall -- ai-service`：**49 项 = 44 新增 + 5 修改**（`ai-service/target/**`、`logs/**` 被 `.gitignore` 忽略）。

修改（5）：

```
 M ai-service/src/main/java/com/campuslearn/ai/config/AiProperties.java          # +Fallback(faqLimit)/Model(temperature,maxTokens)
 M ai-service/src/main/resources/application.yml                               # +fallback.faq-limit/model.temperature/max-tokens
 M ai-service/src/test/java/com/campuslearn/ai/AiServiceApplicationTests.java  # 配置锁定扩展（温度/maxTokens/faqLimit）
 M ai-service/src/test/java/com/campuslearn/ai/rag/RagSchemaMigrationTest.java # +V3 迁移断言（13 tests）
 M ai-service/src/test/resources/application-test.yml                          # +阈值/温度/faq-limit 测试值
```

新增（44）分类：

| 分类 | 文件 |
| --- | --- |
| 迁移 | `db/migration/V3__rag_course_status.sql` |
| 检索领域 | `rag/retrieval/{RetrievedChunk,RetrievalQuery,RagSearchSql,RagSearchRepository,RagRetriever,Similarity}.java` |
| 检索 API | `rag/search/api/RagSearchController.java`、`rag/search/api/dto/{RagSearchRequest,RagSearchResponse,RagSearchChunk}.java`、`rag/search/RagSearchService.java` |
| 兜底 | `fallback/{FallbackType,FallbackTexts,FaqEntry,FaqQuerySql,FaqFallbackService}.java` |
| 答疑编排 | `chat/ChatService.java`、`chat/api/ChatController.java`、`chat/api/dto/{ChatRequest,ChatAnswerResponse,ChatCitation,ChatFaqItem}.java`、`chat/prompt/ChatPromptBuilder.java`、`chat/citation/CitationParser.java` |
| 测试基建 | `support/{TestChatModel,FakeChatTestConfig,RagTestBase,ChatTestBase,RagDataFixtures,SignedMockMvc}.java` |
| 测试 | `rag/retrieval/{RagRetrieverTest,RagSearchSqlTest,SimilarityTest,RagSearchExplainTest}.java`、`rag/search/{RagSearchServiceTest,RagSearchIntegrationTest,RagSearchApiContractTest}.java`、`chat/{ChatServiceTest,ChatOrchestrationIntegrationTest,ChatApiContractTest}.java`、`chat/prompt/ChatPromptBuilderTest.java`、`chat/citation/CitationParserTest.java`、`fallback/FaqFallbackIntegrationTest.java` |

- **未修改**：`campuslearn-core/**`、`Implements.md`、`docs/spec/M2-*`、`docs/openapi/v1.yaml`、`docs/plan/M2-tdd.md`；未 `git add/commit`。
- 说明：执行期间工作区出现其它并行任务产出（`docs/kb/**`、`docs/evidence/self-M2-T2.3.md` 等），**非本任务**；本任务只读未写。

---

## 3. TDD 过程（先失败测试 → 实现 → 全绿）

**RED（2026-12-03）**：先写 T2.5/T2.6 全部测试（含契约/集成/单测），`.\mvnw.cmd -B test-compile` **编译失败**（生产类尚不存在）：

```
[ERROR] COMPILATION ERROR :
[ERROR] .../chat/ChatOrchestrationIntegrationTest.java:[3,39] 程序包 com.campuslearn.ai.chat.api.dto 不存在
[ERROR] .../chat/ChatServiceTest.java:[6,39] 程序包 com.campuslearn.ai.chat.api.dto 不存在
[ERROR] .../chat/citation/CitationParserTest.java:[3,40] 程序包 com.campuslearn.ai.chat.citation 不存在
[ERROR] .../rag/search/RagSearchIntegrationTest.java:[...] 程序包 com.campuslearn.ai.rag.search.api.dto 不存在
```

**GREEN（2026-12-03）**：实现 V3 + 检索 + 答疑编排后逐轮修红（`tests run: 161 / failures: 0 / errors: 0 / skipped: 0`），最终 `clean verify` BUILD SUCCESS（§9）。中途真实问题及修复（供 G4/G5 复核）：

| # | 现象 | 根因 | 修复 |
| --- | --- | --- | --- |
| R-1 | `function set_config(unknown, integer, boolean) does not exist` | `set_config(setting, text, bool)` 第二参数绑定 int | SQL 改 `?::text` 并传 `String.valueOf(efSearch)` |
| R-2 | 契约测试解析 `similarity` 小数位失败 | Jackson `readTree` 默认按浮点解析丢失 scale（JSON 原文确为 `1.0000`） | 断言改为校验 **JSON 原文** `"similarity":1.0000` / `"confidence":1.00` |
| R-3 | EXPLAIN 小数据未命中 HNSW | 表小/统计信息不足时 planner 选择过滤索引 + exact Sort（成本更低） | 测试插入 2000 chunk + 对三张表 `ANALYZE` + `SET LOCAL enable_seqscan=off`；证据见 §10 |
| R-4 | FAQ EXPLAIN 未用复合索引 | `ORDER BY id ASC LIMIT` 由 pkey 有序扫描满足（更优），复合索引留给纯过滤/全局形状 | 断言拆分：有序查询=Index Scan（pkey）、过滤/全局查询=`idx_faq_entries_course_enabled` |

---

## 4. T2.5 检索（`POST /internal/v1/rag/search`，§11.6）

### 4.1 请求 / 响应

请求 DTO `RagSearchRequest`（Jakarta Validation + 服务层防御性校验，双保险）：

| 字段 | 校验 | 缺省 |
| --- | --- | --- |
| courseId | `@NotNull @Positive`（>0，强制课程过滤） | 必填 |
| query | `@NotBlank @Size(min=1,max=500)` | 必填 |
| topK | `@Min(1) @Max(20)` | `app.ai.rag.top-k`=5 |
| efSearch | `@Min(1) @Max(1000)` | `app.ai.rag.ef-search`=40 |
| onShelfOnly | Boolean | 缺省 **true**（§11.7.2 口径） |
| traceId | `@NotBlank @Size(max=64)` | 必填 |

响应：`ApiResponse<RagSearchResponse>`，`data.chunks[]` 按 similarity 降序、无命中 `[]`、`code=0`；similarity 以 `BigDecimal` 保留 **4 位小数（HALF_UP，0–1 钳制）**；traceId 回显请求体（§11 通用约定）。

### 4.2 检索 SQL 与过滤口径（`RagSearchSql` + `RagSearchRepository`）

```sql
SELECT c.id AS chunk_id, d.document_id, c.course_id, d.title, c.chunk_no, c.content,
       1 - (c.embedding <=> ?::vector) AS similarity
FROM rag_chunks c
JOIN rag_documents d ON d.id = c.rag_document_id
LEFT JOIN rag_course_status s ON s.course_id = c.course_id          -- 仅 onShelfOnly=true
WHERE d.status = 'ACTIVE'
  AND c.course_id = ?                                               -- 多课程时 = ANY(?)
  AND COALESCE(s.on_shelf, TRUE) = TRUE                             -- 仅 onShelfOnly=true
ORDER BY c.embedding <=> ?::vector
LIMIT ?
```

- **只检索 ACTIVE 版本**（T2.4 版本化：SUPERSEDED/DELETED 不可检索；集成测试用 SUPERSEDED 版本验证）。
- **课程过滤强制**：单课程 `course_id = ?`；答疑多课程 `course_id = ANY(?)`（bigint[]，`createArrayOf` 绑定，不拼 SQL）——**不跨课程返回**（集成测试两门课同主题只返回目标课程）。
- **上架过滤**：LEFT JOIN + `COALESCE(s.on_shelf, TRUE)`——**无 `rag_course_status` 记录默认上架**；`onShelfOnly=false` 时（检索调试）不加 JOIN/过滤，下架课程 chunk 可见（测试覆盖默认 true 过滤）。
- **参数全部 PreparedStatement**；query embedding 由 `RagRetriever` 远程生成（**事务外**），只读事务内先 `set_config` 再查（AGENTS §5.1：RPC 不入事务）。
- **V3 迁移**（`V3__rag_course_status.sql`）：表已建、course_id 主键、`on_shelf NOT NULL DEFAULT TRUE`、`updated_at TIMESTAMP(3)`；`campuslearn_ai_test` 实测 Flyway `version=3 success=t`（§10.6）。**T2.11 写接口（§11.7.2）本轮不实现**。

### 4.3 ef_search：同一事务/连接内 SET LOCAL

`RagSearchRepository.search` 标注 `@Transactional(readOnly = true)`，方法体第一步：

```java
jdbcTemplate.queryForObject("SELECT set_config('hnsw.ef_search', ?::text, true)", String.class,
        String.valueOf(query.efSearch()));
```

- `is_local=true` 等价 `SET LOCAL`：只影响当前事务/连接，事务结束自动恢复，**不污染连接池**；
- 集成测试在 `@Transactional` 内断言 `current_setting('hnsw.ef_search')`：请求 100 → 100；缺省 → 配置 40；
- 非法 efSearch（0/1001）→ 400 + `1001`（契约测试）。

### 4.4 错误码

| 场景 | HTTP | code |
| --- | --- | --- |
| 参数校验失败（courseId/query/topK/efSearch/traceId） | 400 | 1001 |
| embedding/PG 检索依赖失败/超时 | 503 | 7003（`RagRetriever` 统一映射；检索调试由业务侧降级） |
| 内部签名缺失/错误 | 401 | 2010 |

成功统一 `200 + ApiResponse`；未知异常仍由 `GlobalExceptionHandler` 映射（不泄露 SQL/堆栈）。

---

## 5. T2.6 答疑编排（`POST /internal/v1/chat`，§11.1）

### 5.1 请求 / 响应

请求 `ChatRequest`：`traceId`（必填≤64）、`userId`（必填>0）、`question`（1–1000）、`courseId?`（>0 且**必须属于 accessibleCourseIds**，否则 1001）、`accessibleCourseIds`（非空、元素>0）、`model?`（≤64，缺省 `app.ai.model.chat`）、`sessionId?`（≤64，P1 只回显）。

响应 `ChatAnswerResponse`（= §6.1 data）：

```json
{"answer":"...","citations":[{"documentId":950000001,"chunkId":4676,"courseId":20001,
  "title":"Spring Boot 知识库","similarity":1.0000,"snippet":"...（≤200 字符）"}],
 "confidence":1.00,"fallback":false,"fallbackType":"NONE","faqs":[],
 "model":"test-chat-model","latencyMs":25,"sessionId":"session-contract"}
```

兜底时：`fallback=true`、`citations=[]`、`confidence=round(top1,2)`，FAQ 命中 `fallbackType=FAQ` + `faqs[{faqId,question,answer}]`，否则 `fallbackType=NONE` + `answer="未找到可靠内容，建议联系教师。"`；兜底未调用模型时 `model=null`（正常路径回显实际模型）。

### 5.2 编排流程（`ChatService.chat`，顺序固定、代码可测）

1. **参数校验**（不通过 → 1001，**不触发检索/模型**；courseId ⊆ accessibleCourseIds 强制）。
2. **检索**：`courseId` 提供 → 单课程；否则 `accessibleCourseIds` 多课程（`= ANY(?)`）；topK/efSearch/阈值来自配置，上架过滤恒 true。
3. **越权防御**：检索结果 courseId 必须 ∈ accessibleCourseIds（SQL 已限定，二次过滤）。
4. **低置信**：`chunks 为空 || top1 < threshold(0.5)` → **不调用模型**（AI-03），走兜底。
5. **prompt**：system（只依据资料/不足说不知道并建议联系教师/禁止编造/强制 `[documentId#chunkNo]`）+ user（编号 context：标题/courseId/chunkNo/引用标记/原文 + 问题）；`ChatOptions.model/temperature(0.2)/maxTokens` 全部来自 `app.ai.model.*`（请求可覆写 model，禁止硬编码）。
6. **模型调用**：`ChatModel.call`（DashScope qwen-plus 可配）；异常/超时/空答案 → 兜底（200）。
7. **引用强制校验**：`CitationParser` 解析 answer 中的引用标记 → 仅保留本次检索 chunks 中真实存在的（幻觉引用丢弃）；**无有效引用 → 兜底**。
8. **响应**：citations=被引用 chunks（answer 首次出现顺序去重）、`confidence=round(top1,2)`、model/latencyMs（服务端 `System.nanoTime` 计时）、sessionId 回显。

### 5.3 兜底决策表（实测覆盖）

| 触发 | 是否调模型 | fallbackType | citations | faqs |
| --- | --- | --- | --- | --- |
| top1 < 0.5（低置信） | **否**（Fake 调用次数=0 断言） | FAQ / NONE | [] | 课程级→全局 / [] |
| 检索依赖失败（embedding 异常） | 否 | FAQ / NONE | [] | 有 FAQ / [] |
| 模型抛异常（模拟 DashScope 超时） | 是（已调用） | FAQ / NONE | [] | 有 FAQ / [] |
| 模型返回空/空白 | 是 | FAQ / NONE | [] | 有 FAQ / [] |
| answer 无有效引用（含幻觉引用） | 是 | FAQ / NONE | []（**不返回模型原文**） | 有 FAQ / [] |
| 正常（有有效引用） | 是 | NONE | 被引用 chunks | [] |

### 5.4 FAQ 兜底查询（`FaqFallbackService` / `FaqQuerySql`，§11.8.1 兜底模式子集）

- 仅 `enabled=TRUE`；课程范围（courseId 或 accessibleCourseIds）课程级优先（`id ASC`），不足 `app.ai.fallback.faq-limit=3` 再全局回退；无课程范围只返回全局；limit 钳制 1–10。SQL 参数化（单课程 `= ?` / 多课程 `= ANY(?)` / 全局 `IS NULL`）。
- 集成测试覆盖：课程优先/全局补足、课程级满 limit 不混全局、多课程范围过滤（不可访问课程 FAQ 不返回）、禁用排除、全局超限只取前 limit、id ASC。

### 5.5 日志与安全（§8.6 / RED-06）

- 每条结果日志含 `traceId/queryHash/topK/threshold/topSimilarity/citationCount/fallbackType/faqCount/model/latencyMs`；**question 只记 sha256 hash 与长度，不打印明文**（单测用 logback `ListAppender` 断言明文不出现、`queryHash=` 出现）；不记录密钥/完整 SQL。
- 模型名/温度/超时阈值全部配置化；内部签名过滤器对 `/internal/v1/chat`、`/internal/v1/rag/search` 自动生效（契约测试 2010）。

---

## 6. Fake 策略（测试禁止外网，AC-M2-11）

| Fake | 位置 | 能力 | 用途 |
| --- | --- | --- | --- |
| `TestEmbeddingModel`（T2.4 已有） | `support/` | 文本 sha256 种子确定性 1024 维单位向量；失败开关/维度错误/调用计数 | 检索排序；精确命中（同文本→相似度 1.0）；低置信（无关文本→≈0）；维度/失败→7003 |
| `TestChatModel`（本轮新增） | `support/` | 指定回答（含引用标记）/抛异常/空答案；记录调用次数、Prompt、system/user 文本、ChatOptions | 正常引用、无引用兜底、模型异常/空答案兜底、“低置信不调模型”调用次数断言、模型名/温度配置化断言 |
| `FakeChatTestConfig` | `support/` | `@Primary` 覆盖 DashScope `ChatModel` | 仅答疑相关测试上下文，不影响 T2.1–T2.5 |
| `RagDataFixtures` | `support/` | 直接 INSERT doc/chunk（受控 embedding）、课程状态、FAQ、清理 | 集成测试数据装填（真实 PG test 库，禁 H2） |
| `SignedMockMvc` | `support/` | 复用 `InternalSignTestSupport` 独立签发 | 契约测试内部签名 |

真实 DashScope 调用仅保留在 T2.1–T2.4 已登记的“真实 smoke 单独执行”策略中，本轮未执行（见 §13 R-3）。

---

## 7. 配置新增（`app.ai.*`，均可配、禁止硬编码）

| 配置 | 默认 | 用途 |
| --- | --- | --- |
| `app.ai.fallback.faq-limit` | 3 | 低置信兜底 FAQ 条数（钳制 1–10） |
| `app.ai.model.temperature` | 0.2 | 答疑温度（Spec §8.2） |
| `app.ai.model.max-tokens` | 800 | 答疑 max_tokens（可配） |
| `app.ai.rag.top-k` / `similarity-threshold` / `ef-search` | 5 / 0.5 / 40 | 既有，T2.5/T2.6 消费 |
| `app.ai.model.chat` | `${AI_CHAT_MODEL:qwen-plus}` | 模型名配置化（请求可覆写） |

`application-test.yml` 固定 `test-chat-model`/`temperature=0.2`/`max-tokens=800`/`similarity-threshold=0.5`/`faq-limit=3`；`AiServiceApplicationTests#m2ConfigurationLocked` 增加断言锁定新配置。

---

## 8. 测试用例表

### 8.1 T2.5 检索（31 tests）

| 类（数量） | 用例 → 断言要点 |
| --- | --- |
| `RagSearchIntegrationTest`（9，真实 PG + Fake Embedding） | ①相似度降序：精确命中 1.0000（4 位小数）、其余按余弦排序；②topK：缺省=5、显式 2=2 条；③课程过滤不跨课程；④上架过滤：on_shelf=false 被过滤、缺省 true、onShelfOnly=false 调试可见、**无状态记录默认上架**；⑤仅 ACTIVE 版本（SUPERSEDED 不返回）；⑥无命中 `[]`；⑦efSearch 事务内生效（100/缺省 40，`current_setting` 断言）；⑧embedding 失败→7003；⑨维度非 1024→7003 |
| `RagSearchApiContractTest`（5，MockMvc+签名+真实 PG） | ①200 全字段/`similarity:1.0000` 原文/traceId 回显；②空结果 200 `[]`；③可选参数缺省 200；④参数 400/1001（courseId null/0/-1、query 空/501、topK 0/21、efSearch 0/1001、traceId 缺失/空）；⑤未签名 401/2010 |
| `RagSearchServiceTest`（4，单测） | 缺省回退并下传 RetrievalQuery；显式参数+similarity HALF_UP 4 位；topK/efSearch 越界 1001 且不检索；courseId/query/traceId 非法 1001 |
| `RagRetrieverTest`（4，单测） | embed→检索委派；embedding 异常→7003；维度错误→7003；PG DataAccessException→7003 |
| `RagSearchSqlTest`（4，单测） | 单课程 SQL 片段（ACTIVE/LEFT JOIN/COALESCE/ORDER BY/LIMIT/`course_id = ?`）；多课程 `= ANY(?)`；onShelfOnly=false 无 JOIN/COALESCE；ef_search `set_config(...,true)` |
| `SimilarityTest`（3，单测） | round4 HALF_UP/边界 1.0000/0.0000/负零规整；round2 0.88/0.50/1.00 |
| `RagSearchExplainTest`（2，真实 PG 事务 ROLLBACK） | 检索 SQL（生产参数化）命中 HNSW Index Scan + Order By；FAQ 查询索引证据 |
| `RagSchemaMigrationTest` +1（13） | V3 已应用、表/列/默认值/主键约束 |

### 8.2 T2.6 答疑 + FAQ（39 tests）

| 类（数量） | 用例 → 断言要点 |
| --- | --- |
| `ChatOrchestrationIntegrationTest`（11，真实 PG + Fake Embedding/Chat） | ①正常：citations 字段/`similarity:1.0000`/confidence 1.00/fallback=false/model/session/latency + prompt 约束/温度断言；②无引用→FAQ 兜底且不返回模型原文；③低置信**不调模型**（callCount=0）+FAQ；无 FAQ→NONE+通用文案；④FAQ 课程级优先；⑤多课程命中第二门课；**越权集合外 chunk 不返回**；⑥courseId∉accessible→1001；⑦模型异常→200 FAQ；⑧检索失败→200 兜底；⑨空答案→NONE；⑩citations 按答案顺序去重（[1,0]）；⑪model 覆写回显/sessionId null |
| `ChatApiContractTest`（4，MockMvc+签名） | ①200 data 全字段（`confidence:1.00`/`similarity:1.0000` 原文）；②低置信 200 兜底结构（FAQ+citations=[]）；③参数 400/1001（traceId/question 1001 字符/accessible 空/缺失/courseId 越权/userId 缺失/0）；④未签名 403/401/2010 |
| `ChatServiceTest`（8，单测+日志捕获） | 参数校验 1001 且零交互；正常 citations/confidence/model；阈值边界 0.49 兜底 vs 0.50 生成；检索失败 200 兜底；模型异常/空答案兜底；无引用不返回原文；model 覆写+session 回显；**日志含 traceId/queryHash/topK/threshold/fallbackType/latencyMs 且无 question 明文** |
| `ChatPromptBuilderTest`（4，单测） | system 约束（只依据/不知道/联系教师/引用格式/禁止编造）；context 编号+标记+原文+问题；模型/温度/maxTokens 配置注入；默认温度 0.2 |
| `CitationParserTest`（6，单测） | 多标记顺序；无标记空；非法格式忽略；formatMarker 互逆；selectCitedChunks 顺序去重+丢弃幻觉引用；空 chunks/答案 |
| `FaqFallbackIntegrationTest`（6，真实 PG） | 课程级优先+全局补足（id ASC）；课程级满 limit 不混全局；空范围仅全局；多课程范围过滤越权课程；enabled=false 排除；全局超限只取前 limit |

---

## 9. 命令回显：`cd ai-service; .\mvnw.cmd clean verify`（EXIT=0）

```
> . .\scripts\mvn-env.ps1
[mvn-env] loaded .env.local keys: 20
[mvn-env] JAVA_HOME=D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1
> .\mvnw.cmd -B clean verify
...
[INFO] Tests run: 161, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: ...\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  41.720 s
```

- **无 `-DskipTests` / `@Disabled` / `Assume` 跳过**；禁止 H2；集成测试全部真实 `campuslearn_ai_test` PG + Redis db1。
- 原 90 tests baseline 复跑：`.\mvnw.cmd -B test` → `Tests run: 90, Failures: 0, Errors: 0, Skipped: 0, BUILD SUCCESS`（本轮开工前）。
- 分模块计数（surefire）：T2.5 `RagSearchIntegrationTest 9 / RagSearchApiContractTest 5 / RagSearchServiceTest 4 / RagRetrieverTest 4 / RagSearchSqlTest 4 / SimilarityTest 3 / RagSearchExplainTest 2`；T2.6 `ChatOrchestrationIntegrationTest 11 / ChatApiContractTest 4 / ChatServiceTest 8 / ChatPromptBuilderTest 4 / CitationParserTest 6 / FaqFallbackIntegrationTest 6`；迁移 `RagSchemaMigrationTest 13`（+1 V3）。

---

## 10. EXPLAIN 证据（真实 PG 18.7 + pgvector 0.8.7；事务内 ROLLBACK 不污染库）

> 脚本：`logs/explain-evidence.sql`（不入库）；数据：1 文档 + 2000 chunk（统一向量，模拟语料量）+ 120 课程级 FAQ + 3 全局 FAQ；`ANALYZE` 三表后 `SET LOCAL enable_seqscan=off`。长 vector 已截断为 `[...]`。

### 10.1 检索 SQL（生产参数化 SQL：PREPARE + EXECUTE）命中 HNSW 有序扫描

```
Limit  (cost=55.58..121.86 rows=5) (actual time=0.152..0.173 rows=5.00 loops=1)
  ->  Nested Loop  (cost=55.58..13311.79 rows=1000) (actual time=0.152..0.172 rows=5.00 loops=1)
        ->  Nested Loop Left Join  (cost=55.45..13281.14 rows=1000)
              Filter: COALESCE(s.on_shelf, true)
              ->  Index Scan using idx_rag_chunks_embedding_hnsw on rag_chunks c
                    (cost=55.33..13248.00 rows=2000) (actual time=0.115..0.116 rows=5.00 loops=1)
                    Order By: (embedding <=> '[...]'::vector)
                    Filter: (course_id = '20001'::bigint)
                    Index Searches: 1
              ->  Index Scan using rag_course_status_pkey on rag_course_status s ...
Execution Time: 0.534 ms
```

结论：**`ORDER BY embedding <=> ?::vector LIMIT n` 使用 HNSW 索引有序扫描**（`Index Scan using idx_rag_chunks_embedding_hnsw ... Order By`）；course_id/上架/ACTIVE 为 ANN 扫描后的过滤（pgvector 过滤后置语义，符合预期）。注意：小数据量或统计信息缺失时 planner 可能选择过滤索引 + exact Sort（结果正确、无 ANN 加速）；本轮回归测试通过“插入足够 chunk + ANALYZE + enable_seqscan=off”稳定复现 HNSW。

### 10.2 ef_search 事务内设置回显

```
SELECT set_config('hnsw.ef_search', '40', true) AS ef_search_set;   -- 40
SELECT current_setting('hnsw.ef_search')         AS ef_search_current; -- 40
```

集成测试 `efSearchIsAppliedInsideRetrievalTransaction`（请求 100 / 缺省 40）在 `@Transactional` 内断言同一连接 `current_setting` 生效，事务结束恢复。

### 10.3 FAQ 兜底查询

课程级（`ORDER BY id ASC LIMIT`，由 pkey 顺序扫描 + 过滤，最优）：

```
Limit  (cost=0.14..1.50 rows=3) (actual time=0.008..0.009 rows=3.00 loops=1)
  ->  Index Scan using faq_entries_pkey on faq_entries
        Filter: (enabled AND (course_id = 20001))
        Rows Removed by Filter: 3
```

过滤形状（复合索引 `idx_faq_entries_course_enabled(course_id, enabled)` 生效）：

```
Limit  (cost=0.14..0.78 rows=3)
  ->  Index Scan using idx_faq_entries_course_enabled on faq_entries
        Index Cond: ((course_id = 20001) AND (enabled = true))
```

全局查询（`course_id IS NULL`，复合索引 Bitmap Index Scan）：

```
Limit  (cost=6.23..6.23 rows=3)
  ->  Sort  (cost=6.23..6.23 rows=3)  Sort Key: id  Sort Method: quicksort  Memory: 25kB
        ->  Bitmap Index Scan on idx_faq_entries_course_enabled
              Index Cond: ((course_id IS NULL) AND (enabled = true))
```

### 10.4 V3 迁移回显（`campuslearn_ai_test`）

```
 installed_rank | version |          description         | success
              1 | 1       | rag schema                  | t
              2 | 2       | ingest task idempotency     | t
              3 | 3       | rag course status           | t

              Table "public.rag_course_status"
   Column   |              Type              | Nullable |      Default
 course_id  | bigint                         | not null |
 on_shelf   | boolean                        | not null | true
 updated_at | timestamp(3) without time zone | not null | CURRENT_TIMESTAMP
Indexes: "rag_course_status_pkey" PRIMARY KEY, btree (course_id)
```

---

## 11. AGENTS / 契约合规自检

| 条款 | 落点 |
| --- | --- |
| §3.2 答疑必须 检索→引用→置信度→低置信兜底；禁止裸调模型 | `ChatService` 固定顺序；低置信 `chatModel.callCount=0` 用例；无引用→兜底用例 |
| §5.1 事务/RPC | query embedding 在事务外；仅 PG 检索在 `@Transactional(readOnly=true)`，`SET LOCAL` 与 SQL 同连接；无事务内跨服务调用 |
| §5.3 异常/日志 | 业务语义 `BizException`；捕获后记录/转换（embedding/DB→7003、模型异常→200 兜底），无空 catch；question 哈希脱敏；traceId 全链路 |
| §5.4 虚拟线程 | 未引入 `synchronized` 包裹阻塞调用；Spring Boot 虚拟线程开启（既有）；无新增平台线程池 |
| §5.5 Entity/DTO 分离 | 全部 record DTO/VO，无 Entity 出 Controller；无 `BeanUtils`；Lombok 仅 `@Slf4j`/配置类 getter/setter |
| §6.1 引用/阈值 | 引用强制 + citations 顺序去重；阈值 `0.5` 可配，低于才兜底 |
| §6.2 模型调用 | 模型名/温度/max_tokens 配置化（请求可覆写）；超时/熔断 T2.8 待做（本轮无 Resilience4j 包装，未硬编码超时） |
| §8 测试纪律 | 先红后绿；新增 public 方法均有对应单测/集成测试；SQL 附 EXPLAIN；无 skip/H2/`-DskipTests` |
| RED-03/RED-06 | ai-service 不连业务 MySQL（未新增数据源）；无密钥硬编码（模型名/配置均占位符） |

---

## 12. 性能/质量观察（供 T2.8/T2.14 参考）

- 检索单次 = 1 次 embedding（DashScope，测试为 Fake）+ 1 次 PG ANN 查询；`latencyMs` 服务端计时（含检索+模型+兜底查询），集成测试样例 25–60ms（Fake 模型，真实模型另计）。
- FAQ 兜底查询最多 2 条 SQL（课程级 + 全局补足），均命中索引。
- HNSW `ef_search` 由请求/配置控制（1–1000），默认 40；召回不足时可通过检索调试接口调大（RAG-02 工具）。
- 指标埋点（`ai_chat_latency_seconds` 等）与低置信落库属 T2.7/T2.8/T2.9 范围，本轮未接。

---

## 13. 未决项 / 风险（交 Lead / G4/G5 / 后续任务）

| # | 项 | 说明 / 处置 |
| --- | --- | --- |
| R-1 | **T2.7 未做**（本轮边界） | 低置信 Redis 短时缓存（`ai:lowconf:*`，TTL 10min）、`low_confidence_queries` 落库、质量指标埋点 **均未实现**；本节低置信仅按“阈值→FAQ/NONE”返回，重复 query 会重复检索/FAQ 查询（无缓存）。 |
| R-2 | **T2.8 未做** | DashScope 超时 + Resilience4j 熔断/限流、`circuitState` 字段、健康组件 DOWN 明细未实现；本轮模型异常仅**捕获后 200 兜底**（不抛 7002/7003），`fallbackType=FAQ/NONE`。 |
| R-3 | 真实 DashScope smoke 未执行 | 测试全部 Fake（禁外网）；`qwen-plus`/`text-embedding-v3` 真实链路 smoke 需在 G4/联调阶段单独执行并留证（T2.14/§11 AC-M2-11）。 |
| R-4 | **T2.9 未做** | 业务侧 `/api/v1/ai/chat`、内部签名客户端调用、业务侧熔断降级（AI_BUSY/热门课程）不在本轮；内部契约（§11.1/§11.6）已按契约实现，T2.9 可直接对接。 |
| R-5 | **T2.11/T2.12 未做** | 课程状态写接口（§11.7.2）、文档删除（§11.7.1）、FAQ 管理（§11.8.2–4）未实现；本轮 V3 表/过滤口径与 FAQ 只读兜底已就绪。 |
| R-6 | HNSW 计划依赖统计信息 | 小数据/未 ANALYZE 时 planner 可能选“过滤索引 + exact Sort”，结果正确但非 ANN；生产需保证 autovacuum/ANALYZE（T2.10 种子入库后 ANALYZE），已在证据 §10.1 说明；`RagSearchExplainTest` 用足够数据 + ANALYZE 稳定断言 HNSW。 |
| R-7 | 兜底接口口径 | 兜底时 `model=null`、`answer` 固定通用文案（FAQ 内容放 `faqs[]`）；`confidence` 为 top1（检索失败=0.00）。若 T2.9/前端需要不同约定，需在契约评审确认（当前与 §6.1 示例“正常回答 model 回显”不冲突）。 |
| R-8 | 多课程 FAQ 口径 | 无 courseId 时 FAQ 课程级范围取 `accessibleCourseIds`（可能返回多门课程 FAQ，课程级优先）；契约 §11.8.1 只描述单 courseId 场景，本轮按“可访问范围”实现，T2.12 落地时可在契约中补一句。 |
| R-9 | prompt/答案语言 | prompt 为简体中文、要求中文回答；英文/多语种提问的评测（M2-eval-set 为中文）不在本轮验证。 |
| R-10 | `model` 覆写信任边界 | 请求可覆写模型名（内部签名调用方=业务单体，属受信边界）；未做模型白名单校验，T2.9 业务侧如需限制可加配置白名单。 |

---

## 14. 结论

- T2.5 检索、T2.6 答疑编排 **按 Spec/契约完成并通过 161 tests（0 skip）**；原 90 tests 无回归；`clean verify` BUILD SUCCESS。
- 检索链路具备：课程/上架/ACTIVE 过滤、topK/efSearch 可配且事务内生效、相似度 4 位小数、HNSW 使用证据与 EXPLAIN。
- 答疑链路具备：检索→prompt→模型→引用强制→confidence→FAQ/NONE 兜底（低置信不调模型、模型异常 200 兜底、无引用不返回），日志脱敏与 traceId 串联完整。
- 风险已登记：T2.7（缓存/落库）、T2.8（熔断）、T2.9（业务接口）、T2.12（FAQ 管理）按 TDD 计划排期；真实 DashScope smoke 待 G4/联调单独执行。
- **可进入 T2.7（低置信缓存/落库，复用本轮低置信判定与 FAQ 查询）与 T2.8（在 ChatService 模型调用外层加超时/熔断，兜底分支已可复用）**；T2.9 可在本轮内部契约/响应结构上直接实现业务编排。
