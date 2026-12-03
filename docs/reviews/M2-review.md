# M2 AI 答疑可信 — 独立审查记录（G5）

> 审查人：**独立审查 Agent（M2 G5）**，未参与 M2 编码、测试与证据编写，独立上下文。
> 审查时间：2026-12-03 22:08 – 22:38（Asia/Shanghai）。
> 基线：**HEAD `0462fe2`**（`[AI] docs: record m2 t2.10/t2.14 completion`，M2 编码完成）；审查开始时 `git status` 干净。
> 范围：`git diff ce66c44..0462fe2`（310 files / +38352 / −145；剔除 `docs/**`、`*.md` 后 **176 files / +10259 / −3**）+ 新增文件（`??` 已在基线提交内）。重点：`ai-service/**`、`campuslearn-core/src/main/java/com/campuslearn/ai/**`、`learning/api`、`course/api`、V10 迁移、`frontend/src/views/ai/**`、`scripts/eval-m2.ps1`、`e2e-m2-chat.ps1`、`seed-kb.ps1`、`docs/openapi/v1.yaml`。
> 依据：`AGENTS.md`（§3/§4/§5/§6/§7）、`docs/spec/M2-ai-chat.md` v0.2、`docs/spec/M2-eval-set.md`、`docs/plan/M2-tdd.md`、`Implements.md` v1.4、`docs/decisions.md`（D-M2-01~11）、`docs/evidence/M2-eval-report.md`、`M2-e2e.md`、`T2.10-seed.md`、`self-M2-T2.14-fix.md`、`docs/openapi/v1.yaml` v1.4.0。
> 方法：源码/测试/脚本/证据**静态通读** + `git show/diff/status` + grep/glob + 上游依赖字节码核对（`javap`：`DashScopeChatOptions`/`DashScopeConnectionProperties`，只读）+ **只读**读取并行 G4 的 fresh `target/surefire-reports` + 独立复算咨询规则对未见问题的命中/误判率（用同一 22 条正则做离线探针，不改仓库）。**未运行任何会写 `target/`、`frontend/dist/` 的构建/测试命令，未 `git add/commit/checkout`，未修改任何代码/测试/配置/文档；唯一写入本文件。**
> **结论：APPROVE WITH FINDINGS（0 blocking / 6 major / 14 minor / 8 nit）。**
> 代码层面没有发现新的阻断点；可进入 G6（前置：G4 回执全绿）。G7 前必须完成 §4 中“G7 前置项”（语料/评测集人工抽检 + 评测复跑确认），并对 6 项 major 逐项修复或由人类书面接受。

---

## 0. 结论摘要

| 审查维度 | 结论 |
| --- | --- |
| 事务/一致性 | 主体正确：业务侧 AI 调用无事务、RAG 同步 AFTER_COMMIT、ai-service 入库登记/成功写入/回退激活/重启恢复事务边界清晰；**边角问题**：删除↔在途入库竞态（MIN-02）、删除后无法重入（MAJ-02）、同步钩子可用性/SLO（MAJ-03）、检索失败被缓存（MIN-01）、PENDING 崩溃窗口（MIN-13）、软删边角（NIT-08） |
| 模块边界 | **PASS**：ai-service 无业务 MySQL、无 MySQL 驱动；业务侧只经 `ai/client` + `course/api` + `learning/api` 调用，无跨模块 Mapper/Entity；Controller 无业务逻辑；新增 `LearningAccessApi` 合理 |
| N+1 / 索引 / SQL | **PASS（有保留）**：检索/分页/FAQ/质量 SQL 均参数化、有 LIMIT、无循环 selectById；EXPLAIN 证据基本齐全；保留项：`files.url` 反查无索引/无 EXPLAIN、V10 有冗余且命名误导的索引、HNSW 计划依赖统计信息（既有登记） |
| AI 降级链路可执行 | **PASS（有 2 项 major）**：DashScope options 修复经上游字节码确认正确；超时/熔断参数与 E2E 降级均真实可执行；**咨询意图规则过拟合评测集且会误杀技术问题（MAJ-01）**；前端 15s 超时与后端 25s 不对齐（MAJ-05）；DashScope connect 超时/embedding 预算（MIN-05） |
| 安全 | **PASS（1 项条件性 major）**：内部签名（签名串/排序 query/原字节 body/nonce 时间窗/双密钥/常量时间比较）、2010/2011/2012 不泄露细节、日志不含 question/密钥、6001 原子限流、RAG/FAQ admin 权限与归属均通过；保留项：低置信缓存 global key 跨课程 FAQ（MAJ-06）、内部请求体验签前无大小上限（MIN-12） |
| 测试质量 | **PASS（有缺口）**：无 `@Disabled`/skip；ai-service 真实 PG/Redis、业务真实 MySQL、Fake DashScope + 真实 API 评测留证；**缺口**：RAG admin/FAQ 全链路无真实 HTTP E2E、并发时序无测试、评测集人工抽检未做（MAJ-04） |
| 契约/文档一致性 | **APPROVE WITH FINDINGS**：OpenAPI 45 路径/53 操作与实现路径一致、v1.4.0；但存在超时口径、fileType、health 组件字段、§8.3 列表语义、FAQ 审计、§12.2 指标、OpenAPI 错误码/字段等偏差（详见 MIN-04~11 与 NIT） |
| RED-01~07 | **全部未触碰**（逐条见 §3） |
| 是否可进入 G6/G7 | **可进入 G6（前置：G4 回执全绿）**；**G7 需先完成 §4 前置项并接受/修复 6 项 major** |

### 0.1 独立复核的计数（不运行构建，读取并行 G4 fresh 产物）

| 项 | 证据 | 结论 |
| --- | --- | --- |
| ai-service 测试 | `ai-service/target/surefire-reports`：43 个类报告，合计 **247 tests / 0 fail / 0 error / 0 skip**（mtime 22:11–22:13） | 与 README/M2 spec 的 **247** 一致 |
| 业务单体测试 | `campuslearn-core/target/surefire-reports`：72 个类报告，合计 **449 tests / 0 fail / 0 error / 0 skip** | 与 README/M2 spec 的 **449** 一致 |
| 跳过/禁用 | 全仓 grep：`@Disabled`/`@Assumptions`/`assumeTrue`/`-DskipTests`/`maven.test.skip` **0 命中**（脚本注释仅要求“禁止 skip”）；G4 fresh 报告 `Skipped=0` | RED-05 通过 |
| OpenAPI | `docs/openapi/v1.yaml`：45 路径 / 53 操作、`version: 1.4.0` | 与 M2 spec/README 计数一致 |
| 前端 | 55 spec 文件；T2.13 证据 **399 tests**（本审查未运行前端测试，交 G4 复核）；`vitest run` 无 skip 配置 | 待 G4 回执 |
| 评测/评测集 | 100 条（P=74/N=26）；Round 3 真实 DashScope 结果与报告一致（P 引用 74/74、无引用 0、N 兜底 26/26） | 数据自洽，但**前提项未完成**（MAJ-04） |

---

## 1. 问题清单

### 1.1 Blocking（0）

无。M2 代码/契约/证据未发现必须阻断合并的缺陷；门禁结论以 §4/§5 的 G6/G7 前置条件为准。

### 1.2 Major（6）

