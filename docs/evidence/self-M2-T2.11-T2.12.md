# self-M2-T2.11-T2.12 编码自证 — RAG 管理接口 + FAQ 最小版

> 任务：M2 **T2.11 RAG 管理 + T2.12 FAQ 最小版**（ai-service 内部接口 + 业务公网 admin 接口 + OpenAPI 同步）。
> 依据：`Implements.md` v1.4 §8.1–§8.5、§9.3/§9.4、§11.4–§11.8、§15 权限矩阵、§17.4 SLO；`docs/spec/M2-ai-chat.md` §7.1/§8.1/§8.3；`docs/plan/M2-tdd.md` T2.11/T2.12；`AGENTS.md` §3/§5/§6。
> 执行：编码 Agent（2026-12-03，Windows PowerShell 7 / JDK 21.0.12.1）；**未 git commit**；未启动/重启任何服务、未用 `Test-NetConnection`。
> 基线：HEAD `d0f5ff2` 工作区干净；ai-service **218 tests**、业务 **406 tests**、前端 399（本轮不改前端）。
> 最终结果：ai-service **241 tests**（+23）全绿；业务 **447 tests**（+41）全绿；前端未触碰；`docs/openapi/v1.yaml` 保持 `version: 1.4.0` 且 `OpenApiConsistencyTest` 绿。

---

## 1. 交付文件清单

`git status --porcelain=v1 -uall`：**新增 67 / 修改 15 = 82 个文件**（含本证据）；未触碰 `Implements.md`、`docs/spec/M2-*`、`docs/plan/M2-tdd.md`、`frontend/**`、`order/**`、根 `pom.xml`。

### 1.1 ai-service（新增 25 + 修改 4）

```text
新增 faq/FaqManagementService.java, faq/FaqRecord.java, faq/FaqRepository.java
新增 faq/api/FaqController.java + api/dto/{FaqCreateRequest,FaqUpdateRequest,FaqItemResponse,
     FaqListResponse,FaqCreatedResponse,FaqUpdatedResponse,FaqDeletedResponse}.java
新增 rag/manage/RagDocumentManageRepository.java, rag/manage/RagDocumentManageService.java
新增 rag/manage/api/RagDocumentManageController.java + api/dto/RagDocumentDeleteResponse.java
新增 rag/status/RagCourseStatusRepository.java, rag/status/RagCourseStatusService.java
新增 rag/status/api/RagCourseStatusController.java + api/dto/{RagCourseStatusRequest,RagCourseStatusResponse}.java
新增 测试：rag/manage/RagDocumentDeleteApiContractTest, rag/status/RagCourseStatusApiContractTest,
     faq/FaqApiContractTest, chat/FaqManagementFallbackIntegrationTest, rag/RagAdminExplainTest
修改 common/error/ErrorCode.java（只加 1002 PAGINATION_INVALID）
修改 rag/ingest/RagIngestWriteService.java（在途任务防御：文档已 DELETED 则 FAILED，防“删除后复活”）
修改 测试 support/{RagDataFixtures,SignedMockMvc}.java（多版本文档 fixture、GET/PUT/DELETE 签名请求）
```

### 1.2 业务单体（新增 41 + 修改 10）

