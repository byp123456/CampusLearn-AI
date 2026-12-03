# self-M2-T2.4 编码自证 — RAG 入库管道（ai-service）

> 任务：M2 **T2.4** 入库管道（OSS 下载 → 解析 PDF/MD/TXT + DOCX/PPTX via Tika → 切分 800/100 → embedding 批处理 → 幂等/版本化写 PG → 任务状态）。
> 依据：`docs/spec/M2-ai-chat.md` v0.2 §6/§7.2/§8.1/§8.5/§9、`docs/plan/M2-tdd.md` T2.4、`Implements.md` v1.4 §2/§11.4/§11.5/§14、`AGENTS.md` §5/§6、`docs/evidence/self-M2-T2.1-T2.2.md`。
> 执行：编码 Agent（2026-12-02，Windows PowerShell 7，DSH danger-full-access）；**未 git commit**。
> 环境：`. .\scripts\mvn-env.ps1`（JDK 21.0.12.1 + `.env.local`），PG 18.7 + pgvector 0.8.7（`campuslearn_ai_test`），Redis db1，Fake EmbeddingModel（测试不调用外网）。

---

## 1. 交付结论（TL;DR）

- 新增内部接口 **`POST /internal/v1/rag/ingest`**（异步 200 + `{taskId,status}`）与 **`GET /internal/v1/rag/ingest/{taskId}`**（§11.5 字段），签名过滤器自动生效。
- 幂等/版本化按 **AC-M2-03** 落地：同 `documentId+contentHash` → 原 taskId 严格幂等（不重复解析/embedding）；hash 变化 → 新任务 version=旧 max+1，成功写入后旧 ACTIVE→`SUPERSEDED`、新→`ACTIVE`、旧 chunk 保留；失败 `FAILED` 只落任务（无 half doc/chunks），`retryable=true` 可原地重跑。
- 测试 **85 tests，0 fail/0 error/0 skip，BUILD SUCCESS**（原 41 tests 不回归；新增 44 tests：入库管道 42 + V2 迁移断言 2）。
- **V2 Flyway 迁移**（只加不删）：`ingest_tasks` 增加 `content_hash` 等 8 个请求快照/幂等列 + 部分唯一索引 `uk_ingest_tasks_document_hash`，用于同 hash 并发在 DB 层收敛（见 §4、§7）。
- 未决项见 §12：真实 DashScope 未调用、OSS 下载用本地 fixture、重启后 PROCESSING 无自动恢复、contentHash 回退语义、不同 hash 并发版本推进 vs 5001 的契约口径等。

---

## 2. 依赖确认（M6 BOM，坐标先验证存在再添加）

先用 `dependency:get` 实测三个 artifact 在 **1.0.0-M6** 存在（阿里云镜像可达，EXIT=0）：

```
> .\mvnw.cmd -B -q dependency:get "-Dartifact=org.springframework.ai:spring-ai-pdf-document-reader:1.0.0-M6"      → EXIT=0
> .\mvnw.cmd -B -q dependency:get "-Dartifact=org.springframework.ai:spring-ai-markdown-document-reader:1.0.0-M6" → EXIT=0
> .\mvnw.cmd -B -q dependency:get "-Dartifact=org.springframework.ai:spring-ai-tika-document-reader:1.0.0-M6"    → EXIT=0
```

`pom.xml` 只加坐标（**版本由 `spring-ai-bom:1.0.0-M6` 管理，未手写版本**），`dependency:tree` 回显：

```
[INFO] +- org.springframework.ai:spring-ai-pdf-document-reader:jar:1.0.0-M6:compile
[INFO] |  \- org.apache.pdfbox:pdfbox:jar:3.0.3:compile
[INFO] |     +- org.apache.pdfbox:pdfbox-io:jar:3.0.3:compile
[INFO] |     \- org.apache.pdfbox:fontbox:jar:3.0.3:compile
[INFO] +- org.springframework.ai:spring-ai-markdown-document-reader:jar:1.0.0-M6:compile
[INFO] |  \- org.commonmark:commonmark:jar:0.22.0:compile
[INFO] +- org.springframework.ai:spring-ai-tika-document-reader:jar:1.0.0-M6:compile
[INFO] |  +- org.apache.tika:tika-core:jar:3.0.0:compile
[INFO] |  \- org.apache.tika:tika-parsers-standard-package:jar:3.0.0:compile
```

结论：**PDF/MD/Tika reader 均存在，无需降级自研解析**（DOCX/PPTX 走 Tika，D-M2-04）；Tika 3.0.0 使 fat jar 约 **100MB**（见 §12 R-6）。

---

## 3. 交付文件清单（写作用域内：仅 `ai-service/**` + 本证据）

`git status --porcelain=v1 -uall -- ai-service`：**45 项 = 40 新增 + 5 修改**（`ai-service/target/**` 被 `.gitignore` 忽略）。

修改（5）：
```
 M ai-service/pom.xml
 M ai-service/src/main/java/com/campuslearn/ai/common/error/ErrorCode.java     # +3001/+5001
 M ai-service/src/main/resources/application.yml                              # ingest 配置 + 会话时区
 M ai-service/src/test/resources/application-test.yml                         # 测试放行回环 fixture
 M ai-service/src/test/java/com/campuslearn/ai/rag/RagSchemaMigrationTest.java# +2 V2 断言
```

新增（40）分类：

| 分类 | 文件 |
| --- | --- |
| 迁移 | `db/migration/V2__ingest_task_idempotency.sql` |
| 通用 | `common/error/BizException.java`、`GlobalExceptionHandler.java`、`common/time/IsoTimes.java` |
| 配置 | `config/RagIngestProperties.java` |
| API | `rag/ingest/api/RagIngestController.java`、`api/dto/{RagIngestRequest,ChunkStrategyRequest,RagIngestAcceptedResponse,RagIngestTaskStatusResponse}.java` |
| 领域/服务 | `rag/ingest/{FileType,IngestStatus,IngestFailCode,IngestFailureException,IngestTask,RagIngestService,RagIngestRegistrar,RagIngestProcessor,RagIngestExecutor,RagIngestWriteService,RagIngestRepository}.java` |
| 执行组件 | `chunk/TextChunker.java`、`download/{SourceDocumentDownloader,SourceUrlGuard,DownloadedDocument}.java`、`parse/{DocumentParser,ParsedDocument}.java`、`embed/ChunkEmbeddingService.java` |
| 测试 | `rag/ingest/{RagIngestApiContractTest,RagIngestServiceTest,RagIngestIntegrationTestBase}.java`、`chunk/TextChunkerTest.java`、`download/SourceDocumentDownloaderTest.java`、`parse/DocumentParserTest.java`、`embed/ChunkEmbeddingServiceTest.java`、`support/{FakeEmbeddingTestConfig,TestEmbeddingModel,LocalHttpFileServer,PdfFixtures,RagFixtures}.java` |