| 编号 | 级别 | 文件 : 行 | 问题 | 证据 | 建议 |
| --- | --- | --- | --- | --- | --- |
| **M2-MAJ-01** | major（质量/评测拟合） | `ai-service/src/main/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetector.java:34-64`（关键泛化模式：`:52` `(?i)Windows\|Mac\|Linux\|操作系统`、`:54` `源码`、`:55` `免费`、`:59` `入门\|高阶`）；`ChatService.java:137-140`（检索/模型前短路）；`ConsultationIntentDetectorTest.java:37-95`（仅用评测集自检） | 咨询意图兜底为通过 N 集而在 T2.14 引入的**关键词/正则规则**，其规则集按 N 集 26 条问题语义逐条拟定；对未见表述泛化差，且会对含常见技术词的**合法技术问题误判**，直接跳过检索+模型返回“未找到可靠内容”。独立探针（同一 22 条正则、本审查自拟、未入仓）：**未见咨询表述 25 条仅命中 2 条（8%）**；**未见技术问题 21 条误判 7 条（33%）**，误判例：`Windows 上如何配置 JDK 环境变量？`、`Linux 下如何查看 MySQL 的慢查询日志？`、`Spring 事务源码中 AbstractPlatformTransactionManager 的作用是什么？`、`Spring Boot 入门项目如何配置数据源？`、`在 Mac 上启动 MySQL 报错怎么办？`、`操作系统中的死锁条件有哪些？` | `M2-eval-report.md:319-327`（N 42.31%→100% 的修复过程）、`:352` R-6 仅登记“漏判”风险、P 集自检仅证 P 集 0 误判；`ChatService.java:137-140` 命中后不写质量数据/不落缓存，误判不可观测 | ① 收紧泛化词（`Windows/Mac/Linux/操作系统/源码/入门/高阶/免费` 需带“课程/这门课/老师/配套”等上下文才命中）；② 增加“技术意图”反向守卫（出现“原理/区别/怎么/如何/为什么/配置/排查”等且无课程上下文时不短路）；③ 仓库内补 20–30 条**未见正/负样本**回归（含上述 7 条误判例）；④ 若本轮不修，必须在 `docs/decisions.md` 登记该风险并纳入 G7 书面接受，另建独立 holdout 集后再对外宣称“可信答疑” |
| **M2-MAJ-02** | major（功能/一致性） | `campuslearn-core/src/main/java/com/campuslearn/course/service/RagCourseDocumentServiceImpl.java:100-121`（软删行“复活”后仍复用同一 `documentId`）；`ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestRegistrar.java:64-68`（存在 `DELETED` 版本即 3001）；`ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestService.java:49-58`；`campuslearn-core/src/main/java/com/campuslearn/ai/service/AiForwardErrors.java:34-43`（3001→404） | **RAG 管理删除文档后，同一课程+文件永久无法通过 RAG 管理重新入库**：业务 `prepareIngest` 对已软删行做“复活”并复用 `documentId`，但 ai-service 对存在 `DELETED` 记录的 `documentId` 一律 3001 拒绝登记 → 公网 `POST /admin/rag/ingest` 返回 404，且业务行被置 FAILED。仅剩“M1.6 物理删除→重新添加（新 documentId）”这一未文档化绕行。且无任何测试覆盖“删除后重入”。 | 证据自述与实现矛盾：`docs/evidence/self-M2-T2.11-T2.12.md:299` 声称“RAG 入库路径（同 course+file）会复用并复活行”；`Implements.md:873` 明确 3001 语义；代码路径逐行核对（`RagAdminServiceImpl.ingest`→`prepareIngest`→内部 ingest→3001→404） | 二选一并补测试：① 业务侧“复活”时改为物理清理旧行/新建业务文档行（新 `documentId`），并写清契约；② ai-service 对 `DELETED` 文档允许“恢复为新版本/重新激活”（需新契约语义）；③ 若产品上“删除即不可重入”，则删除业务侧 revive 代码并在契约/前端文案明示“需重建文档” |
| **M2-MAJ-03** | major（可用性/SLO） | `campuslearn-core/src/main/java/com/campuslearn/ai/listener/RagSyncListener.java:36-60`（AFTER_COMMIT 内**同步**远程调用）；`campuslearn-core/src/main/java/com/campuslearn/ai/config/InternalAiConfig.java:50-61` + `InternalAiProperties.java:23`（共享 RestClient，read 25s，无 per-call 短超时/熔断）；`campuslearn-core/src/main/java/com/campuslearn/ai/service/RagAdminServiceImpl.java:209-218`（删除同步同样同步执行） | 课程上下架、M1.6 文档删除、RAG 文档删除在**事务提交后仍同步等待 ai-service**：若 ai-service 可达但慢/挂起（非连接拒绝），对应公网 PATCH/DELETE 请求最多被阻塞 **25s**（与 AI 答疑共用同一 25s read timeout），教师操作体验/接口 SLO 受损；E2E 仅覆盖“进程停止→连接拒绝快速失败”。另：同步失败只 warn、**无 outbox/重试/对账**，一次瞬时故障即可使 `T+5min/T+1min` 检索同步 SLO **永久**不满足（已登记为“M2 接受”，但未量化 SLO 后果）。 | `M2-e2e.md:117-155`（仅“停止 ai-service”场景）、`self-M2-T2.11-T2.12.md:294`（无重试/对账）、`self-M2-T2.11-T2.12.md:300`（内部删除失败时 T+1min 可能超时） | ① 同步钩子改异步（有界线程池/虚拟线程 + 失败重试或轻量对账任务），或为 hook 单独 RestClient（read ≤2–3s）；② 增加“ai-service 挂起（连接可达但无响应）”E2E/集成用例；③ 至少登记 SLO 失效风险与人工对账手段（G7 接受项） |
| **M2-MAJ-04** | major（门禁前提/评测有效性） | `docs/spec/M2-eval-set.md:105`（P 集“生成后人工抽检 30 条（≥40%）”）、`:127-131`（人工事项：语料抽检、P 集 30 条抽检、评测报告确认）；`docs/evidence/T2.10-seed.md:240`（语料待人工抽检）；`docs/spec/M2-ai-chat.md:327`（人工事项 ③④）；`scripts/eval-m2.ps1:622-645`（N 判定口径） | AC-M2-10 的 100% 结论建立在**尚未人工抽检**的 Agent 生成 P 集与语料上（评测集 spec 明确要求“扩展为 100 条需人工抽样”，P 集 30 条抽检在“T2.14 前”）；且 **N 集 100% 由针对 N 集语义的规则直接短路达成**（无 detector 时 N 兜底 42.31%，见 `M2-eval-report.md:319-327`），N 判定= `fallback=true && citations=[] && type∈{FAQ,NONE}`——规则命中即必过，N 门禁不再度量“低置信判别能力”。P 集“引用命中”按 `citation.title` 全等，而 6 门课每门仅 1 篇 KB 文档（任意 chunk 引用都算命中）；`M2-eval-report.md:278` 已自述 chunk 级精确定位未判定。 | `M2-eval-report.md` §2/§3（P 74/74、N 26/26）；`M2-eval-set.md:39`（指标口径）；`T2.10-seed.md:240`（R-1 语料待抽检）；`ConsultationIntentDetectorTest.java:37-95`（仅评测集自检） | G7 前必办：① 完成语料抽检 + P 集 30 条抽检并留证据（修订语料/题目需按 `T2.10-seed.md:246` 重新 seed + 重跑评测）；② 复跑后把“咨询规则为拟合项”写入 decisions 并纳入 G7 接受；③ 建议增加独立 holdout N 集（≥20 条未参与规则拟定的咨询表述）与 chunk 级引用命中抽样，作为后续质量迭代指标（不改变已批准的 M2 门禁口径） |
| **M2-MAJ-05** | major（跨端配置） | `frontend/src/api/http.ts:22`（`REQUEST_TIMEOUT_MS = 15_000`）+ `:135-136`（全局 axios timeout）；`frontend/src/api/ai.ts:108-118`（`postAiChat` 未覆写 timeout）；`campuslearn-core/src/main/resources/application.yml:109`（业务 read 25s） | 跨端超时层级不一致：ai-service→DashScope 20s、业务→ai-service **25s**、**前端 axios 15s**。真实答疑实测 P95≈11.98s、单条最长 **16.235s**（`M2-eval-report.md:311,317`、`self-M2-T2.14-fix.md:121`；P 集 P95 见 `M2-eval-report.md:34`），>15s 的慢回答会先被浏览器判超时失败（用户看到“请求未完成”而非答案/AI_BUSY）；T2.13 证据（`self-M2-T2.13.md:168`）“复用 15s 超时”未登记该风险，也无 >15s 用例。 | `M2-eval-report.md:311`（P95 11980ms）、`:317`（最长 16235ms）、`:347` R-1；`M2-e2e.md:325-371`（R-2 后端 25s 复验） | 为 `/ai/chat` 单请求覆写 timeout ≥ 25000ms（或在 http 层支持按路径覆盖），并补“响应 16–20s 仍成功展示”的前端单测/联调用例；把三层超时写成可核对表（前端 25s/业务 25s/AI 20s）纳入契约/证据 |
| **M2-MAJ-06** | major（安全/跨课程边界，条件性） | `ai-service/src/main/java/com/campuslearn/ai/chat/cache/LowConfidenceCache.java:122-129`（key 仅 `courseId\|global` + question hash）；`ChatService.java:142-169`（先查缓存、命中即返回）；`campuslearn-core/src/main/java/com/campuslearn/ai/dto/AiChatRequest.java:23-24`（courseId 可选）；`frontend/src/views/ai/AiChatView.vue:216`（默认“不限课程”）+ `aiChat.ts:95-99`（未选课程时不下发 courseId） | 未指定 `courseId` 的答疑，低置信兜底缓存写在 `ai:lowconf:global:*`，但缓存的 FAQ 实际是按**该用户 accessibleCourseIds** 选出的课程级 FAQ。FAQ 库一旦有内容（T2.12 已实现运营 CRUD），同一问题可把 A 用户可访问课程的 FAQ 问答返回给可访问范围不同的 B 用户——跨课程内容越界/错误兜底（FAQ 为课程级运营内容，非个人数据，故暂列 major 条件项）。同时该缓存 10min 内不感知 FAQ 变更。 | 已在自证中登记但未修复：`self-M2-T2.7-T2.8.md:313`（建议业务恒传 courseId 或 key 纳入 scope 哈希）；`T2.12` 已交付 FAQ 写接口，风险可被运营动作触发 | 二选一：① 缓存 key 纳入 `accessibleCourseIds` 归一化哈希（或对无 courseId 请求不缓存课程级 FAQ，仅缓存全局 FAQ/NONE）；② 业务侧无 courseId 时若用户仅 1 门可访问课程则自动补 courseId，并在契约登记“多课程范围 FAQ 缓存口径”；补跨范围缓存隔离集成测试 |

