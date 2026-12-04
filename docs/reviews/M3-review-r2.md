# M3 推荐与运营可信 — 独立审查记录（G5 Round 2）

> 审查人：**独立审查 Agent（M3 G5 Round 2）**，未参与 M3 编码与修复、未参与修复轮自证证据编写，独立上下文。
> 审查时间：2026-12-04 22:26–22:40（Asia/Shanghai）；基线 **HEAD `32da501`**（`docs: record m3 g4/g5 gates and rerank fix`），修复链 `4e9cd6e` → `b16e133` → `66d56f8` → `32da501`（对照 r1 基线 `771973a`）。
> 审查开始时工作区未提交改动仅既有用户文件（`M CampusLearn_AI_PRD.md`、`D docs/resume/CampusLearnAI-resume.md`），与本轮无关；审查结束时本文件是唯一仓库写入。
> 输入：r1 报告 `docs/reviews/M3-review.md`、`git diff 771973a..32da501`、`Implements.md` v1.5.2 §7/§7.1/§11.2/§18、`docs/openapi/v1.yaml` v1.5.2、`docs/evidence/self-M3-g5-fix.md`、`docs/evidence/M3-g4-verification.md`、`docs/evidence/M3-e2e.md`（旧）、更新后的 `scripts/e2e-m3.ps1`、`docs/spec/M3-recommend.md`（D-M3-04/AC-M3-04）、`docs/decisions.md` D-M3-11、`AGENTS.md`。
> 方法：**只读静态审查**（源码/测试/配置/脚本/契约/证据逐行核对）+ `git diff/show/status` + grep/glob + 读取修复轮 E2E 原始报告/日志（`%TEMP%\m3-fix\e2e.md`、`%TEMP%\m3-e2e\*221920*`）并与并行 G4 r2 的前五条命令/前端复跑原始日志交叉核对（不作为通过依据）。**未运行任何会写 `target/`/`dist/` 的构建、测试或 E2E**（G4 r2 并行）；未 `git add/commit/checkout`；未修改任何代码/测试/配置/文档。
> **结论：APPROVE WITH FINDINGS（0 blocking / 2 new major / 7 minor / 2 nit）。** r1 MAJ-01/MAJ-02 已闭环（有残余，登记 §2/§8）；可条件进入 G6（以 G4 r2 在 `32da501` 的正式回执为前提）；**G7 不建议直接批准**（★ 前置见 §8）。

---

## 0. 结论摘要

| 维度 | 结论 |
| --- | --- |
| 模块边界/事务 | **PASS**：修复只在 `recommend`/`ai` 适配层、ai-service `recommend` 与配置/文档/脚本；`RecommendServiceImpl` 仍只经 api 只读依赖；异步解释任务在事务外、无事务；无跨模块 Mapper/Entity。ArchUnit 仍缺 `recommend` 规则（r1 MIN-04 未动） |
| N+1/索引/SQL | **PASS**：本轮不新增 DB 查询；解释缓存为 Redis。EXPLAIN 证据强度问题（r1 MIN-03）未动 |
| AI 降级可执行 | **PASS（语义）**：主响应不再同步等 LLM；首次 `explainAvailable=false/fallback=false`，异步成功写缓存后二次命中；失败/超时/熔断/Redis 故障均不 5xx、不空推荐；有界执行器 + SETNX 防抖 + traceId 透传。**但慢调用阈值低于真实延迟，双端熔断在稳态会常态 OPEN，解释生成被自身限死（NEW-MAJ-01）** |
| MAJ-01 闭环 | **闭环（架构/首请求不等待）**：主响应无 LLM 等待；缓存 key/TTL 300s/SETNX/命中校验/失效/故障 fail-open 均按契约实现；残余 = NEW-MAJ-01 与“首次无解释”UX（G7） |
| MAJ-02 闭环 | **闭环（机制有效、测试真实）**：业务 CB 慢调用 1200ms/50% 与超时计入失败、OPEN 跳过 AI 且不写缓存；ai-service `dashscope-rerank` 独立慢调用 1200ms/50% 且只包裹 ChatModel；答疑 15s 保持。残余 = 在途调用 cancel 不中断（有界、已文档化）+ NEW-MAJ-01 阈值校准 |
| 契约/前端 | **PASS（Implements/OpenAPI 内部一致）**；`fallback` 语义收窄已写入 v1.5.2，前端只依赖 `explainAvailable`，无消费者误读；**但 G1 已批准的 Spec/Plan 仍写 600ms/`fallback=true`，与 v1.5.2 矛盾（NEW-MAJ-02）** |
| 测试质量 | **PASS**：新增测试真实（真实 Redis TTL、真实 CB 时间语义、MockMvc 安全链）；无 skip/无 H2；r1 删除的 2 个旧语义用例由缓存命中用例等价替换。**生产慢阈值 1200ms 与真实 ≈2s 延迟的交互无测试（NEW-MAJ-01 缺口）** |
| 红线 | **RED-01~07 全部 PASS**（§6） |
| 可进入 G6 | **条件可**：本审查 0 blocking；前置 = G4 r2 在 `32da501` 的正式回执（审查期间已观察其五条命令+前端+E2E **全绿**，仅正式回执尚未落盘） |
| 可进入 G7 | **不建议直接进入**：先完成 §8 ★ 项（NEW-MAJ-01 决策/修复、NEW-MAJ-02 Spec 变更追认、M2 G7 补签、首次无解释 UX 等） |

---

## 1. 范围、基线与独立证据核对

### 1.1 范围