- **未修改**：`campuslearn-core/**`、根 `pom.xml`、`Implements.md`、`docs/spec/M2-*`、`docs/openapi/v1.yaml`、`docs/plan/M2-tdd.md`；未 `git add/commit`。
- 说明：执行期间工作区里 `campuslearn-core/**` 与 `docs/evidence/self-M2-T2.3.md` 出现改动（**T2.3 并行任务产出，非本任务**）；本任务只读未写。

---

## 4. 接口实现（对齐 `Implements.md` v1.4 §11.4/§11.5）

### 4.1 `POST /internal/v1/rag/ingest`（异步登记）

请求 DTO 逐字段校验（Jakarta Validation + 跨字段规则），成功 HTTP **200** + §1.2 包裹：

```json
{"code":0,"message":"OK","traceId":"trace-...","data":{"taskId":"rag-<32hex>","status":"PROCESSING"}}
```

| 字段 | 校验 |
| --- | --- |
| documentId/fileId/courseId | `@NotNull @Positive` |
| title | `@NotBlank @Size(max=255)` |
| sourceUrl | `@NotBlank @Size(max=1024) @Pattern(^https?://...)` |
| contentHash | `@Pattern(^[0-9a-f]{64}$)`：**裸 64 位小写 hex**（R-1 已拍板） |
| fileType | 枚举白名单 `PDF/MARKDOWN/DOCX/PPTX/TXT`（非法值 Jackson 异常 → 1001） |
| chunkStrategy | 可缺省；`size` 100–2000、`overlap` 0–500、且 `overlap < size`；缺省回退 `app.ai.chunk.*`=800/100 |
| traceId | `@NotBlank @Size(max=64)`，响应 `traceId` 与请求体一致 |

- 异步：登记事务提交后才提交虚拟线程执行（跨 IO 不在事务内，AGENTS §5.1）；业务侧 read 5s 内返回。
- 错误：`1001`（参数/切分策略）、`3001`（文档已 DELETED）、`5001`（登记并发冲突兜底，可重试）、`2010/2011/2012`（内部签名）。

### 4.2 `GET /internal/v1/rag/ingest/{taskId}`

返回 §11.5 全字段：`taskId/documentId/status/failCode/retryable/chunkCount/version/updatedAt`；
`updatedAt` 为 ISO-8601 带 `+08:00`（契约 §1.9，`IsoTimes`，DB 会话时区强制 `Asia/Shanghai`）。
错误：`1001`（taskId 格式非法，`^[A-Za-z0-9_-]{1,40}$`）、`3001`（任务不存在）。

### 4.3 V2 迁移（只加不删）

`V2__ingest_task_idempotency.sql`：`ingest_tasks` 增加 `file_id/file_type/source_url/title/content_hash/chunk_size/chunk_overlap/trace_id`，
新增 `uk_ingest_tasks_document_hash`（**部分**唯一索引 `(document_id, content_hash) WHERE content_hash IS NOT NULL`，兼容 V2 前存量 NULL 行）
与 `idx_ingest_tasks_document_version`。目的：① 同 hash 并发登记由 DB 收敛到同一任务；② 异步任务保存请求快照，线程/重启后不依赖入参。

`campuslearn_ai_test` 实测：

```
 installed_rank | version |       description       | success
              1 | 1       | rag schema              | t
              2 | 2       | ingest task idempotency | t

indexname                          | indexdef
ingest_tasks_pkey                  | CREATE UNIQUE INDEX ... (task_id)
uk_ingest_tasks_document_hash      | CREATE UNIQUE INDEX ... (document_id, content_hash) WHERE (content_hash IS NOT NULL)
idx_ingest_tasks_document_version  | CREATE INDEX ... (document_id, version)
...
(6 rows；ingest_tasks 共 19 列，V1 原 11 列全部保留)
```

自动化断言：`RagSchemaMigrationTest` 新增 2 tests（V1 版本仍可重复 migrate；V2 列/部分唯一索引/版本索引存在、同 doc+hash 第二次插入必冲突）。

---

## 5. 幂等 / 版本化实现（AC-M2-03）

### 5.1 登记事务（`RagIngestRegistrar`，同步短事务）

```text
1. 若 rag_documents 存在 documentId 的 DELETED 版本 → 3001（不登记）
2. 查 ingest_tasks(document_id, content_hash)：
   a. PROCESSING → 返回原 taskId（不重复调度）
   b. SUCCESS    → 返回原 taskId + SUCCESS（严格幂等，不重复解析/embedding）
   c. FAILED && retryable=true → UPDATE ... SET status='PROCESSING'（条件更新）
      原地重跑（taskId/version 不变，回 PROCESSING，完成后重新落定）
   d. FAILED && retryable=false → 返回原 taskId + FAILED（终态，需人工处置）
3. 无任务：version = max(rag_documents.version)+1；INSERT ingest_tasks ... ON CONFLICT DO NOTHING
   - 插入成功 → 异步调度
   - 插入失败（并发同 hash 被唯一索引裁决）→ 回查原任务返回原 taskId（严格幂等）
```

### 5.2 成功写入事务（`RagIngestWriteService`，单事务原子）

```text
SELECT ... FOR UPDATE（任务行）→ 非 PROCESSING 则跳过（防重复执行）
SELECT pg_advisory_xact_lock(document_id)          -- 同文档版本分配串行化
version = max(rag_documents.version)+1             -- 不同 hash 并发时后写者 version+1
INSERT rag_documents(status='ACTIVE', chunk_count) RETURNING id
batch INSERT rag_chunks(embedding ?::vector, metadata ?::jsonb)  -- 每块 chunk_no 0..n-1
UPDATE rag_documents SET status='SUPERSEDED' WHERE document_id=? AND status='ACTIVE' AND id<>新id
UPDATE ingest_tasks SET status='SUCCESS', chunk_count, version
```

失败路径：任意异常整体回滚 → 处理器捕获 → **独立短事务**只把任务置 `FAILED`（failCode/retryable/脱敏 error_message），
因此不会出现 half doc / 半套 chunk；旧版本 chunk 永远保留（仅 old ACTIVE→SUPERSEDED，检索只查 ACTIVE——T2.5 实现）。