### 1.3 Minor（14）

| 编号 | 级别 | 文件 : 行 | 问题 | 证据 | 建议 |
| --- | --- | --- | --- | --- | --- |
| **M2-MIN-01** | minor（一致性） | `ai-service/src/main/java/com/campuslearn/ai/chat/ChatService.java:278-281`、`:301-327`、`:329-335` | 检索失败（embedding/DB 瞬时故障，熔断仍 CLOSED）被当作“低置信质量信号”：写入 `low_confidence_queries`（top1=0）并**缓存 10min**。依赖恢复后同问题仍返回“未找到”，同时质量数据被可用性故障污染。 | 代码逻辑；T2.7/T2.8 风险清单未覆盖该细分 | `persistLowConfidence` 对 `RETRIEVAL_FAILED` 不写缓存（或 TTL 极短），质量数据可保留但标 fallbackType/原因；补单测 |
| **M2-MIN-02** | minor（并发） | `ai-service/src/main/java/com/campuslearn/ai/rag/ingest/RagIngestWriteService.java:67-77`（CHECK 软删后写 ACTIVE）vs `ai-service/src/main/java/com/campuslearn/ai/rag/manage/RagDocumentManageService.java:40-59` + `RagDocumentManageRepository.java:38-45`（删除**不取** `pg_advisory_xact_lock(document_id)`） | 删除与在途入库存在窄竞态：`writeSuccess` 的 `isDocumentDeleted` 检查与 ACTIVE 插入非原子，删除事务可在“检查之后、提交之前”完成，最终留下 ACTIVE 版本（检索仍返回已删除文档），违反 T+1min 语义。概率低但无并发测试。 | 两个事务的加锁顺序分析；`RagIngestWriteService` 注释仅说明“检查”，未与删除互斥 | 删除事务同样取 `pg_advisory_xact_lock(documentId)`（统一锁序），或写成功改为条件插入（`INSERT ... WHERE NOT EXISTS DELETED`）+ 加并发集成测试 |
| **M2-MIN-03** | minor（索引/EXPLAIN） | `campuslearn-core/src/main/java/com/campuslearn/common/file/service/FileService.java:138-148`（`WHERE files.url = ? ORDER BY id DESC LIMIT 1`）；`campuslearn-core/src/main/resources/db/migration/V6__files_and_course_documents.sql`（`files` 仅 `uk_file_key/uploader/biz`，**url 无索引**）；`V10__rag_admin.sql:34` 新增 `idx_course_docs_file_url_lookup` 实际是 `course_documents(file_id, deleted)`，与 `uk_course_doc_file` 前缀重复且命名误导 | 新增查询对 `files.url` 全表扫描；AGENTS §5.2/§8 要求新增查询附 EXPLAIN，但 T2.11 证据未覆盖该 SQL；V10 该索引无查询使用（疑似本意为“按 URL 查文件”却建在错误表/列）。 | `self-M2-T2.11-T2.12.md:188-236` EXPLAIN 清单不含 `findByUrl`；`V10__rag_admin.sql:34` 索引名与实际列不符 | 增加 `files(url)` 索引（或唯一索引）并补 EXPLAIN；删除/改名 V10 冗余索引（后续迁移，不改已执行 V10）；或公网 ingest 改传 `fileId`（需契约审批） |
| **M2-MIN-04** | minor（契约一致性） | `Implements.md:798`、`:932`、`:1019`、`:1047`、`:1072`、`:1089`（§11 通用/§11.6/§11.8/§11.9 仍写 read 5s）；`docs/spec/M2-ai-chat.md:272`（§9 `read-timeout-ms=5000`）；`docs/decisions.md:117`（D-M2-06 仍 5s/10s） | R-2/R-2b 已把实现改为业务 read **25s**、ai-service read **20s**、慢调用 **15s**，但契约/规范/D-M2-06 未回填（M2 §8.5 表已改为 25s，与 §9 自相矛盾）。自证仅以“待契约同步任务”登记（`self-M2-T2.14-fix.md:341` R-2b、`M2-e2e.md:378`）。 | 逐文件核对 | G8 前回填：Implements §11 系列/M2 spec §9/D-M2-06 统一为 25s/20s/15s；或登记 D-M2-12 说明以 `M2-e2e.md` 为准 |
| **M2-MIN-05** | minor（韧性/契约） | `docs/spec/M2-ai-chat.md:259`（ai-service→DashScope **connect 2s**/read 20s）；`ai-service/src/main/resources/application.yml:47`（仅配置 `read-timeout`） | ai-service→DashScope 的 **connect 2s 未实现/不可配**：上游 M6.1 `DashScopeConnectionProperties` 字节码仅有 `readTimeout`（本审查 `javap` 复核），`DashScopeAutoConfiguration.restClientCustomizer` 仅用 read 超时（`Duration.ofSeconds`）；TCP connect 挂起时无超时（不进入慢调用/熔断计时）。另 embed 与 chat 共用同一 20s read 超时，最坏“embedding 20s + chat 20s”可超过业务 25s 预算。 | `javap -p -c com.alibaba.cloud.ai.autoconfigure.dashscope.DashScopeConnectionProperties`（仅 readTimeout）；证据 `self-M2-T2.7-T2.8.md:191` 只讲 read | 通过自定义 `RestClientCustomizer`/request factory 给 DashScope 客户端加 connect timeout（或登记为不可配的上游限制）；为 embedding 单独设置更短超时/预算，补“embedding 慢 + 模型慢”预算测试 |
| **M2-MIN-06** | minor（可观测/契约） | `Implements.md:1158-1160`（§12.2 冻结指标：`ai_chat_fallback_total`、`ai_circuit_breaker_state{name}`、`rag_search_latency_seconds{course_id}`、`order_create_total`、`http_server_requests_seconds`）；`ai-service/src/main/java/com/campuslearn/ai/chat/AiChatMetrics.java:28,32`；`docs/spec/M2-ai-chat.md:265` | M2 只落地 `ai_chat_fallback_total`（含缓存命中，已登记口径）与 `ai_chat_latency_seconds`（契约 §12.2 表**未列**该指标）；**`rag_search_latency_seconds` 完全未实现**（全仓 grep 0 命中）；`ai_circuit_breaker_state` 以 Resilience4j 原生 `resilience4j.circuitbreaker.state` 替代（命名未按冻结口径）。T2.8 证据“指标落地”仅覆盖 2 项。 | 代码 grep；`self-M2-T2.7-T2.8.md:303` 只列 2 项 | 按 §12.2 补 `rag_search_latency_seconds{course_id}` 与 `ai_circuit_breaker_state{name}` gauge（或登记命名变更决策）；M2 spec §8.6 与证据同步 |
| **M2-MIN-07** | minor（OpenAPI） | `docs/openapi/v1.yaml:697`（`POST /api/v1/ai/chat` 的 `"500"` 错误）；`:686-692`（`hotCourses` 只声明 courseId/title）；`campuslearn-core/src/main/java/com/campuslearn/common/error/ErrorCode.java:39` + `GlobalExceptionHandler`（`7002` → **503**）；`campuslearn-core/src/main/java/com/campuslearn/ai/vo/AiChatResponseVO.java:76`（`HotCourseVO` 含 `coverUrl`） | OpenAPI 与实现/错误码表偏差：AI 完全不可用应为 `503`（7002 映射 503）而非 500；`hotCourses[].coverUrl` 未声明（E2E 实测响应含该字段）。`OpenApiConsistencyTest` 只校验路径/方法，不校验 schema，故未发现。 | `M2-e2e.md:197` 真实响应含 `coverUrl`；`OpenApiConsistencyTest.java:35-79` 只比 path/method | 修正 `"503"` 并补 `coverUrl` 字段；可选：扩展 OpenAPI 一致性测试到关键 schema 字段 |
| **M2-MIN-08** | minor（契约） | `Implements.md:673`（§8.1 公网 `fileType` 冻结枚举 `PDF/MARKDOWN/DOCX/TXT`）；`docs/openapi/v1.yaml:718`（含 PPTX）；`campuslearn-core/src/main/java/com/campuslearn/ai/dto/RagIngestRequest.java:39-41`（允许 PPTX） | 实现/OpenAPI 已“只加值”支持 PPTX，但 Implements §8.1 字段表未同步（其注释称“如需扩展 PPTX 需同步”，实际已扩展但表未改）。 | 三处逐一对照 | G8 前把 §8.1 枚举补为 `PDF/MARKDOWN/DOCX/PPTX/TXT`（**只加不删**，无兼容问题） |
| **M2-MIN-09** | minor（契约） | `ai-service/src/main/java/com/campuslearn/ai/internal/health/HealthService.java:72-75`；`Implements.md:825-835`（§11.3 组件字段清单） | health 新增 `dashscope.circuitState`/`embeddingCircuitState`（T2.8），但 Implements §11.3 未回填；契约“只加不删”允许新增，但字段以 §11 为事实源，需登记。 | 代码 vs 契约字段表 | G8 前在 §11.3 补两个只加字段（或登记决策） |
| **M2-MIN-10** | minor（契约/审计） | `campuslearn-core/src/main/java/com/campuslearn/ai/service/FaqAdminServiceImpl.java:32-35`（自述“本轮不新增审计 action，登记为未决项”）；`Implements.md:753`、`:759`（§9.4 “写操作审计”） | FAQ 新增/更新/删除未落审计记录，与契约 §9.4/§13 要求不一致；仅日志。依据：契约 §13 action 清单未定义 FAQ action，实现方以“避免契约外增量”技术性规避。 | 代码与证据自述；`self-M2-T2.11-T2.12.md:298` 已登记 | G7 追认“FAQ 审计暂缺”或补 `FAQ` action（§13 只加）并与审计同事务写入 |
| **M2-MIN-11** | minor（契约/实现偏差） | `campuslearn-core/.../course/service/RagCourseDocumentServiceImpl.java:171-199`（列表返回业务库最近状态）；`Implements.md:705`（“入库任务态按 taskId 经 §11.5 补齐”） | 契约称列表态经 §11.5 补齐，实现为避免 N+1 返回“最近已知状态”，仅在单文档任务查询时回填。行为合理但契约表述与实现不一致（证据已登记 `self-M2-T2.11-T2.12.md:295`）。 | 对照契约 §8.3 与实现 | G8 回填 §8.3 为“列表返回业务库最近状态，终态以任务查询为准”（只改文字） |
| **M2-MIN-12** | minor（安全加固） | `ai-service/src/main/java/com/campuslearn/ai/internal/sign/CachedBodyHttpServletRequest.java:32`（`request.getInputStream().readAllBytes()`）；`InternalSignatureFilter.java:78-85`（验签前先整读 body） | `/internal/v1/**` 在**验签前**将请求体整体读入内存，且无 Content-Length/大小上限；若 ai-service 端口在不可信网络暴露，可被大 body 内存 DoS（业务侧正常请求很小）。契约未要求上限，但属基础加固缺口。 | 代码路径；`/internal/v1/**` 全部经该过滤器 | 过滤器增加 `Content-Length` 上限（如 1MB）并在超限时直接 400/2010；或 Tomcat `server.tomcat.max-swallow-size`/连接器 limit 配套 |
| **M2-MIN-13** | minor（一致性/恢复） | `campuslearn-core/src/main/java/com/campuslearn/ai/service/RagAdminServiceImpl.java:96-119`（`prepareIngest` 提交后、`markIngestStarted` 前为独立两次事务） | 若进程在两次事务之间崩溃（或内部登记超时但服务端已登记），业务行永久停 `PENDING` 且无 taskId，无对账/恢复任务；列表显示最近状态，人工只能重试（重试会复用行，可自愈）。 | 事务分段代码；T2.11 证据“最近已知状态”未覆盖崩溃窗口 | 增加轻量对账（启动/定时扫描长时间 PENDING 行）或把“登记+回写”收敛为一次业务事务后再异步转发（需评估） |
| **M2-MIN-14** | minor（测试缺口） | 证据 `self-M2-T2.11-T2.12.md:141`（业务测试 `@MockBean InternalAiClient`）；`scripts/e2e-m2-chat.ps1` 仅覆盖 chat；ai-service 契约测试自签自验 | **RAG admin/FAQ 全链路无真实 HTTP E2E**：业务侧契约测试 mock 内部客户端，ai-service 侧用自有 `SignedMockMvc` 自签；两侧各自回执不能完全等价于“业务签名客户端 → 运行中 ai-service”的真实链路（chat 链路已 E2E，RAG/FAQ 没有）。`T2.10` seed 脚本直连 ai-service 也绕过业务 admin API。 | 证据清单；E2E 脚本 path 仅 `/api/v1/ai/chat` + 课程列表 | G4/G7 前（或 M2 收尾）补一条真实联调：admin ingest→任务 SUCCESS→search 命中→delete→search 不命中；admin FAQ CRUD→低置信 FAQ 命中。若本轮不做，登记为 G7 接受项 |

