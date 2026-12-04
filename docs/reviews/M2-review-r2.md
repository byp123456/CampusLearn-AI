# M2 AI 答疑可信 — 独立审查记录（G5 Round 2）

> 审查人：**独立审查 Agent（M2 G5 Round 2）**，未参与 M2 编码、G5 r1 之后的修复与证据编写，独立上下文。
> 审查时间：2026-12-03 22:52 – 23:05（Asia/Shanghai）。
> 复审对象：**HEAD `a3d6e7b`**（`[AI] docs: add g5 business fix evidence`）；审查开始时 `git status` 干净。
> 修复轮 diff：`git diff 6fe5b20..a3d6e7b`（4 个修复/证据提交，**35 files / +2391 / −591**）：`a290c25` 意图评分+缓存 scope、`16b8b1c` 异步同步+重入、`28b1625` 前端超时、`a3d6e7b` 业务修复证据。
> 复审输入：`docs/reviews/M2-review.md`（r1，6 major）、`docs/spec/M2-ai-chat.md`、`docs/spec/M2-eval-set.md`、`Implements.md` v1.4、`AGENTS.md`、修复自证 `self-M2-G5-fix.md` / `self-M2-G5-fix-business.md` / `self-M2-T2.13.md` §12、`M2-eval-report.md` §12（Round 5）、`M2-e2e.md`、`docs/evidence/M2-g4-verification.md`（G4 r1）。
> 方法：**只读静态审查**（源码/测试/迁移/配置/脚本/证据/契约逐行核对）+ `git diff/show/status` + grep/glob + 读取修复后的 **fresh `target/surefire-reports`**（22:54–22:56）+ 读取 Round 5 原始评测 JSON（`%TEMP%\m2-eval`）+ MySQL 8.0 官方在线 DDL 文档核对 + **独立 Python 复刻 28 组新评分规则**（从 Java 源码解析，不改仓库）对真实评测集与本人自拟探针集执行。**未运行任何会写 `target/`、`dist/` 的构建/测试**（G4 r2 正在并行运行，见 §6）；未 `git add/commit/checkout`；未修改任何代码/测试/配置/文档；唯一写入本文件。
> **结论：APPROVE WITH FINDINGS（0 blocking / 0 新 major / 7 新 minor + 2 nit）。**
> r1 的 6 项 major：**代码侧 5 项（MAJ-01/02/03/05/06）已修复并闭环**（其中 MAJ-01/03 留残余风险需 G7 书面接受），**MAJ-04 仅部分闭环**（strict/per-course 指标已完成，**语料/P 集人工抽检仍由人类阻塞**）。可进入 G6（前置：G4 r2 在 `a3d6e7b` 上的正式回执落盘），**G7 不得在 §5 人类前置完成前批准**。

---

## 0. 结论摘要

| 维度 | 结论 |
| --- | --- |
| r1 major 闭环 | **5/6 代码侧闭环**（MAJ-02/05/06 完全；MAJ-01/03 主体修复+残余风险）；**MAJ-04 人类前提未完成**（非代码可修） |
| 新阻断/新 major | **0 blocking / 0 新 major**；新 minor 见 §2（异步同步时序、V11 迁移运维、契约回填、未见集独立性、重入元数据复位、并发回查、可观测） |
| 防线未突破 | 评测集文件与门禁口径未被改动；无 skip/删测试；无 RED-01~07 触碰；无密钥入仓 |
| 计数一致性 | ai-service **256**（43 类）/ 业务 **459**（73 类，fresh surefire）/ 前端 **404**（55 文件，证据）与修复自证一致；README/环境文档仍写 247/449/399（NIT-01） |
| 可进入 G6 | **条件可**：仅缺 G4 r2 在最终 HEAD 上的正式验证回执（审查期间正在跑，See §6） |
| 可进入 G7 | **不可**：§5 的 ★ 人类前置（语料/P 集抽检、FAQ 口径、书面接受残余风险等）未完成 |

### 0.1 独立复核的计数（不运行构建，读取并行 G4 r2 的 fresh 产物）

| 项 | 证据（只读） | 结论 |
| --- | --- | --- |
| ai-service 测试 | `ai-service/target/surefire-reports`：43 个类，合计 **256 tests / 0 fail / 0 error / 0 skip**（mtime 22:54:51） | 与 `self-M2-G5-fix.md:126` 的 256 一致 |
| 业务单体测试 | `campuslearn-core/target/surefire-reports`：73 个类，合计 **459 tests / 0 fail / 0 error / 0 skip**（mtime 22:56:41） | 与 `self-M2-G5-fix-business.md:150`、`M2-e2e.md:11` 的 459 一致 |
| 前端测试 | `self-M2-T2.13.md` §12.3：`Test Files 55 passed (55)` / `Tests 404 passed (404)`、0 fail/0 skip | 本审查未运行前端测试，交 G4 r2 复核 |
| 增量构成 | ai-service +9 = 意图检测 3→6、缓存单测 8→11、缓存集成 5→7、ChatService +1；业务 +10 = Dispatcher +5、钩子集成 6→8、契约 13→14、EXPLAIN 3→5 | 与 surefire 逐类计数一致；**无测试被删除**（diff 无删除文件） |
| 跳过/禁用 | 全仓 grep `@Disabled`/`assumeTrue`/`-DskipTests`：0 命中；fresh 报告 `Skipped=0` | RED-05 通过 |
| 评测直接证据 | `%TEMP%\m2-eval\results-round5-20261203-223738.json`：100 items，metrics 与 `M2-eval-report.md` §12 完全一致（74/74、strict 74/74、N 26/26） | 报告非手写伪造 |

---

## 1. r1 major 闭环表