**并发安全（实测）**：
- 同 hash 并发：`uk_ingest_tasks_document_hash` 唯一索引 + `ON CONFLICT DO NOTHING` 收敛 → 两请求返回同一 taskId，只执行一次（测试断言 embedding 次数/chunk 数不重复）。
- 不同 hash 并发：登记阶段各建任务；写入阶段 `pg_advisory_xact_lock(document_id)` 串行分配版本 → 两任务都 SUCCESS、版本 `{1,2}` 唯一、最终恰 1 个 ACTIVE + 1 个 SUPERSEDED（测试覆盖）。

---

## 6. 异步执行管道与失败码映射（`RagIngestProcessor`）

```text
下载(sourceUrl, Java HttpClient) → 解析(PDF/MD/TXT/DOCX/PPTX) → TextChunker(800/100)
→ 批量 embedding(≤10/批, 失败重试 2 次) → 单事务写 doc+chunks+old SUPERSEDED+task SUCCESS
```

| 阶段 | 触发 | failCode | retryable | 说明 |
| --- | --- | --- | --- | --- |
| 下载 | HTTP 4xx（含 404） | `STORAGE_FAILED` | false | 资源不存在，重试无意义 |
| 下载 | HTTP 5xx / 连接 IO 失败 | `STORAGE_FAILED` | true | 存储/网络瞬态 |
| 下载 | connect/read 超时 | `TIMEOUT` | true | connect 2s / read 30s 可配 |
| 下载 | 超大小上限 / 非 http(s) / 回环私网 / 重定向 | `STORAGE_FAILED` | false | 安全或输入不可恢复 |
| 解析 | 坏 PDF/空内容/编码异常/超 chunk 上限 | `PARSE_FAILED` | false | 需人工检查源文件 |
| embedding | 首次+重试 2 次仍失败 | `EMBEDDING_FAILED` | true | 可原地重跑 |
| embedding | 返回数量/维度非法（≠1024） | `EMBEDDING_FAILED` | false | 模型/配置错误重试无意义 |
| 写入 | DB/序列化等未预期异常 | `STORAGE_FAILED` | true | 事务回滚，无 half 数据 |

- 任务终态必落库；后台 worker 顶层捕获 `Throwable` 并 error 日志（**不吞异常**），DB 只存 ≤500 字符单行脱敏文案，完整堆栈仅日志（含 MDC traceId）。
- 虚拟线程执行器 `RagIngestExecutor`：`newVirtualThreadPerTaskExecutor` + `Semaphore(4)` 限流，`@PreDestroy shutdownNow`；无 `synchronized` 阻塞 IO（RED-07）。

### 6.1 下载安全（SSRF 基础防护，`SourceUrlGuard`/`SourceDocumentDownloader`）

1. 仅允许配置的 scheme（默认 `http,https`），禁止 `file://` 等；URL 必须含 host；拒绝 userinfo；
2. `allow-private-addresses=false`（**生产默认**）时解析主机名，任一地址为回环/任意本地/链路本地/站点本地/多播/IPv6 unique-local/CGNAT 100.64/10 → 拒绝；
3. `HttpClient.Redirect.NEVER`（禁止 302 跳转绕过首跳校验）；
4. 最大文件 20MB：Content-Length 预检 + 流式读取硬上限双保险；connect 2s / read 30s 可配；
5. 局限（已注释）：DNS 重绑定 / 出口网关级防护不在本任务范围；test profile 仅因本地 JDK HttpServer fixture 打开 `allow-private-addresses=true`（生产 yml 为 false，且单测断言默认拒绝行为）。

---

## 7. 配置新增（不改 health 语义）

| 键 | 默认 | 说明 |
| --- | --- | --- |
| `app.ai.rag.ingest.max-file-bytes` | `20971520`（20MB） | 单文档上限 |
| `app.ai.rag.ingest.connect-timeout-millis` | `2000` | HTTP connect 超时 |
| `app.ai.rag.ingest.read-timeout-millis` | `30000` | HTTP read 超时 |
| `app.ai.rag.ingest.allowed-schemes` | `http,https` | 下载协议白名单 |
| `app.ai.rag.ingest.allow-private-addresses` | `false` | SSRF：生产禁止私网/回环 |
| `app.ai.rag.ingest.max-chunks` | `5000` | 单文档 chunk 上限（防炸库） |
| `app.ai.chunk.size/overlap` | `800/100`（沿用 T2.1） | 缺省切分参数，已绑定生效（测试断言） |
| `spring.datasource.hikari.connection-init-sql` | `SET TIME ZONE 'Asia/Shanghai'` | 契约 §1.9 时间口径 |

health/actuator/签名语义**未修改**（原 health 测试 5+1 项全绿）。

---

## 8. 命令回显：`cd ai-service; .\mvnw.cmd clean verify`（EXIT=0）

```
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.AiServiceApplicationTests
[INFO] Tests run: 3,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.dependency.NacosExclusionTest
[INFO] Tests run: 1,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.health.HealthControllerTest
[INFO] Tests run: 4,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.health.HealthServiceTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.sign.InternalSignatureFilterTest
[INFO] Tests run: 6,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.sign.InternalSignStringsTest
[INFO] Tests run: 7,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.chunk.TextChunkerTest
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.download.SourceDocumentDownloaderTest
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.embed.ChunkEmbeddingServiceTest
[INFO] Tests run: 6,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.parse.DocumentParserTest
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.RagIngestApiContractTest
[INFO] Tests run: 9,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.RagIngestServiceTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.RagSchemaMigrationTest
[INFO] Tests run: 85, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: ...\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time: 56.516 s
```

- 0 fail / 0 error / **0 skip**；无 `-DskipTests`；全部真实 PG test 库（Flyway V1+V2）+ 真实 Redis db1（契约测试走真实签名过滤器 nonce）+ Fake EmbeddingModel（不调用外网）；禁止 H2。
- 基线 41 tests 无回归（原 `RagSchemaMigrationTest` 10 → 12 为新增 V2 断言）；**新增 44 tests**（入库 42 + schema 2）。