### 1.4 Nit / 文档（8）

| 编号 | 级别 | 文件 : 行 | 问题与建议 |
| --- | --- | --- | --- |
| **M2-NIT-01** | nit（文档漂移） | `README.md:6`（“ai-service … 工程待 G1 审批后创建”）；`docs/00-environment.md:130`（B-12 “待 T2.10 local seed 脚本入库”）、`:139`（“M2 编码待 M1.8 G7 后开始”）；`docs/plan/M2-tdd.md:106` 与 `:109`（T2.14 重复行，一处“✅ 完成”、一处“⏳ 下一步”）；`Implements.md:1248`（§16 “OpenAPI 当前保持 v1.3.1”已过时） | 属状态文字未随交付滚动更新，易误导 G6/G7 读者 |
| **M2-NIT-02** | nit（契约/P1） | `Implements.md:534`（§6.1 sessionId “服务端生成，回传；TTL 30min”）；实现仅回显客户端值（`ChatService.java:167,240`），M2 spec §8.2 明确 sessionId 预留（P1） | 契约 §6.1 该子项未标注 P1，与 D-M2-08 口径略不一致；G8 回填“sessionId 生成/历史为 P1” |
| **M2-NIT-03** | nit（死代码/可观测） | `campuslearn-core/src/main/java/com/campuslearn/ai/client/InternalAiClient.java:42,69`（`health()`、`listFaq()`）业务主代码无调用方（仅测试）；`/internal/v1/health` 未接入业务侧探活/就绪聚合 | 建议接入业务健康页/运维探针，或标注预留接口，避免“已实现但不可用”的观感 |
| **M2-NIT-04** | nit（死配置） | `ai-service/src/main/resources/application-local.yml:7`（`app.ai.kb-seed-enabled: false`）无任何代码读取（全仓 grep 仅此一处） | 删除该配置，或实现并按 spec §9 使用；避免“配置存在但不生效”的误判 |
| **M2-NIT-05** | nit（日志语义） | `ai-service/.../rag/ingest/RagIngestWriteService.java:59-63` 在任务已非 PROCESSING 时返回 `locked.version()`，`RagIngestProcessor.java:88-91` 仍打印 `ingest success` | 跳过写时返回独立结果并打印 `skip` 日志，避免排障误判 |
| **M2-NIT-06** | nit（流程） | `scripts/e2e-m2-chat.ps1:369-370` 提供 `-SkipBuild` 可跳过“全测试构建” | 交付证据均使用完整构建（`M2-e2e.md:12` 447/448 tests），但建议脚本对 `-SkipBuild` 打印强警告或在 `-FailOnCaseFailure` 模式禁用，防 RED-05 误用 |
| **M2-NIT-07** | nit（命名） | `campuslearn-core/.../course/service/RagCourseDocumentServiceImpl.java:39`（implements `RagCourseDocumentApi`）；`learning/service/LearningAccessServiceImpl.java:24`（implements `LearningAccessApi`） | AGENTS §3.1“模块名 + Impl”命名可保留现状，但接口后缀 `Api` 与实现后缀 `ServiceImpl` 不一致；建议登记命名例外或改 `*ApiImpl` |
| **M2-NIT-08** | nit（软删边角） | `campuslearn-core/.../course/service/RagCourseDocumentServiceImpl.java:175-186`（分页固定 `deleted=false`，故 `status=DELETED` 永远查不到，而 OpenAPI/枚举含 DELETED）；`:203-209` `updateState` 不校验 `deleted`，任务查询回填可把软删行状态改回 SUCCESS/FAILED | 列表状态枚举去掉 DELETED 或注明不可查；`updateState` 增加 `deleted=false` 条件 |