| r1 编号 | r2 状态 | 修复要点（file:line） | 证据（测试/构建/评测） | 残余 |
| --- | --- | --- | --- | --- |
| **MAJ-01** 咨询意图过拟合/误杀 | ✅ **修复（条件闭环）** | `ConsultationIntentDetector.java:55-155` 重写为可解释评分（强 26×5、语境 2×3、弱 1、技术抑制 3 组×−2 封顶 −3，阈值 5），`evaluate()` 返回分数/标签；`ChatService.java:135-141` 命中即短路；N/P 自检**真实读取** `docs/eval/M2-eval-set.json`（`ConsultationIntentDetectorTest.java:241-258`） | `ConsultationIntentDetectorTest` 6 tests 全绿；本审查独立复刻规则：**N 26/26、P 0/74**；真实 Round 5：N 26/26 兜底、P 0 误判 | 未见集为**修复方自拟**且关键词与规则重叠；本审查独立探针：未见咨询召回 **22/30（73.3%）**、技术/灰区问题被短路 **6/30（20%，其中明确技术误判 2 条）**；测试名“独立探针 0 误判”无留证 → **G7 接受/继续迭代**（§2 R2-MIN-04、§5 G7-R2-03） |
| **MAJ-02** 删除后无法重入 | ✅ **闭环** | `RagCourseDocumentServiceImpl.java:82-94,184-216`：`prepareIngest` 只复用**未删行**，无未删行则**插入新行（新 documentId）**；旧 DELETED 行保留；`V11__rag_document_reingest.sql:23-32` 生成列 `active_file_id` + `uk_course_doc_active_file(course_id,active_file_id)` + `idx_course_docs_course_file`；并发唯一键冲突回查复用 | `RagAdminApiContractTest#reIngestAfterDeleteCreatesNewDocumentId`（真 MySQL：新 id、旧 DELETED 行不变、未删重复入库幂等、行数 3 步断言）；`RagDocumentPagingExplainTest#v11ActiveUniqueIndexShouldExist/#prepareIngestLookupUsesCourseFileIndex`；fresh 业务 459 / ai-service 256 全绿无回归 | 生产大表迁移/回滚与契约回填见 §2 R2-MIN-02/03、§5 G7-R2-05 |
| **MAJ-03** 同步钩子阻塞主接口 | ✅ **闭环（SLO 语义变更）** | `RagSyncDispatcher.java:47-163`：有界线程池（2/64，守护线程，AbortPolicy）+ 单次远程调用放虚拟线程并 `join(5s)` 超时中断 + traceId 透传；`RagSyncListener.java:41-51` AFTER_COMMIT 只提交立即返回；`RagAdminServiceImpl.java:169-187` 删除改异步提交；`RagSyncProperties.java:24-47` + `application.yml:116-128` 可配置 | `RagSyncDispatcherTest` 5 例（提交 <500ms、失败 warn、超时、队列满拒绝、enabled=false）；`RagSyncHookIntegrationTest` 8 例含 2 条 mock `sleep(3000)` 时序（实测 649ms / 29ms < 1500ms，客户端最终被调）；`RagSyncListenerTest` 4 例重写；集成 6 例改 `timeout()` 异步断言 | 变为“异步尽力”：失败/超时/队列满/进程崩溃/关闭窗口会丢同步，**T+1min/T+5min SLO 不再保证**；无 outbox/重试/对账；**并发任务无序**（新 R2-MIN-01）；`RagAdminServiceImpl.ingest` 仍同步 ≤25s（不在 r1 范围）→ G7 接受（§5 G7-R2-04） |
| **MAJ-04** 评测有效性/人工抽检 | ⏳ **部分闭环（人类阻塞）** | `eval-m2.ps1` 新增辅助 **strict 引用命中**（title 全等 + 期望 chunk/answer 关键词命中 snippet/answer）与 **per-course 覆盖**，门禁口径/阈值/评测集**未改**；`M2-eval-report.md` §12.3 诚实说明 strict 与 primary 本轮同为 100%、**区分度有限**，另给离线 snippet 覆盖 56/74=75.68% | Round 5 真实复跑（真实 DashScope，P 95 11.3s/最长 14.4s，0 HTTP 失败）；raw JSON 自洽；评测集文件 mtime 21:09 未变（无篡改） | **人工事项全部仍未完成**：语料 6 篇抽检、P 集 30 条（≥40%）抽检、FAQ 9 条口径确认+补库、评测报告确认；N 100% 仍由规则短路保证（门禁与实现同源）；咨询规则拟合风险未登记 `decisions` → G7 前置（§5 G7-R2-01/02/03） |
| **MAJ-05** 前端 15s 超时 | ✅ **闭环** | `frontend/src/api/ai.ts:19-30,122-129`：`AI_CHAT_TIMEOUT_MS=30_000` 仅对 `POST /ai/chat` 单请求覆写（全局 15s 不变）；`http.ts:100-127` 识别 `ECONNABORTED/ETIMEDOUT` 无响应为友好“请求超时”；`errors.ts:34-40,150-161`；`aiChat.ts:217-233` 超时/网络异常文案细分 | `ai.spec.ts`（30s 断言 >25s、全局仍 15s、超时文案+`isTimeout`）、`http.spec.ts`（ECONNABORTED/ETIMEDOUT）、`aiChat.spec.ts`（UI 文案）；前端 399→404，type-check/build 通过（自证 §12.3） | 仅 jsdom 配置级断言，“16–25s 慢正常回答真实展示”未做联调；三层超时表未入契约（M2 spec §8.5 仍 25s/20s，Implements §11 仍 read 5s）→ G7-R2-06/07 |
| **MAJ-06** 缓存 scope 跨课程 | ✅ **闭环** | `LowConfidenceCache.java:146-176`：有 courseId 保持 `{courseId}`；无 courseId 用 `global:{sha256(sorted distinct accessibleCourseIds) 前16hex}`；`ChatService.java:143-171,306-332` 读写均携带已 distinct 的 accessible；scopeHash 计算已用 Python 独立复算与自证示例一致（`93c69ba5671e3779` 等） | `LowConfidenceCacheTest` 11 例（key 格式/归一化/范围不同不同 key）；`LowConfidenceCacheIntegrationTest` 7 例（同问题不同可访问范围→2 次检索/2 条质量数据/不同 key；`[A,B]` vs `[B,A,A]` 命中；courseId 不受范围变化影响）；`ChatServiceTest` +1 | 契约 `M2-ai-chat.md:251` 仍写旧 key（G8 回填）；FAQ 变更 10min TTL 内不可见＝设计行为；64bit scopeHash 截断对本场景可接受；无 courseId 多范围命中率略降（安全换取的合理代价） |

