# M3 推荐与运营可信 — 独立审查记录（G5）

> 审查人：**独立审查 Agent（M3 G5）**，未参与 M3 编码、未参与 M3 自证证据编写，独立上下文。
> 审查时间：2026-12-04 21:43–21:56（Asia/Shanghai）；基线 **HEAD `771973a`**（`docs: record m3 e2e and gate readiness`，M3 T3.0–T3.11）。
> 审查开始时工作区未提交改动仅既有用户文件（`M CampusLearn_AI_PRD.md`、`D docs/resume/CampusLearnAI-resume.md`），与 M3 代码无关；审查结束时新增本文件（唯一写入）。
> 输入：`docs/spec/M3-recommend.md` v0.1（G1 已批准）、`docs/plan/M3-tdd.md`、`docs/decisions.md` §3.4（D-M3-01~10）、`Implements.md` v1.5.1 §7/§9/§11.2/§11.9、`docs/openapi/v1.yaml` v1.5.1、`AGENTS.md`、`docs/evidence/self-M3-backend-recommend.md`、`self-M3-backend-quality.md`、`self-M3-frontend-recommend.md`、`self-M3-frontend-admin.md`、`M3-e2e.md`、`scripts/e2e-m3.ps1`、M1.7/M2 相关契约与历史审查。
> 方法：**只读静态审查**（源码/测试/迁移/配置/脚本/证据/契约逐行核对）+ `git diff/show/status` + grep/glob + 读取并行 G4 产出的 fresh `target/surefire-reports` + 读取 `%TEMP%\m3-e2e` 原始构建/E2E 日志与响应交叉验证。**未运行任何会写 `target/`、`dist/` 的构建/测试/E2E**（G4 正在并行，见 §7）；未 `git add/commit/checkout`；未修改任何代码/测试/配置/文档。
> **结论：APPROVE WITH FINDINGS（0 blocking / 2 new major / 6 minor / 5 nit）。** 可条件进入 G6（以 G4 在 `771973a` 上的正式回执为前提）；**G7 不建议在 §5 ★ 项完成前批准**（含重排预算决策、熔断有效性接受、M2 G7 补签等）。

---

## 0. 结论摘要

| 维度 | 结论 |
| --- | --- |
| 模块边界/事务 | **PASS**：`recommend` 只经 `user/api`、`course/api`、`learning/api` 读数据；无跨模块 Mapper/Entity；推荐读路径只读；事件写单表无事务；LLM 调用在事务外（推荐链路本身无事务）。**但新增模块无 ArchUnit 机械守门（MIN-04）** |
| N+1/索引/SQL | **PASS（证据强度有瑕）**：候选单条批量 SQL + `selectBatchIds`；画像/权益各一次查询；事件单条多值 `INSERT IGNORE`；质量列表 target=count+page 两条查询。EXPLAIN 证据为“强制计划”（MIN-03） |
| AI 降级可执行 | **PASS（语义）**：异常/超时/熔断/非法 JSON/ai-service 停机均 200 + 规则结果 + `fallback=true`，不 5xx；ai-service 独立 CB `dashscope-rerank` 存在且测试可开闸。**但真实链路“慢而成功”场景下解释恒不可用、业务 CB 不生效（MAJ-01/MAJ-02）** |
| 推荐口径 | **PASS**：冷启动公式/排除/稳定排序/行为相似/三种 reasonType/无候选空数组语义与 Spec/D-M3 一致；候选池 Top-N 召回局限已自证登记但未进 decisions/G7（残余） |
| 质量台/运营 | **PASS**：低置信分页/筛选、6 指标 + `note` 诚实口径、前端口径提示可见、OPERATOR/ADMIN、事件幂等 accepted/duplicated 语义与测试；FAQ 闭环真实（E2E-F 创建→兜底命中→删除；禁用不参与兜底由 M2 集成测试覆盖） |
| 契约/前端 | **PASS**：OpenAPI v1.5.1 路径与 Controller 双向一致（`OpenApiConsistencyTest` 仅覆盖方法+路径，字段为人工核对一致）；前端字段/未登录不请求/失败静默/路由菜单权限一致；无 mock-pay 入口改动 |
| 测试质量 | **PASS**：无 `@Disabled`/skip/H2/删测试；新增 public 方法有单测/契约/集成；业务 **542**、ai-service **316** 由 `%TEMP%` 构建日志与 fresh surefire 交叉核对（0 fail/error/skip）；前端 491 自证待 G4 复跑；E2E 8/8 原始日志真实。**E2E-C 断言偏弱、E2E-B 未验证 SIMILAR_COURSE（MIN-01/02）** |
| 红线 | **RED-01~07 全部 PASS**（§4） |
| 可进入 G6 | **条件可**：仅缺 G4 在最终 HEAD 的正式回执（审查期间 G4 已于 HEAD `771973a` 启动，见 §7） |
| 可进入 G7 | **不建议直接进入**：先完成 §5 ★ 项（重排预算决策、熔断有效性接受/修复、M2 G7 补签、质量指标近似口径书面接受等） |

---

## 1. 范围、基线与独立证据核对

### 1.1 审查范围

- 代码范围：`git diff 308282f..771973a -- ':!docs/**' ':!*.md'`（112 files / +15193 / −43）+ 全部新增文件（业务 `recommend` 模块、`ai/*` 适配层、ai-service `recommend`/`quality`、V12、前端推荐/管理页、`scripts/e2e-m3.ps1`）。
- 提交序列：`81b8653`（ai-service rerank）→ `86729c2`（recommend 模块）→ `33e9bff`（前端推荐）→ `ba1d782`（契约/证据）→ `ed0d946`/`f26111c`（质量台）→ `dbfeee7`（管理端页面）→ `d392100`/`60b141b`（契约/进度）→ `3f97924`（E2E 脚本）→ `771973a`（E2E 证据/门禁状态）。
- 代码范围外确认：`git diff --name-only` 无 `order/**`、无 `learning/**`、无 `pom.xml` 变更 → RED-04 不适用，RED-01/RED-03 无新依赖/无业务库连接变化。