---

## 2. 重点项逐项结论

### 2.1 事务/一致性 — 结论：基本正确，边角问题见 MAJ-02/03、MIN-01/02/13、NIT-08

- **业务 AI 调用在事务外**：`AiChatServiceImpl` 类与 `chat()` 均无 `@Transactional`（`AiChatServiceImpl.java:40,84`），并有不打开事务的单测守护；RAG 管理“先落业务元数据（独立事务）→ 事务外内部调用 → 回写状态”分段正确（`RagAdminServiceImpl.java:96-119`）。
- **RAG 同步钩子 AFTER_COMMIT、失败不影响主链路**：`CourseCommandService.java:127`、`CourseDocumentService.java:127` 在业务事务内发事件，`RagSyncListener.java:36-60` 以 `@TransactionalEventListener(AFTER_COMMIT)` 消费、`catch(RuntimeException)` 只 warn；`RagSyncHookIntegrationTest` 覆盖“成功、失败只 warn、非法流转不触发”。**但**同步执行 + 共享 25s read timeout 会阻塞主接口（M2-MAJ-03），且失败无重试/对账（同项）。
- **ai-service 入库/版本/回退/重启事务**：`RagIngestRegistrar`（@Transactional、文档级 `pg_advisory_xact_lock`、同 hash 幂等/FAILED 原地重跑/A→B→A 重新激活/并发唯一索引收敛）、`RagIngestWriteService`（单事务 doc+chunks+旧 ACTIVE SUPERSEDED+task SUCCESS；失败独立事务只落 FAILED）、`RagIngestRecovery`（启动只把 PROCESSING 落 FAILED/TIMEOUT/retryable）均实现正确，集成测试覆盖 A→B→A、连续回放、重启恢复幂等。**保留**：删除↔在途入库竞态（M2-MIN-02）、删除后无法重入（M2-MAJ-02）、PENDING 崩溃窗口（M2-MIN-13）。
- **低置信质量/缓存重复与不一致**：同 query 并发首次低置信可能各落一条质量数据（at-least-once，自证已登记）；缓存命中不重复落库；缓存 10min 内不感知 FAQ 变更（设计如此）。**新增问题**：检索失败被缓存为低置信（M2-MIN-01）、global key 跨课程 FAQ（M2-MAJ-06）。
- **V10 对既有 `course_documents` 的影响**：仅加列/索引 + 软删列（默认 0/NOT_INGESTED），既有行行为不变；读取路径已补 `deleted=false`（`CourseContentServiceImpl.java:37-42`、`CourseDocumentService.java:87-93`、`RagCourseDocumentServiceImpl.java:175-186`）；M1.6 预览文档删除仍物理删除（D-M2-10）；同课程+同文件在软删后再经 M1.6 添加会因唯一键 4001（已登记，自证 §8）。未发现 V10 使旧数据不可见/误删。