- 修复 diff：`git diff 771973a..32da501`，**31 files / +2597 / −396**；提交：`4e9cd6e`（ai-service 慢调用 CB + 测试）、`b16e133`（解释异步缓存 + 业务 CB + 测试/配置）、`66d56f8`（E2E-C 断言）、`32da501`（Implements/OpenAPI/证据/门禁文档）。提交均含正文（what/why）、首行 ≤50 字符、按修复主题拆分。
- 代码范围确认：`git diff --name-only 771973a..32da501` 无 `pom.xml`、无 `frontend/**`、无 `order/**`、无 `learning/**` → RED-01/04 不适用、RED-02/03 无数据源变化；业务边界与推荐/学习/订单调用方向未变。
- 修复轮 E2E：`%TEMP%\m3-fix\e2e.md`（22:19:20 → 22:22:12，**8/8 PASS**；业务构建 **558/0/0/0**、ai-service **319/0/0/0**）；原始日志 `%TEMP%\m3-e2e\e2e-20261204-221920.log`、`business-20261204-221920.out.log`、`ai-service-20261204-221920.out.log`。该 E2E 运行于 **HEAD `771973a` + 27 条未提交改动**（报告 §2 自述，提交在其后 22:26:28 落盘），与本次基线存在**字节级不可自证**的时差（NEW-MIN-02 证据可追溯性）。
- **并行 G4 r2（审查期间完成观察）**：在 `HEAD=32da501` 重跑业务四命令+ai-service verify+前端三命令 **全绿（558/319/491）**，M3 E2E **8/8 PASS**（22:36 完成，`%TEMP%\m3-g4r2\e2e.md`）；其正式回执尚未落盘，本审查不以其替代（§1.2/§9.1）。

### 1.2 关键证据独立核对（不采信自述）

