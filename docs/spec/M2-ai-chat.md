# M2 AI 答疑可信 — 阶段规格（Spec）v0.2

> 依据：`CampusLearn_AI_PRD.md`（AI-01~07、RAG-01~04、ADMIN-02/03、§6.8 降级矩阵）、`Implements.md`（§2 内部签名、§6 AI 答疑、§8 RAG 管理、§11 内部接口、§14 错误码、§17.4 同步 SLO）、`AGENTS.md`（§5/§6）、`TECH_STACK.md`、`docs/00-environment.md`。
> 定位：在 M1/M1.6/M1.7/M1.8 业务闭环之上交付**不是套壳的 AI 答疑**：检索 → 引用 → 置信度 → 低置信兜底，AI 故障不拖垮主站。
> 状态：**已批准（G1，2026-12-02 用户："批准 M2 + 排期 A"）**：D-M2-01~09 + 契约 v1.4 增量 + 本 Spec 范围均通过；**排期 A** = 先收尾 M1.8 门禁（G4/G5/G7），再开始 M2 编码（T2.0 起）。
> 起草：Lead（2026-12-02）；前置环境已于 2026-12-02 实测就绪（见 §1）。**实现进度：T2.0–T2.14 已完成（2026-12-02~03）**：契约 v1.4 / ai-service 骨架+签名 / PG 迁移 / RAG 入库+检索+答疑 / 低置信缓存+质量落库 / 熔断降级 / 业务 `POST /api/v1/ai/chat` / RAG 管理 / FAQ 最小版 / 前端 `/ai` **对话流答疑页**；**seed 6 篇/63 chunk**；**T2.14 真实评测：P 引用命中 100%（74/74）、无引用 0%、N 兜底 100%（26/26）、E2E 5/5**。**G4 r2 PASS WITH RISKS（Round 6 独立评测 100%/0/100%、E2E 5/5）、G5 r2 APPROVE WITH FINDINGS（0 blocking/0 新 major）、G6 门禁通过，待 G7 人类审批**；测试：ai-service **256**、业务 **459**、前端 **404**；OpenAPI v1.4.0（45 路径/53 操作）。

- 阶段：M2 AI 答疑可信（M1.8 之后；不改变 M3/M4 范围）
- 前置：M1/M1.5/M1.6/M1.7 已发布；M1.8 门禁（G4/G5/G7）**排期 A 要求先收尾**（2026-12-02 用户批准）
- 验证基线：业务单体五条命令 + `cd ai-service && ./mvnw clean verify`（自 M2 起）；禁止 `-DskipTests`

---

## 1. 前置环境实测（2026-12-02 已就绪，证据见 `docs/00-environment.md` §2.3/§6）

| 项 | 结果 |
| --- | --- |
| PostgreSQL | **18.7 运行中**（`D:\PostgreSQL18`，5432，`postgresql-x64-18`） |
| pgvector | **0.8.7 已安装**；`campuslearn_ai` / `campuslearn_ai_test` 均 `CREATE EXTENSION vector` 成功；`SELECT '[1,2,3]'::vector` 通过 |
| PG 应用账号 | `campuslearn_ai`（scram-sha-256，最小权限，仅两库）；`PG_URL/PG_TEST_URL/PG_USER/PG_PASSWORD` 已写入 `.env.local`（gitignored） |
| DashScope | `DASHSCOPE_API_KEY` 已配置（User 环境变量 + `.env.local`）；**`text-embedding-v3`（1024 维）与 `qwen-plus` 均实测 HTTP 200** |
| 内部签名密钥 | `INTERNAL_SIGN_SECRET` 已在 `.env.local` |
| Maven 依赖 | Spring AI Alibaba `1.0.0-M6.1`、Spring AI BOM `1.0.0-M6`、pgvector store starter `1.0.0-M6`、Resilience4j `2.2.0`、postgresql JDBC `42.7.7` 均已 `mvn dependency:get` 解析成功并缓存 |
| 版本兼容 | Alibaba starter M6.1 的 POM 直接依赖 `spring-boot-starter:3.3.3`，与 Boot 3.3.13 兼容；已确认 `DashScopeChatModel`/`DashScopeEmbeddingModel` 类存在 |
| Redis | 本机 3.2.100 运行（低置信缓存可用，遵守 D-M1-20 Lua/命令兼容约束） |

**唯一缺少的不是环境，而是"知识库语料"**：当前业务库 `course_documents` 为空（6 门种子课程只有章节标题、无文档/视频内容）。M2 必须准备 demo 语料（§3.3），否则 RAG/评测无法演示。

## 2. 目标与出口标准

**目标**：交付可演示、可评测、可降级的 AI 答疑闭环；`ai-service` 独立部署、无状态、不持有业务主数据。

**出口标准（机械可验证）**：