### 2.2 模块边界 — 结论：PASS

- **RED-03**：ai-service 依赖树无 MySQL 驱动、`AiServiceApplicationTests` 断言数据源 URL 不含 mysql 且 classpath 无 `com.mysql.cj.jdbc.Driver`；数据源仅 `PG_URL`。业务数据通过请求携带 `accessibleCourseIds`/课程元数据。
- **业务调用面**：`ai` 包仅 import `course/api`（`CourseQueryApi`/`RagCourseDocumentApi`/事件）与 `learning/api`（`LearningAccessApi`）及 `common/**`；无跨模块 Mapper/Entity；`LearningAccessApi` 语义合理（enrollment=可访问，limit 硬上限 200，`uk(user_id,course_id)` 前缀索引）。
- **Controller 无业务逻辑**：业务/AI 两侧 Controller 均只做校验注解/路由/包装；`RagAdminController`/`FaqAdminController` 权限注解在入口（教师本人/operator/admin），归属校验在 Service。
- **命名 nit**：NIT-07。

### 2.3 N+1/索引/SQL — 结论：PASS（保留 1 项 minor + 1 项既有登记）

- **chat 检索 SQL**：`RagSearchSql.select` 仅 `d.status='ACTIVE'` + 课程（`=`/`= ANY(?)`）+ 上架（LEFT JOIN `rag_course_status` + `COALESCE(on_shelf,TRUE)`）+ `ORDER BY embedding <=> ?::vector LIMIT ?`；参数全部 PreparedStatement；`hnsw.ef_search` 用事务内 `set_config(..., true)` 与检索同连接（`RagSearchRepository.java:46-68`）；多课程走 `= ANY(?)` 且有集成用例（命中第二门课、集合外不返回）；检索结果二次按 accessible 过滤（`ChatService.java:184-188`）。
- **RAG admin 文档分页**：`page` 一次 `selectPage` + `batchFiles`（`selectBatchIds`）无 N+1；教师跨课程 `ownedCourseIds` LIMIT 500；PageGuard 校验；EXPLAIN 有（`RagDocumentPagingExplainTest`，FORCE INDEX 证明复合索引可覆盖过滤+倒序）。
- **FAQ 列表/兜底**：兜底 limit 钳制 1–10、课程级→全局；运营分页 pageSize 1–100、深翻页 ≤10000；索引命中证据拆分合理（pkey 有序扫描/复合索引过滤两种形状）。
- **质量数据写入**：单条 PreparedStatement insert，失败只 warn；索引 `(created_at)`/`(course_id, created_at)` 合理。
- **无上限/循环查询**：未发现无 LIMIT 的 `selectList` 返回前端或循环 `selectById`；`RagIngestRepository` 均有界/索引化。
- **保留**：`files.url` 反查无索引、无 EXPLAIN、V10 冗余/命名误导索引（M2-MIN-03）；HNSW 计划依赖 `ANALYZE`/统计信息（`RagSearchExplainTest` 用 2000 chunk + 强制 enable_seqscan=off 证明“可用”而非“生产计划”，自证 R-3/R-6 已登记，属可接受证据口径）。

### 2.4 AI 降级链路可执行 — 结论：PASS（2 major + 1 minor：MAJ-01/MAJ-05、MIN-05）

- **DashScope options 修复正确**：`ChatPromptBuilder.java:82-87` 直接使用原生 `DashScopeChatOptions`；经 `javap` 核对上游 M6.1 确认 `getMaxTokens()` 恒返回 null、`setMaxTokens()` 为无参返回 `Integer` 的缺陷，`copyToTarget` 的 assignable 短路可绕开 `NotWritablePropertyException`；Round 3 真实 DashScope 74/74 answered、0 MODEL_FAILED 佐证。`max_tokens` 实际不生效属上游限制，已登记（R-3）。
- **超时/熔断参数与响应电路状态**：ai-service read 20s、慢调用 15s（`application.yml:44-47,115-119`）；业务 read 25s、慢调用 15s（`campuslearn-core/application.yml:105-109,130-141`）；Fake 连续失败→OPEN→短路→FAQ 集成测试 + 半开恢复 + `circuitState=OPEN` 断言；E2E 无环境变量覆盖下 5/5 PASS（R-2 闭环）。**保留**：`circuitState=CLOSED` 时 AI_BUSY（E2E-3）语义正确（业务熔断未开）；DashScope connect timeout 未实现（MIN-05）。
- **无引用强制兜底**：answer 无有效 `[docId#chunkNo]` → 不返回 answer、走 FAQ/NONE（`ChatService.java:218-225`；`ChatOrchestrationIntegrationTest` 用例）。
- **咨询意图兜底**：`ChatService.java:137-140` 在缓存/检索/模型前短路，命中不写质量数据/缓存；N 集兜底 100% 依赖该规则（无 detector 时 42.31%）。**过拟合/误杀风险为 M2-MAJ-01（major）**，建议按该条处置；自证 R-6 仅登记“漏判”，未登记“误判”。
- **FAQ 空库时 NONE 行为**：`ChatService.fallback()` FAQ 空 → `FallbackType.NONE` + `FallbackTexts.NOT_FOUND`；集成测试覆盖“无 FAQ→NONE、FAQ 删除后 NONE、重新启用恢复”；评测 N 26/26 NONE 为允许口径。
- **E2E 停 ai-service**：HTTP 200（非 5xx）+ `fallbackType=AI_BUSY` + hotCourses=5 + 业务核心 `GET /courses` 200（`M2-e2e.md:117-190`），AC-M2-08 达成；**前端 15s 超时问题为 M2-MAJ-05**。

### 2.5 安全 — 结论：PASS（1 条件性 major）