### 1.2 关键证据的独立核对（不采信自述）

| 项 | 独立核对方式 | 结果 |
| --- | --- | --- |
| 业务 542 / 0 fail / 0 error / 0 skip | 读 `%TEMP%\m3-e2e\build-business-20261204-213934.log` 原始 Maven 汇总 | ✅ `Tests run: 542, Failures: 0, Errors: 0, Skipped: 0` + BUILD SUCCESS |
| ai-service 316 / 0 fail / 0 error / 0 skip | 同上 + 审查早期只读 G4 上一轮 fresh `ai-service/target/surefire-reports`（mtime 21:46，53 个报告文件） | ✅ 316 与日志一致、53 类报告合计 `skip=0`（G4 新一轮 `clean` 正在重建 target，见 §7） |
| 前端 491/63 文件 | 只读统计当前工作区 `frontend/src/**/*.spec.ts`：**63 个 spec 文件**、481 个 `it(` 块（其中 1 个 `it.each` 展开 10 例 → 约 490 例）；与自证 491 差 1，以 G4 复跑为准；未运行前端测试 | ⚠️ 文件数一致、用例数量级一致，最终以 G4 复跑回执为准 |
| E2E 8/8 PASS | 读 `%TEMP%\m3-e2e\e2e-20261204-213934.log` 原始逐用例结果与构建汇总 | ✅ 8/8 PASS、业务/ai 构建均为 0 skip；traceId 与 `M3-e2e.md` 一致 |
| E2E 真实性 | 读 `%TEMP%\m3-e2e\` 原始 stdout/stderr、历史调试报告、报告中的日志摘录（business/ai-service） | ✅ 非手写伪造；但原始产物在 `%TEMP%`（非仓库、易失），且 E2E 运行于代码等价的 `60b141b`（NIT-02） |
| G4 正式回执 | 审查期间观察：G4 已于 `HEAD=771973a` 并行运行；其 M3 E2E 于 21:53 完成——**8/8 PASS、业务构建 542/0/0/0、ai-service 构建 316/0/0/0、8080 未触碰、18080/18081 已释放**（原始日志 `%TEMP%\m3-e2e\e2e-20261204-215014.log`，报告 `%TEMP%\m3-g4\e2e-m3-g4.md`）；但 `docs/evidence/M3-g4-verification*.md` **尚未落盘**（前五条命令/前端复跑是否齐备以其正式回执为准） | ⏳ 待 G4 正式回执落盘；已观察部分全绿，本审查不作为通过依据 |

### 1.3 环境事实

- 审查时 8080/8081 均监听（用户 IntelliJ 实例，未触碰）；G4 E2E 使用 18080/18081（脚本 `-AiPort 18081 -BizPort 18080`）；M3 E2E 证据记录 8080/8081 全程未触碰（`M3-e2e.md` §2/§7）。
- 中间件 MySQL 3306 / Redis 6379 / PG 5432 均在线；集成测试使用本机真实中间件（D-01/D-04 已批准环境偏差），无 H2。

---

## 2. 问题清单

### 2.1 Major（2，未阻断 G6，但必须 G7 决策/接受）

| 编号 | 级别 | 文件 : 行 | 问题与证据 | 建议 |
| --- | --- | --- | --- | --- |
| **MAJ-01** | major（功能有效性/体验） | `campuslearn-core/.../recommend/service/RecommendReranker.java:88-93,118`；`ai/config/RecommendRerankProperties.java:22-40`；`docs/evidence/M3-e2e.md:229-238,458-459` | **真实链路 LLM 重排解释基本不可用**：E2E-C 业务客户端 612ms 内按 600ms 预算降级（`fallback=true/explainAvailable=false`），同 traceId ai-service 日志显示真实 DashScope 重排 **1485ms** 才完成（`M3-e2e.md:464`）；对比 ai-service 停机时推荐仅 28ms（`M3-e2e.md:400`）。即：**每个推荐请求固定多付≈600ms 等待、每次仍发出一次真实模型调用，但解释永远丢弃**。按 REC-03/D-M3-04 语义“不阻塞主响应 + 失败只丢解释 + items 非空”**合规、不 blocking**；但“LLM Top-5 重排 + 解释”在真实环境事实上零命中，属产品决策缺口 | G7 明确三选一：① 书面接受“解释为 best-effort、真实环境基本降级”；② 上调预算（如 2s，需 D-M3-04 变更 + 重新评估推荐 P95 与 ai-service 负载）；③ 解释改异步/缓存/默认关开关（`AI_RECOMMEND_ENABLED=false` 已在配置中支持）；并把决策写入 `docs/decisions.md` |
| **MAJ-02** | major（韧性有效性/资源放大） | `campuslearn-core/.../recommend/service/RecommendReranker.java:106-135`（尤其 108-115、118、133）；`ai/config/RecommendRerankConfig.java:43-55`；`ai-service/src/main/resources/application.yml:118-139`；`M3-e2e.md:470-473` | **“独立熔断”对“慢但成功”不生效，且超时取消不中断在途调用**：①`CompletableFuture.get(remaining)` 超时后 `future.cancel(true)`——JDK `CompletableFuture#cancel` 的 `mayInterruptIfRunning` 对本实现**无作用**（不中断在途任务），E2E 原始日志证实：业务请求 21:41:51.055 已返回 200，21:41:51.961 后台仍读到 ai-service 响应（`costMs=1493`）；②业务手动 CB 仅配 failureRate/窗口/open，**未配 slow-call 阈值**（`RecommendRerankConfig.java:43-55`），而“慢而成功”的调用在 CB 内记录为 success → **failureRate 永不达标，CB 永不开闸**；ai-service 侧 `dashscope-rerank` 继承 default 的慢调用阈值 **15s**（`ai-service/.../application.yml:118-131,137-139`），1.5s 的真实慢调用同样不计慢调用。结果：每次推荐固定等 600ms + 真实模型调用（token/线程/连接成本），且无自愈/退避；实际观测到的故障形态（1.5s 级“慢而成功”）不会被任何熔断器计数（业务 CB 只在异常/超过 25s read timeout 时累计失败；ai-service CB 的慢调用阈值是 15s），即重排的“慢”没有被保护 | ① 业务 CB 增加 `slowCallDurationThreshold(≈600ms)` + `slowCallRateThreshold(50)`，使“超预算成功”计入慢调用触发 open；或在超时分支记录 CB failure；② ai-service `dashscope-rerank` 单独配置慢调用阈值（如 600ms–2s）使慢调用可开闸；③ 给重排客户端独立较短 read timeout（当前全局 25s）+ 可关开关；④ 给 `GET /recommendations` 增加限流（当前不在契约 §1.7 限流表，见 MIN-06，与“每请求一次 AI 调用”叠加放大风险）；⑤ 若短期不修，G7 书面接受 |
| （关联） | — | `scripts/e2e-m3.ps1:1082-1085,1097`；`M3-e2e.md:232,458` | **E2E-C 断言不能守护预算语义**：pass 条件为客户端耗时 `<5000ms`，`within_budget_margin` 实际也是 `<5000`（命名误导）；600ms 预算被改成 3s 也能 PASS（单测 `RecommendApiContractTest.java:280-301` 有 `<1500ms` 断言，E2E 层缺失） | 见 MIN-01 |