```text
新增 ai/controller/{RagAdminController,FaqAdminController}.java
新增 ai/service/{RagAdminService,RagAdminServiceImpl,FaqAdminService,FaqAdminServiceImpl,AiForwardErrors}.java
新增 ai/listener/RagSyncListener.java（AFTER_COMMIT 同步钩子，失败只 warn）
新增 ai/dto/{RagIngestRequest,RagSearchRequest,FaqCreateRequest,FaqUpdateRequest,
     FaqCreateCommand,FaqUpdateCommand,FaqCreatedResult,FaqUpdatedResult,FaqDeletedResult,FaqPageResult}.java
新增 ai/vo/{RagIngestVO,RagIngestTaskVO,RagDocumentVO,RagSearchResponseVO,
     RagDocumentDeleteVO,FaqVO,FaqCreatedVO,FaqUpdatedVO,FaqDeletedVO}.java
新增 course/api/{RagCourseDocumentApi,RagCourseInfo,RagDocumentView,
     CourseStatusChangedEvent,CourseDocumentDeletedEvent}.java
新增 course/service/RagCourseDocumentServiceImpl.java（RAG 文档业务元数据/软删/分页跨模块 API）
新增 common/enums/RagDocumentStatus.java
新增 resources/db/migration/V10__rag_admin.sql（course_documents RAG 列 + 软删 + 3 索引）
新增 测试：contract/{RagAdminApiContractTest,FaqAdminApiContractTest,RagSyncHookIntegrationTest,
     RagContractFixture}, ai/listener/RagSyncListenerTest, course/service/RagDocumentPagingExplainTest
修改 ai/client/{InternalAiClient,InternalAiClientImpl}.java（FAQ 写方法 + 运营分页查询）
修改 common/file/service/FileService.java（findByUrl：公网仅传 fileUrl → 内部需 fileId）
修改 course/entity/CourseDocument.java（fileType/contentHash/ingestTaskId/ragStatus/deleted/deletedAt）
修改 course/service/CourseCommandService.java（上下架事务内发布 CourseStatusChangedEvent）
修改 course/service/CourseDocumentService.java（删除发布 CourseDocumentDeletedEvent；列表/学习文档过滤软删）
修改 course/service/CourseContentServiceImpl.java（学习模块文档过滤软删）
修改 测试 ai/client/InternalAiClientTest（+4）与 course/service/{CourseCommandServiceTest,CourseDocumentServiceTest}
```

### 1.3 契约

- `docs/openapi/v1.yaml`：新增 9 条公网 path/operation（见 §7），`info.version` 保持 **1.4.0**；内部 `/internal/v1/**` **未进入** OpenAPI（§16）。

---

## 2. T2.11 RAG 管理实现

### 2.1 ai-service 内部接口（§11.7，签名过滤器强制 `/internal/v1/**`）

| 接口 | 行为 | 响应/错误 |
| --- | --- | --- |
| `DELETE /internal/v1/rag/documents/{documentId}` | 单事务：当前 `ACTIVE` 版本置 `DELETED` + 删除其 chunk；`SUPERSEDED` 旧版本与 chunk 保留审计；幂等（不存在/已删/重复删除均 200 `deleted=true`，回显首次软删时间） | 200 `{documentId,deleted:true,deletedAt(ISO-8601+08:00)}`；1001 / 2010/2011/2012 |
| `POST /internal/v1/rag/course-status` | `rag_course_status` **upsert**（`ON CONFLICT(course_id) DO UPDATE`，LWW）；同状态重复调用无副作用；`onShelf=false` 后检索默认 `onShelfOnly=true` 立即过滤 | 200 `{courseId,onShelf}`（回显生效值） |
| `GET /internal/v1/faq` | 兜底模式（不传 page）：仅 `enabled=true`，课程级（id ASC）优先、不足 limit 回退全局，limit 1–10 默认 5；运营模式（传 page）：courseId/enabled 过滤（可含禁用项、不回退全局）、id DESC、返回 page/pageSize/total/totalPages | 200；1001/1002 |
| `POST /internal/v1/faq` | 新增（question 1–500 / answer 1–2000 / courseId 可空 / enabled 默认 true）；即时生效 | 200 `{faqId,enabled,updatedAt}`；1001 |
| `PUT /internal/v1/faq/{faqId}` | 全量覆盖（courseId=null 全局；enabled 必填） | 200 `{faqId,updatedAt}`；1001/3001 |
| `DELETE /internal/v1/faq/{faqId}` | 物理删除；不存在 → 3001（状态幂等） | 200 `{faqId,deleted:true}`；1001/3001 |