**闭环计数：5/6 代码侧闭环（3 完全 + 2 带需 G7 接受的残余）；MAJ-04 人类前提 OPEN。**

---

## 2. 新发现问题（R2）

### 2.1 Minor（7）

| 编号 | 级别 | 文件 : 行 | 问题 | 建议 |
| --- | --- | --- | --- | --- |
| **R2-MIN-01** | minor（异步化引入的新时序风险，建议 G7 前处置或书面接受） | `campuslearn-core/.../ai/sync/RagSyncDispatcher.java:55-61,93-106`；`ai/listener/RagSyncListener.java:41-51`；`ai-service/.../rag/status/RagCourseStatusRepository.java:27-38` | 线程池默认 **2** 线程 + 无按 courseId/documentId 串行化：同一课程“下架→上架”两次事件可被并发执行，**到达 ai-service 的顺序不确定**；ai-service 为 LWW upsert（`ON CONFLICT DO UPDATE`），最终 `rag_course_status.on_shelf` 可能是过期值，且不会自愈（要等下一次状态变更）；删除/入库因新 documentId 不受影响，但课程上下架过滤（检索 `COALESCE(on_shelf,TRUE)`）会错到下一次人工操作 | ① 默认 `AI_SYNC_POOL_SIZE=1`（FIFO 单线程即保序）或按 key 串行化/带版本号忽略旧事件；② 补“同课程快速两次反转”集成用例；③ 若接受，写入 G7 接受清单并附人工补偿手段 |
| **R2-MIN-02** | minor（迁移运维/回滚） | `campuslearn-core/src/main/resources/db/migration/V11__rag_document_reingest.sql:23-32` | `ADD COLUMN ... GENERATED ALWAYS AS (...) STORED` 在 MySQL 8.0 的在线 DDL 中 **Instant=No / In Place=No / Rebuilds Table=Yes / 允许并发 DML=No**（官方表：`STORED` 列只能用 `ALGORITHM=COPY` 重建表；`VIRTUAL` 列可 Instant/InPlace 且允许 DML，见文末引用）；同时 V11 拆成两条 DDL（先 DROP 旧唯一索引、再 ALTER 加列/索引），MySQL DDL 非事务——若第二条失败，库会停在“无唯一约束 + Flyway failed”状态，应用无法启动；**回滚未提供 down 方案**，且若要恢复 `uk_course_doc_file`，只要存在“同课程+同文件的 DELETED 历史行 + 当前行”就会建索引失败，必须先清理历史行 | 当前测试库数据量毫秒级、可接受；G7/G8 必须登记生产变更窗口与回滚步骤。建议后续迁移改 `VIRTUAL` 生成列（唯一索引用）以走 Instant/InPlace+并发 DML；或把生成列/索引拆成可重入的独立迁移并给 `down` 脚本/回滚 SQL（先归档 DELETED 行再重建旧唯一索引） |
| **R2-MIN-03** | minor（契约/证据未回填，G8 前必办） | `Implements.md:695,711,875,900,932,954,979,1019,1047,1072,1089,1119,1138`；`docs/spec/M2-ai-chat.md:251,256-259`；`docs/evidence/self-M2-T2.11-T2.12.md:177,299` | 重入策略仍未写“删除后重入=新 documentId”；§8.4/§11.7.1/§11.7.2 仍写“**同步**执行/同步软删/read 5s”，而实现已改为异步尽力、业务 read 25s；§11 各接口仍 read 5s（r1 MIN-04 未修）；M2 spec §8.4 缓存 key 仍写旧 `{courseId 或 global}` 口径、§8.5/§9 超时表无前端 30s；历史证据“同课程+同文件只落 1 行”“M1.6 再添加同文件仍 4001”已被 V11 行为改变 | 这批均为“行为正确但文字过期”，不阻塞 G6；G8 前必须回填：删除→重入返回新 documentId、同步钩子“异步尽力”语义、内部 read 25s、缓存 key scopeHash、三层超时表（前端 30s/业务 25s/AI 20s）；并更新/加注历史证据的过时断言（或在 `docs/decisions.md` 登记“历史证据不回溯”口径） |
| **R2-MIN-04** | minor（质量证据独立性） | `ConsultationIntentDetectorTest.java:25,43,166`（JavaDoc 说“规则拟定后加入，不参与规则拟定”、另一处又说“构造于规则拟定前”；DisplayName 称“独立探针 0 误判”但仓库无任何探针产物）；`self-M2-G5-fix.md:35-48,176` | 28 条未见正例由**修复方自拟**且大量直接使用规则词（讲义/课件、持续更新、零基础、先修、学时、补学、大纲、就业/岗位/简历、试看、有效期、反复观看…）；26 条技术负例**包含 r1 报告点名的 7 条误判例与用户指定例**（属“按审查反馈调参”，可理解但**不是独立 holdout**）；因此 28/28、0/26 对“泛化性”证明力弱，且测试 DisplayName 的“独立探针 0 误判”属无证据自述 | ① 修正测试 JavaDoc/DisplayName 与自证口径（删除“独立探针”表述或补探针脚本+结果留证）；② 把“规则拟合 N 集/未见集自拟”风险写入 `docs/decisions.md` 并纳入 G7 接受；③ 建议 G7 人工抽检时顺带对咨询规则做一次**人类独立改写抽样**（20–30 条真实用户表述），作为后续 M3 改进基线；④ 规则维护侧继续收紧“老师/课程 + 技术词”灰区（见 §3.1） |
| **R2-MIN-05** | minor（行为边角） | `RagCourseDocumentServiceImpl.java:184-216`（`insertPending/newPending`） | 删除后重入会**新建行**并固定 `sortOrder=0`、`freePreview=false`，不继承旧 DELETED 行的排序/免费试看属性；若某文档曾配置免费试看，RAG 管理删除→重入后试看属性丢失（需人工重设） | 重入时从同课程+同文件最近一条 DELETED 行复制 `sortOrder/freePreview`（或产品上明确登记“重入=新文档，属性重置”）；补一条断言 |
| **R2-MIN-06** | minor（并发边角） | `RagCourseDocumentServiceImpl.java:190-197`（`DuplicateKeyException` 回查） | 并发首次入库时，事务内第一条 `SELECT` 已在 REPEATABLE READ 建立快照；若并发事务随后提交，回查的普通 `SELECT` 可能仍看不到该行 → 重新抛 `DuplicateKeyException`（500/7001）而非幂等复用。概率低，但“并发保护”并非全场景成立 | 回查改为 `SELECT ... FOR UPDATE`（当前读）/新事务读取，或把幂等收敛到“插入冲突→独立事务回查”；与 r1 MIN-02（删除↔在途入库竞态）一并登记 |
| **R2-MIN-07** | minor（可观测） | `RagSyncDispatcher.java:93-144` | 异步同步的丢弃（队列满/超时/失败/关闭）**只有 warn 日志**，无指标/计数；T+1min/T+5min SLO 已降为“尽力”，但运维无法量化丢失、无法做 SLO 看板/告警，人工对账也缺入口 | 加轻量计数指标（如 `ai_sync_dispatch_total{action,result}`）或至少定期汇总日志；在 G7 登记“同步失败人工重试/对账手段” |