### 2.2 Minor（6）

| 编号 | 级别 | 文件 : 行 | 问题 | 建议 |
| --- | --- | --- | --- | --- |
| **MIN-01** | minor（测试强度） | `scripts/e2e-m3.ps1:1082-1085,1097`；`M3-e2e.md:232,458`；对比 `campuslearn-core/src/test/java/com/campuslearn/recommend/RecommendApiContractTest.java:280-301` | E2E-C 只用 `<5000ms` 断言“预算内返回”，未断言 `≤600ms+网络余量`（单测为 `<1500ms`）；且未断言 `fallback=true ⇒ explainAvailable=false/explainText=null` 的一致性组合。预算回归（例如 600ms 被忽略、实际 3s）不会被 E2E 发现 | 断言改为 `<1500ms`（或预算+余量），并断言 `fallback/explainAvailable/explainText` 组合；`within_budget_margin` 改名/改阈值与实际预算一致 |
| **MIN-02** | minor（验收覆盖） | `scripts/e2e-m3.ps1:998-1055`；`M3-e2e.md:155-215`；对比 `campuslearn-core/src/test/java/com/campuslearn/recommend/RecommendApiContractTest.java:180-196` | E2E-B 名为“行为/学习场景”，但真实响应 **5 条全为 RULE_HOT**（无 SIMILAR_COURSE），pass 条件只要求 `reasonType ∈ {RULE_TAG,RULE_HOT,SIMILAR_COURSE}`，**未验证 AC-M3-02 的“行为相似”端到端**（teacher 画像/最近课程标签与候选无可解释交集）。行为相似目前仅由契约测试（直接 SQL 注入画像）覆盖 | E2E 准备有 tagWeights/recentCourse 的画像（如通过学习进度上报触发 M1.7 聚合）并断言至少 1 条 `SIMILAR_COURSE`；或在证据/用例名明确“LEARNING 场景规则兜底”，避免夸大验收面 |
| **MIN-03** | minor（证据强度/性能残余） | `campuslearn-core/src/test/java/com/campuslearn/recommend/RecommendCandidateExplainTest.java:53-81`；`ai-service/src/test/java/com/campuslearn/ai/quality/QualityExplainTest.java:44-89`（`SET LOCAL enable_seqscan = off` 在第 47/77 行）；证据 `self-M3-backend-recommend.md:121-143`、`self-M3-backend-quality.md:106-152` | EXPLAIN 证据均为**强制计划**：推荐用 `FORCE INDEX`；质量用 `enable_seqscan=off`；推荐的“自然计划”用例只断言 `isNotBlank()`（`RecommendCandidateExplainTest.java:69-81`），没有断言命中索引/无 filesort。因此“命中索引、无 filesort/Seq Scan”不能证明优化器自然选择；质量列表在“过滤 + 深翻页”下的真实计划可能退化为 PK 反向扫描 + 大量 filter（P0 数据量小可接受） | 推荐自然计划增加索引/无 filesort 断言（或把 `force` 用例降为诊断输出）；质量 EXPLAIN 改为不关 seqscan 的自然计划或注明“强制计划仅证明索引可用”；登记低置信表数据量增长后的深翻页/过滤性能残余（G7） |
| **MIN-04** | minor（架构守门/证据表述） | `campuslearn-core/src/test/java/com/campuslearn/architecture/ArchitectureTest.java:16-93`；`.../architecture/ModuleStructureTest.java:14-26`；`docs/evidence/self-M3-backend-recommend.md:117-119`；`self-M3-backend-quality.md:217-221`；实际 `campuslearn-core/src/test/java/com/campuslearn/config/ApplicationContextTest.java:19-47` | **新增 `recommend` 模块没有机械边界守门**：ArchitectureTest 现有 11 条规则中没有 “recommend 不得依赖其它模块 Mapper/Entity”的规则，`mappersMayOnlyBeAccessedBySameModuleServices` 也不按模块归属校验；`ModuleStructureTest` 的模块清单仍只有 user/course/order/common/config。此外自证证据称“ArchitectureTest 证明 recommend 只经 api 访问”“ApplicationContextTest 验证 `aiServiceRecommend`/`aiServiceChat` 两个 CB Bean 装配”，**两处均与实际测试不符**（ApplicationContextTest 无任何 CB 断言；CB 装配实际由 `RecommendRerankConfigTest.java:52-67` 直接持 config 调用验证）。当前代码 import 层面本审查已逐项核对合规，但无回归防线 | G6/G8 前补 ArchUnit 规则（recommend 只允许依赖 `..api..`、common/config/ai client，禁止 `..mapper..`/`..entity..`）并把 recommend/learning 纳入 `ModuleStructureTest`；修正自证证据表述（G8） |
| **MIN-05** | minor（权益边界/降级语义） | `campuslearn-core/.../recommend/service/RecommendServiceImpl.java:89-96,142-152`；`learning/service/LearningAccessServiceImpl.java:34-56`；`recommend/config/RecommendProperties.java:39-44` | 已开通课程排除存在两个缺口：①`LearningAccessApi.accessibleCourseIds(userId, 200)` 只取最近 200 门（硬上限），学习课程 >200 的用户可能被推荐**已购课程**（AC-M3-01 “不含已开通/已购”边界）；②权益查询异常时 `safeAccessibleCourseIds` 静默按“无已开通”处理（宁可多推荐不 5xx），同样可能推荐已购课程 | 登记 G7 接受或后续优化（反连接/分页排除/失败时保守返回空推荐）；至少在契约/证据中写明该降级语义，避免被误读为绝对排除 |
| **MIN-06** | minor（容量/滥用面） | `Implements.md:142-153`（限流表）；`campuslearn-core/.../common/ratelimit/RateLimitService.java:36-66`；`recommend/controller/RecommendController.java`、`RecommendEventController.java` | M3 新接口未纳入限流体系：`GET /api/v1/recommendations` 每请求触发一次内部 AI 重排（叠加 MAJ-02 的 600ms 固定等待），`POST /events` 单批 100、可无上限增长 `recommend_events`。契约 §1.7 未要求推荐接口限流，**不构成契约违反**，但存在“已登录用户放大 AI 调用/埋点表膨胀”的容量风险 | 后续在契约 §1.7 登记并实现推荐读/埋点限流（如 30 次/分钟/用户）；当前登记 G7 残余 |