补充：`RagIngestWriteService` 在写入事务内（持文档锁后）增加防御——若文档已 `DELETED` 则任务 `FAILED/STORAGE_FAILED`，避免“删除期间在途任务把文档重新写成 ACTIVE”。

### 2.2 业务公网接口（§8.1–§8.5 / §9.3–§9.4，路径/状态码以契约为准）

| 方法/路径 | 权限 | 业务行为 | 成功响应 |
| --- | --- | --- | --- |
| `POST /api/v1/admin/rag/ingest` | TEACHER 本人课程 / OPERATOR / ADMIN | Bean Validation + 课程存在与归属 + 文件 URL 反查 `files`（必须存在且 `bizType=COURSE_DOC`；TEACHER 只能引用本人上传）+ fileType 白名单 + contentHash 64 hex + chunkStrategy 跨字段；**事务内**落 `course_documents(PENDING)` → **事务提交后**调用内部 ingest → 回写 PROCESSING（失败回写 FAILED） | **202** `{documentId,ingestTaskId,status}` |
| `GET /api/v1/admin/rag/ingest/{taskId}` | 同上 | taskId 格式校验 → 转发内部任务状态 → 教师归属性校验（task.documentId → 业务文档 → course.teacherId）→ 回填业务侧最近状态 | 200 `{taskId,documentId,courseId,status,failCode,retryable,chunkCount,version,updatedAt}` |
| `GET /api/v1/admin/rag/documents` | 同上 | 业务库 `course_documents` 分页（不含软删）；`courseId/status/page/pageSize`；教师无 courseId 时仅本人所属课程（上限 500 门课程，bounded）；fileType 对 M1.6 存量文档按扩展名推导 | 200 `PageResult`（records/page/pageSize/total/totalPages） |
| `DELETE /api/v1/admin/rag/documents/{documentId}` | 同上 | 归属校验 → **事务内软删**业务文档（`deleted=1/rag_status=DELETED`）→ 提交后调用内部删除（幂等；内部失败只 warn）；重复删除 200 且再次触发内部清理 | 200 `{documentId,deleted:true}` |
| `POST /api/v1/admin/rag/search` | 仅 OPERATOR/ADMIN | 转发内部 `ragSearch`（onShelfOnly 固定 true），回显过滤条件 | 200 `{courseId,onShelfOnly:true,chunks[]}` |
| `POST /api/v1/admin/ai/faq` | OPERATOR/ADMIN | 课程存在校验（courseId 非空时）→ 转发内部新增 | **201** `{faqId}` |
| `GET /api/v1/admin/ai/faq` | OPERATOR/ADMIN | PageGuard + courseId 存在校验 → 转发内部运营分页 | 200 `PageResult` |
| `PUT /api/v1/admin/ai/faq/{faqId}` | OPERATOR/ADMIN | 课程校验 → 转发内部全量更新；内部 3001 → 公网 404/3001 | 200 `{faqId,updatedAt}` |
| `DELETE /api/v1/admin/ai/faq/{faqId}` | OPERATOR/ADMIN | 转发内部删除；内部 3001 → 公网 404/3001 | 200 `{faqId,deleted:true}` |

错误脱敏：新增 `AiForwardErrors` 统一映射内部错误码 → 公网（3001→404/3001、1001→400/1001、1002→400/1002、5001→422/5001、7003→503/7003、其余/网络异常→503/7002），内部细节不向前端泄露。

### 2.3 数据模型（V10，最小化增量 + 说明）

`course_documents`（M1.6 已存在，M2 RAG 直接复用；内部 `documentId` 即本表 `id`）**只加不删**：