| 项 | 独立核对方式 | 结果 |
| --- | --- | --- |
| 修复轮 E2E 8/8 真实 | 读 `%TEMP%\m3-fix\e2e.md`（自动生成）+ `%TEMP%\m3-e2e\e2e-20261204-221920.log` 逐用例 PASS 回显 + 构建摘要 | ✅ 8/8 PASS；业务 558、ai 319 均 `Skipped: 0`、BUILD SUCCESS；8080/8081 未触碰（18080/18081，结束已释放） |
| 解释异步真实执行 | 同 traceId 业务/ai-service 日志：三次异步重排 `recommend rerank applied costMs=1977/2248/2047 circuitState=CLOSED`、`recommend explain async cached written=true`、ai-service `recommend rerank completed latencyMs=2036` | ✅ 异步任务确实执行并写缓存（非 mock） |
| E2E-C 语义 | 修复轮报告：首次 31ms、`explainAvailable=false/fallback=false`、items=5；二次（轮询 2 次）24ms、`explainAvailable=true`、`explainText` 非空、`outcome=cache_hit` | ✅ 与 v1.5.2 契约一致 |
| 测试计数 | 修复轮 build-business/build-ai-service 原始 Maven 汇总；并行 G4 r2 `%TEMP%\m3-g4r2\business-{2-test,3-verify,4-clean-package}.log` 均 `558/0/0/0`、`ai-service-verify.log` `319/0/0/0`、`frontend-test.log` 63 files/491 tests | ✅ 558 / 319 / 491 一致 |
| G4 r2 并行状态 | `%TEMP%\m3-g4r2\`：五条业务命令 558、ai-service 319、前端 491/63 全绿；E2E（`e2e-20261204-223255.log`，`HEAD=32da501`）于 22:36 完成 **8/8 PASS**，报告 `%TEMP%\m3-g4r2\e2e.md`；8080 未触碰、18080/18081 已释放；**正式 G4 回执尚未落盘** | ✅ 观察结果全绿；⏳ 待正式回执；本审查不以其替代 |
| G4 r1 回执定位 | `docs/evidence/M3-g4-verification.md` 基线 `771973a`（542/316/491），仅对修复前 HEAD 有效 | ⚠️ 不能作为 `32da501` 的 G6 回执（NEW-MIN-02） |

### 1.3 环境事实

- 8080（业务）/8081（ai-service）为**用户 IntelliJ 实例**，全程未触碰（修复轮与 G4 r2 均用 18080/18081）；MySQL 3306/Redis 6379/PG 5432 在线，集成测试真实中间件（无 H2）。

---

## 2. r1 Major 闭环表

| r1 项 | 本轮修复落点 | 独立核验证据 | r2 状态与残余 |
| --- | --- | --- | --- |
| **MAJ-01**：600ms 预算 < 真实 ≈1.5s，解释恒不可用且每次固定等待 | 主响应**不再同步调用 LLM**：规则召回后查 Redis 解释缓存（key=userId/scene/courseId/item 摘要，TTL 300s），miss 立即返回并异步提交（有界池 4/64 + SETNX 10s + 后台预算 3000ms）；成功且合法才写缓存，后续同 key 命中 `explainAvailable=true` 并应用 ranking；失败只丢解释（`RecommendServiceImpl.java:122-159`、`RecommendExplainCache.java:67-196`、`RecommendExplainAsyncService.java:59-112`、`RecommendReranker.java:81-177`） | 单测/契约：`RecommendApiContractTest.java:275-316`（首次 <1s 且 false/false → 二次 true/text 且应用 ranking）、`RecommendExplainCacheTtlContractTest.java:103-119`（真实 Redis 1s TTL 过期→再生成）、`RecommendExplainCacheTest`（key 隔离/顺序无关/fail-open/SETNX/ranking 校验）、`RecommendServiceImplTest`（miss 立即返回 <300ms、命中应用、非法缓存按 miss）；E2E-C 首次 31ms/二次 24ms `cache_hit`（修复轮报告 §4/§5.2）；日志同 traceId 证明异步执行 | **闭环（架构：主响应不再等待 LLM；契约语义自洽）**。残余：① NEW-MAJ-01（稳态慢阈值使解释生成近乎停止）；② 首次请求无解释的 UX（G7 接受）；③ 首访用户若不再回访可能长期未见解释（G7） |
| **MAJ-02**：业务 CB 未配慢调用→“慢而成功”永不计数；`cancel` 不中断在途调用；ai-service 慢阈值 15s | 业务 CB `aiServiceRecommend` 增 `slowCallDurationThreshold=1200ms` + `slowCallRateThreshold=50%`（`RecommendRerankConfig.java:52-66`）；`RecommendReranker.java:107-108` 将“后台预算等待”整体包进 `executeSupplier`，超时抛 `RerankTimeoutException` 计 CB 失败（`:151-177`），慢成功按真实耗时计慢调用；OPEN 时 `CallNotPermittedException` 快速降级且不写缓存（`:124-133`）；ai-service `dashscope-rerank` 独立覆盖 1200ms/50%（`ai-service/src/main/resources/application.yml:143-146`）、只包裹 ChatModel 调用（`RecommendRerankService.java:68-70`）、OPEN 返回 200 兜底；`dashscope-chat` 保持 15s（契约测试 `RecommendRerankApiContractTest.java:165-179`） | `RecommendRerankerTest.java:175-235`（超时计失败、慢成功→OPEN、OPEN 后 `times(2)` 不再调用）、`RecommendResilienceSlowCallTest.java:73-116`（慢成功 2 次→OPEN、callCount 停 2；低于阈值保持 CLOSED）；`RecommendRerankConfigTest` 锁定 1200/50、执行器 4/64；E2E 停机场景 200 不空推荐 | **闭环（机制有效、断言真实，非自证）**。残余：① JDK `CompletableFuture.cancel` 不中断在途 HTTP（自证 §5.1 已登记；已移出主响应、受 25s read timeout + CB 开闸约束，属可接受残余，G7 知悉）；② **NEW-MAJ-01**：阈值 1200ms 低于实测 1977–2248ms，“慢调用”成为常态 → CB 稳态 OPEN，保护动作反过来冻结了 MAJ-01 的解释生成 |
| **关联**：E2E-C 断言不能守护预算语义（r1 MIN-01 关联项） | 首次断言改为 `<1s` + `explainAvailable=false/fallback=false`；二次轮询缓存 | `scripts/e2e-m3.ps1:1062-1187`；修复轮 E2E-C 真实命中缓存 | **部分闭环**：首次不等待已被守护；但二次 `explainAvailable` 允许 true/false 二选一（`:1137`），E2E 在“缓存永远不命中/CB 常态 OPEN”下仍会 PASS → NEW-MIN-01 |

---

## 3. 新问题清单

### 3.1 新 Major（2）

| 编号 | 级别 | 文件 : 行 | 问题与证据 | 建议 |
| --- | --- | --- | --- | --- |
| **NEW-MAJ-01** | major（功能有效性/配置矛盾，**不构成契约违反**） | `campuslearn-core/src/main/resources/application.yml:179`（业务慢阈值 1200ms）、`:161`（注释“真实 qwen-plus 重排约 1.5s”）；`ai-service/src/main/resources/application.yml:140-146`；`RecommendRerankConfig.java:58-59`；`RecommendReranker.java:107-108,151-177`；证据 `%TEMP%\m3-fix\e2e.md:504-511`、`business-20261204-221920.out.log`（`costMs=1977/2248/2047`）、`ai-service` 日志 `latencyMs=2036`；对照 `application.yml:143-147`（M2 已写“慢调用阈值必须大于真实 P50/P95，否则约 10 次调用后误 OPEN”） | **慢调用阈值 1200ms 低于正常重排延迟（实测 1977–2248ms，r1 E2E 1485ms）**，且 minCalls=10/窗口 20/open 30s：正常流量下 ≥10 次慢成功后，业务 CB 慢调用率 100% ≥50% → **OPEN**；ai-service `dashscope-rerank` 同样在 10 次后 OPEN。Resilience4j 2.2.0 实测语义（javap 核对）：HALF_OPEN 以 permitted=3 重建 metrics（minCalls=min(10,3)=3），3 次慢调用后慢调用率 100% 立即回 OPEN → 稳态**每 30s 最多放行 3 次重排**（若 ai-service CB 同时 OPEN 还可能更少）。后果：解释缓存长期处于“冷”状态，绝大多数用户任何请求都拿不到 `explainAvailable=true`；`GET /recommendations` 仍每次接受 200 + 规则结果（契约合规），但 MAJ-01 修复的“二次命中”只在低流量/初始窗口成立，**“解释永远不出现”的真实环境风险由该阈值配置引入**。E2E 修复轮仅发生 3 次异步重排（均 CLOSED）所以未暴露；现有单测用 100ms 阈值/150ms 桩验证语义，未覆盖“生产 1200ms 阈值 vs 真实 2s”的校准。另：质量台 `circuitOpenCount` 统计含 `dashscope-rerank`（`ai-service/.../QualityQueryService.java:136-140,207`），稳态 OPEN 会让质量台常态显示熔断数 ≥1，易被运营误读为答疑故障 | ①（推荐）**按“用户可接受延迟”而非“慢成功”校准**：业务侧慢阈值调至 ≈异步预算（如 `AI_RECOMMEND_CB_SLOW_CALL_MS=3000`，或干脆不把慢成功计入 CB——超时/异常已在 3s 记失败，异步化后慢成功不伤用户），ai-service 侧调至正常重排 P95 之上（如 4000–5000ms，仍低于答疑 15s）；② 增加校准/回归保障：单测/契约锁定“normal latency 1.5–2.0s 连续 ≥10 次不 OPEN”，部署后告警 `slow_call_rate` 与阈值关系；③ 若人类选择“保护优先、接受解释在真实延迟下基本不可用”，须在 G7 书面接受，并同步修正 Implements/OpenAPI/README 的“后续请求命中 explainAvailable=true”表述与产品口径 |

| 编号 | 级别 | 文件 : 行 | 问题与证据 | 建议 |
| --- | --- | --- | --- | --- |
| **NEW-MAJ-02** | major（G1 契约基线/门禁一致性，**非代码缺陷，不阻断 G6**） | `docs/spec/M3-recommend.md:29,44,82,93,156,170,209,256`；`docs/plan/M3-tdd.md:34,64,86`；对照 `docs/decisions.md:135`（D-M3-04 仍“600ms 预算 + fallback=true”）与 `:142`（D-M3-11 异步语义，状态“已实现，待 G5 r2/G7 追认”）、`Implements.md:20-22,616,640,864,866,1411`、`docs/openapi/v1.yaml:4,1095,1115-1117` | 修复把行为改为**异步 + 缓存 + `fallback` 收窄**（Implements/OpenAPI/decisions D-M3-11 已记录），但 **G1 已批准的 Spec 仍写“业务侧 600ms 预算”与“LLM 失败 `fallback=true`”**（含验收项 **AC-M3-04**：`响应 ≤1s（含 600ms 预算）、…、explainAvailable=false/fallback=true`），Plan 的 T3.6/降级演练/风险行同样未改。G4/G5/G7 的验收依据因此互相矛盾：按旧 AC 验收会失败，按新语义验收又无 G1 变更记录。`Implements v1.5.2` 自称“无 breaking change”在字段/枚举层面成立，但 `fallback` 语义收窄属于**行为级变更**（本仓库前端不依赖 fallback，未发现误读；已文档化，属可接受） | G7 前：① 更新 `docs/spec/M3-recommend.md`（D-M3-04/§4/§6/§7/§8.2/**AC-M3-04**）与 `docs/plan/M3-tdd.md`（T3.6/降级演练/风险）到 v0.2，与 v1.5.2 一致；② 将 D-M3-11 作为 **G1 变更**由人类追认（可在 G7 记录合并签署）；③ 在 G6/G7 台账注明“E2E/测试回执按 v1.5.2 语义验收，AC-M3-04 已由 D-M3-11 取代” |

### 3.2 新 Minor（7）

| 编号 | 文件 : 行 | 问题 | 建议 |
| --- | --- | --- | --- |
| **NEW-MIN-01** | `scripts/e2e-m3.ps1:1137,1146`；`%TEMP%\m3-fix\e2e.md:492-498` | **E2E-C 二次断言过宽**：`secondSemanticsOk` 允许 `explainAvailable=true` 或 `false`，即“缓存永远不命中/双端 CB 常态 OPEN”也能 PASS；E2E 不能守护 MAJ-01 修复的核心用户价值（二次命中）。修复轮真实跑到 `cache_hit` 属运气好（仅 3 次调用未触发 10 次 minCalls） | AI 可用时二次请求**强制** `explainAvailable=true/explainText` 非空；或增加“连续 ≥10 次推荐（不同用户/参数）后仍能写入缓存/业务 CB 未 OPEN”的突发用例；`degraded_no_cache` 仅在探测到 AI 降级（如 ai-service 停机/错误率）时允许 |
| **NEW-MIN-02** | `docs/evidence/M3-e2e.md:12,14,458-459,589,609`；`%TEMP%\m3-fix\e2e.md:32`；`docs/evidence/self-M3-g5-fix.md:3`；`README.md:100`；`docs/01-process.md:106`；`frontend/src/api/recommend.ts:14` | **文档/证据漂移与可追溯性**：① 仓库 `M3-e2e.md` 仍是 r1 旧语义（542/316、600ms/`fallback=true`），未标注已被 v1.5.2 取代；② 修复轮 E2E 报告只在 `%TEMP%`（易失），且运行于“`771973a`+未提交改动”，未记录提交 hash（提交在运行后 4 分钟才落盘）；③ 自证 `self-M3-g5-fix.md:3` 仍写“未 git commit”（实际已随 `32da501` 提交）；④ `README.md:100` 仍写“M3 Spec/计划（待 G1）”与 G1 已批准矛盾；⑤ `docs/01-process.md:106` 把 M3 G4 标 ✅，但依据是修复前 `771973a` 的 r1 回执；⑥ 前端 `api/recommend.ts:14` 注释仍写“LLM 失败…fallback=true” | 提交修复轮 E2E 报告（或把 `%TEMP%` 报告/日志入仓并标注 commit hash + 运行时间）；更新 `M3-e2e.md` 为新语义或标注“r1 历史证据”；修正 README/自证/process 行与前端口径注释；G4 r2 回执落盘后更新 `docs/01-process.md` |
| **NEW-MIN-03** | `RecommendServiceImpl.java:124,144`；`RecommendExplainCache.java:74-92,113-126` | **主响应链路新增 2 次同步 Redis 往返**（GET + SETNX），fail-open 只覆盖“异常”，不覆盖“慢 Redis”：Redis 抖动时推荐 P95 会被 Redis 延迟直接放大（契约只说“不可用 fail-open”） | 给解释缓存独立的短超时（如 100–200ms）或把防抖锁提交改为异步；压测登记 Redis 慢场景 |
| **NEW-MIN-04** | `RecommendExplainAsyncService.java:63-76`；`RecommendExplainCache.java:113-126` | **防抖锁在提交失败/执行器拒绝/异步失败时不释放**：SETNX 固定 10s TTL，任务被拒绝或失败后同 key 在剩余 TTL 内不再重试；执行器饱和时解释生成进一步延迟 | 失败/拒绝路径 `delete` 锁（或按结果缩短 TTL），仅在“已成功写缓存”时保留 TTL |
| **NEW-MIN-05** | `RecommendExplainAsyncService.java:86-108`；`QualityQueryService.java:136-140,207`；`RecommendResponseVO.java` | **可观测性缺口**：解释缓存命中率/异步提交/失败/拒绝只有日志，无 Micrometer 指标；`fallback` 收窄后响应层不再携带“LLM 降级”信号，运营侧更难发现“解释不可用”；质量台 `circuitOpenCount` 含 rerank，NEW-MAJ-01 下会常态非 0 | 增加 `recommend_explain_{submitted,cached,failed,rejected}` 计数与缓存命中率指标；质量台 note 或前端提示区分“rerank 熔断”；G7 记录该可观测性残余 |
| **NEW-MIN-06** | `RecommendServiceImpl.java:124`；`RecommendRerankProperties.java`（`enabled` javadoc：“false=跳过 AI 调用与异步任务，只返回规则结果”） | **kill switch 语义与实现不一致**：`AI_RECOMMEND_ENABLED=false` 只阻止异步提交/重排，**不阻止缓存命中返回解释**（300s 内旧解释仍会返回），与 javadoc“只返回规则结果”不符 | 命中路径也判 `enabled`（或在 javadoc/契约注明“关闭后 300s 内仍可能命中既有缓存”） |
| **NEW-MIN-07** | `RecommendRerankerTest.java:195-235`；`RecommendResilienceSlowCallTest.java:73-116`；`RecommendExplainCacheTtlContractTest.java` | **测试缺口**：① 无“生产阈值 1200ms vs 真实 ≈2s 延迟 → 常态 OPEN”的校准测试（这是 NEW-MAJ-01 的暴露点）；② Redis 故障 fail-open 只有 mock 单测，无真实“Redis 停机”契约测试；③ 多实例共享 Redis 的 SETNX 防抖/缓存一致性无集成验证（P0 可接受，但应登记） | 见 NEW-MAJ-01 建议；至少补 Redis-down 真实降级契约测试（停 Redis 实例或 Testcontainers 启停）并在 G7 登记多实例残余 |

### 3.3 新 Nit（2）

| 编号 | 文件 : 行 | 问题与建议 |
| --- | --- | --- |
| **NIT-R2-01** | `RecommendExplainAsyncService.java:91` | 截断分支 `outcome.items().size() != items.size()` 实际不可达：`rank()` 返回 ≤limit（≤10=`maxCandidates`），reranker 不删候选。属冗余防御，可删除或注释“理论分支”，避免误导读代码者 |
| **NIT-R2-02** | `RecommendReranker.java:128-138` | `RerankInterruptedException` 落入通用 `RuntimeException` 分支，日志记 `failed` 而非 `interrupted`，排障可读性略差；可单独 catch 或保留（不阻断） |

---

## 4. 重点项逐项结论

### 4.1 MAJ-01 修复评估（规则召回不被 LLM 等待 / 首次语义 / 缓存 / 失效 / “解释永远不出现”风险）

- **规则召回不再被 LLM 等待：PASS。** `RecommendServiceImpl` 只依赖 `RecommendExplainCache`/`RecommendExplainAsyncService`，无 `reranker` 调用（`RecommendServiceImpl.java:68-69,122-145`）；首次响应 31ms（E2E）、契约测试 <1s（mock 300ms）。主响应只多出 2 次 Redis 操作（NEW-MIN-03）。
- **首次 `explainAvailable=false/fallback=false` 语义：PASS。** 与 `Implements.md` v1.5.2 §7.1/§11.2、`docs/openapi/v1.yaml:1095,1115-1117` 一致；前端只按 `explainAvailable` 决定是否展示解释（`RecommendSection.vue:128,223`），不依赖 `fallback`，未发现误读；`fallback` 仅在无候选/空结果时为 true（`RecommendServiceImpl.java:111-119,159`）。
- **缓存 key/TTL/SETNX：PASS。** key=`recommend:explain:{userId}:{scene}:{courseId|0}:{sha256(排序后 courseId)}`、TTL 默认 300s、SETNX 防抖 10s（`RecommendExplainCache.java:67-70,94-109,113-126`；`application.yml:165-173`）；单测覆盖 key 隔离/顺序无关；真实 Redis TTL 过期→再生成（`RecommendExplainCacheTtlContractTest.java:103-119`）。
- **命中后 ranking/explanation 校验：PASS。** `applyRanking` 要求 ranking 与当前 items 集合完全一致、无重复/越界，否则 evict 并按 miss 处理（`RecommendExplainCache.java:140-164`、`RecommendServiceImpl.java:129-141`）；解释非空校验（`get` 内）。
- **items 变化/过期/Redis 故障/异步失败：PASS。** items 摘要自然 miss；TTL 过期重新生成；Redis/序列化异常 fail-open（`get:83-90,put:104-108`、`tryAcquireSubmitLock:121-125`）；异步失败/降级/候选截断不写缓存（`RecommendExplainAsyncService.java:84-104`）。
- **“解释永远不出现”风险：异步基础设施不构成该风险，但 CB 阈值配置构成。** 异步任务真实执行（E2E 同 traceId 日志）、线程池有界 4/64、拒绝策略 warn、traceId 透传（`RecommendRerankConfig.java:83-108`、`RecommendExplainAsyncService.java:59-76`）；**但 NEW-MAJ-01 使双端 CB 在正常延迟下常态 OPEN，缓存无法持续填充**——这是 r2 最重要的新发现。另“首次请求无解释、首访用户可能永远看不到”属异步语义固有取舍，需 G7 书面接受。

### 4.2 MAJ-02 修复评估（业务 CB 慢调用/超时计费、OPEN 跳过、ai-service 生效、cancel 残余、测试真实性）

- **业务 CB 记录异步结果：PASS。** 重排等待被整体包进 `executeSupplier`（`RecommendReranker.java:107-108`），慢成功按真实耗时计 slow call；超时抛 `RerankTimeoutException` 计 failure（`:128-133,151-177`）。`RecommendRerankerTest.java:175-235` 用真实时间语义验证（2 次 150ms 慢成功→OPEN、第三次 `times(2)` 不再调用；2 次超时→OPEN）。
- **CB OPEN 跳过 AI 且不写缓存：PASS。** `CallNotPermittedException` 分支直接返回规则结果（`:124-127`），异步层看到 `explainAvailable=false` 不写缓存（`RecommendExplainAsyncService.java:84-104`）。
- **ai-service `dashscope-rerank` 慢调用生效、ChatModel 调用被包裹：PASS。** `ai-service/src/main/resources/application.yml:143-146` 独立覆盖 1200ms/50%（`base-config: default` 合并且答疑保持 15s），`RecommendRerankService.java:68-70` 只把 `chatModel.call` 包进 `dashscope-rerank` CB；`RecommendResilienceSlowCallTest` 用 100ms 阈值/150ms 桩验证“慢成功 2 次→OPEN、OPEN 后 callCount 停 2”；配置契约测试锁定生产值。
- **cancel 不中断在途调用的残余：可接受但需 G7 知悉。** 已移出主响应链路；超时计入 CB，CB 稳态开闸后不再发起调用；在途请求受内部 AI 客户端 read timeout 25s 约束（`campuslearn-core/.../application.yml:105-109`），高并发下最多占用有界任务池/虚拟线程 + 连接；自证 §5.1 已登记。异步防抖（同 key 10s SETNX）显著缓解“同 key 重复调用”，但不同 key 的失败重试仍可能产生一次额外调用（有界，G7 残余）。
- **测试真实性：PASS（有所不足）。** 单测使用真实 `sleep` 与真实 CB 状态机、真实 Redis（TTL 契约测试）、MockMvc 真实安全链/MySQL；无跳过/mock 核心行为。不足见 NEW-MIN-07（生产阈值与真实延迟交互无测试）。

### 4.3 新风险/回归

- **eventual consistency 首次无解释 UX**：契约已明确（v1.5.2），E2E/契约测试一致；属产品取舍，G7 接受项（用户首访可能永远无解释）。
- **缓存穿透/击穿**：key 含 userId，无跨用户热点 key 击穿；同 key SETNX 防抖（含多实例共享 Redis 语义）；Redis 不可用时 fail-open 且不提交异步（`tryAcquireSubmitLock` 返回 false），不会打爆 AI（`RecommendExplainCache.java:113-126`）。**多实例一致性**依赖共享 Redis，代码路径正确，但无集成测试（G7 登记）。
- **`fallback` 语义收窄**：OpenAPI/Implements/前端一致（PASS）；但 G1 Spec/AC 未同步（NEW-MAJ-02）。
- **E2E-C 断言降低门槛**：首次断言变强（<1s），二次断言变弱（NEW-MIN-01）。
- **Implements v1.5.2 / OpenAPI v1.5.2 一致性**：字段/路径/错误码不变，语义描述与代码逐项核对一致（key 格式/TTL/SETNX/异步预算/慢阈值/OPEN 跳过/不写缓存），`§18 CHANGELOG` 已登记；**PASS**（与 Spec/Plan 的不一致见 NEW-MAJ-02）。
- **推荐/学习/订单边界**：diff 无 `learning/**`、`order/**`、`pom.xml`、`frontend/**`；推荐读路径无事务、异步任务在事务外；学习写链路未调用推荐/AI。**PASS**。

### 4.4 r1 既有项状态（详见 §5）

- r1 6 minor 中 **MIN-01 部分闭环**（首次预算断言已加、二次仍过宽→NEW-MIN-01）；**MIN-02/03/04/05/06 均未处理**（行为相似 E2E、EXPLAIN 强制计划、recommend ArchUnit、已开通排除 200 上限、推荐接口限流）。
- r1 5 nit 中 **NIT-02 部分改善**（README 计数更新为 558/319/491）；NIT-01/03/04/05 未处理。
- **G4-01**（M1.8 测试库残留 5,112 行 + `nanoTime` 撞唯一键）仍为 G4 r1 登记的 major（非 M3 代码），未处置；**M2 G7 未签**（`docs/evidence/M2-g7-checklist.md` 勾选/签字均空）。两项均需进入 G7 台账/后续整改。

### 4.5 红线 RED-01~07

见 §6。**全部 PASS**。

---

## 5. r1 问题状态表（复核）

| r1 编号 | 级别 | r2 状态 | 说明 |
| --- | --- | --- | --- |
| MAJ-01 | major | **闭环（有残余）** | 见 §2；残余 NEW-MAJ-01、首次无解释 UX |
| MAJ-02 | major | **闭环（有残余）** | 见 §2；残余在途不中断（有界）、NEW-MAJ-01 |
| MIN-01（E2E-C 断言） | minor | **部分闭环** | 首次 <1s 断言已加；二次允许 false → NEW-MIN-01 |
| MIN-02（E2E-B 行为相似） | minor | 未处理 | 修复轮 E2E-B 仍 `RULE_HOT=5`（`%TEMP%\m3-fix\e2e.md:483`），脚本断言未变 |
| MIN-03（EXPLAIN 强制计划） | minor | 未处理 | `RecommendCandidateExplainTest.java:54-58,80` 仍 FORCE INDEX/自然计划 `isNotBlank` |
| MIN-04（recommend 无 ArchUnit） | minor | 未处理 | `ArchitectureTest.java` 无 recommend 规则；`ModuleStructureTest` 未纳入 |
| MIN-05（已开通排除 200 上限/降级） | minor | 未处理 | `LearningAccessServiceImpl.java:27,36-43` 上限 200；`RecommendServiceImpl.safeAccessibleCourseIds` 仍静默按空处理 |
| MIN-06（推荐接口限流） | minor | 未处理 | `recommend/controller/*` 无 RateLimit 引用 |
| NIT-01（default-limit 死配置） | nit | 未处理 | `RecommendController` 仍硬编码 `defaultValue="5"`；`RecommendProperties.defaultLimit` 无使用点 |
| NIT-02（文档漂移） | nit | **部分改善** | README 计数更新；`M3-e2e.md`/process/自证仍旧 → NEW-MIN-02 |
| NIT-03（契约 read 5s vs 实际 25s） | nit | 未处理 | `Implements §11` 与 `InternalAiProperties:23/29` 仍不一致 |
| NIT-04（质量台未渲染 note） | nit | 未处理 | `AdminAiQualityView.vue` 仍固定口径文案 |
| NIT-05（FAQ 禁用未 E2E） | nit | 未处理 | E2E-F 未加“禁用后不再兜底”断言 |
| G4-01 | major（G4 登记，非 M3 代码） | 仍待处置 | `docs/evidence/M3-g4-verification.md:253`；建议 M4/测试基建整改 |
| M2 G7 | 门禁 | **仍未签** | `docs/evidence/M2-g7-checklist.md` 无勾选/签字；M3 G7 需与 M2 补签一并处理 |

---

## 6. 红线核查（RED-01~07，修复 diff `771973a..32da501`）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata/MQ/ES | **PASS** | diff 无 `pom.xml`；解释缓存复用既有 `StringRedisTemplate`，异步用 JDK `ThreadPoolExecutor`/虚拟线程，无新组件 |
| RED-02 业务 MySQL 与 pgvector PG 不混用 | **PASS** | ai-service 仅改 `resilience4j.circuitbreaker.instances` 配置（`ai-service/.../application.yml:136-146`），未改数据源 |
| RED-03 ai-service 不连业务 MySQL | **PASS** | ai-service 配置仍仅 `${PG_URL}`；重排候选由业务传入（`RecommendRerankService.java:62-94`） |
| RED-04 不改 order 唯一索引/下单幂等 | **PASS** | diff 无 `order/**`、无迁移文件新增/修改（V12 未动） |
| RED-05 不删除/跳过测试（`-DskipTests`） | **PASS** | 修复轮 E2E 构建命令为 `clean package`（无 skip），业务 558、ai 319 均 `Skipped: 0`；`@Disabled/@Ignore/assumeTrue` 在新增/修改测试中 0 命中；r1 旧语义 2 个用例被**等价替换**（`RecommendServiceImplTest.rerankSuccess…`→`cacheHit_appliesRankingAndExplanation`；契约测试 `rerankSuccessApplied`→`asyncExplainCacheAppliedOnSecondRequest`），非“删测试让构建通过” |
| RED-06 不硬编码密钥/Token/密码 | **PASS** | 新增配置全部 `${ENV:}` 占位；diff 中无 `sk-*`/密码明文；测试假 key 沿用既有标注 |
| RED-07 不在 `synchronized` 内执行远程调用 | **PASS** | 新代码无 `synchronized`（仅 `RecommendRerankConfig` javadoc 提及禁用）；重排走有界线程池 + 虚拟线程 + `CompletableFuture` + CB；MDC 用 ThreadLocal 复制 |
| AGENTS §5.1 事务/§5.3 日志/§6.3 推荐边界 | **PASS** | 推荐读路径无事务；异步远程调用在事务外；traceId 透传（E2E 同 traceId 业务/ai-service 日志）；LLM 不进入召回、不阻塞主响应；未打印解释全文/用户标签原文 |

---

## 7. 测试与证据计数

| 项 | 计数 | 独立核对来源 |
| --- | --- | --- |
| 业务单体 | **558**（0 fail / 0 error / 0 skip） | 修复轮 `%TEMP%\m3-e2e\build-business-20261204-221920.log`；并行 G4 r2 `%TEMP%\m3-g4r2\business-{2,3,4}*.log` 三处一致 |
| ai-service | **319**（0/0/0） | 修复轮 build-ai-service 日志；G4 r2 `m3-g4r2\ai-service-verify.log` |
| 前端 | **491 tests / 63 files**（全绿） | G4 r2 `%TEMP%\m3-g4r2\frontend-test.log`；前端代码本轮零改动 |
| M3 E2E | **8/8 PASS**（修复轮，HEAD=`771973a`+未提交改动；G4 r2 在 `32da501` 独立复跑 8/8） | `%TEMP%\m3-fix\e2e.md:10-20,86-95`；`%TEMP%\m3-g4r2\e2e.md`；日志 `e2e-20261204-221920.log:51-81`、`e2e-20261204-223255.log` |
| G4 r2（并行） | **全绿**：五条业务命令+ai verify+前端（558/319/491）；E2E **8/8 PASS**（HEAD `32da501`，22:36 完成） | `%TEMP%\m3-g4r2\*`（含 `e2e.md`、`e2e-20261204-223255.log`）；**正式回执待落盘** |
| G4 r1（仓库） | 542/316/491（`771973a`） | `docs/evidence/M3-g4-verification.md:13-19`；仅证明修复前 HEAD |
| 测试增量 | 业务 +16（542→558）、ai +3（316→319） | 自证 §3.1/§3.2 与构建日志一致（非采信自述） |

---

## 8. G7 人类接受清单（M3，含前置项）

> ★ = **G7 前置必办**（修复/决策/书面接受三者之一并留证）；其余为书面接受/知悉项。

| 编号 | 事项 | 影响/说明 | 处置 |
| --- | --- | --- | --- |
| ★ **G7-M3-01** | **慢调用阈值校准/解释可用性决策**（NEW-MAJ-01） | 1200ms 阈值 < 实测 1977–2248ms → 双端 CB 稳态 OPEN、解释生成被限死；与“后续命中 explainAvailable=true”的产品预期不符 | 优先修复阈值（业务 ≈3000ms 或不计慢成功；ai-service 4000–5000ms）；不修则书面接受“真实环境解释基本不可用 + CB 常态 OPEN”并修正所有宣称 |
| ★ **G7-M3-02** | **D-M3-11 追认 + Spec/Plan 回填**（NEW-MAJ-02） | G1 已批准的 D-M3-04/AC-M3-04（600ms/`fallback=true`）与 v1.5.2 异步语义矛盾；G7 签字依据不一致 | 人类在 G7 追认 D-M3-11 为 G1 变更；更新 `docs/spec/M3-recommend.md` v0.2 与 `docs/plan/M3-tdd.md`；E2E 回执按新语义验收 |
| ★ **G7-M3-03** | **首次无解释 UX 接受** | 首次请求（缓存 miss）`explainAvailable=false/fallback=false`；首访用户、items 变化后 300s 内可能始终无解释；解释为 best-effort 增强 | 书面接受为产品口径（前端无“AI 降级”提示，属静默增强） |
| ★ **G7-M3-04** | **在途调用不可中断残余**（MAJ-02 残留） | `CompletableFuture.cancel` 不中断已发起 HTTP；在途调用受 25s read timeout 与 CB 约束，可能有额外 token 成本 | 接受；G7 记录“异步预算超时只保证不再等待/不再写缓存，不保证远端停止” |
| ★ **G7-M3-05** | **候选池召回局限**（r1 G7-M3-03，R-1） | 冷启动/行为相似均取热门 Top `limit×3`，兴趣课程可能永不召回 | 书面接受（P0；T3.14 离线评估后再扩展） |
| ★ **G7-M3-06** | **质量指标近似口径** | `chatTotal/dashscopeFailureCount` 自启动累计、`fallbackCount` 区间计数、`noCitationCount` 恒 0、`circuitOpenCount` 采样（含 rerank）、`p95` 近似、`granularity` 不分桶 | 书面接受；NEW-MAJ-01 下 `circuitOpenCount` 可能常非 0，需在口径/页面说明 |
| ★ **G7-M3-07** | **埋点 P0 可丢接受** | 写失败只日志（`ack=true/accepted=0`）、前端失败静默、事件表无限流/归档 | 接受 D-M3-05；后续加指标/限流/归档 |
| ★ **G7-M3-08** | **M2 G7 补签** | `docs/evidence/M2-g7-checklist.md` 未勾选/未签字；M3 依赖 M2 | 先补签 M2 G7 或与 M3 G7 合并签署并留证 |
| G7-M3-09 | **已开通排除上限/降级**（r1 MIN-05） | 学习课程 >200 或权益查询异常时可能推荐已购课程 | 接受或后续优化（反连接/分页/失败保守） |
| G7-M3-10 | **FAQ 运营语义**（r1 NIT-05） | 低置信→FAQ 为运营组合动作；E2E 未验证“禁用后不返回”（M2 集成测试覆盖） | 接受；可选补 E2E |
| G7-M3-11 | **P1/范围外** | 教师答疑/审核状态机（D-M3-08）、NDCG/CTR 离线评估、DETAIL_VIEW 未上报、`marked` 标记、推荐解释流式/AB 等 | 接受为 P1，不阻塞 M3 出口 |
| G7-M3-12 | **环境/数据残留** | 8080/8081 用户实例、E2E 用 18080/18081、冷启动测试用户 FROZEN、ai-service PG 低置信只增、`%TEMP%` 原始证据易失 | 书面接受；清理脚本/CI 化登记 |
| G7-M3-13 | **G4-01（M1.8 测试库残留）** | `TeacherLearningApiContractTest` 真实库用户残留 5,112 行 + `nanoTime` 撞唯一键；非 M3 代码 | 纳入 M4/测试基建整改（清理/唯一后缀/CI 初始化）；G7 知悉 |
| G7-M3-14 | **测试回执** | 业务 558 / ai 319 / 前端 491 已由修复轮与 G4 r2 原始日志核对；E2E 修复轮 8/8、G4 r2 在 `32da501` 独立复跑 8/8 | G4 r2 正式回执落盘后附 G6/G7 |
| G7-M3-15 | **证据/文档回填** | NEW-MIN-02：`M3-e2e.md` 旧语义、修复轮 E2E 仅 `%TEMP%`/未标 commit、自证“未 git commit”、README “待 G1”、process G4 ✅ 依据旧 HEAD、前端注释旧语义 | G8 前统一回填；修复轮 E2E 报告入仓 |
| G7-M3-16 | **可观测性残余** | NEW-MIN-05：解释缓存/异步失败无指标，`fallback` 不再携带 LLM 降级信号 | 接受并排期补 Micrometer 指标 |

---

## 9. 是否可进入 G6 / G7

### 9.1 G6

- **条件可进入**：本审查未发现 blocking 代码/契约/测试缺陷；MAJ-01/02 的机制修复真实、有测试与真实 E2E 证据；红线全 PASS。
- **前置条件**：**G4 r2 在最终 HEAD `32da501` 的正式回执落盘**（业务五条命令+前端三命令全绿、无 skip、M3 E2E 8/8、8080/8081 未触碰、端口释放）。审查期间已观察：G4 r2 五条命令+前端复跑全绿（558/319/491，`%TEMP%\m3-g4r2\*`），E2E 于 22:36 在 `HEAD=32da501` 完成 **8/8 PASS**（`%TEMP%\m3-g4r2\e2e.md`）；正式回执尚未落盘，本审查不以观察替代。
- **NEW-MAJ-01/02 不阻断 G6**（前者为配置/产品有效性、后者为文档/门禁一致性；G6 为机械门禁），但必须进入 G7 决策；若团队把“真实环境解释可用”列为 M3 P0 出口标准，则 NEW-MAJ-01 应在 G6 前修复。
- 若 G4 r2 出现红项 → 本结论应转 BLOCK 并回退对应修改。

### 9.2 G7

- **不建议直接批准**。前置：§8 全部 ★ 项完成，尤其：
  1. **NEW-MAJ-01 修复或书面接受**（倾向修复：阈值 > 真实延迟，或仅以失败/超时开闸；修后需重跑 G4/E2E 回执）；
  2. **NEW-MAJ-02**：人类追认 D-M3-11、回填 Spec/Plan 的 D-M3-04/AC-M3-04；
  3. 首次无解释 UX、在途取消残余、候选池、质量口径、埋点可丢、M2 G7 补签、G4-01 处置、环境残余、P1 范围；
  4. G4 r2 正式回执 + 修复轮 E2E 证据入仓（NEW-MIN-02）。
- **无“必须先修”的 blocking 项**：若人类选择“接受 NEW-MAJ-01 的解释可用性风险”，M3 可带风险发布，但须在 G7 记录中明确“真实延迟下解释基本不可用、双端 CB 可能常态 OPEN”，并修正产品宣称（不推荐此选项）。

---

## 10. 审查方法与限制

- **只读**：未运行 `mvnw`/`npm`/`vitest`/E2E（避免与并行 G4 r2 争抢 `target/`、18080/18081 端口）；测试计数与 0 skip 来自修复轮与 G4 r2 原始构建日志只读读取；G4 r2 正式回执落盘前不作为通过依据（审查期间已观察其全绿，见 §1.1）。
- **不采信自述**：逐项回到源码/测试/配置/脚本/契约核对；对自证中“未 git commit”“300ms 级业务耗时”等表述与仓库/日志实际状态做了交叉核对并登记（NEW-MIN-02）。
- **NEW-MAJ-01 的推断依据**：修复轮真实延迟（业务日志 1977/2248/2047ms；ai-service 2036ms）均 > 1200ms；Resilience4j 2.2.0 状态机语义经 jar 字节码核对（HALF_OPEN 以 permitted=3 新建 metrics、minCalls=min(10,3)=3、慢调用率 100% ≥50% 回 OPEN）。属**配置与真实延迟的推断**，未在真实高流量下复现 CB 稳态——G4 r2 E2E 仅 3 次异步重排（CLOSED），无法覆盖；建议后续补“≥10 次真实延迟调用”的演练/压测证据。
- **未做**：前端浏览器 E2E、真实 DashScope 持续压测、多实例共享 Redis 集成验证、Redis 停机集成测试、生产规模数据量下的性能测试；均已在 §3/§8 登记。
- **环境注意**：8080/8081 为他人实例，本审查未触碰；G4 r2 使用 18080/18081。
- **本文件是本审查唯一仓库写入**（未 `git add/commit`）；审查开始时 `git status` 仅两类既有用户改动，与本审查无关。

---

_审查人：独立审查 Agent（M3 G5 Round 2）。报告路径：`docs/reviews/M3-review-r2.md`。基线：`32da501`。_