### 2.3 Nit（5）

| 编号 | 文件 : 行 | 问题与建议 |
| --- | --- | --- |
| **NIT-01** | `campuslearn-core/.../recommend/config/RecommendProperties.java:44-50`；`recommend/controller/RecommendController.java:37`；`application.yml` `app.recommend.default-limit` | `default-limit` 配置项未被读取（Controller 硬编码 `defaultValue="5"`，`clampLimit` 用请求值），属死配置；建议改为从 `RecommendProperties.defaultLimit()` 取值或删除配置项，避免“改了配置不生效”的运维误解 |
| **NIT-02** | `M3-e2e.md:32`；`M3-e2e.md:20`；`README.md:89-91,98,100-101` | 文档/证据漂移：①E2E 证据自述 `HEAD=60b141b`（与 `771973a` 代码等价，仅后续 docs/script 提交），严格说非最终 HEAD 回执（G4 需在 `771973a` 出正式回执）；②原始响应/日志在 `%TEMP%`，非仓库、易丢；③README 仍写“后端 58 类/322 tests、前端 52 文件/347 用例、M2 待 G1、契约 v1.3.1、M3 待 G1”——G8 前统一回填 |
| **NIT-03** | `Implements.md:833,1163,1183`；`campuslearn-core/.../ai/config/InternalAiProperties.java:12-15,23` | 契约 §11 通用约定与 §11.9 仍写“业务→ai-service read 5s”，而业务实际 read timeout 默认 **25s**（M2 遗留、M3 质量台沿袭，自证 `self-M3-backend-quality.md:277` 已登记未收敛）；G8 回填或写明“质量台沿袭全局 25s” |
| **NIT-04** | `frontend/src/views/admin/ai/AdminAiQualityView.vue:61,233-244`；`frontend/src/views/admin/ai/adminAiHelpers.ts:33-38`；`adminAi.ts:96-109`；`M3-e2e.md:591`（R-3“前端展示 note”） | 质量台前端用**固定口径文案**展示，未渲染后端 `note` 字段；前端口径提示可见（满足 Spec §8），但后端 `note` 变更不会同步到页面；且 E2E 证据 R-3 写“前端展示 note”与实际不符。建议页面同时展示 `note`（或回填证据表述），G8 维护口径文案一致性 |
| **NIT-05** | `scripts/e2e-m3.ps1:1315-1400`；`M3-e2e.md:334-361`；对比 `ai-service/src/test/java/com/campuslearn/ai/chat/FaqManagementFallbackIntegrationTest.java:55-57` | AC-M3-07 的“禁用后不返回”在 **E2E 未验证**（E2E-F 只验证创建→兜底命中→列表→删除；删除后仅验证列表消失），由 M2 ai-service 集成测试覆盖禁用不参与兜底；建议 E2E 补一条“PUT enabled=false → chat 不再返回该 FAQ”低成本断言，或 G7 知悉 |

---

## 3. 重点项逐项结论（1~9）

### 3.1 模块边界 / 事务 / 红线

- **只读边界 PASS**：`RecommendServiceImpl` 依赖列表仅 `LearningAccessApi`/`LearningProfileApi`/`UserProfileApi`/`CourseRecommendApi`/`RecommendReranker`（`RecommendServiceImpl.java:8-21,57-79`），无其它模块 Mapper/Entity；`recommend` 包内 grep 无 `course.mapper/entity`、`learning.mapper/entity`、`user.mapper/entity`、`order.*` 依赖（§1 方法）。跨模块 `UserProfileApi`/`CourseRecommendApi` 的实现在各自模块内（`UserProfileServiceImpl.java`、`CourseRecommendServiceImpl.java`），符合 AGENTS §3.1；`CourseRecommendApi.courseSnapshots` 为行为相似新增的批量只读方法，已登记。
- **推荐读路径只读 PASS**：`recommend()` 全程只读（`RecommendServiceImpl.java:81-122`）；唯一写路径是 `POST /recommendations/events` → 仅 `recommend_events` 单表（`RecommendEventServiceImpl.java:64-76`、`RecommendEventMapper.java:24-41`）。
- **学习写链路不调用推荐/AI PASS**：`git diff` 无 `learning/**` 变更；learning 包 grep 无推荐/InternalAiClient 引用（仅注释提到 AI 上限）。
- **事务边界 PASS**：M3 新增代码中仅 ai-service 质量查询有 `@Transactional(readOnly=true)`（`QualityQueryService.java:67,110`）；业务推荐读/事件写无事务；LLM 重排在任何事务之外（推荐链路本身无事务，`RecommendServiceImpl.java:102` → `RecommendReranker.java:108-118`）。事件写单条多值 `INSERT IGNORE` 无事务（`RecommendEventServiceImpl.java:64-70`）。
- **红线**：§4 全部 PASS。