| 列 | 类型 | 说明 |
| --- | --- | --- |
| `file_type` | VARCHAR(16) NULL | RAG 文件类型；M1.6 存量文档 NULL（列表按扩展名推导） |
| `content_hash` | CHAR(64) NULL | sha256 裸 64 位小写 hex；内部幂等键之一 |
| `ingest_task_id` | VARCHAR(40) NULL | 最近一次内部任务 ID（§11.5 任务态补齐） |
| `rag_status` | VARCHAR(16) NOT NULL DEFAULT `NOT_INGESTED` | `NOT_INGESTED/PENDING/PROCESSING/SUCCESS/FAILED/DELETED`（存量文档语义“未入 RAG 知识库”） |
| `deleted`/`deleted_at` | TINYINT/DATETIME(3) | RAG 管理删除采用**业务软删**（§8.4），保留删除后可继续按 documentId 触发向量清理/审计 |
| 索引 | — | `idx_course_docs_course_deleted(course_id,deleted,id)`、`idx_course_docs_rag_status(rag_status,id)`、`idx_course_docs_file_url_lookup(file_id,deleted)` |

**为何复用而非新表**：契约 §11.4 明确 documentId = 业务课程文档 ID，`CourseDocument` 实体注释亦标注“M2 的 RAG 知识库直接复用”；新建表会造成业务文档双写/双源。M1.6 预览文档仍走原物理删除接口（删除后经事件同步内部删除），学习模块/公开预览列表均过滤软删行。

### 2.4 事务/一致性（AGENTS §5.1 / RED-07）

- **入库**：参数校验与业务元数据落库（`PENDING`）在事务内；**内部 RPC 在事务提交后**执行；成功回写 `PROCESSING + ingest_task_id`，失败回写 `FAILED`（无 taskId；不产生 chunk/向量半数据），同 `documentId+contentHash` 重试由内部严格幂等（§11.4）收敛。测试断言：失败后 `rag_status=FAILED`、`ingest_task_id IS NULL`、仅调用一次 ai-service。
- **删除**：业务软删在事务内；内部 `DELETE /internal/v1/rag/documents/{id}` 在提交后调用（`AfterCommitRunner` 语义）；内部失败只 warn（业务软删是事实源，重复 DELETE 可再次触发幂等清理）。
- **同步钩子**：课程上下架由 `CourseCommandService` 在事务内发布 `CourseStatusChangedEvent`，文档删除由 `CourseDocumentService` 发布 `CourseDocumentDeletedEvent`；`RagSyncListener` 以 `@TransactionalEventListener(AFTER_COMMIT, fallbackExecution=true)` 消费并调用内部接口，异常捕获只 warn——**远程调用绝不在业务事务内**，同步失败不阻塞主链路。测试：`RagSyncHookIntegrationTest` 断言调用发生（Mock 客户端）+ 失败仍 200 且业务数据已提交 + 非法状态流转（事务回滚）不触发调用。

### 2.5 FAQ 行为（T2.12）

- FAQ 数据存 ai-service PG `faq_entries`（V1）；运营接口写库后**即时生效**，低置信兜底（`FaqFallbackService`，仅 `enabled=true`、课程级优先）读取同一数据源，无重启/缓存刷新。
- 集成测试 `FaqManagementFallbackIntegrationTest`：通过内部 FAQ 写接口新增 → 低置信答疑立即返回 `fallbackType=FAQ` 且 `faqs[]` 命中新 faqId；禁用（清 Redis 低置信缓存后）→ `NONE`；重新启用恢复；删除后 `NONE`；课程级 FAQ 优先于全局。
- 业务 FAQ 公网接口仅 OPERATOR/ADMIN；写操作当前不新增审计 action（见 §9 未决项）。

---

## 3. 测试矩阵与计数

### 3.1 最终命令与回执