- **内部签名实现**（逐项对照 §2）：签名串=方法/PATH/排序 query/原 body sha256/timestamp/nonce；客户端对**最终序列化字节**签名后原样发送；服务端用 `CachedBodyHttpServletRequest` 缓存原字节重建；query 按 key/value 字典序（客户端编码后排序、服务端原始串排序，纯 ASCII 参数一致，黄金向量互验 `InternalSignStringsTest` 与 `InternalSignerTest` 一致）；nonce `SET NX EX 300` 仅验签通过后消费；±300s 时间窗；双密钥 `secret`/`secret-next`；`MessageDigest.isEqual` 常量时间比较且大小写 hex 容忍；错误 2010/2011/2012 统一文案不含细节；`/internal/v1/**` 全部强制签名（含 health），actuator 不在过滤器范围。
- **日志/敏感信息**：chat/检索/内部调用日志只含 traceId、queryHash、长度、模型名、耗时；质量数据 `query_preview` 邮箱/手机/身份证脱敏 + 控制字符清理 + ≤200 截断；密钥只来自环境变量，仓库无硬编码密钥（`.env.local` gitignored），评测/seed 证据均声明不打印密钥（抽查脚本/日志构造无泄漏）。
- **限流 6001**：`checkRateLimit` 在鉴权后、调用前，Redis Lua 令牌桶原子判限（key 含 userId），超限 429/6001 + `Retry-After`；无“先调后判/可跳过”路径；管理端写操作由拦截器覆盖 `/api/v1/admin/**`（新增 RAG/FAQ 写接口自动纳入）。Redis 故障时 fail-closed（与全站会话依赖一致，非新增风险）。
- **RAG admin 权限/越权**：`@PreAuthorize` + Service 内 `requireManager`/`assertCourseManageable`；教师仅本人课程；ingest 校验文件为 `COURSE_DOC` 且教师仅能引用本人上传；taskStatus 先按 task 的 documentId 反查 course 再校验归属；列表教师无 courseId 时按本人课程集合过滤；删除先查后校验；检索调试仅 OPERATOR/ADMIN。契约测试覆盖 403/401/404/越权 且“越权不调用 ai-service”。
- **OpenAPI/实现一致性**：路径/方法 45/53 与实现一致（`OpenApiConsistencyTest` 双向）；**schema 级偏差**（错误码 500 vs 503、coverUrl 缺失）为 MIN-07。
- **条件性 major**：低置信缓存 global key 的跨课程 FAQ（M2-MAJ-06，FAQ 有内容后成立）；内部请求体验签前无大小上限（MIN-12）。

### 2.6 测试质量 — 结论：PASS（有缺口，见 MAJ-04/MIN-14）

- **无跳过**：全仓无 `@Disabled`/skip/`assumeTrue`；G4 fresh 报告 ai-service 247/业务 449，`Skipped=0`、`Failures=0`、`Errors=0`；脚本/命令无 `-DskipTests`（E2E 脚本提供 `-SkipBuild` 开关但交付证据使用完整构建 → NIT-06）。
- **真实中间件**：ai-service 集成测试真实 PG（`campuslearn_ai_test`，Flyway V1–V3）+ 真实 Redis db1，Fake Chat/Embedding 仅替换 DashScope（符合 spec AC-M2-11），并另有真实 DashScope 评测 Round 3 留证；业务集成测试真实 MySQL `campuslearn_test` + V10 + MockMvc 真实安全链。无 H2。
- **覆盖亮点**：事务/幂等/回滚（失败注入真实代理）、A→B→A 回放、重启恢复、熔断/半开、低置信缓存、签名 2010/2011/2012/双密钥、X-Trace 透传、RAG 删除/上下架同步钩子、FAQ 生命周期、OpenAPI 一致性、EXPLAIN 回归。
- **缺口**：无并发测试（版本并发/删除↔入库/低置信缓存首达）；RAG admin/FAQ 无真实 HTTP 全链路 E2E（MIN-14）；前端无真实浏览器/后端联调 E2E（jsdom），且超时层级未测（MAJ-05）；评测集人工抽检未做（MAJ-04）；`MockBean` 仅用于业务边界客户端（可接受，但需全链路补齐）。
- **指标游戏评估**：P 引用命中按 `citation.title` 全等 + 6 门课每门 1 篇文档 → 命中门槛偏低；N 100% 由规则短路 → 见 MAJ-01/MAJ-04；未发现伪造结果/篡改脚本/缩小断言；评测脚本真实调用、失败重试真实记录、报告由脚本自动生成。

### 2.7 契约/文档一致性 — 结论：APPROVE WITH FINDINGS

- **计数/状态**：README/M2 spec 的 247/449/399、OpenAPI v1.4.0 45/53 与交付一致（前端 399 待 G4）；M2 spec §14 决策 D-M2-10/11 已登记于 `docs/decisions.md:121-122`（“已实现，待 G5/G7 审查追认”）；M1.8 G7 跳过与 A-1~A-10/D-L-18~22 待追认在 `docs/01-process.md`/`M1.8-gate.md` 有记录，本轮 M2 不阻塞但 G7 需一并追认。
- **OpenAPI**：路径/操作 45/53 与实现一致、`version: 1.4.0`；内部 `/internal/v1/**` 未进 OpenAPI（符合 §16）；偏差见 MIN-07。
- **Implements v1.4/§11**：内部接口请求/响应字段与实现基本一致（`traceId`、code 包裹、错误码 1001/1002/3001/5001/7003 等）；偏差：§8.1 fileType（MIN-08）、§11.3 health 字段（MIN-09）、§8.3 列表状态（MIN-11）、§11 超时 5s（MIN-04）、§9.4 审计（MIN-10）、§12.2 指标（MIN-06）。
- **文档漂移**：README/00-environment/M2-tdd/Implements §16 的过时表述（NIT-01）；M2 spec §8.5（25s）与 §9（5000）自相矛盾（MIN-04）。
- **待追认项清晰度**：D-M2-10/11 已在 decisions 登记；但自证中的残余风险（R-1 latency、R-3 max_tokens、R-4 FAQ 空、R-6 咨询规则、同步无重试、缓存跨课程、FAQ 审计等）分散在 evidence，未汇总到 decisions/门禁清单——建议 G6 汇总（本报告 §4 已列）。

### 2.8 RED-01~07 逐条核查 — 结论：全部未触碰（详见 §3）

---

## 3. 红线核查表（RED-01~07）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| **RED-01** 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata | **PASS** | `ai-service/pom.xml` 显式 exclude `nacos-client-mse-extension`/`spring-alibaba-nacos-config`；`NacosExclusionTest` 断言 classpath 无 Nacos 类且 DashScope/pgvector 核心类存在；全仓 pom 无 gateway/feign/sentinel/seata 依赖；无治理配置 |
| **RED-02** 业务 MySQL 与 pgvector PG 不混用 | **PASS** | ai-service 仅 `PG_URL`（`application.yml:13-24`）；独立 `campuslearn_ai`/`campuslearn_ai_test`；无 MySQL 驱动；Flyway 仅 PG 迁移 |
| **RED-03** ai-service 不连业务 MySQL | **PASS** | `AiServiceApplicationTests`：数据源 URL 不含 mysql、`Class.forName("com.mysql.cj.jdbc.Driver")` 抛 CNFE；ai-service 无业务主数据表，业务字段经请求传入 |
| **RED-04** 不改订单唯一索引/下单幂等 | **PASS** | `git diff ce66c44..0462fe2 -- '*order*'` 为空；迁移仅 V10（course_documents RAG 列）/V1–V3（ai-service PG）；未触碰 order 域 |
| **RED-05** 不删/跳过测试 | **PASS** | 全仓 `@Disabled`/skip 0 命中；G4 fresh surefire 247/449，`Skipped=0`；E2E 构建命令含全测试；无 `-DskipTests`（NIT-06 仅脚本可选开关，交付证据未使用） |
| **RED-06** 不硬编码密钥 | **PASS** | 密钥/密码全部 `${ENV:}` 占位；`git grep` 无密钥特征串；`.env.local` 已 gitignore；日志不打印密钥/签名/body；测试用假密钥 `test-internal-sign-secret` 仅 test profile |
| **RED-07** 不在 synchronized 内做远程调用 | **PASS** | M2 新增代码 0 个 `synchronized`（全仓 grep 仅存量 `AliyunOssStorage.client()` 局部初始化锁，M2 未改、锁内为本地构建无远程 IO）；ai-service 用虚拟线程 + Resilience4j + `Semaphore`，无阻塞临界区 |

