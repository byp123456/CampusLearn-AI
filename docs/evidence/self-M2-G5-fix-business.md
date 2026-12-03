# M2 G5 业务侧修复自证据：MAJ-02 删除后无法重入 + MAJ-03 同步钩子阻塞主接口

> 任务：修复 `docs/reviews/M2-review.md` G5 业务侧两项 major：**M2-MAJ-02 删除后无法重新入库**、**M2-MAJ-03 RAG 同步钩子阻塞主接口**。
> 执行：2026-12-03 22:28 → 22:40（Asia/Shanghai），工作区 `C:\Users\byp\Desktop\CampusLearn AI`；Agent **未 git commit**（HEAD 未变）。
> 写作用域：仅 `campuslearn-core/**`（源码/迁移/配置/测试）+ 新增本证据文件；**未改** `ai-service/**`、`frontend/**`、`Implements.md`、`docs/spec/**`、`docs/openapi/v1.yaml`、`docs/reviews/**`、`docs/decisions.md`。
> 说明：工作区中 `ai-service/**`、`frontend/**`、`docs/evidence/self-M2-T2.13.md` 的未提交变更属并行任务的产物，非本任务改动。

---

## 1. 结论速览

| # | 验收项 | 结果 | 证据 |
| --- | --- | --- | --- |
| ① | MAJ-02：删除后再次入库 | ✅ 新建 `course_documents` 行（**新 documentId**），内部 ingest 用新 id；旧 DELETED 行原样保留；返回新 documentId/taskId | §3.2 |
| ② | MAJ-02：未删同文件重复入库幂等 | ✅ 仍复用同一 documentId、不新增行（既有用例 + 新增用例第 4 步双覆盖） | §3.2 |
| ③ | MAJ-03：同步钩子不阻塞主接口 | ✅ AFTER_COMMIT 只提交异步任务立即返回；`app.ai.sync.*` 有界线程池 + 单次调用有界超时；失败/超时/队列满只 warn | §4.2 |
| ④ | MAJ-03：非阻塞时序测试 | ✅ mock 客户端 `sleep(3000)`，课程下架接口实测 **649ms**、文档删除接口实测 **29ms**（阈值 1500ms），客户端最终均被调用 | §4.3 |
| ⑤ | 回归 + 新增测试 | ✅ `.\mvnw.cmd -pl campuslearn-core test`：**Tests run: 459, Failures: 0, Errors: 0, Skipped: 0，BUILD SUCCESS**（基线 449，净增 10） | §5 |
| ⑥ | 未决风险 | 无 outbox/重试/对账（异步尽力，SLO 语义变更）；进程崩溃/队列满会丢任务；每轮重入增加 1 条历史 DELETED 行；MIN-02 竞态未修 | §6 |

---

## 2. 变更清单（未 commit）

```text
 M campuslearn-core/src/main/java/com/campuslearn/ai/listener/RagSyncListener.java
 M campuslearn-core/src/main/java/com/campuslearn/ai/service/RagAdminServiceImpl.java
 M campuslearn-core/src/main/java/com/campuslearn/course/api/RagCourseDocumentApi.java
 M campuslearn-core/src/main/java/com/campuslearn/course/service/RagCourseDocumentServiceImpl.java
 M campuslearn-core/src/main/resources/application.yml
 M campuslearn-core/src/test/java/com/campuslearn/ai/listener/RagSyncListenerTest.java
 M campuslearn-core/src/test/java/com/campuslearn/contract/RagAdminApiContractTest.java
 M campuslearn-core/src/test/java/com/campuslearn/contract/RagSyncHookIntegrationTest.java
 M campuslearn-core/src/test/java/com/campuslearn/course/service/RagDocumentPagingExplainTest.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/config/RagSyncConfig.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/sync/RagSyncDispatcher.java
?? campuslearn-core/src/main/java/com/campuslearn/ai/sync/RagSyncProperties.java
?? campuslearn-core/src/main/resources/db/migration/V11__rag_document_reingest.sql
?? campuslearn-core/src/test/java/com/campuslearn/ai/sync/RagSyncDispatcherTest.java
?? docs/evidence/self-M2-G5-fix-business.md   （本文件）
```