**结论：边界/事务干净，唯一缺口是新增模块缺少 ArchUnit 机械规则（MIN-04），以及已开通排除的权益上限/降级（MIN-05）。**

### 3.2 N+1 / 索引 / SQL

- **候选查询 PASS**：`CourseRecommendApi.onShelfCandidates` 单条 SQL（`status='ON_SHELF' AND id NOT IN (...) ORDER BY student_count DESC, id DESC LIMIT n`），硬上限 100、`LIMIT` 随 limit*3 收敛（`CourseRecommendServiceImpl.java:43-65`、`CourseRecommendApi.java:57-60`）；无循环 selectById。
- **画像最近课程批量 PASS**：`courseSnapshots` 用 `selectBatchIds` 一次取回（`CourseRecommendServiceImpl.java:68-84`），`RecommendServiceImpl.java:241-268` 一次批量 + 缺失课程跳过。
- **权益排除 PASS（有上限）**：`LearningAccessServiceImpl.java:34-56` 单条带 `LIMIT` 查询，最多 200（MIN-05）。
- **事件批量/幂等 PASS**：一条多值 `INSERT IGNORE`（≤100 行），唯一索引 `uk_recommend_events_event_id`（V12:25）+ 并发/批内重复只落 1 行；无先查后写、无 N 次查询（`RecommendEventMapper.java:24-41`、`RecommendEventServiceImpl.java:64-70`；测试 `RecommendEventConcurrencyTest.java:66-141` 真实 MySQL）。
- **质量台查询 PASS**：count + page 两条 query，过滤条件固定片段 + PreparedStatement 绑定；`LIMIT/OFFSET` 有 1–100/≤10000 守门（`LowConfidenceQualityRepository.java:57-108`、`QualityQueryService.java:67-103`）。**EXPLAIN 证据为强制计划（MIN-03）**：推荐 `FORCE INDEX`（`RecommendCandidateExplainTest.java:53-67`）、质量 `enable_seqscan=off`（`QualityExplainTest.java:47,77`）；推荐自然计划用例只断言非空（`RecommendCandidateExplainTest.java:69-81`）。证据显示的计划本身合理（推荐反向索引扫描无 filesort；质量 PK 反向扫描无额外 Sort），但**不能证明自然选择**。
- **事件唯一索引、质量分页/统计索引结构断言**：V12 表/索引断言存在（`RecommendCandidateExplainTest.java:33-51`）；质量复用 M2 V1 的 `idx_low_confidence_queries_created_at`（`self-M3-backend-quality.md:106-152`），未新增表/索引。

### 3.3 AI 降级可执行

- **降级链路 PASS（语义）**：业务总预算 600ms（`RecommendRerankProperties.java:22-40`、`RecommendReranker.java:88-93,118`），独立 CB `aiServiceRecommend`（`RecommendRerankConfig.java:36-56`，与答疑 `aiServiceChat` 独立），失败/超时/熔断/非法 JSON/ai-service 停机 → 规则结果 + `fallback=true/explainAvailable=false/explainText=null`，有候选时 items 非空，不 5xx（`RecommendReranker.java:117-155`、`RecommendServiceImpl.java:104-111`；契约测试 `RecommendApiContractTest.java:261-301`；E2E-G `M3-e2e.md:363-413`）。
- **ai-service 独立 CB PASS**：`dashscope-rerank` 独立实例（`ai-service/.../application.yml:137-139`、`RecommendResilience.java:29-45`），模型异常/非法/空输出返回 200 兜底（`RecommendRerankService.java:62-94`；契约测试 `RecommendRerankApiContractTest.java:95-150`，含熔断 OPEN 不调模型）；prompt 只允许重排候选/禁止编造/只输出 JSON（`RecommendPromptBuilder.java:33-41`），解析校验非空/只含候选/无重复/截断 Top-5（`RecommendRerankParser.java:47-92`）。
- **真实链路风险（MAJ-01/MAJ-02）**：600ms 预算低于真实 qwen-plus 重排耗时（E2E 实测 1485ms），解释基本不可用；且 `CompletableFuture.cancel` 不中断在途调用、业务 CB 未配慢调用阈值 → “慢而成功”不触发熔断，每次推荐固定等 600ms + 真实调用。**结论：REC-03 合规（不阻塞/不空推荐/不 5xx），但“LLM 重排解释”在真实环境事实不可用，必须 G7 决策/接受，并建议修 CB 慢调用语义。**

### 3.4 推荐口径

- **冷启动公式 PASS**：`score = 0.55*tag + 0.25*major + 0.20*hot`，`tag` 交并比、`major` 等值（大小写/trim 归一）、`hot` 同批候选 min-max（全相同=0）（`RecommendScorer.java:61-87`）。
- **排除 PASS**：下架（候选 SQL `status='ON_SHELF'`）、已开通（`LearningAccessApi`）、当前课程（详情场景加入排除集）（`RecommendServiceImpl.java:89-96`）；失败降级语义见 MIN-05。
- **稳定排序 PASS**：score/similarity desc → studentCount desc → courseId asc（`RecommendScorer.java:218-230`），行为补位保留冷启动理由（`RecommendServiceImpl.java:194-238`）。
- **行为相似 PASS**：`0.5*tagOverlap + 0.3*categoryMatch + 0.2*tagWeightNorm`，画像只读、排除已学/已购/当前、冷启动补位（`RecommendScorer.java:97-146`、`RecommendServiceImpl.java:200-268`）；触发条件为 `scene=LEARNING` 或画像非空，与 Spec §3.3 一致。
- **reasonType 枚举 PASS**：实现只使用 `RULE_TAG/RULE_HOT/SIMILAR_COURSE`（`ReasonType.java`、`RecommendScorer.java:81,141`），`ITEM_CF/LLM_EXPLAIN` 保留不启用；LLM 解释只经 `explainText`（契约 §7 实现状态说明、`RecommendServiceImpl.java:104-111`）。
- **无候选语义 PASS**：`items=[] + fallback=true + explainAvailable=false`，HTTP 200 不 5xx（`RecommendServiceImpl.java:108-110`；`RecommendNoCandidateContractTest.java:56-69`，Mock 候选 API 隔离）。
- **残余**：候选池固定为“学习人数 Top `limit×3`（≤100）”，标签/相似课程若不在热门池内永不进入召回；行为相似同样受热门池限制（`self-M3-backend-recommend.md:173` 已登记，但未进 `decisions.md`/G7 清单）。属 P0 可接受召回局限，需 G7 接受（§5）。