### 2.2 Nit（2）

| 编号 | 文件 : 行 | 问题与建议 |
| --- | --- | --- |
| **R2-NIT-01** | `README.md:7`、`docs/00-environment.md:127`、`docs/01-process.md:105`（仍写 ai 247/业务 449/前端 399） | 修复后计数已变（256/459/404），自证与 fresh 报告一致但 README/环境/流程文档未滚动（写作用域所限）。G4 r2/G7 前统一更新（属 r1 NIT-01 同类文档漂移） |
| **R2-NIT-02** | `RagSyncHookIntegrationTest.java:58,166-192,230-252`；`M2-e2e.md:7-14` | ① 非阻塞时序用例阈值 1500ms，实测 649ms 含 JVM 冷启动，慢机的 CI 上有小概率抖动；② `M2-e2e.md` 新证据是在 `HEAD=6fe5b20 + 33 条未提交改动`上跑出的（22:50–22:52，随后 22:52:24–31 才提交 `a3d6e7b`），严格说不是最终 HEAD 的回执；③ 关键原始产物在 `%TEMP%`（非仓库、易丢）。建议 G4 r2 在 `a3d6e7b` 上重跑 E2E/评测并留正式回执（审查期间 G4 r2 已在跑，见 §6） |

---

## 3. 重点项逐项结论

### 3.1 MAJ-01 — 咨询意图过拟合（**修复有效，残余风险中低**）

**做得对的部分**

- 规则从“关键词命中即短路”改为**可解释评分**：`evaluate()` 返回 `score/serviceScore/techPenalty/serviceSignals/techSignals`（`ConsultationIntentDetector.java:140-155,207-224`），ChatService 只在 consultation=true 时短路（`ChatService.java:135-141`），可审计/可排障；产品代码无整句问题硬编码（26+2+1+3 组通用语义规则）。
- **N/P 自检真实读取评测集**：`ConsultationIntentDetectorTest.java:241-258` 从 `../docs/eval/M2-eval-set.json` 读原始题目，断言 N=26/26、P=74/74 不命中；本审查独立解析 Java 规则（28 组）复跑同一评测集：**N 26/26 命中、P 0/74 误判**，测试未注水。
- 技术抑制方向正确：r1 点名的 `Windows/JDK 环境变量`、`Spring 事务源码`、`Linux 慢查询`、`Mac MySQL 报错`、`操作系统死锁`、`Spring Boot 入门配置数据源` 等已不被短路（已验证）。
- 修复保留了“含技术词的合法咨询”通道（技术扣分封顶 3，N-19 类“课程代码案例支持哪些系统 Windows/Mac/Linux”仍命中）。
- 真实 Round 5：P 74/74 正常回答、N 26/26 兜底（N 延迟 P95 12ms），说明本次改规则未破坏主链路。

**“未见集是否独立 enough” — 不够**

- 28 条未见正例与 26 条未见负例均为**修复 Agent 自拟**（自证 §6.1 承认“非独立第三方 holdout”），且：
  - 正例**直接复用规则词**（“多少钱/优惠”“讲义/课件”“零基础”“先修”“学时”“补学”“大纲”“就业/岗位/简历”“试看”“有效期”“反复观看”）→ 100% 召回是规则覆盖的自证，不是泛化性证明；
  - 负例**包含 r1 报告点名的 7 条误判例与用户指定例**（属针对审查反馈调参，合理但非独立）；
  - 测试 JavaDoc 自相矛盾（`:25` 说“规则拟定后加入”，`:43`/自证说“规则拟定前构造”），DisplayName 声称“**独立探针 0 误判**”但仓库无探针脚本/结果留证 → 证据表述瑕疵（R2-MIN-04）。
- **本审查独立探针**（解析同一 Java 规则为 Python，本审查自拟、未参与修复；因规则已读，非严格盲测，仅作指示）：
  - 未见咨询表述 30 条：命中 22（**73.3%**，低于测试目标 90%）。漏判例：`买了之后多久能学完？`（3 分，`多久能学完` 不匹配 `多久学完`）、`一周大概要花几个小时？`（0 分，无“每周/学时”）、`课程支持手机上看吗？`（4）、`这门课买了以后能看多久？`（3）、`这个课程是给初学者还是有一定基础的人？`（4，“有一定基础”不匹配“有基础”）、`课程内容多久更新一次…`（4）、`课程配套的实战项目多不多？`（1）、`课程里包含几个实战项目？`（1）。→ **新表述/同义改写漏判风险真实存在**（漏判会落回 RAG；N 类漏判可能被模型带引用强答，但概率低于 r1）。
  - 未见技术/灰区问题 30 条：被短路 **6 条（20%）**；其中**明确技术误判 2 条**：`老师，课程中 Spring Boot 的自动配置原理是什么？`（score 6）、`老师，课程中的算法复杂度怎么分析？`（score 7）；另 4 条为灰区（`老师，这门课的代码案例怎么运行？`、`老师，课程项目的源码地址在哪？`（`DATA_SOURCE` 规则本意命中资源获取）、`老师，课程的项目部署需要买服务器吗？`、`老师，这门课的知识点考试会考哪些？`）。误判机理：**“老师”(+5) + “这门课/课程中”(+3) = 8，仅需 1 组技术词（−2）即达 6 ≥ 5**；技术抑制封顶 3 反而抬高了“老师+课程语境”组合的误判下限。
  - 结论：**误杀率显著下降（r1 33% → 本轮明确技术 ≈6.7%/灰区 20%），但仍未消除**；建议按 §2 R2-MIN-04 收紧（如“老师/教师”权重降级为需搭配服务名词、或对“原理/实现/复杂度/怎么配置/报错”类技术问法加硬性守卫），并把灰区样本补进仓库回归。