### 8.1 新增测试清单（44）

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `RagIngestApiContractTest` | 5 | 正常入库 200 → 轮询 GET SUCCESS（全字段/ISO+08:00/chunkCount）；参数 1001（hash 带前缀、overlap≥size、非法 fileType、缺 traceId、负 ID、ftp URL）；未签名 2010；任务不存在 3001 + taskId 格式 1001；DELETED 文档 3001；同 hash 重放同 taskId |
| `RagIngestServiceTest` | 9 | ①同 hash 严格幂等（同 taskId/不重复 embedding/不重复 chunk）②hash 变化 version+1、旧 SUPERSEDED、旧 chunk 保留、新版 ACTIVE ③坏 PDF→PARSE_FAILED 不可重试且无 half 写入 ④下载 404→STORAGE_FAILED 不可重试 ⑤embedding 失败 3 次调用→FAILED/retryable，恢复后原地重跑同一 taskId/version ⑥同 hash 并发→唯一索引收敛同一 taskId、只执行一次 ⑦不同 hash 并发→advisory lock 分配 {1,2} 版本、恰 1 ACTIVE ⑧DELETED→3001 ⑨切分策略缺省 800/100、显式生效、越界 1001 |
| `TextChunkerTest` | 7 | 800/100 多块；空/null/纯空白→空；长段落硬切（2000→800/800/600 且重叠一致）；句子边界；段落边界；CRLF 归一；非法参数 |
| `DocumentParserTest` | 6 | PDFBox 代码生成 PDF；Markdown（正文+标题回填）；TXT(BOM)；DOCX via Tika；坏 PDF→PARSE_FAILED；空/纯空白/空类型 |
| `SourceDocumentDownloaderTest` | 10 | 默认阻断回环/localhost（SSRF）；file:// 拒绝；放行私网下载；404 不可重试；5xx 可重试；超大小；超时 TIMEOUT；不跟随 302；生产默认值断言（20MB/2s/30s/false） |
| `ChunkEmbeddingServiceTest` | 5 | 批量 ≤10（25→10/10/5）；空输入不调模型；失败重试 1 次后成功；重试耗尽 3 次调用→EMBEDDING_FAILED retryable；维度 512→不可重试 |
| `RagSchemaMigrationTest`（+2） | 2 | Flyway V2 已应用、8 新列/部分唯一索引/版本索引；同 doc+hash 二次插入唯一冲突 |

---

## 9. chunk 数量样例（800/100，纯函数 `TextChunker`，与集成测试同一 fixture 生成器）

Fixture 内容由 `RagFixtures` 生成（与集成测试一致），直接运行 `TextChunker.split` 输出：

```
Markdown 语料 (size=800, overlap=100)：
topic              | chars | chunks | 各块长度
Java 并发           | 1508  | 3      | 783,793,127
数据结构与算法       | 1508  | 3      | 783,793,127
MySQL 性能优化       | 1583  | 3      | 702,716,360
Redis 缓存           | 1533  | 3      | 797,797,133
RAG 向量检索         | 1533  | 3      | 797,797,133
Vue TypeScript      | 1683  | 3      | 750,756,372
TXT 纯文本笔记       | 268   | 1
无边界长段落 2000 字符 -> 3 chunks (800,800,600 硬切)
纯空白 -> 0 chunks
```

→ 每块 ≤800 且优先句子/段落边界；1508 字符 3 块 = 1508 + 2×100 overlap ≈ 1703（trim 后实际 1703）；
集成测试中 `task.chunkCount == rag_chunks 行数 == embedding 文本条数`（每 chunk 恰好一次 embedding）。

---

## 10. SQL EXPLAIN 证据（新增查询；样本在事务内 ROLLBACK，未污染测试库）

样本：2001 行 `ingest_tasks`、1000 文档×2 版本 `rag_documents`、样例 chunk；`ANALYZE` 后 `EXPLAIN (ANALYZE, BUFFERS)`：

**① task 查询（GET 任务状态）→ 主键索引**
```
Index Scan using ingest_tasks_pkey on ingest_tasks (actual time=0.008..0.008 rows=1.00 loops=1)
  Index Cond: ((task_id)::text = 'rag-explain-sample0000000000000001'::text)
  Execution Time: 0.017 ms
```

**② 幂等查询 `document_id AND content_hash` → 索引过滤（document_id 高度选择性）**
```
Index Scan using idx_ingest_tasks_document_version on ingest_tasks (actual time=0.012..0.013 rows=1.00 loops=1)
  Index Cond: (document_id = 994000001)
  Filter: ((content_hash)::text = 'aaaa...'::text)
  Execution Time: 0.019 ms
```
说明：真实工作中每个 documentId 任务数极少，规划器选择 `(document_id,version)` 前缀更窄的索引 + hash 过滤（均 1 行/0.019ms）；
`uk_ingest_tasks_document_hash` 作为**并发正确性约束**在 DB 层生效（唯一冲突/并发收敛由 `RagIngestServiceTest` 与 `RagSchemaMigrationTest` 实测，而非依赖查询计划）。
若后续任务查询量级变化，可考虑去掉冗余 `idx_ingest_tasks_document_version` 或改为 `(document_id, version DESC)`（T2.5/审查再评估）。

**③ 版本分配 `COALESCE(MAX(version),0)` → 唯一约束反向 Index Only Scan**
```
Result (actual time=0.066..0.067 rows=1.00 loops=1)
  InitPlan 1
    ->  Limit (actual time=0.062..0.063 rows=1.00 loops=1)
          ->  Index Only Scan Backward using uk_rag_documents_document_version on rag_documents
                Index Cond: (document_id = 996000001)
  Execution Time: 0.076 ms
```

**④ 按 document_id+version 查版本 → 唯一约束**
```
Index Scan using uk_rag_documents_document_version on rag_documents (actual time=0.004..0.004 rows=1.00 loops=1)
  Index Cond: ((document_id = 996000001) AND (version = 2))
  Execution Time: 0.010 ms
```

**⑤ 旧 ACTIVE→SUPERSEDED 更新 → 唯一约束 Bitmap + 过滤**
```
Update on rag_documents (actual time=0.024..0.024 rows=0.00 loops=1)
  InitPlan 1 -> Index Scan using uk_rag_documents_document_version ...
  ->  Bitmap Heap Scan on rag_documents  Recheck Cond: (document_id = 996000001)
        Filter: ((id <> ...) AND ((status)::text = 'ACTIVE'::text))
  Execution Time: 0.167 ms
```