---

## 4. 残余风险与 G7 人类需接受清单

> G7 除追认 D-M2-10/11 与 M1.8 待追认项外，还需对下列事项逐项“修复/接受”。带 ★ 的为**建议 G7 前置必办**。

| 编号 | 事项 | 影响 | 处置建议/责任 |
| --- | --- | --- | --- |
| ★ G7-01 | **语料与评测集人工抽检未完成**（`docs/kb/` 6 篇 + P 集 74 条；评测 spec 要求 P 集人工抽检 30 条、语料抽检 1 次） | AC-M2-10 证据的前提不成立；抽检若修订语料/题目需重新 seed + 重跑评测 | 用户/Lead 在 G7 前完成并留证（见 MAJ-04） |
| ★ G7-02 | **咨询意图规则过拟合评测集**（N 100% 主要来自针对 N 集语义的规则；未见咨询表述 8% 命中、未见技术问题 33% 误判） | 泛化差 + 技术问答被误兜底；N 门禁不再度量低置信判别 | 修复或书面接受（MAJ-01），并登记 decisions |
| ★ G7-03 | **删除后无法重入/RAG 生命周期**（业务 revive 与 ai-service DELETED→3001 矛盾；自证表述不准确） | 管理端“删除后重新入库”失败（404），只能绕行 | 修复或明确产品语义并改契约（MAJ-02） |
| ★ G7-04 | **RAG 同步钩子可用性/SLO**（同步阻塞 ≤25s；失败无重试/outbox；E2E 仅覆盖连接拒绝） | 主接口尾延迟、T+5min/T+1min SLO 可长期不满足 | 异步化/短超时/对账（MAJ-03）或接受 |
| ★ G7-05 | **前端 15s 超时 < 真实 P95/尾延迟（最长 16.235s）< 业务 25s** | 慢正常回答在浏览器侧失败 | 单请求覆写 ≥25s 或统一超时表（MAJ-05） |
| ★ G7-06 | **低置信缓存 global key 跨课程 FAQ**（FAQ 有内容后成立） | 跨课程内容越界/错误兜底 | 缓存 key 纳入 accessible scope，或 FAQ 有内容前修复（MAJ-06） |
| G7-07 | R-1 延迟：P95 11.98s / 整体 11.15s，未达 eval spec 原型 <3s | 首响应慢；与 G7-05 叠加 | 接受（非门禁）并规划流式/压缩/选型（P1，需重新评测） |
| G7-08 | R-3 上游 `max_tokens` 不生效（M6.1 getter 缺陷） | 输出长度不可控 | 接受；升级依赖需审批（AGENTS §2） |
| G7-09 | R-4 FAQ 库为空（N 集走 NONE）；FAQ 运营口径 9 条待确认；FAQ 写审计缺失 | FAQ 关键词/审计无法验收 | 运营补 FAQ + 补审计或接受（MIN-10） |
| G7-10 | RAG admin/FAQ 全链路无真实 HTTP E2E；前端无真实浏览器 E2E | 集成风险残留 | G4/G7 补真实联调（MIN-14）或接受 |
| G7-11 | 契约/文档超时口径未回填（read 5s vs 25s）、fileType PPTX、health 字段、§8.3 列表语义、§12.2 指标 | 文档与实现漂移 | G8 前回填（MIN-04/06/08/09/11），G7 知悉 |
| G7-12 | 存量环境偏差：本机 Redis 3.2.100（D-04）、PG 18.7 / Flyway 10 对 PG18 仅 WARN（T2.1 R-2） | 非 M2 阻塞，M4 前对齐 | 接受（既有 D-04 登记） |
| G7-13 | ai-service 单实例假设（ingest 启动恢复会误杀多实例在途任务；Redis 限流/缓存共享实例） | 扩容前需改造 | 登记演进项（`RagIngestRecovery` 注释已说明） |
| G7-14 | M1.8 G7 被用户 2026-12-02 指示跳过；D-L-18~22、A-1~A-10 待追认 | 发布流程合规性 | G7 一并追认 |

---

## 5. 结论：是否可进入 G6 / G7

- **Blocking：0。** 未发现必须阻断合并的代码/契约/证据问题；M2 P0 范围与 AC-M2-01~14 的代码实现完整，事务/边界/索引/降级/安全/测试主体质量高。
- **可进入 G6（条件）**：以 **G4 独立验证回执全绿** 为前提（本审查期间并行 G4 的 fresh 报告已显示 ai-service 247 / 业务 449 全绿、0 skip，但正式 `docs/evidence/M2-verification.md` 尚未落盘，G6 须以 G4 回执为准）。G6 勾选时建议同时把 §4 的 G7 前置项列入台账。
- **G7：不建议在完成 §4 前置项前直接批准发布**。G7 前必须：
  1. 完成 ★G7-01（语料/评测集人工抽检 + 若变更则重新 seed/重跑评测，更新 `M2-eval-report`）；★G7-02（咨询规则修复或书面接受并登记 decisions）；★G7-03（删除/重入语义修复或契约明示）；★G7-04（同步钩子异步化/短超时/对账，或书面接受 SLO 风险）；★G7-05（前端超时对齐）；★G7-06（跨课程 FAQ 缓存隔离或 FAQ 上线前修复）。
  2. 追认 **D-M2-10/D-M2-11**、M1.8 被跳过 G7 的遗留项（D-L-18~22、A-1~A-10）；
  3. 接受 §4 其余残余风险（G7-07~14）。
- **代码层面**：M2 实现与证据可信度整体高于“可演示”水平；主要风险集中在**评测有效性与个别跨端/生命周期边角**，不是主链路架构问题。

---

## 6. 审查方法与限制

- 审查为**只读**：未运行 `mvnw`/前端构建/测试（避免与并行 G4 争抢写 `target/`/`dist/`）；测试计数与 0 skip 结论来自读取并行 G4 的 fresh `target/surefire-reports` 原始报告，最终以 G4 正式回执为准。
- 未直接采信自证结论：事务边界、权限、签名、SQL、缓存、同步钩子、EXPLAIN 等均回到源码/迁移/契约原文逐项核对；对上游依赖（Spring AI Alibaba M6.1）用 `javap` 核对字节码以验证 `DashScopeChatOptions`/`DashScopeConnectionProperties` 的缺陷与能力边界。
- 独立复算的咨询规则探针使用与仓库完全相同的 22 条 Java 正则（移植到 Python）对本审查自拟的未见问题离线执行，仅用于评估泛化性，不代表 Java 端逐字结果（语义等价性已人工核对；`(?i)` 前缀在两种引擎均作用于整条模式）。
- 未做真实浏览器 E2E、未启动服务、未做数据库写入；未复核 OSS 真实上传/下载（自证已登记为 M1.8/M2 既有风险）。
- 本文件是本审查**唯一**的仓库写入；`git status` 在审查开始时干净，审查后仅新增本报告（未提交）。

---

_审查人：独立审查 Agent（M2 G5）。报告路径：`docs/reviews/M2-review.md`。_