### 3.5 质量台 / 运营

- **指标口径诚实 PASS**：6 指标 + `note`，`chatTotal/dashscopeFailureCount` 自启动累计、`fallbackCount` 仅 `low_confidence_queries` 区间计数、`noCitationCount` 恒 0、`circuitOpenCount` 当前 OPEN 采样、`p95LatencyMs` 直方图近似、`granularity` 不分桶（`QualityQueryService.java:110-126,200-210`；`Implements.md:763-774`；E2E 实测 `chatTotal=2/fallbackCount=7` 且 note 回传 `M3-e2e.md:320-328`）。`chatTotal` 在参数校验前打点（含校验失败），`dashscopeFailure` 只在模型失败 `catch` 打点（`AiChatMetrics.java:88-96`、`ChatService.java:114,120,211`）——与契约一致。
- **前端口径提示 PASS**：质量台固定 `el-alert` + 每卡 `el-tooltip`（`AdminAiQualityView.vue:233-281`），文案含“近似/自启动/0 值原因/非严格分位”（`adminAiHelpers.ts:33-38`）。后端 `note` 未直接渲染（NIT-04，不违反 Spec §8“必须展示口径 tooltip”）。
- **「加入 FAQ」闭环真实 PASS**：E2E-F 真实链路——admin `POST /admin/ai/faq` 201（faqId=5）→ 新无关问题 chat 200 + `fallbackType=FAQ` + 命中该 FAQ → admin 列表可见 → DELETE 200 → 列表消失（`M3-e2e.md:334-361,525-537`）；低置信→质量台→加入 FAQ 的“运营组合动作”由前端质量台实现（`AdminAiQualityView.vue:144-180`、`adminAi.ts:238-254`）。FAQ 兜底不做问题相似度匹配（M2 语义，`M3-e2e.md:531` 已注明）；“禁用后不返回”由 M2 ai-service 集成测试覆盖（`FaqManagementFallbackIntegrationTest.java:55-57`），E2E 未覆盖（NIT-05）。
- **权限 PASS**：`AiQualityAdminController.java:24` 类级 `@PreAuthorize('OPERATOR','ADMIN')`；E2E-H STUDENT 403/2002、匿名 401/2001（`M3-e2e.md:415-430`）；契约测试覆盖 OPERATOR 正例 + TEACHER 403（`AiQualityAdminApiContractTest.java:80-93`）。
- **事件幂等语义 PASS**：`accepted=实际插入数`、`duplicated=提交数-accepted`（批内重复 + 已存在），并发同 eventId 只落 1 行；E2E-D 首次 1/1、重发 0/2、MySQL 1 行（`M3-e2e.md:240-265,475-492`；`RecommendEventConcurrencyTest.java:66-141`）；`clientTs` 超 ±5min 仍记录（`RecommendApiContractTest.java:382-400`）。写失败 `ack=true, accepted=0, duplicated=0`（P0 允许丢，D-M3-05；`RecommendEventServiceImpl.java:71-76`）。

### 3.6 契约 / 前端

- **OpenAPI v1.5.1 路径一致 PASS**：新增 4 条公网路径（推荐 2 + 质量台 2）与 Controller 映射双向一致（`OpenApiConsistencyTest.java:37-78`；`docs/openapi/v1.yaml:996,1043,1081,1120`，版本 `:4`）；内部 `/internal/v1/recommend/rerank`、`/internal/v1/quality/**` 按契约不进入 OpenAPI。
- **字段一致（人工核对）PASS**：`RecommendItemVO`/`RecommendResponseVO`/`RecommendEventAckVO` 与 §7.1/§7.2 一致；`LowConfidenceQueryVO`/`QualityMetricsVO` 与 §9.1/§9.2、内部 `records[]`/指标字段同名同义，`note` 只加不删；事件/场景枚举、分页字段一致（§3.5/§3.6 代码行）。`OpenApiConsistencyTest` 只校验方法+路径，**不校验字段**（这是测试能力边界，非缺陷，需人工核对——本审查已核对）。
- **Implements 实现状态回填 PASS**：§7 实现状态/口径、§7.1/§7.2 补充、§11.2 请求/响应/降级、§9.1/§9.2/§11.9 实现状态与诚实口径、§12.2 指标命名、§16 用例、§18 CHANGELOG v1.5/v1.5.1 均已回填（`Implements.md:612-667,741-774,848-860,1134-1183,1295-1310,1403-1404`）。
- **前端 PASS**：`RecommendSection.vue` 未登录不请求/不渲染（:102-117），失败/空结果静默隐藏（:130-137），曝光渲染后上报 + 点击 CLICK（:140-165），详情场景前端二次剔除当前课程（:82-100）；字段/枚举与 API 一致（`api/recommend.ts:20-102`）。管理端页面字段/筛选/口径/加入 FAQ/FAQ CRUD 与 API 一致（`api/adminAi.ts:34-177`、`AdminAiQualityView.vue`、`AdminAiFaqView.vue`）；路由 `AI_ADMIN_ROLES=['OPERATOR','ADMIN']`（`router/routes.ts:144-158`）、菜单“AI 运营”折叠组仅 OPERATOR/ADMIN（`layouts/menu.ts`）；生产构建未引入 mock-pay（本段未改订单/模拟支付入口，diff 无相关文件）。

### 3.7 测试质量