**残余风险等级：中低（可 G7 接受，需书面登记 + 持续迭代）；不构成 blocking。** 维护成本：规则 32 组集中维护，可解释性尚可；但“新表述漏判”是该方案固有代价，必须靠 FAQ 运营与人类抽样补足，不能对外宣称“咨询意图已解决”。

### 3.2 MAJ-02 — 删除后重入（**闭环，迁移/契约有残余**）

**正确性**

- 语义修复方向正确：业务侧用**新 documentId** 重入，不改 ai-service（内部 `documentId` 语义不变、无需新契约字段/错误码），避免“DELETED→3001”死锁；旧 DELETED 行保留满足向量清理/审计追溯。
- V11 设计正确：`active_file_id = IF(deleted=0, file_id, NULL)`，软删行为 NULL；MySQL 唯一索引允许多个 NULL，因此可保留任意多条历史 DELETED 行，同时保证“同课程+同文件至多一条未删文档”；`file_id` 为 `BIGINT UNSIGNED NOT NULL`（V6:28）、`deleted TINYINT NOT NULL DEFAULT 0`（V10:23），类型与可空性匹配，生成列表达式确定性合法。
- 幂等/并发：未删重复入库复用同一 documentId（既有 `repeatedIngestReusesSameBusinessDocument` 仍绿）；并发首次入库用 `DuplicateKeyException` 回查复用（残余边角见 R2-MIN-06）。
- 证据充分：契约测试覆盖“删除→重入新 id→旧行不变→再重复入库仍复用新 id→未删行数 1”四步；V11 结构断言（含 `uk_course_doc_file` 已不存在）+ `findActive` 的 EXPLAIN（`FORCE INDEX` 后反向索引扫描无 filesort）；测试库真 MySQL 8.0.46 迁移成功。
- 既有读取路径（M1.6 列表、AI 内容接口）均带 `deleted=false`（r1 已核），新历史行不会出现在公开/业务列表。M1.6 `CourseDocumentService.add` 对“仅软删行”现在会**新建未删行**（旧行为 4001），这是本修复的合理副作用，但 `self-M2-T2.11-T2.12.md:177,299` 的历史说法已过时（R2-MIN-03）。

**残余（不阻塞）**：V11 在 MySQL 8 是 **COPY 重建表、阻塞并发 DML** 的迁移（官方在线 DDL 表；当前数据量小），回滚需先清理历史 DELETED 行才能恢复旧唯一索引，且无 down 脚本（R2-MIN-02）；重入丢 `freePreview/sortOrder`（R2-MIN-05）；契约 §8.1“重入策略”未写“删除后重入=新 documentId”（R2-MIN-03）。

### 3.3 MAJ-03 — 同步钩子异步化（**闭环，SLO 语义变更 + 时序风险**）

**实现核对**

- AFTER_COMMIT **立即返回**：`RagSyncListener` 只调用 `dispatcher.submit*`（`RagSyncListener.java:41-51`），提交期异常被防御式吞掉只 warn；删除路径 `RagAdminServiceImpl.java:180-186` 经 `AfterCommitRunner`（无活动事务时立即执行）+ dispatcher 提交，主接口不再等 ai-service；远程调用仍严格在事务提交后（AGENTS §5.1 未破）。
- 线程池：`ThreadPoolExecutor(core=max=2, keepAlive=60s, LinkedBlockingQueue(64), AbortPolicy)` + daemon 线程（`RagSyncDispatcher.java:45-62`），`allowCoreThreadTimeOut(true)` 合规；队列有界，满时拒绝只 warn，**不回压主线程**。
- 单次调用超时：后台线程把远程调用放**虚拟线程**并 `join(timeoutMs=5000)`，超时 `interrupt` + warn，不占满 worker（`RagSyncDispatcher.java:111-144`）；失败/超时/中断/取消逐类 warn，不重试、不回传；traceId 从提交线程快照并写入池线程/VT（MDC），内部客户端读取后写 `X-Trace-Id`/body traceId，链路可查。
- 关闭：`@Bean(destroyMethod="close")` + `executor.shutdown/awaitTermination(5s)/shutdownNow`（`RagSyncConfig.java:20-24`、`RagSyncDispatcher.java:150-163`）；无无界队列、无 `synchronized` 远程调用（RED-07）。
- 配置：`app.ai.sync.enabled/pool-size/queue-capacity/timeout-ms/keep-alive-seconds/shutdown-await-ms` 默认 true/2/64/5000/60/5000，环境变量可覆盖（`application.yml:116-128`）；`RagSyncProperties` 对非法值回退默认（含 keepAlive>0 约束）。**默认值本身合理**（5s 远小于共享 25s read；64 队列对单实例足够），唯一问题是 2 线程破坏同 key 顺序（R2-MIN-01）。
- 测试时序真实性：`RagSyncDispatcherTest` 直接验证“提交立即返回、客户端最终被调用、单次超时、队列满拒绝、enabled=false”；`RagSyncHookIntegrationTest` 用 MockMvc 真安全链 + mock 客户端 `Thread.sleep(3000)` 实测两个公网接口 649ms/29ms（阈值 1500ms），并 `verify(timeout(5000))` 客户端最终被调 → 能证明“AFTER_COMMIT 不再等待远程调用”，属于**同 JVM 集成级**而非真实 ai-service 挂起 E2E（真实挂起仍无用例）。

**残余风险（G7 接受项）**