**⑥ chunk 插入校验（FK→rag_documents + UNIQUE(rag_document_id,chunk_no) + vector(1024) 写入）**
```
Insert on rag_chunks (actual time=0.250..0.250 rows=0.00 loops=1)
  ->  Index Scan using uk_rag_documents_document_version on rag_documents (rows=1.00)
  Trigger for constraint fk_rag_chunks_document: time=0.068 calls=1
  Execution Time: 0.329 ms
```
→ FK 触发器执行 = chunk 归属文档必须存在；`UNIQUE(rag_document_id, chunk_no)` 与 `vector(1024)` 类型转换在 INSERT 时校验（`?::vector` 文本写入）。
说明：小样本未写 HNSW 检索计划（T2.5 范围）；本次未新增/修改检索 SQL。

---

## 11. 关键实现选择（供 G4/G5 复核）

1. **V2 迁移而非改 V1**：V1 已由 T2.2 在测试库应用，修改会破坏 Flyway checksum；V2 只加列/索引。`ingest_tasks` 加 `content_hash` 是“失败任务严格幂等 + 原地重跑”所必需（V1 无 hash 列）。
2. **同 hash 并发**：DB 唯一索引 + `ON CONFLICT DO NOTHING`，冲突方回查返回原 taskId（契约 §11.4 幂等规则 1/4 的“同一任务”语义）。
3. **不同 hash 并发**：异步阶段无法同步返回 5001，故写入阶段用 `pg_advisory_xact_lock(document_id)` + `max(version)+1` 自动推进版本（契约 §11.4 规则 4 允许“按并发版本规则处理”）；CI 测试覆盖两任务均成功/版本唯一/仅 1 ACTIVE。
4. **chunk 顺序与完整性**：单事务先插 doc 再 batch 插 chunks 再旧版 SUPERSEDED 再任务 SUCCESS；主键 FK 级联，旧版 chunk 不删除（供审计），检索层 T2.5 只查 ACTIVE。
5. **时间口径**：`updatedAt` 一律 `Asia/Shanghai` ISO offset；Hikari `connection-init-sql` 固定会话时区，避免裸 LocalDateTime 时区歧义。
6. **模型名/维度**：embedding 走注入的 `EmbeddingModel`（生产 DashScope text-embedding-v3，配置在 `spring.ai.dashscope.embedding.options.model/dimensions`），1024 维由 `ChunkEmbeddingService.EMBEDDING_DIMENSIONS` 校验并与 `vector(1024)` 对齐；无硬编码模型名。
7. **虚拟线程**：`newVirtualThreadPerTaskExecutor` + Semaphore(4)；失败重试为短固定退避（100/200ms），未引入重型重试组件；无 `synchronized` 包裹 IO（RED-07）。

---

## 12. 未决项 / 风险（交 Lead / G4/G5 / 后续任务）

| 编号 | 项 | 影响/建议 |
| --- | --- | --- |
| R-1 | **真实 DashScope embedding 未调用**：测试全部使用确定性 Fake（1024 维，不联网）；真实 `text-embedding-v3` 仅 T2.1 环境实测过 HTTP 200 | T2.14/门禁需显式跑一次真实 API smoke（`AI_REAL_API_SMOKE` 口径），不放进默认单测；当前无法证明真实模型与 Fake 行为一致 |
| R-2 | **OSS 下载以本地 JDK HttpServer fixture 替代**：未对真实 OSS 公网 URL 演练；下载器**禁止跟随重定向**（安全），若 OSS 直链返回 302 会失败 | 业务侧需提供稳定 https 直链；T2.11/T2.14 用真实 OSS 跑通并留证 |
| R-3 | **重启后遗留 PROCESSING 任务无自动恢复**：进程崩溃/重启后任务停在 PROCESSING，无启动扫描/对账 | 当前仅日志可查；建议 T2.11 或 M2 收尾加“启动扫描 + 超时任务置 FAILED(retryable)”或定时对账（未做，避免超出 T2.4 范围） |
| R-4 | **contentHash 回退语义**：A→B→A 时严格幂等返回 A 的旧 taskId（SUCCESS），**不会重新激活**旧版本（当前 ACTIVE 仍为 B）；与契约“始终返回原 taskId（严格幂等）”字面一致，但检索内容可能与业务文件不一致 | 建议 T2.11 删除/恢复语义评审时决定是否扩展“re-activate 旧版本”；已在代码注释/证据登记 |
| R-5 | **不同 hash 并发契约口径**：实现为 advisory lock 自动版本推进（后写者 version+1 并 SUPERSEDE 先写者），而非 §11.4 规则 4 字面“冲突方返回 5001”（异步阶段无法同步返回 5001）；任务卡允许“按并发版本规则处理” | 若 G4/G5 严格按 5001 验收，需 Lead 裁决；当前行为一致性更强（两版本都不丢） |
| R-6 | **Tika 3.0.0 体积**：fat jar ≈100MB（Tika parsers standard package 传递 POI/PDFBox 等） | 若部署镜像大小敏感，可把 DOCX/PPTX 解析拆成可选 profile/模块（P1）；D-M2-04 已明确 Tika 方案 |
| R-7 | **Markdown reader 标题语义**：M6 `MarkdownDocumentReader` 把标题放 `metadata.title`、正文不含标题；已在 `DocumentParser` 回填为“标题+正文”段 | 纯一级标题且其下无正文的标题仍可能丢失（无正文可挂载）；演示语料 `docs/kb` 应保证标题下有正文 |
| R-8 | **Spec §6.3 未列 V2 新列**：`ingest_tasks` 增 8 列与部分唯一索引属“只加不删”的实现补充，但 M2 Spec 数据模型文本未同步（本任务禁止改 spec） | 建议 G8 沉淀时由 Lead 决定是否把 V2 增量回填 `docs/spec/M2-ai-chat.md` §6.3 / `Implements.md` |
| R-9 | **查询计划**：幂等查询当前命中 `(document_id,version)` 索引 + hash 过滤，而非部分唯一索引（见 §10②） | 性能等价（1 行/0.019ms）；如审查要求唯一索引直接命中，可删除冗余 `idx_ingest_tasks_document_version` 后复测（T2.5 一并评估） |

> 本任务**不触碰**：SLO/删除同步（T2.11）、检索（T2.5）、FAQ（T2.12）、health 语义、业务单体 `campuslearn-core/**`。

---

## 13. 结论