1. 答疑链路固定为 **检索 → 组装 prompt → 调用模型 → 引用返回**；无检索直接生成视为不合格（AI-01/AI-02）。
2. 每次正常回答**必须带 citations**（documentId/chunkId/courseId/title/similarity/snippet）；无引用率 0。
3. 相似度低于阈值时**不强行生成**，走 `fallbackType=FAQ` 或"未找到可靠内容，建议联系教师"（AI-03）。
4. DashScope 超时/熔断 → 可执行降级（FAQ/热门课程/AI_BUSY）；集成测试模拟超时 → 熔断 → 兜底，traceId 可串联（AI-04/AI-05）。
5. `ai-service` 不连业务 MySQL；业务数据经内部签名接口获取（RED-03）。
6. 评测集：**引用命中率 ≥ 90%**、可答集无引用率 0、不可答集兜底正确率 ≥ 90%（口径见 `docs/spec/M2-eval-set.md`）。
7. 验证命令全绿：业务单体 `clean compile/test/verify/package` + `cd ai-service && ./mvnw clean verify`；无 `-DskipTests`。

## 3. 范围

### 3.1 In Scope（M2 必须）

| 域 | 内容 | 对应 |
| --- | --- | --- |
| 工程 | `ai-service` 独立 Maven 工程（自带 wrapper、Boot 3.3.13 parent、端口 8081、Actuator health）；根工程不聚合 ai-service（D-M0-01） | D-M2-02 |
| 版本 | Spring AI Alibaba 1.0.0-M6.1 + Spring AI 1.0.0-M6 + Resilience4j 2.2.0；**Boot 3.3.13 不变** | D-M2-01 |
| RAG 入库 | 文档解析（PDF/Markdown/TXT；DOCX/PPTX 走 Tika，见 D-M2-04）、切分（800/100 可配）、embedding（text-embedding-v3，1024 维）、pgvector upsert；幂等（documentId+contentHash）、版本化（旧版本 SUPERSEDED） | RAG-01 |
| RAG 检索 | 向量检索 topK（默认 5）+ 课程/上架过滤 + `hnsw.ef_search` 可配；返回 Top-K chunk + 相似度 | RAG-02 |
| 答疑编排 | 检索 → prompt → DashScope chat（qwen-plus 默认，qwen-max 可配）→ 解析引用 → confidence → fallback；sessionId 预留（历史 P1） | AI-01/02/06 |
| 低置信兜底 | 相似度阈值（默认 0.5，可配）→ FAQ（课程级→全局）→ "未找到可靠内容"；同一低质量 query Redis 短时缓存（TTL 10min） | AI-03 |
| 韧性 | ai-service→DashScope 超时+Resilience4j 熔断/限流；业务→ai-service 超时+熔断+降级（AI_BUSY/FAQ/热门课程） | AI-04/05、§6.8 |
| 业务接口 | `POST /api/v1/ai/chat`（非流式 P0）；内部签名客户端；traceId 透传；`GET /internal/v1/health` 探测 | §6.1、§11.1/11.3 |
| RAG 管理 | 业务侧 `/api/v1/admin/rag/ingest`、任务状态、文档列表/删除、检索调试接口 → 内部签名转发 ai-service | §8.1–8.5、RAG-04 |
| FAQ 最小版 | FAQ 数据与查询（低置信兜底用）；运营新增/改/删/查（契约 §9.3/9.4 的 P0 子集） | AI-03、ADMIN-03 P0 子集 |
| 同步 SLO | 课程下架 T+5min、文档删除 T+1min 内检索不可返回该 chunk | RAG-04、§17.4 |
| 质量数据 | 低置信 query 落库（traceId/queryHash/courseId/topSimilarity/fallbackType）+ 关键 Micrometer 指标；质量台列表 P1 | ADMIN-02 P1 数据准备 |
| 前端 | `/ai` 答疑页（非流式：提问、答案、引用列表、置信度/兜底提示、错误提示） | PRD FE-INT / §6.1 |
| 语料 | 6 门种子课程 demo Markdown 知识库（`docs/kb/*.md`，agent 起草、人工抽检）+ local profile 种子入库 | §3.3、D-M2-07 |
| 评测 | 100 条评测集（26 条咨询/兜底种子 + 74 条语料可答集）+ 评测脚本 + 指标报告 | §10、`M2-eval-set.md` |

### 3.2 Out of Scope（M2 不做，不得偷做）

- 推荐召回/重排/解释（M3）；埋点体系（M3）。
- 教师答疑工作台、提问状态机、人工回答流转（D-L-16 归 M2 演进项，**P1**；P0 只做 FAQ 兜底与低置信数据落库）。
- 完整 AI 质量台可视化（ADMIN-02 仅 P1 数据准备，前端不做）。
- 多轮对话历史持久化（AI §6.2 会话历史 P1）。
- 流式 SSE（AI-07 P1，接口层可先预留，前端 P1）。
- Ollama 本地模型兜底（P1/可选 profile；不作为 P0 验收项）。
- 真实支付、搜索、通知（与本阶段无关）。
- 引入 MQ / Nacos / 网关 / 向量数据库 Milvus/Qdrant（RED-01/§9 Non-goals）。