1. **SLO 语义变更**：同步钩子从“事务后同步等待”变为“**异步尽力**”；ai-service 失败/超时/队列满/进程崩溃/关闭窗口都会丢同步动作，`T+1min`（文档删除）/`T+5min`（上下架）不再保证；无 outbox/重试/对账（自证 §6.1-6.4 已登记，但未量化、无指标，见 R2-MIN-07）。人工补偿：文档删除可重复调用同一 DELETE；课程上下架需重新触发状态流转或后续对账任务。
2. **顺序性**：见 R2-MIN-01（同 key 事件可乱序，LWW 可能落过期状态）。
3. **虚拟线程滞留**：超时 interrupt 后若 JDK HttpClient 未即时响应，VT 最坏到 25s read 超时才结束（廉价、有界，不占 worker）；不属于线程泄漏。
4. **范围外仍同步**：`RagAdminServiceImpl.ingest` 仍需同步等内部登记拿 taskId（≤25s；r1 未要求改，登记为残余）。
5. 契约 §8.4/§11.7 仍写“同步执行/read 5s”（R2-MIN-03）。

### 3.4 MAJ-05 — 前端超时（**闭环，联调/契约待补**）

- 三层链路现为：**前端 axios 30s（仅 `/ai/chat`）> 业务 read 25s > ai-service→DashScope read 20s**，与“慢正常回答不被浏览器先杀”的目标一致；全局 `REQUEST_TIMEOUT_MS=15_000` 未动，仅 `/ai/chat` 单请求覆写（`ai.ts:122-129`），不影响其它 AI/普通请求（上传 60s 覆写语义不变）。
- 超时识别与文案：`toApiError` 对“无 HTTP 响应 + ECONNABORTED/ETIMEDOUT”返回 `NETWORK_ERROR_CODE` + “请求超时，请稍后重试” + `ApiError.isTimeout`（不新增/篡改契约错误码）；AI 页错误气泡细分“请求超时/网络异常”，不暴露 `timeout of xxxms`、`ECONNABORTED`（`errors.ts:34-40,150-161`、`http.ts:100-127`、`aiChat.ts:217-233`）。
- 测试：`ai.spec.ts` 断言单请求 `config.timeout=30000`、`AI_CHAT_TIMEOUT_MS > 25000`、`REQUEST_TIMEOUT_MS=15000` 且 `http.defaults.timeout` 未变；`http.spec.ts` 断言两种超时码归一与友好文案；`aiChat.spec.ts` 断言 UI 文案且非超时网络错误不被吞并（+5 用例，404 全绿）。
- 残余：① 只有 jsdom 配置级断言，**没有“响应 16–25s 仍成功展示”的真实联调/E2E**（自证 §12.3 已声明交 Lead/E2E）；② 三层超时未写入契约/规范（M2 spec §8.5 表仍只有业务 25s/AI 20s；Implements §11 仍 read 5s）；③ 权威计数以 G4 r2 前端复跑为准。→ G7-R2-06/07。

### 3.5 MAJ-06 — 缓存 scope（**闭环，契约回填待补**）

- key 规则落地：有 courseId 完全保持 T2.7 口径；无 courseId 为 `ai:lowconf:global:{sha256(sorted(distinct accessibleCourseIds) 逗号连接) 前16hex}:{qHash}`；`scope()`/`scopeHash()` 对 null/空、顺序、重复做了归一（`LowConfidenceCache.java:146-176`），本审查用 Python 复算 `[1..6]→93c69ba5671e3779`、`[1,2,3,4,5]→b726eed184cea30d`、`[1]→6b86b273ff34fce1` 与自证一致。
- ChatService 读/写缓存均传 `distinctCourseIds(request.accessibleCourseIds())`（`ChatService.java:127,143-171,306-332`），缓存内容（FAQ 的选取范围）与 key 的 scope 一致，**跨可访问范围的 FAQ 越界已封闭**；有 courseId 时 FAQ scope 固定该课程，不受 accessible 变化影响（保持 T2.7 语义）。
- 测试：单测 11 例（key 格式、16hex、范围不同 key 不同、scopeHash 排序去重、get/put 按范围、JSON/TTL/损坏/Redis 异常/开关/无敏感字段）；集成 7 例用真实 Redis db1：不同范围不共享（2 次检索/2 条质量数据/不同 key）、同范围归一命中、courseId 不受范围影响、命中不调检索/模型；`ChatServiceTest` +1 断言 accessible 传递。测试覆盖充分。
- 残余：契约 `M2-ai-chat.md:251` 未回填（R2-MIN-03）；FAQ 变更 TTL 10min 内不可见为设计；scopeHash 64bit 截断对“课程级运营 FAQ”（非个人数据）可接受；旧 `global:{qHash}` key 10min 内自然过期、无迁移，行为正确。

### 3.6 评测/质量（MAJ-04）

- **Round 5 primary/strict 可信度**：真实 DashScope 复跑（22:37:38→22:46:34），原始 JSON 100 条、metrics 与报告一致；traceId 100/100 一致、HTTP 失败 0、MODEL_FAILED=0、RETRIEVAL_FAILED=0；评测集文件未改（mtime 21:09，早于本轮）、脚本门禁阈值未改、仅新增辅助列 → **未发现指标游戏/伪造**。
- **strict 区分度**：报告 §12.3 自述“73 条 chunk/answer 关键词同时命中、1 条仅 chunk 命中；本轮 strict 与 primary 同为 100%，因每课程 1 篇 KB 文档，区分度有限，不能单独证明 chunk 级精确定位”，并补充离线 snippet 覆盖 56/74（75.68%）、chunk_keyword 覆盖 104/241（43.15%）——**披露诚实**，没有把 strict 包装成“更严格的证明”。strict 仍属“字面匹配”，非语义判定。
- **深层局限仍在**：N 集 100% 由咨询规则直接短路实现（规则命中即必过），门禁本质是“规则对 N 集的覆盖率”，不是低置信判别能力；P 集引用命中按 `citation.title` 全等且每课程仅 1 篇 KB 文档（任意 chunk 引用都算命中）；无 chunk 级语义抽样。r1 MAJ-04 的根因未变（这也是为什么人工抽检不可替代）。
- **人工事项仍未完成（必须由人类做）**：`M2-eval-set.md:105,123-131` 要求：
  1. `docs/kb/` 6 篇语料**人工抽检**（每篇前 10 行 + 关键结论 + FAQ 运营口径；确认无错误知识/夸大承诺）；修订则需重 seed（`scripts/seed-kb.ps1`）→ contentHash 变更 → 重跑评测并更新报告；
  2. P 集 **人工抽检 30 条（≥40%）**；不通过重生成该题；
  3. FAQ 运营口径确认（`docs/kb/faq-candidates.md` 9 条“待人工确认”涉及购买/更新/退款/就业承诺）+ 入库后重跑评测（验证 `faq_keywords` 口径与 FAQ 兜底）；
  4. **评测报告确认**（G7 前）。