- T2.4 交付完成：接口、幂等/版本化、异步管道、失败码/retryable、SSRF/大小/超时防护、测试与 EXPLAIN 证据齐备；`clean verify` **85 tests 全绿**、0 skip、原 41 tests 无回归。
- **可继续 T2.5**：`rag_documents(ACTIVE)` + `rag_chunks(embedding vector(1024), metadata JSONB)` 数据与索引已按 Spec 可用；T2.5 检索按 `status='ACTIVE'` + `course_id` 过滤即可，并需按 `docs/evidence/self-M2-T2.1-T2.2.md` R-3 在真实数据量复测过滤检索 EXPLAIN/ef_search。

---

## T2.4 修复轮（回退重新激活 + 重启恢复）

> 触发：G5 复核指出 T2.4 两个语义缺陷 —— **R-5** contentHash 回退 A→B→A 不重新激活（旧 hash 的 task 被 `uk_ingest_tasks_document_hash` 永久复用，A 版本仍 SUPERSEDED、B 仍 ACTIVE → 检索命中错误内容）；**R-3** 服务重启后未完成的 PROCESSING 任务永久悬挂（无恢复/无标记）。
> 执行：编码 Agent（2026-12-03，Windows PowerShell 7，DSH danger-full-access）；**未 git commit**；写作用域仅 `ai-service/**` + 本证据追加，未改 `campuslearn-core/**`、`Implements.md`、`docs/spec/M2-*`、`docs/openapi/v1.yaml`。
> 验证：`cd ai-service; .\mvnw.cmd clean verify` → **Tests run: 90, Failures: 0, Errors: 0, Skipped: 0 / BUILD SUCCESS / 54.981 s**（原 85 tests 无回归，新增 5 tests）。

### 1. 修复 R-5：A→B→A 幂等回放重新激活

**缺陷链路**：`ingest A` → taskA(SUCCESS, version=1)、doc v1 ACTIVE；`ingest B`（新 hash）→ taskB(SUCCESS, version=2)、doc v2 ACTIVE + v1 SUPERSEDED；再次 `ingest A`（同 documentId+contentHash）命中唯一索引 → 直接返回 taskA/SUCCESS，但**版本状态未回切**（v1 仍 SUPERSEDED、v2 仍 ACTIVE）；T2.5 检索只查 ACTIVE → 命中 B 的内容，与业务侧“已回退到 A”的文件不一致。

**修复实现**（`RagIngestRegistrar.register`：登记事务内、`repository.lockDocument(documentId)` 之后）：

1. 新增 `RagIngestRepository.findDocumentVersionStatus(documentId, version)`：按 `(document_id, version)` 唯一约束索引查 `rag_documents.status`；
2. task 为 `FAILED && retryable` → 维持原「原地重置 PROCESSING 重跑」（taskId/version 不变）；
3. task 为 `SUCCESS` → 按该 task.version 对应版本状态区分：
   - `ACTIVE` → **真正幂等回放**：返回原 taskId + SUCCESS，`scheduleExecution=false`（不调度执行）；
   - `SUPERSEDED` → **重新激活该版本**：新增 `RagIngestRepository.reactivateDocumentVersion(documentId, version)` 在同一事务内执行两条 UPDATE —— ① `UPDATE rag_documents SET status='SUPERSEDED' WHERE document_id=? AND status='ACTIVE' AND version <> ?`（停用当前 ACTIVE 版本）② `UPDATE rag_documents SET status='ACTIVE' WHERE document_id=? AND version=? AND status='SUPERSEDED'`（激活目标版本）；**不新增 task/version/chunk、不重新下载/解析/embedding**，返回原 taskId + SUCCESS、`scheduleExecution=false`；两版本 chunk 均保留（chunk 总数不变），同一 documentId 任一时刻恰一个 ACTIVE；
   - `DELETED` → 3001（与入口顶层 DELETED 检查一致，防御性兜底）；版本行缺失（V2 前存量任务数据）→ WARN 并按幂等回放返回原状态（无法安全重新激活）；
   - task 为 `PROCESSING` / `FAILED 不可重试` → 维持原逻辑。
4. **加锁顺序统一（避免 ABBA 死锁）**：`register` 先取 `pg_advisory_xact_lock(document_id)` 再判定/回放任务与版本行；`RagIngestWriteService.writeSuccess` 由原「任务行锁 → 文档锁」调整为「文档锁 → 任务行锁」（先无锁读快照取 documentId，再锁文档，再 `SELECT ... FOR UPDATE` 任务行）。A→B→A 的「读版本状态 + 切换 ACTIVE/SUPERSEDED」与并发的版本成功写入由同一把文档锁串行化。
5. 仅更新代码注释/契约注释（`RagIngestRegistrar`/`RagIngestRepository`/`RagIngestWriteService` 类注释 + `RagIngestAcceptedResponse` 契约注释说明回放语义）；**`Implements.md` 未改**，契约文字由 Lead 回填。

**A→B→A 用例说明（真实 PG test 库 + 本地 HttpServer fixture + 确定性 Fake EmbeddingModel，新增 `RagIngestReactivationTest` 3 tests）**：

| 用例 | 场景 | 关键断言 |
| --- | --- | --- |
| `replaySupersededHashReactivatesVersion` | A 成功(v1 ACTIVE) → B 成功(v2 ACTIVE, v1 SUPERSEDED) → 再次上报 A | 返回 A 原 taskId + SUCCESS；v1 重新 ACTIVE、v2 SUPERSEDED、同文档恰 1 ACTIVE；embedding 调用数/chunk 总数/rag_documents 数/ingest_tasks 数全部不变（不重跑、不新增 version/chunk/task）；两版本各自 chunk 数不变；A/B 任务均 SUCCESS |
| `repeatedReplayOfReactivatableHashIsStable` | A→B→A 后连续回放 A 3 次 | 每次同 taskId/SUCCESS；v1 仍 ACTIVE、v2 仍 SUPERSEDED；任务行 `updated_at` 不变（回放不写任务行）；chunk/embedding 计数不变 |
| `replayTogglesActiveVersionBothWays` | A→B→A→B→A | 回到 B 返回 B 原 taskId 且 B 版本重新 ACTIVE；可反复切换生效版本，两版本 chunk 保留、chunk 总数/embedding 次数/任务数/版本数不变 |

### 2. 修复 R-3：重启恢复（PROCESSING 不悬挂）

**缺陷**：`PROCESSING` 只存在于执行线程内存态；进程崩溃/重启后线程已不存在，任务永远不会再被推进，查询接口永久返回 PROCESSING，且同 hash 再次登记会因“已有任务”幂等返回 PROCESSING 而无法重试。