### 3.3 语料策略（M2 特有前置）

当前库内无课程文档，RAG 无内容可检索。M2 P0 采用：

1. `docs/kb/` 下按课程生成 demo 知识库 Markdown（例：`java-spring.md`、`dsa.md`、`mysql-perf.md`、`redis-cache.md`、`rag-vector.md`、`vue-ts.md`），每 Gate 1–2 篇、共 6–12 篇，标注 courseId 映射；内容由 Agent 起草、**人类抽检 1 次**（避免错误知识入库）。
2. `local` profile 提供 `docs/kb` 种子入库（直接调用 ai-service 入库管道，绕过 OSS；仅开发/演示），同时保留正式链路：业务上传 `COURSE_DOC` → `/api/v1/admin/rag/ingest` → 内部签名 → ai-service。
3. 评测集"可答集"从该语料生成；语料变更需重跑评测（PRD §10 要求）。
4. **交付/seed 状态（2026-12-03）**：`docs/kb/` 6 篇语料（751 行）+ `README.md` + `faq-candidates.md`（32 条，9 条待确认）+ 66 条问题草案；已用真实 embedding 执行 **T2.10 seed**：开发库 6 文档 ACTIVE / **63 chunk**（11/10/10/10/12/10）/ version=1 / 幂等重放同 taskId（`docs/evidence/T2.10-seed.md`）。**语料仍待人类抽检**；抽检后修订语料重跑 `scripts/seed-kb.ps1` 自动 version+1。`docs/kb/README.md` 为文件名/标题权威登记处。

## 4. 架构与边界

```text
浏览器 → 业务单体(campuslearn-core, 8080)
           │ 1. 鉴权/权限/课程可见性/学习权（现有）
           │ 2. POST /api/v1/ai/chat（事务外）
           │ 3. RestClient + HMAC 内部签名（X-Internal-*，契约 §2）
           ▼
        ai-service(8081, 无状态)
           │ 4. 校验签名/nonce/timestamp → 检索 pgvector（课程过滤）
           │ 5. 组装 prompt → DashScope qwen-plus（超时/熔断）
           │ 6. 引用/置信度/兜底 → 返回
           ▼
        PostgreSQL 18 + pgvector（独立库 campuslearn_ai，RED-02）
        Redis（低置信缓存；复用本机实例，key 前缀 ai:*）
        DashScope（外部；qwen-plus / text-embedding-v3）
```

- **业务主数据**：用户/课程/订单/学习仍在业务 MySQL；ai-service 不连业务 MySQL（RED-03），答疑请求由业务侧携带 `accessibleCourseIds` 与课程元数据（契约 §11.1）。
- **事务边界**：AI 调用一律在业务事务提交后；学习/订单链路不因 AI 失败回滚（AGENTS §5.1）。
- **降级**：ai-service 不可用/超时/熔断时，业务侧返回 `200 + fallback=true + fallbackType=AI_BUSY`（附热门课程），不向前端抛 5xx（AI-04/05）。

## 5. 技术选型与版本锁定（待 D-M2-01 审批）

| 组件 | 版本/选择 | 依据 |
| --- | --- | --- |
| AI 框架 | Spring AI Alibaba **1.0.0-M6.1**（`spring-ai-alibaba-starter`）+ Spring AI **1.0.0-M6**（BOM） | POM 依赖 `spring-boot-starter:3.3.3`，兼容 Boot 3.3.x；已确认 `DashScopeChatModel`/`DashScopeEmbeddingModel` 存在（本地 jar 验证） |
| Boot/JDK | Spring Boot **3.3.13** + Java 21（不变） | AGENTS §2 版本锁定 |
| 向量库 | PostgreSQL **18.7** + pgvector **0.8.7**（`vector(1024)`，HNSW `vector_cosine_ops`） | TECH_STACK §5.3、RED-02 |
| Embedding | DashScope `text-embedding-v3`，1024 维（可配） | 实测 200；维度与 pgvector 列一致 |
| Chat | `qwen-plus` 默认，`qwen-max` 配置切换（禁止硬编码模型名） | AI-06 |
| 韧性 | Resilience4j **2.2.0**（`resilience4j-spring-boot3`） | AGENTS §2 / TECH_STACK §6 |
| 文档解析 | Spring AI `pdf-document-reader`（PDF）、`markdown-document-reader`（MD）、纯文本；DOCX/PPTX 用 `tika-document-reader` | 契约 §17.5 类型白名单 |
| PG 驱动 | postgresql JDBC（Boot BOM 管理，本地已验证 42.7.7） | — |
| 缓存 | Redis 3.2.100（D-04；仅缓存/去重，不用新命令） | 契约 §1.6/§6.1 |