```text
# ai-service（真实 PG campuslearn_ai_test + 真实 Redis db1 + Fake Embedding/Chat；无外网/H2）
cd ai-service; .\mvnw.cmd clean verify
[INFO] Tests run: 241, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS

# 业务单体（真实 MySQL campuslearn_test + Flyway V10；ai-service 客户端 Mock）
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 447, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- ai-service 基线 218 → **241**（+23）；业务基线 406 → **447**（+41）；无 `-DskipTests`、无 `@Disabled`、无 H2。
- 业务测试**不真调 ai-service**：新增契约测试全部 `@MockBean InternalAiClient`；同步钩子测试断言 Mock 调用/失败容错。

### 3.2 新增测试类（最终回执）

```text
# ai-service (+23)
Tests run: 6  -- com.campuslearn.ai.rag.manage.RagDocumentDeleteApiContractTest
Tests run: 4  -- com.campuslearn.ai.rag.status.RagCourseStatusApiContractTest
Tests run: 8  -- com.campuslearn.ai.faq.FaqApiContractTest
Tests run: 2  -- com.campuslearn.ai.chat.FaqManagementFallbackIntegrationTest
Tests run: 3  -- com.campuslearn.ai.rag.RagAdminExplainTest

# 业务 (+41)
Tests run: 13 -- com.campuslearn.contract.RagAdminApiContractTest
Tests run: 8  -- com.campuslearn.contract.FaqAdminApiContractTest
Tests run: 6  -- com.campuslearn.contract.RagSyncHookIntegrationTest
Tests run: 4  -- com.campuslearn.ai.listener.RagSyncListenerTest
Tests run: 3  -- com.campuslearn.course.service.RagDocumentPagingExplainTest
Tests run: 32 -- com.campuslearn.ai.client.InternalAiClientTest（28→32，+4 FAQ 写/分页方法）
Tests run: 9  -- com.campuslearn.course.service.CourseCommandServiceTest（8→9，+1 事件）
Tests run: 7  -- com.campuslearn.course.service.CourseDocumentServiceTest（5→7，+2 事件/越权）
```

### 3.3 重点用例（SLO / 幂等 / 权限 / FAQ）

| 类别 | 用例（类#方法） | 断言 |
| --- | --- | --- |
| 删除 SLO T+1min | `RagDocumentDeleteApiContractTest#deleteActiveDocumentMakesItUnsearchable` | 删除前检索命中 1；DELETE 200 后检索 0 命中（`d.status='ACTIVE'` 过滤）、chunk 已删、`deletedAt` ISO-8601+08:00 |
| 删除幂等 | `#repeatedDeleteIsIdempotent`、`#deleteNonexistentDocumentIsIdempotent` | 两次 200 `deleted=true`；不存在文档 200；无 3001 |
| 审计保留 | `#supersededVersionAuditDataRetained` | ACTIVE 版本 DELETED + chunk 删除；SUPERSEDED 旧版本状态/chunk 保留 |
| 下架 SLO T+5min | `RagCourseStatusApiContractTest#offShelfFiltersSearchAndOnShelfRestores` | 下架后默认 search 0 命中、`onShelfOnly=false` 仍可见、重新上架恢复 |
| 上下架幂等/LWW | `#repeatedAndOutOfOrderSyncIsIdempotentLww` | 同课程 upsert 仅 1 行；false→true→false 最终 false |
| 业务删除同步 | `RagAdminApiContractTest#deleteDocumentSoftDeletesAndSyncsInternalDelete` | 业务行 `deleted=1/rag_status=DELETED`；`verify(deleteRagDocument)`；重复删除再次调用 |
| 业务删除容错 | `#deleteDocumentPermissionAndFailureTolerance` | 内部不可用仍 200、业务软删已提交；非本人 403 且不调用内部 |
| 入库命令/落库 | `#ingestShouldPersistBusinessDocumentAndForwardInternalCommand` | 202；documentId/fileId/courseId/title/sourceUrl/contentHash/fileType/chunkStrategy 逐一核对；DB PENDING→PROCESSING |
| 入库失败无半数据 | `#ingestInternalFailureMarksBusinessFailed` | 503/7002；DB `FAILED` 且无 taskId；ai-service 仅调用 1 次 |
| 入库幂等 | `#repeatedIngestReusesSameBusinessDocument` | 同课程+同文件只落 1 行；documentId 复用 |
| 任务状态/越权 | `#taskStatusForwardsAndBackfillsBusinessStatus`、`#taskStatusPermissionAndErrors` | 字段转发、状态回填 SUCCESS；他人课程 403；未知任务 404/3001；非法 taskId 1001 |
| 列表权限 | `#listDocumentsPagedWithTeacherScope` | 分页字段/字段映射（fileType/freePreview/status）、教师仅本人课程、他人课程 403、非法 status 1001、pageSize>100 1002、软删不可见 |
| 检索权限 | `#searchForwardsAndEchoesFilters`、`#searchPermissionsAndErrors` | OPERATOR 200 + 命令/回显；TEACHER/STUDENT 403；匿名 401；topK 越界 1001；内部 7003→503/7003 |
| FAQ 兜底 | `FaqManagementFallbackIntegrationTest#faqLifecycleDrivesLowConfidenceFallback` | 新增后 `fallbackType=FAQ` + faqs 命中；禁用/删除后 NONE；重新启用恢复 |
| FAQ CRUD/权限 | `FaqAdminApiContractTest`（8 例） | 201 `{faqId}`、分页、更新、删除、课程不存在 3001、参数 1001、TEACHER 403、匿名 401、内部不可用 7002 |
| 内部 FAQ 契约 | `FaqApiContractTest`（8 例） | 兜底课程优先/limit、运营分页/过滤、PUT 3001、DELETE 3001、1001/1002、签名 2010 |
| 同步钩子 | `RagSyncHookIntegrationTest`（6 例）、`RagSyncListenerTest`（4 例） | 下架/上架调用内部 course-status；文档删除调用内部 delete；失败只 warn 主链路 200；回滚不调用；监听器单测成功/失败两侧 |