- 建议人类抽检时同步做一次**独立咨询意图抽样**（真实用户表述 20–30 条）作为规则 holdout；不必改变已批准门禁口径，但应写入 G7 记录。

---

## 4. 红线核查（RED-01~07，复查修复轮 diff）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata | **PASS** | 修复 diff 无 `pom.xml` 变更；grep 无相关依赖/配置；无治理组件 |
| RED-02 业务 MySQL 与 pgvector PG 不混用 | **PASS** | 修复未动数据源/迁移；ai-service 仍仅 PG_URL；业务侧仅新增/调整业务 MySQL 迁移 V11 |
| RED-03 ai-service 不连业务 MySQL | **PASS** | 修复轮 ai-service 主代码仅动 `chat/`（intent/cache/ChatService），无数据源/MySQL 驱动变化 |
| RED-04 不改订单唯一索引/下单幂等 | **PASS** | diff 无 `order/**` 文件；V11 仅改 `course_documents` |
| RED-05 不删/跳过测试 | **PASS** | diff 无删除文件；grep `@Disabled/assumeTrue/-DskipTests` 0 命中；fresh 报告 256/459、Skipped=0；新增测试 +9/+10/+5 |
| RED-06 不硬编码密钥 | **PASS** | diff 无密码/密钥新增（仅测试 `Bearer TEACHER_TOKEN`、证据中 `<redacted>`）；配置全部 `${ENV:}` 占位 |
| RED-07 不在 synchronized 内远程调用 | **PASS** | 修复新增 `RagSyncDispatcher` 无 `synchronized`；有界池 + 虚拟线程 + 事务提交后执行；`TraceContext` 显式传递 |

---

## 5. G7 人类接受清单（含 r1 遗留 + r2 新增）

> 带 ★ 的为 **G7 前置必办**；其余为书面接受项。G6 另需 G4 r2 正式回执（§6）。

| 编号 | 事项 | 影响/说明 | 处置 |
| --- | --- | --- | --- |
| ★ G7-R2-01 | **语料/P 集人工抽检 + 评测报告确认**（r1 G7-01/MAJ-04） | AC-M2-10 结论的前提；修订语料则需重新 seed + 重跑 Round 6+ 并更新报告 | 人类（用户/Lead）完成并留证 |
| ★ G7-R2-02 | **FAQ 运营口径 9 条确认 + FAQ 补库 + 重跑评测**（r1 G7-09） | FAQ 库为空 → N 集只走 NONE；FAQ 承诺类答案不得由 Agent 编造；补库后验证 FAQ 兜底与 `faq_keywords`；FAQ 写审计缺失（r1 MIN-10）一并追认或补 | 人类确认口径/运营补库；G7 接受审计缺口 |
| ★ G7-R2-03 | **咨询规则残余风险书面接受**（MAJ-01） | 规则拟合 N 集、未见集为自拟非独立 holdout、新表述漏判与“老师+课程+技术词”灰区误判仍在（本审查探针 22/30 召回、6/30 短路）；N 门禁不再度量低置信判别 | 在 `docs/decisions.md` 登记并纳入 G7 接受；建议补灰区回归样本与人类独立 holdout，不改变已批准门禁 |
| ★ G7-R2-04 | **异步同步 SLO 语义接受 + 人工补偿手段**（MAJ-03） | T+1min/T+5min 检索同步从“保证”降为“异步尽力”：失败/超时/队列满/崩溃/关闭会丢；无 outbox/对账；同课程快速反转可能乱序（R2-MIN-01） | 书面接受；排期补对账任务/指标；建议先改默认 pool-size=1 或按课程串行（低成本） |
| ★ G7-R2-05 | **V11 迁移生产风险评估与回滚方案**（MAJ-02） | STORED 生成列需 COPY 重建表、阻塞 DML；两条 DDL 非事务；回滚需先清理 DELETED 历史行才能恢复旧唯一索引 | G7/G8 记录变更窗口/备份/回滚 SQL；可评估改 VIRTUAL 生成列（Instant/InPlace、允许 DML） |
| ★ G7-R2-06 | **慢正常回答真实链路验收**（MAJ-05） | jsdom 只断言配置；需后端联调/E2E 验证“16–25s 响应仍成功展示而非前端超时”，并验证超时文案真实可达 | Lead/G4 r2 在 E2E 补一条慢响应用例或人工联调留证 |
| ★ G7-R2-07 | **契约/文档回填**（R2-MIN-03：G8 前必办，G7 知悉） | M2 spec §8.4 缓存 key、§8.5/§9 三层超时（前端 30s）；Implements §8.1 重入=新 documentId、§8.4/§11.7 异步尽力、§11 read 25s（r1 MIN-04）、§8.1 fileType PPTX（MIN-08）、§11.3 health 字段（MIN-09）、§8.3 列表语义（MIN-11）、§12.2 指标（MIN-06）；历史证据 `self-M2-T2.11-T2.12.md:177,299` 过时断言 | G8 前统一回填；G7 知悉 |
| G7-R2-08 | **P95 延迟接受**（r1 G7-07） | Round 5 P P95=11.3s、整体 P95=10.65s、单条最长 14.4s，仍远未达评测集原型目标（<3s）；P95 高于前端旧 15s 是 r1 MAJ-05 根因 | 接受（非门禁）；P1 流式/压缩/模型选型优化需重新评测 |
| G7-R2-09 | **FAQ 库为空/N 走 NONE 口径接受** | 当前 FAQ 空库导致 N 集全 NONE（允许口径），FAQ 能力未真实验收 | 接受；运营补库后复跑 |
| G7-R2-10 | **RAG admin/FAQ 真实 HTTP 全链路 E2E**（r1 MIN-14） | 当前 admin ingest/delete/FAQ CRUD 只有 Mock 内部客户端或自签 MockMvc；chat 链路已真实 E2E | G7 接受或排期补一条真实联调；前端真实浏览器 E2E 同理 |
| G7-R2-11 | **Docker/Testcontainers 缺失 + 真实 OSS 未验证**（D-01、M1.8 A-3/A-7） | 集成测试用本机真实 MySQL/PG/Redis 替代容器；真实阿里云 OSS 上传/下载未 E2E（沙箱无 OSS_*），webm 上传 BLOCKED BY ENV（M1.8 G4 r2 J1） | 书面接受环境限制；Docker/OSS 就绪后补容器化/真实 OSS 验证 |
| G7-R2-12 | **M1.8 G7 跳过追认 + M2 决策追认** | M1.8 G7 经用户 2026-12-02 指示跳过，D-L-18~22、A-1~A-10 待追认；D-M2-10/D-M2-11 待 G7 追认 | G7 一并追认（`docs/decisions.md:94-105,121-122`） |
| G7-R2-13 | 其它已登记残余 | 存量环境偏差（Redis 3.2.100 D-04、PG 18.7/Flyway WARN）、ai-service 单实例假设、上游 `max_tokens` 不生效（R-3）、D-M2-06/D-M2-11 参数口径、RAG 删除↔在途入库竞态（r1 MIN-02 未修，新增 documentId 方案不消除）、PENDING 崩溃窗口（MIN-13）、内部请求体大小上限（MIN-12） | G7 逐项书面接受（或排期修复）；本轮修复未触碰这些项，无新恶化 |