- **无跳过/无删测试/无 H2 PASS**：全仓 grep `@Disabled/@Ignore/assumeTrue/-DskipTests` 无命中（除注释/文案）；`git diff --diff-filter=D` 无删除文件；集成测试真实 MySQL/PG/Redis，ai-service 测试 profile 明确禁止 H2（`ai-service/.../application-test.yml:2`）。
- **新增 public 方法有测试 PASS**：`RecommendScorer.coldStart/behavior`（14 例单测）、`RecommendService.recommend`（契约 12+ 例）、`RecommendEventService.record`（5 例 + 并发集成）、`RecommendReranker.rerank`（11 例）、`CourseRecommendApi`/`UserProfileApi`（契约/EXPLAIN 集成）、`AiQualityAdminService`（7+9 例）、`InternalAiClient` 新方法（4+2 例）、ai-service 新类（40 例含契约/EXPLAIN）。
- **事务/并发/SQL/AI 降级集成 PASS**：事件并发唯一索引真实 MySQL（`RecommendEventConcurrencyTest`）；SQL EXPLAIN 真实 MySQL/PG（`RecommendCandidateExplainTest`/`QualityExplainTest`）；AI 降级 Fake ChatModel + 超时/异常/熔断 + E2E 停机（§3.3）。**无 `this.xxx()` 自调用事务**（新增代码无事务）。
- **计数可信**：业务 542 / ai-service 316 / 前端 491（§1.2 独立核对；G4 并行复核中）。
- **E2E 8/8 真实**：原始日志/traceId/响应交叉一致（§1.2）；证据中的环境偏差（18080/18081、HEAD 60b141b、8080/8081 未触碰）如实登记。
- **不足**：E2E-C 断言弱（MIN-01）、E2E-B 未验行为相似（MIN-02）、EXPLAIN 强制计划（MIN-03）、自证证据两处表述失实（MIN-04）。

### 3.8 红线 / RED-01~07

见 §4。**全部 PASS**。

### 3.9 残余 / G7 接受清单

见 §5（含候选池召回、重排预算、权益上限、埋点可丢、质量指标近似、M2 G7 未签、端口/数据残留、文档回填等）。

---

## 4. 红线核查（RED-01~07，M3 diff）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata/MQ/ES | **PASS** | `git diff 308282f..771973a -- '*.xml'` 为空（无 pom 变更）；无新增治理/消息组件；推荐为本地 Service 调用 + 既有内部签名 HTTP |
| RED-02 业务 MySQL 与 pgvector PG 不混用 | **PASS** | 业务仅 MySQL（`campuslearn-core/pom.xml:49-59`）；ai-service 仅 PostgreSQL（`ai-service/pom.xml:122-133`）且 M3 未改数据源；质量数据仍存 ai-service PG |
| RED-03 ai-service 不连业务 MySQL | **PASS** | `ai-service/src/main/resources/application.yml:12-24` 仅 `PG_URL`；ai-service 无 mysql 驱动；重排请求由业务传入候选（`RecommendRerankService.java`），质量查询只读自身 PG（`LowConfidenceQualityRepository.java`） |
| RED-04 不改 order 唯一索引/下单幂等 | **PASS** | diff 无 `order/**` 文件；V12 只建 `recommend_events`；未触碰 `active_flag`/幂等逻辑 |
| RED-05 不删/跳过测试 | **PASS** | 无删除测试文件；grep 无 `@Disabled/assumeTrue`；E2E 构建命令无 `-DskipTests`；原始构建日志 542/316 均 `Skipped: 0`；无 H2 |
| RED-06 不硬编码密钥/Token/密码 | **PASS** | 新增代码/配置无硬编码密钥；`app.ai.recommend.*`/`app.recommend.*` 全部 `${ENV:}` 占位；内部签名沿用既有环境变量；grep `sk-*` 无命中 |
| RED-07 不在 synchronized 内远程调用 | **PASS** | 新增代码 grep `synchronized` 仅注释；重排用虚拟线程执行器 + `CompletableFuture`（`RecommendRerankConfig.java:68-72`、`RecommendReranker.java:106-115`）；业务/ai-service 均虚拟线程（`application.yml` `spring.threads.virtual.enabled=true`）；质量查询为短只读 JDBC |

---

## 5. G7 人类接受清单（M3，含必须前置项）

> 带 ★ 的为 **G7 前置必办**（决策/接受/修复三者之一并留证）；其余为书面接受项。