---

## 4. EXPLAIN（新增/修改 SQL）

### 4.1 ai-service（PG `campuslearn_ai_test`，测试内断言 + 手工 `EXPLAIN (ANALYZE, BUFFERS)`，500 文档/500 chunk/500 FAQ 数据，事务内 ROLLBACK）

① 文档软删（`UPDATE ... WHERE document_id=? AND status='ACTIVE'`）：

```text
Update on rag_documents  (cost=0.27..8.30 rows=0)
  ->  Index Scan using uk_rag_documents_document_version on rag_documents
        Index Cond: (document_id = 980000001)
        Filter: ((status)::text = 'ACTIVE'::text)
        Execution Time: 0.406 ms
```

② 按版本删除 chunk（`DELETE FROM rag_chunks WHERE rag_document_id = (SELECT id ...)`）：

```text
Delete on rag_chunks
  InitPlan 1 -> Index Scan using uk_rag_documents_document_version (document_id = ?)
  ->  Index Scan using uk_rag_chunks_document_chunk on rag_chunks
        Index Cond: (rag_document_id = (InitPlan 1).col1)
```

③ FAQ 运营分页（`course_id+enabled` 过滤、`id DESC LIMIT/OFFSET`）：`Index Scan Backward using faq_entries_pkey`（pkey 满足排序，`Filter: enabled AND course_id`，10 rows，0.021 ms）。
④ FAQ 兜底（`enabled AND course_id ORDER BY id ASC LIMIT`）：`Index Scan using faq_entries_pkey`（5 rows）。
⑤ FAQ 过滤形状（无 ORDER BY，`enable_seqscan=off`）：`Bitmap Index Scan on idx_faq_entries_course_enabled`，`Index Cond: ((course_id = 20001) AND (enabled = true))`。
⑥ 课程状态 upsert：`Insert on rag_course_status ... Conflict Arbiter Indexes: rag_course_status_pkey`（主键收敛，LWW）。
自动化回归：`RagAdminExplainTest`（3 例断言上述 ①②③ 索引路径，事务回滚不污染）。

### 4.2 业务（MySQL `campuslearn_test`，V10 `course_documents` 2000 行 + ANALYZE）

① 自然计划（`WHERE course_id=? AND deleted=0 ORDER BY id DESC LIMIT 10`）：