**RED-01 风险处置（必须写进实现任务）**：`spring-ai-alibaba-core` POM 传递依赖 `nacos-client-mse-extension`、`spring-alibaba-nacos-config`。这仅是**库级传递依赖，不启用 Nacos 注册中心/配置中心**，不违反 RED-01 的"不引入微服务治理体系"；T2.1 spike 中**显式 exclude Nacos 传递依赖并验证启动/聊天/embedding 正常**，若不可行则在 Spec/AGENTS 登记并由人类确认（不得静默引入）。

## 6. 数据模型（ai-service 独立 PG 库 `campuslearn_ai`，Flyway 管理）

### 6.1 `rag_documents`

| 列 | 类型 | 约束/说明 |
| --- | --- | --- |
| id | BIGINT | PK |
| document_id | BIGINT | 业务侧课程文档 ID；`UNIQUE(document_id, version)` |
| file_id | BIGINT | 业务侧文件 ID |
| course_id | BIGINT | 课程 ID（检索过滤） |
| title | VARCHAR(255) | 文档标题 |
| source_url | VARCHAR(1024) | OSS 公网 URL |
| content_hash | CHAR(64) | 裸 64 位小写 hex（sha256 原值，与内部接口 contentHash 同格式）；幂等键 |
| version | INT | 从 1 递增；同 documentId 新 hash → 新版本 |
| status | VARCHAR(16) | `ACTIVE`/`SUPERSEDED`/`DELETED` |
| chunk_count | INT | 成功时写入 |
| created_at / updated_at | DATETIME(3) | — |

索引：`uk(document_id, version)`、`idx(course_id, status)`、`idx(content_hash)`。

### 6.2 `rag_chunks`

| 列 | 类型 | 约束/说明 |
| --- | --- | --- |
| id | BIGINT | PK |
| rag_document_id | BIGINT | FK→rag_documents.id |
| course_id | BIGINT | 冗余过滤列 |
| chunk_no | INT | 从 0 递增；`UNIQUE(rag_document_id, chunk_no)` |
| content | TEXT | chunk 文本 |
| metadata | JSONB | `{documentId, fileId, title, page?, heading?}` 供 citations |
| embedding | `vector(1024)` | pgvector |
| created_at | DATETIME(3) | — |

索引：`HNSW (embedding vector_cosine_ops)`（`hnsw.ef_search` 可配，默认 40）；`idx(course_id)`。

### 6.3 `ingest_tasks`

`task_id VARCHAR(40) PK`、`document_id`、`course_id`、`status`（`PROCESSING`/`SUCCESS`/`FAILED`）、`fail_code`（`PARSE_FAILED`/`EMBEDDING_FAILED`/`TIMEOUT`/`STORAGE_FAILED`）、`chunk_count`、`retryable`、`version`、`error_message`（脱敏）、`created_at/updated_at`。

**V2 迁移（T2.4 增量，已实现）**：追加请求快照列 `file_id`、`file_type`、`source_url`、`title`、`content_hash CHAR(64)`、`chunk_size`、`chunk_overlap`、`trace_id`；部分唯一索引 `uk_ingest_tasks_document_hash(document_id, content_hash) WHERE content_hash IS NOT NULL`（同 hash 严格幂等收敛）+ `idx(document_id, version)`。异步线程/重启恢复不依赖入参即可定位下载与解析所需信息。

**任务语义**：同 hash + 当前 ACTIVE → 回放原 taskId；同 hash + 历史 SUPERSEDED（内容回退 A→B→A）→ 重新激活历史版本；FAILED + retryable → 原地重跑；服务重启遗留 PROCESSING → 启动时标 `FAILED/TIMEOUT/retryable=true`。

### 6.4 `faq_entries`（低置信兜底最小版）

`id`、`course_id`（NULL=全局）、`question VARCHAR(500)`、`answer VARCHAR(2000)`、`enabled`、`created_at/updated_at`；索引 `idx(course_id, enabled)`。

### 6.5 `low_confidence_queries`（质量数据）

`id`、`trace_id`、`user_id`、`course_id`、`query_hash CHAR(64)`、`query_preview VARCHAR(200)`（脱敏/截断）、`top_similarity DECIMAL(5,4)`、`fallback_type VARCHAR(16)`、`created_at`；索引 `idx(created_at)`、`idx(course_id, created_at)`。

### 6.6 迁移

`ai-service/src/main/resources/db/migration/V1__rag_schema.sql`（Flyway，PG；依赖 `flyway-database-postgresql`）+ `V2__ingest_task_idempotency.sql`（T2.4：任务请求快照列、部分唯一幂等索引、`idx(document_id, version)`）。测试库 `campuslearn_ai_test` 自动迁移。