**修复实现**：新增 `rag/ingest/RagIngestRecovery`（`@Component` + `@EventListener(ApplicationReadyEvent.class)`，Spring 上下文就绪后执行一次）：

```sql
UPDATE ingest_tasks
   SET status='FAILED', fail_code='TIMEOUT', retryable=TRUE,
       error_message='服务重启中断，可重试（可能已部分执行）', updated_at=CURRENT_TIMESTAMP
 WHERE status='PROCESSING'
```

- `RagIngestRepository.failStaleProcessingTasks(errorMessage)` 执行上述条件 UPDATE，返回落定任务数；日志只记数量（`startup recovery: marked N stale PROCESSING ingest task(s) as FAILED/TIMEOUT retryable=true` / 无遗留时 INFO），**不打印堆栈/URL/密钥**，错误文案为固定单行脱敏短句（≤500 字符，明确“可能已部分执行”）；
- **语义闭环**：落定为 FAILED(retryable=true) 后，同一 `documentId+contentHash` 再次登记会走 `RagIngestRegistrar` 的“FAILED retryable 原地重置 PROCESSING 重跑”（taskId/version 不变，无需业务侧重创建）；
- **不会产生半成品文档**：成功写入本为单事务（doc+chunks+旧版 SUPERSEDED+任务 SUCCESS，见 `RagIngestWriteService`），进程崩溃时未提交事务已被 PG 回滚；恢复只更新 `ingest_tasks`，不触碰 `rag_documents`/`rag_chunks`；
- **幂等/隔离**：单条条件 UPDATE 只匹配 `status='PROCESSING'`，SUCCESS/FAILED 终态任务不受影响；重复调用结果一致。测试基类每用例前后清空 RAG 表，且启动事件只在每个 Spring 测试上下文启动时触发一次，既有 85 tests 无回归。

**恢复用例说明（新增 `RagIngestRecoveryTest` 2 tests）**：

| 用例 | 场景 | 关键断言 |
| --- | --- | --- |
| `staleProcessingTaskRecoveredAndRerunsOnSameHash` | 直接 SQL 插入一条 `PROCESSING` 任务（含 file_type/source_url/content_hash/chunk_size 快照）→ 调用 `recoverStaleProcessingTasks()` | 返回 1；行变为 FAILED / TIMEOUT / retryable=true / `error_message='服务重启中断，可重试（可能已部分执行）'`、chunk_count=0，无 doc/chunk；随后同 hash 登记返回**同一 taskId + PROCESSING**（原地重跑）→ 轮询 SUCCESS、version=1、chunkCount>0、仅 1 条任务/1 个 ACTIVE 版本；再次恢复返回 0（no-op） |
| `recoveryOnlyAffectsProcessingTasks` | 直接 SQL 插入 SUCCESS / FAILED(PARSE_FAILED, retryable=false) / FAILED(TIMEOUT, retryable=true) 三条终态任务 → 连续调用恢复 2 次 | 两次均返回 0；三条任务 status/fail_code/retryable/error_message 逐项不变（恢复只匹配 PROCESSING） |

### 3. 新增测试（5）与总数

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `RagIngestReactivationTest`（新增） | 3 | A→B→A 重新激活、连续回放幂等、A→B→A→B→A 双向切换（上表） |
| `RagIngestRecoveryTest`（新增） | 2 | 重启恢复落定 + 同 hash 原地重跑、恢复幂等且只影响 PROCESSING（上表） |

→ 原 85 tests 无回归；**总计 90 tests（+5）**，0 fail / 0 error / **0 skip**（未使用 `-DskipTests`），全部真实 PG test 库（Flyway V1+V2）+ 真实 Redis db1 + Fake EmbeddingModel（不调用外网）。

### 4. 命令回显：`cd ai-service; .\mvnw.cmd clean verify`（EXIT=0）

```
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.AiServiceApplicationTests
[INFO] Tests run: 3,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.dependency.NacosExclusionTest
[INFO] Tests run: 1,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.health.HealthControllerTest
[INFO] Tests run: 4,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.health.HealthServiceTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.sign.InternalSignatureFilterTest
[INFO] Tests run: 6,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.internal.sign.InternalSignStringsTest
[INFO] Tests run: 7,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.chunk.TextChunkerTest
[INFO] Tests run: 10, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.download.SourceDocumentDownloaderTest
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.embed.ChunkEmbeddingServiceTest
[INFO] Tests run: 6,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.parse.DocumentParserTest
[INFO] Tests run: 5,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.RagIngestApiContractTest
[INFO] Tests run: 3,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.RagIngestReactivationTest
[INFO] Tests run: 2,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.RagIngestRecoveryTest
[INFO] Tests run: 9,  Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.ingest.RagIngestServiceTest
[INFO] Tests run: 12, Failures: 0, Errors: 0, Skipped: 0 -- com.campuslearn.ai.rag.RagSchemaMigrationTest
[INFO]
[INFO] Results:
[INFO]
[INFO] Tests run: 90, Failures: 0, Errors: 0, Skipped: 0
[INFO]
[INFO] Building jar: ...\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  54.981 s
[INFO] Finished at: 2026-12-03T00:00:27+08:00
```

### 5. 运行日志回显（修复语义可观测）

```
# 启动恢复（ApplicationReadyEvent：每个 Spring 测试上下文启动时执行一次；无遗留任务时 INFO）
INFO ... c.c.ai.rag.ingest.RagIngestRecovery : startup recovery: no stale PROCESSING ingest task
WARN ... c.c.ai.rag.ingest.RagIngestRecovery : startup recovery: marked 1 stale PROCESSING ingest task(s) as FAILED/TIMEOUT retryable=true

# A→B→A 重新激活（真实 PG，测试 docId=930000001/930000101/930000201）
INFO ... c.c.ai.rag.ingest.RagIngestRegistrar : ingest replay re-activated superseded version taskId=rag-913f10a5aefa48ffac88c0e0809e7171 documentId=930000001 version=1
INFO ... c.c.ai.rag.ingest.RagIngestRegistrar : ingest replay re-activated superseded version taskId=rag-7d9ef2a177154c8cae96d5642c9c7500 documentId=930000201 version=1
INFO ... c.c.ai.rag.ingest.RagIngestRegistrar : ingest replay re-activated superseded version taskId=rag-67f11f2207a642b1b24ed11e1a281bda documentId=930000201 version=2
INFO ... c.c.ai.rag.ingest.RagIngestRegistrar : ingest replay re-activated superseded version taskId=rag-7d9ef2a177154c8cae96d5642c9c7500 documentId=930000201 version=1
INFO ... c.c.ai.rag.ingest.RagIngestRegistrar : ingest replay re-activated superseded version taskId=rag-d833c90686964d9296a3b4cef4f916ed documentId=930000101 version=1
```