```text
id SIMPLE course_documents ref possible_keys=uk_course_doc_file,idx_course_docs_course,idx_course_docs_course_deleted
   key=uk_course_doc_file key_len=8 ref=const rows=100 Extra=Using where; Using filesort
```

② 复合索引覆盖验证（`FORCE INDEX (idx_course_docs_course_deleted)`，证明该索引同时满足过滤与排序、无 filesort）：

```text
id SIMPLE course_documents ref possible_keys=idx_course_docs_course_deleted
   key=idx_course_docs_course_deleted key_len=9 ref=const,const rows=56
   Extra=Backward index scan
```

③ 教师跨课程 IN 查询：`key=PRIMARY Extra=Using where; Backward index scan`（无 `type=ALL` 全表扫描）。
自动化回归：`RagDocumentPagingExplainTest`（3 例：V10 列存在；FORCE INDEX 覆盖/无 filesort；IN 查询无 ALL）。
说明：小数据量下 MySQL 代价模型可能选择 `uk_course_doc_file + filesort`（每课程文档数有界，LIMIT 早停成本低）；复合索引 `idx_course_docs_course_deleted` 已被证明可用于“课程过滤 + 软删过滤 + id DESC 分页”，无全表扫描。

---

## 5. OpenAPI 同步（`docs/openapi/v1.yaml`，version 保持 `1.4.0`）

新增 9 条公网 path/operation（内部接口未进入 OpenAPI，§16）：

```text
POST   /api/v1/admin/rag/ingest            202（异步入库）
GET    /api/v1/admin/rag/ingest/{taskId}
GET    /api/v1/admin/rag/documents
DELETE /api/v1/admin/rag/documents/{documentId}
POST   /api/v1/admin/rag/search
GET    /api/v1/admin/ai/faq
POST   /api/v1/admin/ai/faq                201
PUT    /api/v1/admin/ai/faq/{faqId}
DELETE /api/v1/admin/ai/faq/{faqId}
```

- `OpenApiConsistencyTest#yamlShouldMatchControllerMappings`：**全绿**（最终业务全量回执 447/447 包含该用例），yaml 声明与实际 Controller 路由一致、无 stale path。
- tags 使用现有 `admin`；`info.version` 仍为 `1.4.0`（未强行升版，遵循“公网路径只加不删”）。

---

## 6. 红线/架构自查

| 项 | 落点 |
| --- | --- |
| RED-01/02/03 | 未引入 Feign/Nacos/Gateway/Sentinel/Seata；ai-service 未连业务 MySQL、业务未连 PG；跨模块经 `course/api` 接口 |
| RED-04 | 未触碰 `order` 唯一索引/幂等 |
| RED-05 | 无 `-DskipTests`/`@Disabled`/H2；两条最终命令真实执行 |
| RED-06 | 未硬编码/打印密钥；内部签名/DB 配置均环境变量 |
| RED-07 | 无 `synchronized` 包裹远程调用；所有 ai-service 调用在事务提交后（`AfterCommitRunner`/`AFTER_COMMIT` 事件） |
| AGENTS §3.1 | Controller 仅校验/路由；Service 承载事务与编排；新模块接口+Impl；ai 层通过 `RagCourseDocumentApi` 访问 course 数据，未注入 course Mapper/Entity |
| AGENTS §5.2 | 新查询均 bounded（文档分页 ≤100、教师课程 ≤500、FAQ 分页 ≤10000 offset）并附 EXPLAIN |
| AGENTS §5.3 | 内部调用失败日志只含 documentId/courseId/traceId/异常类名；不打印 question/hash 原文 |
| §1.9 时间 | 接口时间均为 ISO-8601 带 +08:00（业务 OffsetDateTime / ai-service IsoTimes） |

---

## 7. 复现命令