## 7. 接口契约增量（v1.4 已写入 `Implements.md`；OpenAPI v1.4.0 已同步 T2.9）

### 7.1 业务侧（公网，保持 §6/§8/§9 语义）

| 方法 | 路径 | 说明 | 备注 |
| --- | --- | --- | --- |
| POST | `/api/v1/ai/chat` | 答疑，请求/响应同契约 §6.1（P0 非流式） | 新增实现 |
| GET | `/api/v1/ai/chat/sessions/{sessionId}/messages` | 会话历史 | P1，不做 |
| POST | `/api/v1/ai/chat/stream` | SSE | P1，不做 |
| POST | `/api/v1/admin/rag/ingest` | 文档入库（202 + taskId） | 新增实现 |
| GET | `/api/v1/admin/rag/ingest/{taskId}` | 任务状态 | 新增实现 |
| GET | `/api/v1/admin/rag/documents` | 文档列表 | 新增实现 |
| DELETE | `/api/v1/admin/rag/documents/{documentId}` | 删除 + 向量同步 | 新增实现 |
| POST | `/api/v1/admin/rag/search` | 检索调试（topK/efSearch） | 新增实现 |
| POST/GET/PUT/DELETE | `/api/v1/admin/ai/faq` | FAQ 维护 | P0 子集（低置信兜底数据） |

### 7.2 内部接口（ai-service，签名见 §2）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/internal/v1/chat` | 答疑（契约 §11.1，新增 `messages`? 不，保持单问）；返回 citations/confidence/fallback |
| POST | `/internal/v1/rag/ingest` | 文档入库（异步）：documentId/fileId/courseId/title/sourceUrl/contentHash/fileType/chunkStrategy → taskId |
| GET | `/internal/v1/rag/ingest/{taskId}` | 任务状态 |
| POST | `/internal/v1/rag/search` | 检索调试：courseId/query/topK/efSearch/onShelfOnly → chunks |
| DELETE | `/internal/v1/rag/documents/{documentId}` | 软删文档 + 删除向量 |
| POST | `/internal/v1/rag/course-status` | 课程上下架同步（onShelf 过滤缓存/标记） |
| GET | `/internal/v1/faq` | 低置信兜底 FAQ 查询（courseId 可选） |
| POST/PUT/DELETE | `/internal/v1/faq[/{id}]` | FAQ 维护（业务 admin 转发） |
| GET | `/internal/v1/health` | 组件健康（dashscope/pgvector/redis） |
| GET | `/internal/v1/quality/low-confidence` | 低置信列表（P1） |
| GET | `/internal/v1/quality/metrics` | 降级/熔断指标（P1） |

> `Implements.md` 已新增 §11.4–§11.9 与 §6/§8/§9 的"实现状态"标注；`docs/openapi/v1.yaml` 已升 **v1.4.0**（T2.9 新增 `POST /api/v1/ai/chat`；内部接口不进 OpenAPI）。

## 8. 关键机制

### 8.1 文档入库（异步、幂等、版本化）

1. 业务 `POST /admin/rag/ingest`：校验教师本人/运营/管理员 + 课程存在 + 文件为 `COURSE_DOC` → 生成 taskId → 事务外调用 ai-service `/internal/v1/rag/ingest`（签名）。
2. 幂等/版本（T2.4 实现）：同 hash 且版本 ACTIVE → 返回原 taskId（不重跑）；同 hash 但历史版本已 SUPERSEDED（内容回退 A→B→A）→ 重新激活该版本并 SUPERSEDE 当前 ACTIVE（不新增版本/chunk）；hash 变化 → 新任务 version+1，成功后旧 ACTIVE → SUPERSEDED（旧 chunk 保留审计，检索只查 ACTIVE）；FAILED+retryable → 原地重跑；不同 hash 并发由 `pg_advisory_xact_lock(documentId)` 串行分配版本；重启遗留 PROCESSING → 启动标 FAILED/TIMEOUT/retryable。
3. 异步执行：下载 OSS 文件（http/https、超时与大小上限）→ 解析（PDF/MD/TXT；DOCX/PPTX 走 Tika）→ 切分（800/100 可配）→ 批量 embedding（≤10/批，重试 2 次）→ **单事务**写 doc(ACTIVE)+chunks(`?::vector`)+旧版 SUPERSEDED+task SUCCESS；失败仅 task FAILED（无 half 文档）。
4. 终态：`SUCCESS`（chunkCount/version）或 `FAILED`（failCode/retryable）；任务状态可查。
5. 删除/下架：`DELETE /internal/v1/rag/documents/{documentId}` 软删 + 删 chunk；课程下架由业务调用 `/internal/v1/rag/course-status` 标记 `onShelf=false`，检索过滤生效（SLO T+5min）。

### 8.2 检索与答疑编排