### 6. EXPLAIN 证据（修复轮新增/修改的 4 条 SQL）

样本数据构造在测试库**同一事务内**（`rag_documents` 1000 文档 × 2 版本、`ingest_tasks` 2000 行含 3 条 PROCESSING），`ANALYZE` 后 `EXPLAIN (FORMAT TEXT)`，最后 **ROLLBACK**（未污染测试库）：

```
[SQL-1] findDocumentVersionStatus（SUCCESS 回放查版本状态）→ (document_id,version) 唯一约束索引
Index Scan using uk_rag_documents_document_version on rag_documents  (cost=0.28..8.30 rows=1 width=9)
  Index Cond: ((document_id = 995000777) AND (version = 2))

[SQL-2] reactivateDocumentVersion 步骤1（停用其他 ACTIVE 版本）→ 唯一约束 Bitmap + 过滤
Update on rag_documents  (cost=4.29..11.16 rows=0 width=0)
  ->  Bitmap Heap Scan on rag_documents  (cost=4.29..11.16 rows=1 width=64)
        Recheck Cond: (document_id = 995000777)
        Filter: ((version <> 1) AND ((status)::text = 'ACTIVE'::text))
        ->  Bitmap Index Scan on uk_rag_documents_document_version  (cost=0.00..4.29 rows=2 width=0)
              Index Cond: (document_id = 995000777)

[SQL-3] reactivateDocumentVersion 步骤2（激活目标版本）→ 唯一约束索引
Update on rag_documents  (cost=0.28..8.31 rows=0 width=0)
  ->  Index Scan using uk_rag_documents_document_version on rag_documents  (cost=0.28..8.31 rows=1 width=64)
        Index Cond: ((document_id = 995000777) AND (version = 1))
        Filter: ((status)::text = 'SUPERSEDED'::text)

[SQL-4] failStaleProcessingTasks（启动恢复扫描）→ (status,created_at) 索引
Update on ingest_tasks  (cost=0.28..11.85 rows=0 width=0)
  ->  Index Scan using idx_ingest_tasks_status_created_at on ingest_tasks  (cost=0.28..11.85 rows=3 width=663)
        Index Cond: ((status)::text = 'PROCESSING'::text)
```

### 7. 本轮变更文件（仅 `ai-service/**` + 本证据追加；未 commit）

> 说明：T2.4 整体尚未 commit，故 `git status --porcelain` 中既有 T2.4 的 ai-service 文件均显示为 `??`；下表“修改”指在本轮对既有 T2.4 代码的编辑，“新增”指本轮新建文件。

修改（4，既有 T2.4 代码）：
```
ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestRegistrar.java    # 文档锁 + SUCCESS 回放按版本状态分派 + 重新激活
ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestRepository.java   # +findDocumentVersionStatus/+reactivateDocumentVersion/+failStaleProcessingTasks + 加锁顺序注释
ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestWriteService.java # 加锁顺序统一为「文档锁→任务行锁」
ai-service/src/main/java/com/campuslearn/ai/rag/ingest/api/dto/RagIngestAcceptedResponse.java # 契约注释补充 A→B→A 语义
```
新增（4）：
```
ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagDocumentStatus.java     # rag_documents.status 值域枚举
ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestRecovery.java     # @EventListener(ApplicationReadyEvent) 启动恢复
ai-service/src/test/java/com/campuslearn/ai/rag/ingest/RagIngestReactivationTest.java  # A→B→A 3 tests
ai-service/src/test/java/com/campuslearn/ai/rag/ingest/RagIngestRecoveryTest.java      # 重启恢复 2 tests
```
- 本证据文件为追加（既有 §1–§13 历史内容未改）；`docs/evidence/self-M2-T2.3.md`、`campuslearn-core/**` 的既有未提交改动为其他并行任务产出，本任务未触碰。

### 8. 未决风险 / 结论

| 编号 | 项 | 处理 |
| --- | --- | --- |
| R-5（复核项） | contentHash 回退 A→B→A 不重新激活 | **已修复**：回放时按 task.version 对应版本状态原地重新激活，不新增 task/version/chunk、不重跑管道；3 个集成用例覆盖（含连续回放与双向切换） |
| R-3（复核项） | 重启后 PROCESSING 永久悬挂 | **已修复**：ApplicationReadyEvent 启动恢复统一置 FAILED/TIMEOUT/retryable，同 hash 可原地重试；2 个集成用例覆盖（含恢复幂等/只影响 PROCESSING） |
| 残留-1 | 启动恢复是“一次性扫描”，不处理运行中真正的长任务（正常执行中不应被误杀，故只在启动时执行；长期运行需 T2.11 超时对账/心跳） | 不在本修复范围；T2.11 或 M2 收尾可加定时超时扫描 |
| 残留-2 | A→B→A 重新激活只切版本状态，不重新计算 embedding（内容 hash 相同、文本相同，属预期） | 若业务侧文件被原地替换但 contentHash 未变，属上游契约问题（hash 必须反映内容） |
| 残留-3 | 契约文字（`Implements.md` §11.4）尚未写入“回放重新激活”语义 | 本任务禁改契约文件；已由代码/契约注释说明，待 Lead 回填 `Implements.md` |
| 残留-4 | 真实 DashScope/OSS 仍未在本轮调用（沿用 T2.4 R-1/R-2） | 不因本轮修复改变；T2.11/T2.14 真实环境 smoke 覆盖 |
| 残留-5 | 启动恢复假设 **单实例部署**：多实例共享同一 PG 库时，重启实例会把其他实例在途的 PROCESSING 任务也置 FAILED | 当前 M2 为单实例（无状态服务 + 独立 PG 库，AGENTS §3.2）；水平扩容时需按实例归属/心跳过滤或改为超时对账（T2.11+），已在 `RagIngestRecovery` 类注释登记 |

**结论**：两个复核缺陷均已在 `ai-service` 实现并由真实 PG 集成测试覆盖；`cd ai-service; .\mvnw.cmd clean verify` → **90 tests / 0 fail / 0 error / 0 skip / BUILD SUCCESS**；未 git commit；**可进入 T2.5**（检索按 `rag_documents.status='ACTIVE'` 过滤即可正确命中 A→B→A 回切后的生效版本）。