---

## 6. 结论：是否可进入 G6 / G7

- **Blocking：0。** 修复轮未发现必须阻断合并/进入下一门禁的代码、测试、证据或契约缺陷；r1 的 5 项代码侧 major 已闭环，主链路（答疑、RAG 管理、评测）无回归。
- **可进入 G6（条件）**：**以 G4 r2 在最终 HEAD `a3d6e7b` 上的正式验证回执为前提**。本审查期间（22:56–23:05）观察到并行 G4 r2 正在运行（fresh `target/surefire-reports` 已出现 256/459；`%TEMP%\m2-eval\eval-20261203-225651.log` 22:58:43 时已跑到 41/100，Round 6 评测进行中），但 `docs/evidence/M2-g4-verification-r2.md` **尚未落盘**；现有 `M2-g4-verification.md` 是 r1、基线 `0462fe2`（247/449/399），不能代替 r2 回执。另建议 G4 r2 在最终 HEAD 上重跑 E2E（当前 E2E 证据跑在提交前工作树）与前端 404 复验（R2-NIT-02）。
- **G7：不建议在 §5 的 ★ 项完成前批准发布。** 必须完成：
  1. ★G7-R2-01 语料 6 篇 + P 集 30 条人工抽检 + 评测报告确认（修订则重 seed/重跑）；
  2. ★G7-R2-02 FAQ 口径确认/补库 + 复跑（FAQ 空库口径接受）；
  3. ★G7-R2-03 咨询规则残余风险书面接受/继续修（并登记 decisions）；
  4. ★G7-R2-04 异步同步 SLO 语义书面接受 + 人工补偿/对账手段（建议顺手处置 R2-MIN-01 顺序风险）；
  5. ★G7-R2-05 V11 迁移/回滚书面接受；
  6. ★G7-R2-06 慢正常回答真实链路验收；★G7-R2-07 契约回填（G8 前）；
  7. 接受 G7-R2-08~13 其余残余（含 P95、FAQ 空库、Docker/Testcontainers、真实 OSS、M1.8 追认、RAG E2E）；
  8. G6/G4 r2 回执附在门禁台账；D-M2-10/11 追认。
- 若 G4 r2 在最终 HEAD 上出现红项，则应转 BLOCK 并回退到对应修复项；当前无证据表明会发生。

---

## 7. 审查方法与限制

- **只读**：未运行 `mvnw`/`npm`/`vitest`/E2E/评测（避免与并行 G4 r2 争抢写 `target/`、`dist/` 或端口）；测试计数、0 skip 结论来自读取 G4 r2 并行产出的 fresh `target/surefire-reports` 原始报告与修复自证，最终以 G4 r2 正式回执为准。
- 未直接采信自证：逐项回到源码/迁移/测试/契约原文核对（重入四步、V11 索引结构、异步提交/超时/关闭、缓存 key/scopeHash、前端 axios 覆写、评测脚本门禁 diff）；评测 Round 5 真实性用 `%TEMP%` 原始 JSON 交叉验证；MySQL 迁移风险用官方 8.0 在线 DDL 文档核对（`docs.oracle.com/cd/E17952_01/mysql-8.0-en/innodb-online-ddl-operations.html`：Adding a `STORED` column = Instant/InPlace 均 No、重建表、不允许并发 DML；`VIRTUAL` = Instant/InPlace、允许 DML）。
- 独立探针：用脚本从 `ConsultationIntentDetector.java` 解析全部 28 组规则（26 strong + 2 context + 1 weak + 3 tech）移植到 Python，对 `docs/eval/M2-eval-set.json` 与本人自拟的 30 条咨询/30 条技术灰区问题离线执行；仅评估泛化性，不代表 Java 端逐字结果（已人工核对语义；`(?i)` 不存在于新规则）。本人自拟集在阅读规则后编写，非严格盲测，结论为指示性。
- 未做：真实浏览器 E2E、真实 ai-service 挂起（网络层）E2E、真实 OSS、Docker/Testcontainers、生产规模迁移演练、前端测试复跑；这些已分别列入 §2 nit 与 §5 G7 接受项。
- 本文件是本审查**唯一**的仓库写入；审查开始时 `git status` 干净，审查后仅新增本文件（未提交）。并行 G4 r2 的写入（`target/`、`%TEMP%`、未来证据文件）与本审查无关。

---

_审查人：独立审查 Agent（M2 G5 Round 2）。报告路径：`docs/reviews/M2-review-r2.md`。_