```text
chat(courseId?, question, accessibleCourseIds, traceId)
  → embed(question)（DashScope text-embedding-v3）
  → pgvector: SELECT chunk WHERE course_id IN accessibleCourseIds [AND courseId=过滤] ORDER BY embedding <=> :q LIMIT topK
  → if top1 similarity < threshold(0.5 可配) → 低置信路径（FAQ/未找到；写 low_confidence_queries；Redis 缓存）
  → prompt: system(只依据给定资料回答；无资料说不知道；必须引用 [docId#chunkNo]) + context(chunks) + question
  → DashScope chat(qwen-plus, temperature=0.2, max_tokens 可配)
  → parse answer；citations = 命中的 chunk（documentId/chunkId/courseId/title/similarity/snippet）
  → confidence = round(top1 similarity, 2)（可综合 topK 加权，实现固定口径）
  → 返回 answer/citations/confidence/fallback=false/model/latencyMs
```

- **引用强制**：生成后若无 citation 命中 → 视为不合格，降级为"未找到可靠内容"（不返回无引用 answer）。
- **模型名配置**：`app.ai.model.chat`/`app.ai.model.embedding`；禁止硬编码。

### 8.3 兜底矩阵（与 PRD §6.8 一致）

| 触发 | 行为 | fallbackType |
| --- | --- | --- |
| 检索 top1 < 阈值 | 返回 FAQ（课程级优先，其次全局）；无 FAQ → "未找到可靠内容，建议联系教师" | `FAQ` / `NONE`+text |
| 咨询/服务类意图（关键词检测） | 不检索、不调用模型，直接 FAQ（空库则"未找到可靠内容，建议联系教师"）；不写低置信缓存 | `FAQ` / `NONE` |
| DashScope 超时/5xx/熔断 | ai-service 返回 FAQ；业务侧若也失败 → 热门课程 + AI_BUSY | `FAQ`/`AI_BUSY`/`HOT_COURSE` |
| ai-service 不可达/业务侧熔断 | 业务侧直接返回热门课程 + AI_BUSY（不抛 5xx） | `AI_BUSY`/`HOT_COURSE` |
| Ollama（P1，可选） | 本地简化回答 + 引用 | `OLLAMA` |

### 8.4 低置信缓存（Redis）

- Key：`ai:lowconf:{courseId}:{sha256(normalized question)}`（指定课程）或 `ai:lowconf:global:{scopeHash}:{sha256(normalized question)}`（未指定课程；`scopeHash`=sorted(accessibleCourseIds) 的 sha256 前 16 hex，防跨可访问范围共享），TTL 10min，值为兜底响应 JSON（FAQ/未找到），避免重复打爆模型/检索。
- Redis 3.2 兼容（D-M1-20）：只用 `SETEX/GET`。

### 8.5 韧性参数（可配；默认值按 T2.14 实测调优，见 D-M2-11）

| 链路 | 超时 | 熔断 |
| --- | --- | --- |
| 业务→ai-service | connect 2s / read **25s**（覆盖 ai-service 内部模型 20s 超时 + 兜底返回） | failureRate 50%（滑动窗口 20，慢调用 **15s** 占比 50%），open 30s |
| ai-service→DashScope | connect 2s / read **20s** | failureRate 50%（窗口 20，慢调用 **15s** 占比 50%），open 30s |
| SSE（P1） | 首 token 3s / 总 60s / 心跳 15s | 同 chat |

> **同步钩子（T2.11/G5 修复）**：业务侧课程上下架 / 文档删除在 AFTER_COMMIT **异步派发**（有界线程池 + 短超时，失败 warn、无 outbox/重试）；T+5min/T+1min 属**尽力 SLO**，G7 书面接受；人工补偿方式见 `docs/evidence/M2-gate.md`。

### 8.6 可观测与安全

- traceId：业务→ai-service 请求体 `traceId` + `X-Trace-Id` header；ai-service MDC 透传，日志含 traceId/model/fallbackType/latency，**不打印完整用户 query 明文**（`query_preview` 截断 200 字符）。
- 指标（契约 §12.2 命名冻结）：`ai_chat_fallback_total{fallback_type}`、`ai_circuit_breaker_state{name}`、`rag_search_latency_seconds{course_id}`、`ai_chat_latency_seconds`。
- 安全：内部签名 HMAC + nonce Redis 去重 + ±5min 时间窗；密钥仅环境变量；ai-service 不连业务 MySQL；公开答疑仅本人（业务鉴权）。

## 9. 部署与配置

- `ai-service` 独立 Maven 工程 + 自备 `mvnw`；端口 8081；`application.yml` 读取环境变量：
  `DASHSCOPE_API_KEY`、`INTERNAL_SIGN_SECRET`、`PG_URL/PG_USER/PG_PASSWORD`、`REDIS_HOST/PORT/PASSWORD`、`app.ai.model.chat=qwen-plus`、`app.ai.model.embedding=text-embedding-v3`、`app.ai.rag.top-k=5`、`app.ai.rag.similarity-threshold=0.5`、`app.ai.rag.ef-search=40`、`app.ai.lowconf-cache-ttl-seconds=600`。