```powershell
. .\scripts\mvn-env.ps1
cd ai-service; .\mvnw.cmd clean verify                 # 241 tests
cd ..; .\mvnw.cmd -pl campuslearn-core test            # 447 tests
# 单类快速回归
cd ai-service; .\mvnw.cmd test "-Dtest=RagDocumentDeleteApiContractTest,RagCourseStatusApiContractTest,FaqApiContractTest,FaqManagementFallbackIntegrationTest,RagAdminExplainTest"
cd ..; .\mvnw.cmd -pl campuslearn-core test "-Dtest=RagAdminApiContractTest,FaqAdminApiContractTest,RagSyncHookIntegrationTest,RagSyncListenerTest,RagDocumentPagingExplainTest,OpenApiConsistencyTest"
```

---

## 8. 未决项与风险

| 项 | 说明 / 处置建议 |
| --- | --- |
| 内部删除/同步失败无重试 | 删除内部同步失败仅 warn（不阻塞主业务）；重复调用同一 DELETE 可再次触发内部幂等清理。无 outbox/对账（M2 未要求），建议 M4 硬化或加定时对账 |
| 列表状态为“最近已知” | §8.3 说明列表以业务库元数据为准、任务态按 taskId 经 §11.5 补齐；为避免列表 N+1 远程调用，业务列表返回最近已知状态（ingest 成功回写 PROCESSING，任务查询时回填终态），终态以任务状态接口为准 |
| 存量文档 fileType | M1.6 存量 `course_documents` 无 fileType，列表按文件扩展名推导（未知类型返回 null）；不做回填迁移 |
| 教师课程上限 | 教师无 courseId 列表时按所属课程集合查询（`LIMIT 500` 门课程）；教师课程数业务上有界，超限截断为防御性上限 |
| FAQ 写审计 | 契约 §9.4 要求写操作审计（targetType=FAQ），但 §13“已实现 action 清单”未定义 FAQ action；本轮未新增审计 action（避免契约外增量），登记待契约补 action 后接入 |
| M1.6 再添加同文件到课程 | 若同课程文档已被软删，M1.6 `POST /courses/{id}/documents` 仍因唯一键返回 4001（不自动复活）；RAG 入库路径（同 course+file）会复用并复活行。如需要 M1.6 复活语义建议后续补 |
| 内部删除失败时 SLO | 内部 delete 失败时业务软删已提交，检索侧可能暂留 chunk（超出 T+1min），需运维重试/后续对账；M2 接受 |
| 既有测试低熵用户名偶发冲突 | 首轮全量运行命中 `PaymentAutoEnrollTest` 用户名 `nanoTime 末 8 位` 与历史残留重复（测试库累积 80 条），清理残留后复跑全绿；与本轮改动无关，建议后续加固该测试用户名生成（加自增/随机后缀） |
| 质量台 ADMIN-02 | P1，M2 不做（低置信数据已由 T2.7 落库，内部查询接口 P1 未实现） |

---

## 9. 结论

- T2.11：ai-service 内部删除/课程状态同步 + 业务公网 5 条 RAG 管理接口 + 业务侧软删/SLO/同步钩子（AFTER_COMMIT、失败只 warn）已交付；删除/下架在测试中即时不可检索（T+1min/T+5min SLO 内），幂等/权限/参数/失败态覆盖。
- T2.12：ai-service 内部 FAQ CRUD/兜底查询 + 业务公网 FAQ 4 接口 + 低置信兜底即时联动已交付，FAQ 新增/禁用/删除行为有集成断言。
- OpenAPI v1.4.0 已同步 9 条公网 path，`OpenApiConsistencyTest` 绿。
- 最终独立执行：ai-service **241/241**、业务 **447/447** 全绿（无回归、无 skip、无 H2）；前端未改。
- **未 git commit**。T2.11/T2.12 完成，可进入 **T2.10（语料/seed 收尾）与 T2.14（评测/降级演练）**；进入前建议先处理 §8 的“既有测试低熵用户名”加固与契约 FAQ 审计 action 待定项。