| 文件 | 变更 | 目的 |
| --- | --- | --- |
| `db/migration/V11__rag_document_reingest.sql`（新增） | 删除 `uk_course_doc_file`；新增生成列 `active_file_id=IF(deleted=0,file_id,NULL)` + `uk_course_doc_active_file(course_id,active_file_id)` + `idx_course_docs_course_file(course_id,file_id)` | 允许“历史 DELETED 行 + 当前未删行”共存，同时保留“同课程+文件至多一条未删文档”约束 |
| `course/service/RagCourseDocumentServiceImpl.java` | `prepareIngest` 改为“先查未删行：有则幂等复用；无则新增一行”；新增 `insertPending/resetToPending/findActiveByCourseAndFile`；并发唯一键冲突回查复用 | MAJ-02 核心修复：软删后重入不复用旧 documentId |
| `course/api/RagCourseDocumentApi.java` | `prepareIngest` 契约/Javadoc 更新为“未删复用、已删新建” | 语义与实现一致 |
| `ai/sync/RagSyncProperties.java`（新增） | `app.ai.sync.*`：enabled/pool-size/queue-capacity/timeout-ms/keep-alive-seconds/shutdown-await-ms | 线程池/超时可配置 |
| `ai/sync/RagSyncDispatcher.java`（新增） | 有界 `ThreadPoolExecutor`（守护线程、AbortPolicy）+ 虚拟线程承载远程调用 + `join(timeout)` 有界超时/中断 + traceId 透传 + 失败/超时/拒绝只 warn + 优雅关闭 | MAJ-03 异步执行器 |
| `ai/config/RagSyncConfig.java`（新增） | 装配 `RagSyncDispatcher` | 独立于答疑共享客户端 |
| `ai/listener/RagSyncListener.java` | AFTER_COMMIT 监听器只调用 dispatcher 提交任务，立即返回；提交期异常防御式 warn | MAJ-03 不阻塞主接口 |
| `ai/service/RagAdminServiceImpl.java` | 注入 dispatcher；RAG 文档删除的 `AfterCommitRunner` 动作改为异步提交（原同步远程调用删除） | MAJ-03 删除接口同样非阻塞 |
| `resources/application.yml` | 新增 `app.ai.sync.*` 配置（环境变量可覆盖） | 可运维 |
| `test/.../RagSyncDispatcherTest.java`（新增） | 提交立即返回、最终调用、失败 warn、超时 warn、队列满拒绝、enabled=false | MAJ-03 执行器单测 |
| `test/.../RagSyncListenerTest.java` | 重写：验证只提交（不远程调用）、异常防御 | 异步语义锁定 |
| `test/.../RagSyncHookIntegrationTest.java` | 远端验证改 `timeout()` 异步断言；新增 2 条 sleep(3000) 非阻塞时序用例 | MAJ-03 集成验证 |
| `test/.../RagAdminApiContractTest.java` | 删除用例改异步断言；新增 MAJ-02“删除→重入”用例 | MAJ-02 验收 |
| `test/.../RagDocumentPagingExplainTest.java` | 新增 V11 结构断言 + `prepareIngest` 查行 EXPLAIN | 迁移/索引证据 |

---

## 3. MAJ-02：删除后重新入库

### 3.1 根因与修复

- 根因：业务 `prepareIngest` 对软删行“复活”并复用 `documentId`；而 ai-service `RagIngestRegistrar` 对已存在 `DELETED` 版本的 `documentId` 一律返回 3001 → 公网 `POST /admin/rag/ingest` 404，且业务行被置 FAILED，删除后永久无法重入。
- 修复（业务侧，未改 ai-service）：`prepareIngest` 只复用**未软删**行；若同课程+文件无未删行（首次入库，或历史行已 DELETED），**插入新行**（新自增 `documentId`），旧 DELETED 行不再更新。后续内部 ingest 与公网响应使用新 `documentId`/新 taskId。
- V11 迁移把 `uk_course_doc_file(course_id,file_id)` 换成“仅未删行唯一”的生成列唯一索引（软删行 `active_file_id=NULL`，MySQL 唯一索引允许多个 NULL），因此历史可保留任意多条 DELETED 行并可再次插入未删行；`(course_id,file_id)` 普通索引覆盖新查询。
- 并发保护：若并发首次入库触发唯一键冲突，回查未删行幂等复用（`DuplicateKeyException` 分支），不会产生第二条未删文档。

### 3.2 验收用例（通过）

`RagAdminApiContractTest#reIngestAfterDeleteCreatesNewDocumentId`（真实 MySQL + 真实事务 + Mock ai-service 客户端）：

1. 首次入库 → 成功，落 1 条未删文档（PROCESSING / task=rag-task-2001）；
2. 删除该文档 → 业务行 `deleted=1, rag_status=DELETED`，内部删除异步触发（`timeout(3000)` 验证客户端被调用）；
3. 删除后再次入库（新标题/新 hash）→ 202，**返回新的 `documentId`（≠ 旧 id）**，内部 `RagIngestCommand.documentId` 等于新 id（ArgumentCaptor 断言），新行 `deleted=0/PROCESSING/task=rag-task-2002`；旧 DELETED 行 title/content_hash/ingest_task_id/状态均保持不变；
4. 未删同文件再次入库 → 复用步骤 3 的新 `documentId`（`$.data.documentId` 断言），同课程+文件总行数仍为 2、未删行数 1（幂等）。