- 业务单体新增：`app.ai.base-url=http://127.0.0.1:8081`、`app.ai.connect-timeout-ms=2000`、`app.ai.read-timeout-ms=5000`、`app.ai.internal-sign.secret=${INTERNAL_SIGN_SECRET}`（`caller=business-monolith`）。
- 本地启动顺序：PG/Redis → ai-service → 业务单体 → 前端（Vite 代理）。
- `local` profile：kb 种子入库开关 `app.ai.kb-seed-enabled=true`（仅演示）；`prod` 关闭。

## 10. 验收标准（AC-M2，机械可验证）

| 编号 | 验收项 | 判据 |
| --- | --- | --- |
| AC-M2-01 | 引用强制 | 可答集回答 citations 非空且 documentId 属于可访问课程；无引用率 0 |
| AC-M2-02 | 阈值兜底 | 低于阈值 query 不生成实质回答，`fallbackType=FAQ` 或返回"未找到"；low_confidence_queries 落库 |
| AC-M2-03 | 入库幂等/版本 | 同 documentId+hash 重复入库返回同 taskId（当前 ACTIVE 真幂等；历史 SUPERSEDED 版本回退 A→B→A 时重新激活，不新增版本/chunk）；hash 变化 → version+1、旧版 SUPERSEDED、检索只命中新版；FAILED(retryable) 原地重跑；重启遗留 PROCESSING 恢复 FAILED/TIMEOUT/retryable |
| AC-M2-04 | 检索过滤 | 下架/删除后 T+5min/T+1min 检索不可返回；跨课程不可见 |
| AC-M2-05 | 降级可执行 | 模拟 DashScope 超时 → 熔断计数增加 → 返回 FAQ/AI_BUSY；traceId 可串联；主站核心 API 仍可用 |
| AC-M2-06 | 低置信缓存 | 同 query 短时间重复 → 命中 Redis 缓存，不重复调用模型（测试断言） |
| AC-M2-07 | 内部签名 | 时间窗/nonce/签名失败 → 2010/2011/2012；正确签名通过 |
| AC-M2-08 | 业务降级 | ai-service 关闭 → `/api/v1/ai/chat` 返回 200 + fallback（AI_BUSY/热门课程），不抛 5xx |
| AC-M2-09 | traceId | 业务→ai-service→日志 可串联；响应含 traceId |
| AC-M2-10 | 评测 | 100 条：可答集引用命中率 ≥90%、无引用 0；不可答集兜底正确率 ≥90%（口径见 eval 文档） |
| AC-M2-11 | 测试 | ai-service 单测+集成（真实 PG/Redis；DashScope 用可替换 Fake/测试 profile，另跑一次真实 API smoke）；业务侧契约测试；无 skip |
| AC-M2-12 | 构建 | 业务五条命令 + `cd ai-service && ./mvnw clean verify` 全绿；产物存在 |
| AC-M2-13 | SSE（P1） | 帧序 meta→token*→citation→done；error/heartbeat；断开停止生成 |
| AC-M2-14 | 前端 | 答疑页为对话流（气泡+页内历史，后端单轮）；可提问/展示引用/置信度/兜底提示/错误态；3003/429/降级文案正确；刷新清空历史（多轮持久化 P1） |

> **T2.14 实测结果（2026-12-03）**：P 集引用命中 **100%（74/74）**、P 无引用 **0%**、N 集兜底 **100%（26/26）**、E2E **5/5 PASS**（含停 ai-service 后 AI_BUSY+热门课程、业务主站 200）；详见 `docs/evidence/M2-eval-report.md`、`docs/evidence/M2-e2e.md`。

## 11. 测试策略

- **ai-service 单元**：chunk/parse、prompt 组装、引用解析、阈值判定、兜底选择、签名（HMAC/nonce）、低置信缓存 key/TTL。
- **ai-service 集成（真实 PG + Redis）**：入库幂等/版本/失败码、回退重新激活（A→B→A）、FAILED 原地重跑、重启 PROCESSING 恢复、HNSW 检索排序与过滤、删除/下架同步、低置信落库。
- **降级链路**：DashScope Fake（超时/5xx）→ 熔断 → FAQ；DashScope 真实 API smoke（`AI_REAL_API_SMOKE=true` 时执行，默认跳过不算 skip？——必须显式运行一次并留证据，不放在 CI 默认门禁）。
- **业务侧**：契约测试（正常/参数/权限/降级）、内部签名 mock、AI 不可达降级、traceId。
- **评测**：`docs/spec/M2-eval-set.md` 的 100 条 → 脚本输出引用命中率/兜底率/P95 延迟 → `docs/evidence/M2-eval-report.md`。
- **EXPLAIN**：PG 检索 SQL `EXPLAIN (ANALYZE, BUFFERS)`；业务新增查询附 EXPLAIN（契约 §5.2）。
- **禁止**：H2、mock 掉 PG/Redis 核心行为、`-DskipTests`（RED-05）。