| 编号 | 事项 | 影响/说明 | 处置 |
| --- | --- | --- | --- |
| ★ **G7-M3-01** | **重排预算/解释可用性决策**（MAJ-01） | 真实 DashScope 重排 1485ms > 600ms 业务预算，真实链路解释恒不可用，每次推荐固定 ≈600ms + 一次模型调用；REC-03 语义合规但不构成“解释可用” | 人类决策：接受 best-effort / 调预算（需改 D-M3-04 并经 G1 变更）/ 改异步/默认关开关；写入 `decisions.md` 与 G7 记录 |
| ★ **G7-M3-02** | **熔断有效性接受或修复**（MAJ-02） | “慢而成功”不触发业务 CB（无 slow-call 配置）、超时 `cancel` 不中断在途调用（E2E 日志证实请求返回后仍读到 1485ms 响应）；无自愈/退避，模型慢时每次都白付预算与调用 | 优先修复（业务 CB 慢调用阈值/超时记失败；ai-service `dashscope-rerank` 慢调用阈值；重排独立 read timeout；推荐接口限流）；不修则书面接受并登记风险 |
| ★ **G7-M3-03** | **候选池召回局限**（冷启动/行为相似均为热门 Top `limit×3`） | 兴趣/相似课程不在热门池则永不召回，推荐多样性/标签命中效果受限；自证已登记，但未进 decisions | 书面接受（P0，AGENTS §6.3 不引入 CF/embedding）；排期 T3.14 离线评估 |
| ★ **G7-M3-04** | **质量指标近似口径书面接受** | `chatTotal`/`dashscopeFailureCount` 自启动累计、`fallbackCount` 仅低置信落库区间计数、`noCitationCount` 恒 0、`circuitOpenCount` 采样、`p95` 直方图近似、`granularity` 不分桶；重启清零 | 接受并在发布说明中保留口径（TOC/`note`）；不宣称精确 BI |
| ★ **G7-M3-05** | **埋点 P0 可丢接受** | 写失败只日志（`ack=true, accepted=0, duplicated=0`，客户端/运营无法区分“全重复”与“写失败”）；前端网络失败静默丢弃；事件表无上限且未纳入限流 | 接受 D-M3-05 口径；建议后续加指标/限流/定期归档 |
| ★ **G7-M3-06** | **M2 G7 仍未签** | M2 G7 人类审批待签署（`docs/evidence/M2-g7-checklist.md` 勾选项均未签署）；M3 与 M2 发布顺序 | 先完成 M2 G7 或与 M3 G7 合并签署并留证 |
| G7-M3-07 | **已开通排除上限/降级**（MIN-05） | 学习课程 >200 或权益查询异常时可能推荐已购课程（AC-M3-01 边界） | 接受或后续优化（反连接/分页/失败保守） |
| G7-M3-08 | **FAQ 运营语义** | 低置信→FAQ 为运营组合动作，不做问题相似匹配；E2E 未验证“禁用后不返回”（M2 集成测试已覆盖） | 接受；可选补 E2E 断言 |
| G7-M3-09 | **P1/范围外显式登记** | 教师答疑/审核状态机（D-M3-08 P1）、NDCG/CTR 离线评估（T3.14）、DETAIL_VIEW 未上报、`marked` 人工标记 P1、推荐解释流式/AB 等 | 接受为 P1，不阻塞 M3 出口 |
| G7-M3-10 | **环境/数据残留** | 8080/8081 被用户 IntelliJ 占用（M3 E2E 用 18080/18081，脚本默认 AiPort=8081 需显式传参）、冷启动测试用户 FROZEN 残留、ai-service PG 低置信数据只增（17+ 条）、`%TEMP%` 原始证据不持久 | 书面接受；清理脚本/后续 CI 化登记 |
| G7-M3-11 | **测试回执** | 业务 542/ai 316 已由原始构建日志核对；前端 491 与最终 G4 回执以 G4 为准；E2E 证据跑于代码等价 HEAD 且原始产物在 `%TEMP%` | G4 在 `771973a` 出正式回执；G6/G7 附件 |
| G7-M3-12 | **文档回填（G8 前）** | README 计数/版本漂移、`Implements §11` read 5s vs 25s、自证证据两处失实表述（ArchUnit/ApplicationContextTest）、E2E R-3“前端展示 note”与实际不符 | G8 前统一回填（NIT-02/03/04、MIN-04） |

---

## 6. 是否可进入 G6 / G7

### 6.1 G6

- **条件可进入**：本审查未发现 blocking 代码/契约/测试缺陷；M3 P0 主链路（推荐/埋点/LLM 降级/质量台/FAQ/权限/E2E）语义与契约一致，红线全 PASS。
- **前置**：G4 在最终 HEAD `771973a` 上的正式验证回执落盘（`docs/evidence/M3-g4-verification*.md`），且回执中业务/ai-service/前端/E2E 全绿、无 skip。审查期间已观察到：G4 在该 HEAD 上的 M3 E2E 于 21:53 完成 8/8 PASS、业务 542/ai-service 316 均 0 skip（`%TEMP%\m3-g4\e2e-m3-g4.md`），但正式回执尚未落盘（前五条命令/前端复跑是否齐备待其落盘确认）；本审查不以其替代。
- 若 G4 在 `771973a` 出现红项 → 本结论应转 BLOCK 并回退对应修改项；当前无证据表明会发生。

### 6.2 G7

- **不建议在 §5 ★ 项完成前批准发布**。必须先完成：
  1. ★G7-M3-01 重排预算/解释可用性决策（改预算需 D-M3-04 变更审批）；
  2. ★G7-M3-02 熔断有效性问题修复或书面接受（建议修，成本低：slow-call 阈值 + 独立 read timeout）；
  3. ★G7-M3-03 候选池召回局限接受并登记 `decisions.md`；
  4. ★G7-M3-04 质量指标近似口径书面接受；★G7-M3-05 埋点可丢接受；
  5. ★G7-M3-06 M2 G7 补签/合并签署；
  6. 接受 G7-M3-07~12 其余项；G6/G4 回执与 §5 接受记录附入门禁台账。
- **无“必先修 blocking”项**：若人类选择“接受”而非修复，MAJ-01/MAJ-02 不阻断发布；但 **MAJ-02 若既不修也不接受书面风险，则应视为 G7 阻断**（韧性设计与宣称不符）。

---

## 7. 审查方法与限制

- **只读**：未运行 `mvnw`/`npm`/`vitest`/E2E（避免与并行 G4 争抢 `target/`、`dist/` 与 18080/18081 端口）；测试计数、0 skip 结论来自 `%TEMP%\m3-e2e` 原始构建日志与 fresh `target/surefire-reports` 只读读取；最终以 G4 正式回执为准。
- **不采信自述**：逐项回到源码/测试/迁移/配置/脚本/契约核对；对自证证据中“ArchitectureTest 证明 recommend 边界”“ApplicationContextTest 验证 CB 装配”“前端展示 note”等表述做了实际文件核对并登记失实（MIN-04/NIT-04）；E2E 真实性用原始日志 + traceId + 构建日志交叉验证。
- **未做**：前端测试/构建复跑、真实浏览器 E2E、真实模型成功路径（DashScope 时延不可控）、生产规模数据量下的性能/深翻页压测、Docker/Testcontainers（D-01 登记）、真实 OSS；这些已分别列入 §2 nit/MIN 与 §5 G7 接受项。
- **环境注意**：8080/8081 为他人实例，本审查未触碰；G4 E2E 使用 18080/18081 并在结束释放。
- **本文件是本审查唯一仓库写入**（未 `git add/commit`）；审查开始时 `git status` 仅两类既有用户改动，与本审查无关。

---

_审查人：独立审查 Agent（M3 G5）。报告路径：`docs/reviews/M3-review.md`。基线：`771973a`。_