既有用例 `RagAdminApiContractTest#repeatedIngestReusesSameBusinessDocument`（未删重复入库只落 1 行）保持全绿。

### 3.3 V11 迁移与 EXPLAIN

`RagDocumentPagingExplainTest` 新增断言（真实 MySQL 8.0.46 `campuslearn_test`）：

- `v11ActiveUniqueIndexShouldExist`：存在生成列 `active_file_id`；索引含 `uk_course_doc_active_file`、`idx_course_docs_course_file`，且 `uk_course_doc_file` 已不存在。
- `prepareIngestLookupUsesCourseFileIndex`：`FORCE INDEX (idx_course_docs_course_file)` 的查行计划命中该索引且无 filesort：

```text
EXPLAIN SELECT id, deleted, rag_status, content_hash
  FROM course_documents FORCE INDEX (idx_course_docs_course_file)
 WHERE course_id = 20001 AND file_id = 1 AND deleted = 0
 ORDER BY id DESC LIMIT 1;

id  select_type  table             partitions  type  possible_keys            key                       key_len  ref         rows  filtered  Extra
1   SIMPLE       course_documents  NULL        ref   idx_course_docs_course_file  idx_course_docs_course_file  16       const,const 1     10.00     Using where; Backward index scan
```

（生成列唯一索引结构：`uk_course_doc_active_file(course_id, active_file_id)`，`active_file_id` 对 `deleted=1` 行为 NULL。）

---

## 4. MAJ-03：同步钩子不阻塞主接口

### 4.1 根因与修复

- 根因：`@TransactionalEventListener(AFTER_COMMIT)` 内同步调用内部接口，与答疑共享 25s read 超时；ai-service 可达但慢/挂起时，课程上下架、M1.6 文档删除、RAG 管理删除接口最多被阻塞 25s；失败无重试。
- 修复：
  - `RagSyncListener`（AFTER_COMMIT）只调用 `RagSyncDispatcher.submitCourseStatus/submitDocumentDelete` 提交任务并**立即返回**；
  - `RagSyncDispatcher` 用**有界线程池**（默认 2 线程 / 64 队列，守护线程，队列满拒绝并 warn）执行任务；每次远程调用放**虚拟线程**执行，后台线程最多等待 `timeout-ms`（默认 5000ms），超时中断并 warn；
  - `RagAdminServiceImpl.deleteDocument` 的内部删除同步调用改为同样的异步提交（在事务提交后经 `AfterCommitRunner` 触发）；
  - 失败/超时/拒绝/关闭中断都只 warn，不回传主业务、不重试；traceId 从提交线程快照到后台线程与虚拟线程（串联业务与 ai-service 日志）；
  - 远程调用仍严格在事务提交后（AFTER_COMMIT / AfterCommitRunner），未进事务内（AGENTS §5.1 / RED-07）。
- 配置：`app.ai.sync.enabled/pool-size/queue-capacity/timeout-ms/keep-alive-seconds/shutdown-await-ms`，环境变量 `AI_SYNC_*` 可覆盖。

### 4.2 行为测试（通过）

- `RagSyncDispatcherTest`（5 例）：提交立即返回（客户端阻塞时 <500ms 返回且最终被调用）；远程失败只 warn 不抛；单次调用有界超时（timeoutMs=200 时输出 `rag sync timeout` warn 且提交方不阻塞）；队列饱和（1 线程+1 队列）时第 3 个任务被拒绝不执行且提交不抛；`enabled=false` 时丢弃且不调用 ai-service。
- `RagSyncHookIntegrationTest`（8 例，真实 MySQL + AFTER_COMMIT）：课程上下架/文档删除异步同步成功；失败只 warn 主链路 200；非法流转不触发；新增 2 条非阻塞时序用例（下节）；既有 6 例改为 `verify(timeout(3000))` 异步断言后全通过。
- `RagAdminApiContractTest` 删除用例（软删 + 幂等重复删除 + 内部失败仍 200）改为异步 `verify(timeout(...))` 后全通过。

### 4.3 非阻塞时序测试（MAJ-03 关键证据）

`RagSyncHookIntegrationTest#hangingAiServiceShouldNotBlockCourseStatusRequest` /
`#hangingAiServiceShouldNotBlockDocumentDeleteRequest`：mock `InternalAiClient` 的对应方法内 `Thread.sleep(3000)` 模拟 ai-service 挂起，测量公网接口（MockMvc 真实安全链）响应耗时，阈值 **< 1500ms**，随后 `verify(timeout(5000))` 断言客户端最终被调用、业务数据已提交。

本机实测（同一 JVM 中单独运行这两个用例，首个请求含冷启动）：