## 12. 红线自查

| 红线 | 落点 | 状态 |
| --- | --- | --- |
| RED-01 | 不引入 Nacos/Gateway/Feign/Sentinel/Seata；Alibaba starter 的 Nacos 传递库需 exclude 或书面登记，不启用治理 | 任务 T2.1 |
| RED-02 | PG 独立库 `campuslearn_ai`，不与业务 MySQL 混合 | 已就绪 |
| RED-03 | ai-service 不连业务 MySQL；业务数据经内部签名接口 | 设计约束 |
| RED-04 | 不触碰订单唯一索引/幂等 | 遵守 |
| RED-05 | 五条 + ai-service 构建实跑，无 skip | 门禁要求 |
| RED-06 | DASHSCOPE/内部签名/PG 密码仅环境变量；日志不打印 key/密码 | 遵守 |
| RED-07 | 虚拟线程/ReentrantLock；不在 synchronized 内做 HTTP/DashScope/Redis 调用 | 编码审查项 |

## 13. 依赖、排期与审批

| 项 | 内容 |
| --- | --- |
| 环境 | ✅ 2026-12-02 就绪（PG+pgvector+Key+依赖缓存） |
| 契约 | ✅ v1.4：Implements §11.4–§11.9 + §6/§8/§9 实现状态；OpenAPI **v1.4.0（45 路径/53 操作）** 已同步 AI 答疑 + admin RAG/FAQ 路径 |
| M1.8 | 门禁未闭环（G4/G5/G7）；**排期 A：先收尾 M1.8 门禁再开始 M2 编码**（2026-12-02 用户批准） |
| 排期 | G1 ✅ 2026-12-02 → M1.8 G4/G5/G7（约 0.5–1d）→ ai-service 骨架+签名 1d → RAG 入库/检索 1.5d → 答疑/兜底 1d → 业务/前端 1d → 评测/演练/门禁 1d |
| 人工事项 | ① ✅ 审批 D-M2-01~09（2026-12-02）；② M1.8 G7 审批；③ 抽检 demo 语料；④ 评测集抽样（26+74）与 G7 发布审批 |

## 14. 已批准决策（同步 `docs/decisions.md` §3.3，2026-12-02 用户批准）

| 编号 | 决策 | 默认值 |
| --- | --- | --- |
| D-M2-01 | 版本锁定 | Alibaba 1.0.0-M6.1 + Spring AI 1.0.0-M6 + Boot 3.3.13 不变；Resilience4j 2.2.0；pgvector 0.8.7；embedding text-embedding-v3 1024 |
| D-M2-02 | 工程形态 | ai-service 独立 Maven 工程（自带 wrapper），端口 8081；不并入根聚合 |
| D-M2-03 | 数据归属 | RAG/FAQ/质量数据存 ai-service PG；业务主数据仍 MySQL；内部签名接口扩展（契约 v1.4） |
| D-M2-04 | 解析/切分 | PDF/MD/TXT P0；DOCX/PPTX 走 Tika；chunk 800/overlap 100 可配 |
| D-M2-05 | 检索/兜底阈值 | topK=5，similarity 阈值 0.5（可配）；FAQ→未找到两级兜底；低置信缓存 TTL 10min |
| D-M2-06 | 韧性参数 | 业务→AI connect2s/read5s，CB 50%/30s；AI→DashScope connect2s/read10s，CB 50%/30s |
| D-M2-07 | 语料策略 | `docs/kb/*.md` 6–12 篇 demo 语料（人类抽检）+ local 种子入库；正式链路仍走 OSS+admin ingest |
| D-M2-08 | P1 边界 | AI-07 SSE、Ollama、会话历史、质量台可视化、RAG-03 重排 = P1，不阻塞 M2 出口 |
| D-M2-09 ★ | RED-01 处置 | Alibaba starter 传递 Nacos 库优先 exclude 并验证；不可行则登记"仅库级传递、不启用治理"由人类确认 |

## 15. 变更记录

| 版本 | 日期 | 变更 | 审批 |
| --- | --- | --- | --- |
| v0.1 | 2026-12-02 | 初稿：M2 范围/架构/数据模型/内部契约/验收/决策（环境已实测就绪） | 待审批 |
| v0.2 | 2026-12-02 | G1 批准：D-M2-01~09 + 契约 v1.4 增量 + 范围；排期 A（先 M1.8 门禁后 M2 编码） | ✅ 用户批准 |