| 用例 | mock 挂起时长 | 接口实测响应 | 断言 |
| --- | --- | --- | --- |
| `PATCH /api/v1/courses/{id}/status`（下架） | 3000ms | **649ms** | < 1500ms，异步客户端最终被调用 |
| `DELETE /api/v1/courses/{id}/documents/{documentId}` | 3000ms | **29ms** | < 1500ms，异步客户端最终被调用 |

全量测试中同类用例同样通过（无 25s 级阻塞）。修复前同样场景会同步等待内部调用（最坏 25s）。

---

## 5. 测试与构建证据

环境：JDK 21.0.12.1、Maven Wrapper 3.9.9、MySQL 8.0.46（`campuslearn_test`，Flyway 自动执行 V11 迁移）、Redis；`mvn-env.ps1` 注入 `.env.local`（不打印密钥）。

```text
# 基线（修复前，2026-12-03T22:30:30+08:00）
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 449, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS

# 修复后（2026-12-03T22:38:34+08:00）
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 459, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

新增/调整计数（净增 10）：`RagSyncDispatcherTest` +5；`RagSyncHookIntegrationTest` +2（6→8）；`RagAdminApiContractTest` +1（13→14）；`RagDocumentPagingExplainTest` +2（3→5）；`RagSyncListenerTest` 重写但 4 例数量不变。原 449 用例无删除、无 `-DskipTests`。

---

## 6. 残余风险与 SLO 语义（G7 登记建议）

1. **SLO 语义变更**：RAG 检索同步由“事务后同步等待”改为“**异步尽力**”。ai-service 失败/超时/队列满/进程崩溃会丢同步动作，`T+1min`（文档删除）/`T+5min`（上下架）检索同步 SLO **不保证**，需人工重试或后续对账任务；本轮**不做 outbox**（任务边界明确）。
2. **人工重试手段**：文档删除为幂等 DELETE，再次调用同一 `documentId` 可再次触发内部清理；课程上下架需重新触发状态流转（同状态可能被状态机拒绝）或由 G7 对账脚本/接口补偿。建议后续补“轻量对账任务”（扫描 ai-service 文档/课程过滤状态与业务表差异）。
3. **进程崩溃丢失在途任务**：`shutdown-await-ms` 默认 5s，关闭窗口内的在途同步可能丢失。
4. **队列满丢弃**：默认 2 线程/64 队列；突发大量上下架/删除（或 ai-service 全面挂起）时后续任务被拒绝并 warn（主业务不受影响）。
5. **历史 DELETED 行增长**：每轮“删除→重入”新增 1 条历史 DELETED 行（保留审计/向量清理追溯）；公开列表只查 `deleted=0`，无功能影响，但长期需要清理/归档策略（未做）。
6. **超时中断的边界**：`timeout-ms` 超时通过中断虚拟线程结束等待；若 JDK HttpClient 未即时响应中断，虚拟线程最坏持续到既有 25s read 超时（此时不占用有界 worker，仅占用廉价虚拟线程）。
7. **V11 迁移成本**：`DROP INDEX + ADD STORED 生成列` 在现有 `course_documents` 上会重建表；当前数据规模（测试库）毫秒级完成，生产大表需变更窗口/在线 DDL 评估。
8. **未修项（超本轮范围）**：`M2-MIN-02` 删除↔在途入库竞态仍存在（新 documentId 方案不改变该竞态）；`RagAdminServiceImpl.ingest` 仍同步等待内部 ingest（返回 taskId 所需，不在 MAJ-03 范围，仍受共享 25s read 超时约束）。
9. **契约/规范回填（本轮边界不允许）**：内部 `documentId` 语义未变（仍为业务 `course_documents.id`），公开 API 无字段变更，故契约无需结构性修改；但“删除后重入返回新 documentId”“同步钩子异步尽力”语义建议在 G7/契约文档回填；既有历史证据 `self-M2-T2.11-T2.12.md` 中 `uk_course_doc_file` 的 EXPLAIN 记录已过时（按边界未改历史文档）。
10. **并行任务影响**：工作区中其他模块的未提交变更（ai-service/frontend/docs）非本任务产物，本任务核心模块测试独立全绿。

---

## 7. 复现命令

```powershell
cd "C:\Users\byp\Desktop\CampusLearn AI"
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core test
# 重点用例
.\mvnw.cmd -pl campuslearn-core test "-Dtest=RagAdminApiContractTest#reIngestAfterDeleteCreatesNewDocumentId"
.\mvnw.cmd -pl campuslearn-core test "-Dtest=RagSyncHookIntegrationTest#hangingAiServiceShouldNotBlockCourseStatusRequest+hangingAiServiceShouldNotBlockDocumentDeleteRequest"
.\mvnw.cmd -pl campuslearn-core test "-Dtest=RagSyncDispatcherTest,RagDocumentPagingExplainTest"
```
