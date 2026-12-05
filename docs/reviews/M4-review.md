# M4 硬化答辩 — 独立审查记录（G5）

> 审查人：**独立审查 Agent（M4 G5）**，未参与 M4 编码、未参与自证证据编写，独立上下文。
> 审查时间：2026-12-05 20:47–21:00（Asia/Shanghai）；基线 **HEAD `8f9e1a8`**（`docs: add m4 security evidence`），审查范围 `git diff ebbafa8..8f9e1a8`（6 commits / 49 files / +6431 / −72）。
> 方法：**只读静态审查**（源码/测试/配置/脚本/契约/证据逐行核对）+ `git diff/show/status/log` + grep/glob + 读取 `%TEMP%` 下原始运行日志/样本/截图并与证据文档交叉核对（例：从 `m4-perf` 原始 JSON 独立重算分位、独立重算 3 个交付 zip 的 SHA256/条目/MANIFEST、检查证据所用 jar 是否含 M4 类）。**未运行任何会写 `target/`/`dist/` 的构建、测试或 E2E（G4 正在并行执行）**；未 `git add/commit/checkout`；未修改任何代码/测试/配置/文档（本文件是新文件，唯一仓库写入）。
> 工作区事实：审查开始时未提交改动仅既有用户文件（`M CampusLearn_AI_PRD.md`、`D docs/resume/CampusLearnAI-resume.md`），与本轮无关；审查期间 G4 在 `%TEMP%\m4-g4\` 进行独立验证（`docs/evidence/M4-g4-verification.md` 尚未落盘），本报告不以任何进行中日志作为通过依据。
> **结论：APPROVE WITH FINDINGS（0 blocking / 5 major / 8 minor / 3 nit）。**
> 可达 G6 的条件：**G4 在 `8f9e1a8` 的正式回执落盘** + 本报告 MAJ-01/04/05 处置（或 G6 明确登记）；**不建议直接进入 G7**（★ 前置见 §5/§6）。

---

## 0. 结论摘要

| 维度 | 结论 |
| --- | --- |
| 安全（限流/安全头/越权/日志/OSS/依赖） | **PASS（有残余）**：限流实现正确（userId 维度、key/TTL 可测、429/6001 + 4 个响应头、读写分级、被判限不触达 Service）；最小安全头齐备且刻意不启 CSP 有书面取舍；越权矩阵 9×5 真实安全链；日志脱敏测试+扫描达标；无新增依赖/密钥/`sk-*`。残余：RAG 管理读未限流、Redis 异常无专项测试、越权矩阵 mock 了会话存储与 Service（对象级越权由既有测试承担） |
| 测试卫生 G4-01 | **PASS**：UUID 化 + 前缀隔离清理；**无删除/弱化既有断言**（diff 仅新增/替换 nanoTime/清理）；92 个测试类 + 新增 55 用例与 622 一致；审查期间独立发现 `%TEMP%\m4-full-run1..5.log` 为 **622/0/0/0 连续 5 轮 BUILD SUCCESS**，与自证一致 |
| 交付 | **PASS（3/4 包已独立复核）+ MAJ-04**：M1.8/M2/M3 三个 zip 的 SHA256/大小/911 条目/0 禁止项/MANIFEST 全量一致均可独立复算；确定性记录可追溯；**M4 zip 缺失、打包脚本 baseline 仍是 M1.8/M2/M3 的 558 测试基线、zip 内 README 为占位且计数 910/908 与实际 911/909 不符** |
| 压测/演练 | **口径真实但证据代表性不足（MAJ-01/02）**：采样数/并发/环境/数据量/分位口径写清，原始样本与报告数字逐项吻合（P95 23/6/20/18/43/9ms；AI n=5 P50 4619/P95 5063ms；降级 P95 20ms）；但证据运行是 `-SkipBuild` 且复用 **HEAD `ebbafa8`（M4 前）** jar（缓存 jar 内无 M4 新拦截器 class，`m4-head-build` 日志 558 tests），报告头却固定写「真实构建（默认全测试，禁止 skip）」；Redis/DB/DashScope 未实测且 DR-3A runbook 预期与代码不符 |
| Playwright | **PASS（Edge 官方 channel 合规）**：`channel: 'msedge'` 是 Playwright 官方浏览器通道，非 mock；5/5 PASS 有 HTML 报告/截图/.last-run 可独立复核（截图内真实引用 2 条、qwen-plus、traceId 与证据一致）；chromium BLOCKED 已登记。残余：缺 mock-pay→学习路径；fixtures 剥离 Origin 使 E2E 不验证真实 CORS 路径 |
| 文档/契约 | **部分（MAJ-05/MIN-06/MIN-07）**：M4 Spec/Plan/process/README 已更新、契约**未被 M4 改动**（`Implements.md`/OpenAPI 零 diff，符合要求）；但 T4.11 演示脚本/答辩提纲缺失，README/process/delivery README 存在 558 vs 622、交付包状态、Playwright 描述等过旧；M4 baseline-audit 的 HEAD 笔误；既有 rerank 阈值契约漂移 |
| 红线/架构/依赖 | **RED-01~07 全部 PASS**（无 pom diff、无 ai-service diff、无 order/契约改动、无 skip/`@Disabled`、密钥扫描 0、无 synchronized 内远程调用）；架构边界未被 M4 触碰 |
| 证据计数一致性 | 622/319/491、Playwright 5/5、3 zip 与证据一致（原始日志独立核对）；但 558（基线）在 README/perf/drill 模板中出现，属基线口径非 M4 结论 |
| 可进入 G6 | **条件可**：0 blocking；前置 = G4 正式回执 + MAJ-01/04/05 处置或登记 + MAJ-03 人工决策（实现或接受偏差） |
| 可进入 G7 | **不建议直接进入**：★ 前置见 §5（人类书面接受 12 项）+ M4 zip/文档收尾 |

---

## 1. 范围、基线与独立证据核对

### 1.1 审查范围

- `git diff ebbafa8..8f9e1a8`：**49 files / +6431 / −72**，提交链：`a8e5b6a` 安全硬化 → `4199da1` 交付脚本 → `1bac9ee` 压测/演练脚本+证据 → `076bda0` Playwright → `53b8592` 进度文档 → `8f9e1a8` 安全自证。各 commit 首行 ≤50 字符、带 what/why 正文、按主题拆分（1bac9ee 同时含 perf/drill/observability 三类证据，属轻微粒度问题）。
- 代码范围确认：**无 `pom.xml` 变更、无 `ai-service/**` 变更、无 `order/**` 变更、无 `Implements.md`/`docs/openapi` 变更、无 Flyway 迁移变更**；M4 改动仅 `common/ratelimit`、`config`、`application.yml`、测试源码、`frontend/e2e`、`scripts`、`docs`。**契约未被 M4 误改**（正向要求满足）。
- 重点输入：M4 Spec/Plan/decisions §3.5、M4 六份证据（security/perf/drills/e2e/observability/release-delivery）、M1.8/M2/M3 G7 记录、`AGENTS.md` §4/§5/§7/§8、`Implements.md` v1.5.2、`delivery/README.md`、3 个交付 zip（`delivery/` 已 gitignore，不属 diff）。

### 1.2 关键证据独立核对（不采信自述）

| 项 | 独立核对方式 | 结果 |
| --- | --- | --- |
| 业务 622 测试 5 轮稳定 | 读 `%TEMP%\m4-full-run1..5.log`（20:29:30–20:37:03）末段 | ✅ 5 轮均 `Tests run: 622, Failures: 0, Errors: 0, Skipped: 0` + BUILD SUCCESS（65–74s），与 `self-M4-security.md:153-159` 一致 |
| 测试计数增量 558→622（+64） | 统计 `HEAD` 测试类=92（自证 89→92）；security 目录 3 类含 45 参数化+7+3；RateLimitService +7、AiChat +1、InternalAiClient +1 | ✅ 55+7+1+1=64；无 `@Disabled`/`-DskipTests`（全仓扫描 0） |
| 性能原始样本 | 读 `%TEMP%\m4-perf\samples-20261205-203925.json`，独立按 nearest-rank 重算 | ✅ R1–R6 P50/P95 = 14/23、5/6、12/20、14/18、16/43、8/9ms，AI P50 4619/P95 5063、降级 P95 20ms，与 `M4-perf.md` 逐项一致 |
| 性能/演练所用二进制 | 检查 `%TEMP%\m4-jars\campuslearn-core-0.1.0-SNAPSHOT.jar`（20:29:48）内是否含 M4 新类；读 `%TEMP%\m4-head-build\build-business.log` | ⚠️ jar **不含** `AiAdminReadRateLimitInterceptor`/`RecommendRateLimitInterceptor`；该 jar 来自 HEAD `ebbafa8` 隔离构建（558 tests，BUILD SUCCESS 20:29:48）→ 证据未覆盖被审 M4 HEAD |
| 演练运行模式 | 读 `%TEMP%\m4-drill\drill-20261205-204030.log` 首段 | ✅ 真实停/重启进程、真实 HTTP、8080/8081 未触碰、18080/18081 已释放；但日志明确 `SkipBuild：跳过构建（仅调试，正式证据必须完整构建）`、`HEAD=ebbafa8，未提交改动 38 条` |
| E2E 5/5 | 读 `%TEMP%\campuslearn-playwright\test-results\.last-run.json`（passed）、HTML 报告与 4 张截图；查看 `ai-answer.png` | ✅ 5 passed；截图为真实 AI 回答（qwen-plus、引用 2 条 66%/54%、traceId `9ef144b475fe4b77`、5342ms），与 `M4-e2e.md` 一致 |
| 可观测抽查 | 读 `%TEMP%\m4-e2e-run\observability-checks2.txt` | ✅ 与 `M4-observability.md` §2 内联结果一致（含 ai `/actuator/metrics` 500/7001、redis 3.2.100 细节） |
| 交付 zip 3 个 | 独立 `Get-FileHash` + `ZipFile` 读取（不复用脚本逻辑） | ✅ SHA256/大小与 `release-delivery.md`/`delivery/README.md` 完全一致；均 911 条目、0 禁止项；MANIFEST 910 行、抽查 3 个哈希全匹配；包内 `scripts/package-delivery.ps1` SHA256=`37206f44…` 与工作区一致 |
| 交付 zip 内 README | 从 M3 zip 提取 `delivery/README.md` | ⚠️ 快照为占位（3 个包「打包后回填」）且写「910 个文件（908+2）」，实际 911（909+2）；外部 README 已修正，证据 §9 风险 1 只泛化提及占位、未提该计数错误 |
| 密钥/依赖 | `git diff` 全 diff 扫描 `sk-*`/`AKIA`/PEM/明文 password；`git grep HEAD` 同模式；`git ls-files .env.local` | ✅ 0 命中；`.env.local` 未跟踪；diff 中无 pom 依赖变更；`frontend/@playwright/test` 为已批准 D-M4-06 devDependency |
| 用户文件 | `git status --short` / diff 文件清单 | ✅ M4 6 commits 未包含 `CampusLearn_AI_PRD.md` 修改与 `docs/resume/` 删除；工作区仅这两项用户 WIP |

### 1.3 环境事实

- Windows 11 / JDK 21.0.12.1 / Maven 3.9.9 / PowerShell 7.5.5 / Node v20.19.6；真实 MySQL 8.0.46、Redis 3.2.100（D-04 偏离）、PG 18.7+pgvector；8080/8081 为他人 IntelliJ 实例，M4 脚本全程用 18080/18081 并已释放。
- G4 并行状态：`%TEMP%\m4-g4\` 中 20:47–20:53 已有前端三命令、业务 `clean compile/test/verify/clean package`、ai-service `clean verify` 日志（biz-02 显示 622 全绿），但**正式 G4 回执尚未写入仓库**；本审查不以其替代。

---

## 2. 重点项逐项结论

### 2.1 安全（限流 / 安全头 / 越权矩阵 / 日志脱敏 / OSS / 依赖与密钥扫描）

**限流（PASS）**：
- 3 个新判限方法 + 2 个拦截器：`RateLimitService.java:87-123`（`checkRecommendList/checkRecommendEvents/checkAiAdminRead` 复用令牌桶，key=`rate:recommend:list|events:<userId>`、`rate:admin-ai:read:<userId>`，阈值/窗口全部 `@Value` 可配且非正数回退默认）；`RecommendRateLimitInterceptor.java:29-41`（GET→list、POST→events，OPTIONS/HEAD 放行）；`AiAdminReadRateLimitInterceptor.java:29-37`（仅 GET/HEAD，写操作仍走既有 30 次/分钟，形成「读宽写严」）。
- 语义：429 + 6001 + `Retry-After`/`X-RateLimit-Limit`/`X-RateLimit-Remaining`/`X-RateLimit-Reset`（`GlobalExceptionHandler.java:205-215` 既有映射）；匿名请求由安全链先 401/2001、不落限流 key；拦截器在 Controller/Service 之前，被限流不触达业务（`M4RateLimitApiTest` 用 Service mock 调用计数证明）。
- 测试真实性（PASS）：`M4RateLimitApiTest` 用真实安全链 + 真实 `RateLimitService` + 真实 Redis Lua，仅把阈值压到 1–3；断言 Redis key 存在且 TTL ≤ 窗口、用户隔离、读写分级；测试类用随机 `RUN_BASE` + 前后清理规避并行/重复运行挤占（`M4RateLimitApiTest.java:77-90,307-317`）。
- 绕过面静态核查：路径限定与 Controller 映射一致（无 trailing-slash/大小写/矩阵参数可绕过的差异路径可用；Spring 默认去分号、禁用尾斜杠匹配），无绕过结论。
- 残余：①`/api/v1/admin/rag/**` 管理读未新增限流（`self-M4-security.md:191` 已登记 R4，OPERATOR/ADMIN 高信任、低风险）；②**Redis 异常语义无测试**——限流 fail-closed（`RedisRateLimiter.execute` 抛异常 → `GlobalExceptionHandler` 通用 500/9999），但推荐/质量台读接口因此新增对 Redis 的可用性依赖（与既有会话鉴权同源，非新增单点）；③HEAD 请求在 recommend 拦截器直接放行、在 admin-ai 拦截器计限，口径不一致（无实际收益，属 nit 级）。

**安全头（PASS）**：`SecurityConfig.java:61-70` 增加 `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`、`Permissions-Policy` 最小集；**刻意不启 CSP** 的取舍在类注释与 `self-M4-security.md:72-82` 一致，属于避免破坏 Vite SPA 的合理取舍并已登记 P1（M4-SEC-R2）；HSTS 本地 HTTP 不适用（M4-SEC-R6）。`M4SecurityHeadersTest` 覆盖 200/业务 404/安全链 401 且断言无 CSP；未覆盖容器级 500/ERROR dispatch（见 MIN-02）。

**越权矩阵（PASS，边界已文档化）**：`M4AuthorizationMatrixTest` 9 接口 × 5 身份 = 45 参数化用例，真实安全链（`app.test.security.permit-all=false`），2xx 断言对应 Service 恰调用 1 次、4xx/401 断言零调用（`M4AuthorizationMatrixTest.java:150-243`）。**关键鉴权被 mock**：`@MockBean SessionTokenService`（会话存储层），因此验证的是「过滤器解析 + 角色/方法级授权 + 错误响应」，不覆盖真实 Redis 会话过期/冻结/注销；Service 层 mock 使对象级越权（教师访问他人课程）不在矩阵内（类注释与证据 §4 已声明，既有 M2/M3 契约测试覆盖）。角色覆盖 STUDENT/TEACHER/OPERATOR/ADMIN/匿名完整；与 `Implements.md` §15 一致。

**日志脱敏（PASS）**：main 代码日志扫描仅命中配置项名/`questionHash=`/`EVENT` 名称（人工复核 5 处均为安全形态，与 `self-M4-security.md:106-116` 一致）；`AiChatServiceImplTest`/`InternalAiClientTest` 用 Logback `ListAppender` 断言成功+降级路径不含 question/token/password/secret 明文且保留 traceId/fallbackType；全量运行日志明文关键词扫描 0 命中。残余：`RecommendExplainCache` debug key 前缀（内部 ID，root INFO 不输出；M4-SEC 未登记但低敏感）。

**OSS 公共读（已登记，MIN-04）**：无签名 URL/防盗链实现（符合 D-M4-04 的「保持公共读 + 说明」选项），但交付 README 仅一行说明，**契约 §17.5 未回填**、无专门「防盗链/Referer 说明」落点（D-M4-04 明确要求回填）。需 G7 接受并补文档。

**依赖/密钥扫描（PASS）**：无 pom 变更/无新依赖；密钥扫描 0；`.env.local` 未入仓、交付包无 `.env*`。

### 2.2 测试卫生 / G4-01（PASS）

- 修复方式：`TeacherLearningApiContractTest` 用户名 `nanoTime` 末 8 位 → UUID 前 10 位，并新增 `@BeforeEach/@AfterEach cleanupOwnTestData()` 按 `tl\_%` 前缀自清理（含 learning/orders/idempotency 等表，`TeacherLearningApiContractTest.java:83-124`）；另 12 个 `nanoTime` 用户/夹具统一 UUID 化（`RagContractFixture.java:30-35` 等），`git grep nanoTime().substring` 0 命中。
- **未发现删除/弱化既有断言**：test diff 中删除行仅为「全表 DELETE」与 nanoTime 后缀（`TeacherLearning` 由全表清理改为本人前缀清理属**收紧**），其余为新增日志脱敏测试。`LearningApiContractTest`/`AiChatApiContractTest` 增加本前缀清理（`:93`、`:126-131`）。
- 稳定性：自证 5 轮 + 本次独立发现的 5 份原始日志一致（622/0/0/0）。**耦合风险**：清理按全局前缀（如 `ai_stu_%`/`cs_%`/`tl_%`）删除，若同一测试库上并行跑同一测试集（本机曾出现并行 Agent 同库）仍会互相删数据；Maven 顺序执行下无问题（建议 CI 明确禁止同库并行，见 MIN-09）。
- 未复现 `uk_users_username` 冲突；UUID 空间与残留解耦，根因处置正确，非掩盖产品问题。

### 2.3 交付（3 个 zip 复核 PASS；M4 包/脚本/README 见 MAJ-04）

- `scripts/package-delivery.ps1` 质量：主体取 `git HEAD`（`git ls-tree` + `git archive`），白名单 2 个工作区交付文件，硬排除 `.env*`/`target`/`node_modules`/`dist`/`logs`/`docs/resume`/`delivery`/IDE/临时文件；zip 条目排序、时间戳=HEAD commit time、固定压缩；每包 `BUILD-INFO.md`+`MANIFEST.sha256`；生成后自校验条目数/压缩前大小/禁止项/MANIFEST 逐文件/密钥明文（`package-delivery.ps1:88-127,313-463`）。设计合理，未发现可塞入密钥/构建产物的口子。
- 三个 zip 独立复核：M1.8 `6cb8dfae…`/M2 `4a1da901…`/M3 `0e0c0d95…` 与证据/README 一致；911 条目、0 禁止项、MANIFEST 910 行全量核对 0 不一致；内容均取 HEAD `ebbafa8`（不含 M4 改动，符合「按发布基线发布」预期，M4 改动在打包后提交）。
- zip 自引用风险：包内 `delivery/README.md` 为打包前快照（`打包后回填` 占位，且计数 910/908 与实际 911/909 不符），外部 README/证据为权威值——证据 §9 风险 1 已泛化登记，但计数错误未说明（MIN/MAJ-04 处置时一并修正）。
- **M4 包未生成**：当前仅 3 个 zip，AC-M4-10 要求 4 个；`package-delivery.ps1:53,71-79` 默认里程碑与 BUILD-INFO baseline（558/319/491、G7=M1.8/M2/M3）仍是旧口径，直接生成 M4 包会写入过时元数据。

### 2.4 压测 / 故障演练（口径真实；证据二进制与故障覆盖见 MAJ-01/MAJ-02）

**压测（T4.6）**：
- 口径可信：客户端 loopback 计时（含读响应体）、nearest-rank 分位、错误样本单列、每阶段预热 1 次、C# 采样器并发控制、原始样本 JSON 落盘、环境/数据量/并发/样本写清（`scripts/perf-smoke.ps1:23-25,311-478,1181-1196`）；本次独立重算与报告一致。普通读 6/6 P95<300ms（最差 43ms）成立；**未自证/未偷样本**。
- 可信度限制（已如实记录）：样本量小（30/40/5）、单机、无 soak、Light concurrency=4、AI 仅 5 次；不构成容量结论（`M4-perf.md:91-96`）。
- **证据代表性缺陷（MAJ-01）**：运行是 `-SkipBuild`，业务**复用 HEAD `ebbafa8`（M4 前）隔离构建 jar（558 tests）**（`M4-perf.md:20,96`；本次核对缓存 jar 无 M4 拦截器 class、`m4-head-build` 日志 558）；报告头却固定写「真实构建（默认全测试，禁止 skip）」（`scripts/perf-smoke.ps1:1201` → `M4-perf.md:4`），并在模板中硬编码「HEAD 业务全量构建 558 tests 全绿」（`:1231,1374`）。因此 P95 数字真实但**并非 M4 HEAD 的二进制**，且报告头与 §1 自相矛盾。
- AI 口径：非流式 P50 4.6s / P95 5.1s 与 M2 评测 7.3/11.4s 同口径，明确说明不能与 PRD「首 token<3s」直接比较（SSE P1）——记录诚实。

**演练（T4.7）**：
- AI 停机演练真实：`Stop-Process` 精确 PID、端口关闭校验、真实 HTTP 3/3 样本 200+AI_BUSY+citations=0、推荐/核心读/详情/学习均 200、重启 10s 恢复（原始 log 与证据 §4–§7 一致）；traceId 跨服务串联证据充分。
- `explainAvailable=true` 缓存语义解释清楚：证据 §5.2/§10 明确“停机期间为基线段写入的 Redis 解释缓存命中，不代表 AI 可用；未命中则 false/fallback=true，items 仍规则召回”，不构成误导。
- **Redis/DB/DashScope 未实测（MAJ-02）**：仅 AI 停机执行，其余以 runbook 承接（`M4-drills.md:21,166-210`）；且 runbook 的 DR-3A 预期与代码不符：会话鉴权在 Redis（`BearerTokenAuthenticationFilter.java:47`→`SessionTokenService.java:51-55`），Redis 故障时已登录的推荐接口在安全链即失败，**不可能「推荐主响应仍 200」**（`M4-drills.md:176`），限流组件为 fail-closed 也未被 runbook 写成结论（`:177` 写“需按代码复核”）。AC-M4-06 因此只是部分满足，需修正 runbook 并由 G7 明确接受未实测。

### 2.5 Playwright（PASS，Edge 官方 channel）

- 合规性：`channel: 'msedge'`（`playwright.config.ts:23,45`）是 Playwright **官方支持的浏览器通道**（等价系统 Edge 内核），非 mock；chromium 二进制下载失败记为 BLOCKED BY ENV，并保留 `E2E_BROWSER_CHANNEL=chromium` 切回开关——符合 D-M4-06 与 AC-M4-07 的替代口径。
- 测试质量：5 条用例无 `test.skip`/`forbidOnly` 生效、单 worker 串行、0 retry、失败截图/trace（`playwright.config.ts:28-60`）；断言以可见文本/data-test/URL 为主，非空断言；`auth` 真实 UI 登录、`courses` 真实数据列表→详情、`recommend` 区块/理由/跳转、`ai-chat` 真实 DashScope 调用（引用或兜底均判可用，避免模型波动假红）、`admin-ai` 质量台/FAQ 渲染。**弱断言**：ai-chat 接受 fallback/busy、admin-ai 接受空态——按 M2/M3 契约属合理降级判定，但会降低“正常路径”区分度（MIN-05 残余）。
- fixtures 剥离 Origin/Host（`fixtures.ts:24-35`）是**为绕开当前 E2E 端口（14173）不在后端 CORS 白名单**（首轮 403 根因，`M4-e2e.md:101-115`）；它让 E2E 不验证浏览器真实 CORS 路径——对默认部署（前端 5173 白名单内/同域反代）无影响，但 14173 这类非白名单端口在生产会 403，需配置 `CORS_ALLOWED_ORIGINS`（交付 README 已列键名，未明确 E2E 前提）。属残余而非缺陷（MIN-05）。
- 5 用例覆盖登录/课程/推荐/AI/管理端，未覆盖 spec §5.4 所列 mock-pay→学习路径（该路径由 M2/M3 脚本化 HTTP E2E 5/5、8/8 与 Vitest 491 覆盖，但 Playwright 层缺失）。

### 2.6 文档 / 契约（部分）

- 已更新且方向正确：M4 Spec 状态行/Plan 执行状态/README M4 行/process M4 行/M4 六份证据；交付包 BUILD-INFO/MANIFEST 与 release 证据自洽。
- 契约：**M4 未改 `Implements.md`/OpenAPI**（零 diff），符合“契约不被 M4 误改”；但也意味着 D-M4-04 要求的 §17.5 回填未做（MIN-04）。
- 不一致：
  - `README.md:5` ai-service「工程待 G1 审批后创建」、`:7` 业务 558 /「M2/M3 交付包待生成」、`:21`「交付包已生成」——均与 M4 现状/3 个 zip 不符；`01-process.md:104-106` M1.8/M2/M3 仍写「交付包待生成」，`:107` M4 状态把 T4.2/3/5 统称「环境红门禁接受」（T4.5 OSS 是策略项非环境项）。
  - `delivery/README.md` 仍是发布前口径：`:17` 558 tests、`:24` M4「实施中」、`:233`「前端无 Playwright 浏览器自动化」（已被 T4.8 推翻）、`:209` 可选 env 清单缺 M4 新增 `RATE_LIMIT_RECOMMEND_*`/`RATE_LIMIT_ADMIN_AI_*`；`:240` CSP 描述滞后。
  - `docs/evidence/M4-baseline-audit.md:4` HEAD 写 `ebbc8a4`（实为 `ebbafa8`）；M4 Spec §1 行仍 558 while 状态行写 622（`:15` vs `:5`）——基线快照可理解，但易误读（MIN-06）。
  - 既有契约漂移（非 M4 引入）：`Implements.md:866,1411` 写 rerank 慢调用阈值 1200ms，而 `ai-service/src/main/resources/application.yml:142-150`、`docs/spec/M3-recommend.md:170`、`docs/decisions.md:142`（D-M3-11 校准 3000/4000ms）与 `M4-observability.md:75` 均为 4000ms——M4 可观测文档与契约不一致（MIN-07）。
  - T4.11 未完成：全仓 `答辩/演示脚本` 仅出现在 Spec/Plan/基线审计，无交付物；AC-M4-11 不满足（MAJ-05）。

### 2.7 红线 / 架构边界 / 依赖（PASS）

- 详细红线表见 §4。M4 改动全部落在 `common/config/测试/前端 e2e/脚本/文档`，未触模块边界、无跨模块 Mapper/Entity、无事务/远程调用新增；无 pom/依赖变化（Playwright 为前端 devDependency，D-M4-06 已批准）；无 `synchronized` 远程调用；无密钥。

### 2.8 测试/证据计数一致性

- 业务 622 / ai-service 319 / 前端 491（Vitest include `src/**/*.spec.ts`，**E2E 不计入**，`frontend/vite.config.ts:46-50`；`npm run e2e` 新增 5 用例）/ Playwright 5/5 / zips 3 个：与证据文档一致；558 是 M1.8/M2/M3 基线（交付包/旧证据/README 口径），622 是 M4 口径，需在 README/perf 模板中区分（MIN-06/MAJ-01）。
- ai-service 319 在 M4 未重跑（无代码变更，`self-M4-security.md:181` 已说明），需 G4 回执补齐。

---

## 3. 问题清单

### 3.1 Major（5）

| 编号 | 级别 | 文件:行 | 证据 | 建议 / 关闭条件 |
| --- | --- | --- | --- | --- |
| **MAJ-01** | major | `scripts/perf-smoke.ps1:1201,1231,1374`；`scripts/drill-ai-outage.ps1:1067,1107`；`docs/evidence/M4-perf.md:4,11-20,96`；`docs/evidence/M4-drills.md:4,11-22` | 证据运行 `-SkipBuild` 复用 **HEAD `ebbafa8`（M4 前）** jar（缓存 jar 无 M4 拦截器 class；`m4-head-build/build-business.log`=558 tests；`m4-drill` 原日志 HEAD=ebbafa8/38 dirty）；报告头由脚本固定输出「真实构建（默认全测试，禁止 skip）」，并硬编码 558 tests 声明；`M4-perf.md:11`/`M4-drills.md:11` 对跳过构建写「BUILD SUCCESS=True」 | ①G4/G6 在 `8f9e1a8`（或最终 HEAD）以**不带 `-SkipBuild`** 复跑两脚本并重生成证据；或 G7 书面接受「基线二进制证据」；②脚本头改为按 `$BuildInfo.skipped` 条件生成，删除硬编码 558（用实际测试汇总或 n/a）；③报告不再对 skipped 构建写 BUILD SUCCESS=True |
| **MAJ-02** | major | `docs/evidence/M4-drills.md:21,166-210`（尤其 `:176-177`）；`campuslearn-core/src/main/java/com/campuslearn/common/security/BearerTokenAuthenticationFilter.java:47`；`.../security/SessionTokenService.java:51-55`；`.../common/ratelimit/RateLimitService.java:87-123`；`.../common/exception/GlobalExceptionHandler.java:260` | AC-M4-06 要求 Redis 故障/DB 不可用场景可执行，实际仅 AI 停机实测；DR-3A 预期“Redis 不可用时推荐主响应仍 200”与代码冲突（会话/限流均在 Redis，故障时登录接口在安全链失败→统一 500），且限流 fail-closed 语义仅写“需按代码复核” | ①修正 DR-3A/DR-3B 预期与影响面（登录接口 Redis 故障时 5xx、限流 fail-closed）；②为限流 Redis 异常补单测（mock `RedisRateLimiter` 抛异常→500/9999 响应语义）或补 fail-open 设计决策；③G7 书面接受 Redis/DB/DashScope 未实测 |
| **MAJ-03** | major | `docs/decisions.md:151`（D-M4-02）；`docs/spec/M4-hardening.md:75-77,110`（AC-M4-02）；`docs/plan/M4-tdd.md:98`；`docs/00-environment.md:99-101` | D-M4-02/AC-M4-02 要求「新增 Testcontainers 依赖 + `container` profile，代码就绪，Docker 不可用时红门禁 + G7 接受」；实际**无 pom 变更、无 container profile/容器测试代码**，仅登记环境红门禁；`docs/00-environment.md:99` 仍称工程未引入 | ①在 M4 收尾实现最小 Testcontainers 依赖/profile/容器测试骨架（不装 Docker 也能编译，测试按显式 profile/tag 不静默 skip），或②G7 明确接受「T4.2 代码亦未落地」的偏差并登记（不能只写“环境红门禁”） |
| **MAJ-04** | major | `docs/spec/M4-hardening.md:118`（AC-M4-10）；`docs/plan/M4-tdd.md:97`；`scripts/package-delivery.ps1:53,71-79`；`delivery/README.md:17,24,209,233,240`；`docs/evidence/release-delivery.md:228-231`；zip 内 README 快照 | 仅 3/4 个 zip（M4 缺失）；脚本 baseline 仍 558/319/491、G7=M1.8/M2/M3，`-Milestones` 默认 M1.8/M2/M3；delivery README 未更新 M4 口径（含 Playwright 已落地的反向陈述、缺新限流 env 键）；zip 内 README 占位且文件计数 910/908 与实际 911/909 不符（外部 README 已修正，证据未提） | ①M4 G7 前把 `package-delivery.ps1` baseline 更新为 M4（622/319/491+Playwright/Edge/M4 G7 状态）并 `-Milestones M4` 生成第 4 个 zip；②同步 README/证据并重算 SHA256；③自引用：将权威 SHA256 以包外清单发布，或在打包后重打包含最终 README；修正 zip 内计数 |
| **MAJ-05** | major | `docs/spec/M4-hardening.md:119`（AC-M4-11）；`docs/plan/M4-tdd.md:106`；`README.md:5,7,21`；`docs/01-process.md:104-107`；`delivery/README.md:17,24,209,233,240` | T4.11 自认「部分（演示脚本/答辩提纲待补）」；全仓无答辩提纲/演示脚本交付物；README/process/delivery README 与 M4 现状不一致（558 vs 622；M2/M3 交付包“待生成”而实际已生成；M4 行“交付包已生成”而实际仅 3 个；T4.2/3/5 归类混淆；Playwright 已落地但 README 称无自动化） | G7 前完成 T4.11：演示脚本、答辩提纲、已知限制/接受项清单、README/交付 README/process 全量对齐到 M4 口径（622/Edge/3+M4 zip/未实测项）；或书面裁剪 AC-M4-11 并由 G7 接受 |

### 3.2 Minor（8）

| 编号 | 级别 | 文件:行 | 证据 | 建议 |
| --- | --- | --- | --- | --- |
| **MIN-01** | minor | `campuslearn-core/src/main/java/com/campuslearn/config/WebMvcConfig.java:36-39`；`self-M4-security.md:191-192`；`RecommendRateLimitInterceptor.java:29-41`；`AiAdminReadRateLimitInterceptor.java:29-37` | RAG 管理读无限流（R4 已登记）；限流 Redis 异常无测试；recommend 放行 HEAD 而 admin-ai 计限 HEAD 口径不一致；仅按当前 GET/POST 分支，未来方法无兜底 | 文档登记 R4 为 G7 接受；补限流 Redis 异常单测；统一 HEAD 口径；未来新增方法时在拦截器补默认分支（或按路径统一维度） |
| **MIN-02** | minor | `.../test/java/com/campuslearn/security/M4SecurityHeadersTest.java:45-83`；`SecurityConfig.java:61-70` | 安全头测试覆盖 200/业务 404/401，未覆盖容器级 500/ERROR dispatch（例如 Redis 故障时过滤器抛异常），该路径可能丢安全头 | 补一条 ERROR dispatch/500 断言，或在证据声明该场景由部署层（反代）兜底 |
| **MIN-03** | minor | `.../test/java/com/campuslearn/security/M4AuthorizationMatrixTest.java:97-100,57-59`；`self-M4-security.md:86` | 矩阵 mock 了 `SessionTokenService`（真实 Redis 会话/过期/冻结/注销不在内）与全部 Service（对象级 IDOR/教师归属不在内） | 证据中已如实声明即可；G6 引用时明确“矩阵=角色×接口，对象级越权由 M2/M3 契约测试承担”，避免被误读为全覆盖 |
| **MIN-04** | minor | `docs/decisions.md:153`（D-M4-04）；`docs/plan/M4-tdd.md:100`；`Implements.md:344,1377-1381`；`delivery/README.md:234` | 选择“公共读 + 说明”，但无专门防盗链/Referer 配置说明（仅 README 已知限制一行），契约 §17.5 未回填 | 在交付 README/安全证据补「公共读 + Referer/防盗链可配置建议 + 私有 Bucket 迁移方案」小节，并回填契约 §17.5（或 G7 明确接受不落文档） |
| **MIN-05** | minor | `docs/evidence/M4-e2e.md:4,64,101-115`；`frontend/e2e/fixtures.ts:24-35`；`docs/spec/M4-hardening.md:93-94` | Playwright 缺 mock-pay→学习路径（spec §5.4 列出）；fixtures 剥离 Origin/Host 使 E2E 不验证真实 CORS（首轮 403 根因已记录）；E2E 证据未记录后端 jar/HEAD 与构建来源 | 补购买→学习 Playwright 用例（可用 mock-pay 本地 profile）；在交付 README/E2E 证据说明非白名单端口须配 `CORS_ALLOWED_ORIGINS`；E2E 证据补后端 jar/HEAD 溯源 |
| **MIN-06** | minor | `docs/evidence/M4-baseline-audit.md:4`；`docs/spec/M4-hardening.md:5,15`；`README.md:7` | baseline audit HEAD 写 `ebbc8a4`（实为 `ebbafa8`）；Spec §1 仍 558 而状态行 622；README 558 | 与 T4.11 一并统一：Spec §1 标注“G1 基线快照，M4 完成后 622”；修正 HEAD 笔误；README 更新 622 |
| **MIN-07** | minor（非 M4 引入） | `Implements.md:866,1411`；`ai-service/src/main/resources/application.yml:142-150`；`docs/spec/M3-recommend.md:170`；`docs/decisions.md:142`；`docs/evidence/M4-observability.md:75` | 契约 v1.5.2 仍写 rerank 慢调用 1200ms，实现/校准决策/M3 Spec/M4 可观测均为 4000ms（M4 未改契约，Δ 为基线既有） | G8 文档回填契约（或补一条决策说明），避免答辩时“契约/实现不一致”被追问；不阻塞 M4 代码 |
| **MIN-08** | minor | `docs/evidence/M4-perf.md:21,102-105`；`M4-drills.md:23,234-237`；`M4-e2e.md:6,94-99` | 全部原始证据（样本 JSON/报告/日志/截图）只在 `%TEMP%`，未归档入仓/交付包；临时目录易被清理，G7/答辩复核依赖本机 | 将关键摘要（样本 JSON、E2E `.last-run.json`+截图、drill/perf 日志）复制到 `docs/evidence/attachments/`（或包外证据目录）并在证据中引用 |

### 3.3 Nit（3）

| 编号 | 级别 | 文件:行 | 说明 | 建议 |
| --- | --- | --- | --- | --- |
| **NIT-01** | nit | `frontend/playwright.config.ts:55-59` | project 名 `chromium-e2e`，实际运行 Edge channel，报告行易误读 | 改名 `e2e` 或按 channel 动态命名 |
| **NIT-02** | nit | `docs/evidence/M2-g7-checklist.md:79-86`；`docs/evidence/M3-g7-checklist.md:53-66` | G7 已批准（decisions/process/spec 有记录）但 checklist 勾选框/签字栏仍空白，仅追加审批记录 | 补勾选/签字或引用 decisions 行，便于审计 |
| **NIT-03** | nit | `docs/evidence/self-M4-security.md:149,163` | §6.3 残留计数受并行 Agent 影响，自证以“运行结束即时采样”为准；本审查无法复验该时刻 DB 状态 | 后续证据注明采样脚本/时间戳，或归档 SQL 输出 |

---

## 4. 红线核查（diff `ebbafa8..8f9e1a8`）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata/MQ/ES | **PASS** | diff 无 `pom.xml`、无依赖变更；限流复用既有 Redis Lua 组件（`RateLimitService` 仅新增方法/配置） |
| RED-02 业务 MySQL 与 pgvector PG 不混用 | **PASS** | 无数据源/配置实例变更；`ai-service` 零 diff |
| RED-03 ai-service 不直连业务 MySQL | **PASS** | `git diff -- ai-service` 为空 |
| RED-04 不改 order 唯一索引/下单幂等 | **PASS** | diff 无 `order/**`、无迁移变更；测试清理只删测试数据 |
| RED-05 不删除/跳过测试（`-DskipTests`） | **PASS（附注）** | 无 `@Disabled`/`-Skip`/`-DskipTests`（全仓扫描 0 命中）；622 连续 5 轮原始日志核验。附注：perf/drill **证据运行**使用脚本调试开关 `-SkipBuild`（跳过构建/测试），非让测试通过，但导致证据二进制为 M4 前 → MAJ-01 |
| RED-06 不硬编码密钥/Token/密码 | **PASS** | diff/HEAD 扫描 0；`.env.local` 未跟踪；交付 zip 禁止项 0、包内无 `.env*`；E2E 密码只读环境变量 |
| RED-07 不在 `synchronized` 内远程调用 | **PASS** | 新代码无 `synchronized`；拦截器仅做 Redis 限流判限 |
| AGENTS §5.3 日志脱敏/traceId | **PASS（有残余）** | ListAppender 断言 + 全量日志扫描 0 明文；残余见 2.1/MIN-01 |
| AGENTS §5.1 事务 / §6.3 推荐边界 | **PASS** | 无事务/远程调用新增；学习-AI-推荐边界未动 |
| 架构边界（模块化单体/新增模块命名） | **PASS** | 仅 `common`/`config`/测试/脚本/前端 e2e/文档；无跨模块 Mapper/Entity |

---

## 5. G7 需人类书面接受清单（★ 12 项）

| # | 接受项 | 依据/事实 | 关联 |
| --- | --- | --- | --- |
| G7-01 | Docker/Testcontainers 环境红门禁 | 未安装 Docker；集成测试用本机真实 MySQL/Redis/PG（非 H2） | D-M4-02、AC-M4-02（另 MAJ-03 偏差需决定） |
| G7-02 | Redis 3.2.100 偏离交付基线 7.x | Lua 按 3.2 兼容命令实现，7.x 未复跑 | D-04/D-M4-03、AC-M4-03 |
| G7-03 | Playwright chromium 安装 BLOCKED，改系统 Edge 官方 channel `msedge` 执行 5/5；chromium 专属验证未做 | `M4-e2e.md` §3；Playwright 官方 channel 非 mock | D-M4-06、AC-M4-07 |
| G7-04 | OSS Bucket 公共读、无签名 URL/防盗链实现 | D-M4-04 选择“公共读+说明”；契约 §17.5 未回填 | D-M4-04（MIN-04） |
| G7-05 | token 存 localStorage（httpOnly Cookie 为 P1）、CSP 未启用、HSTS 本地不适用 | D-FE-03、M4-SEC-R2/R6 | D-M4-07 |
| G7-06 | Redis 故障 / DB 不可用 / DashScope 慢熔断 **未实测**，仅 runbook；AC-M4-06 部分满足 | `M4-drills.md` §8；DR-3A 预期需按 MAJ-02 修正 | AC-M4-06 |
| G7-07 | AI 答疑非流式性能：本轮 n=5 P50 4.6s / P95 5.1s（M2 评测 7.3/11.4s），未达 PRD 首 token<3s；SSE 为 P1 | `M4-perf.md` §4；AC-M4-05 口径说明 |
| G7-08 | 压测/演练证据基于 HEAD `ebbafa8`（M4 前）基线二进制（`-SkipBuild`），非 M4 HEAD；建议 G4 重跑或接受 | MAJ-01 | AC-M4-05/06 |
| G7-09 | RAG 管理读接口未新增限流（OPERATOR/ADMIN 高信任，低风险） | `self-M4-security.md` R4 | M4-SEC-R4 |
| G7-10 | M1.8/M2/M3 三个 zip 基于 `ebbafa8`（不含 M4 改动，属发布基线）；**M4 zip 待生成**（4/4） | `release-delivery.md` §9 风险 2；MAJ-04 | AC-M4-10 |
| G7-11 | Playwright 未覆盖 mock-pay→学习路径（由 M2/M3 HTTP E2E 覆盖）；E2E 的 CORS 路径为变通（非白名单端口需配 `CORS_ALLOWED_ORIGINS`）；无 soak/长稳（样本 30/40/5） | MIN-05、`M4-perf.md:91-96` | AC-M4-07/05 |
| G7-12 | M2 G7 遗留运营事项继续跟进：语料 6 篇/P 集 30 条人工抽检、FAQ 9 条口径（不阻塞发布） | M2-G7 记录；M2 checklist A/B/D |

---

## 6. 门禁判定

### 6.1 AC-M4 状态对照

| AC | 状态 | 说明 |
| --- | --- | --- |
| AC-M4-01 基础验证 | ✅（待 G4 回执） | 622/319/491；622 连续 5 轮原始日志核验；无 skip/H2 |
| AC-M4-02 Testcontainers | ❌ 未满足（MAJ-03） | 容器代码/profile 未落地，仅环境红门禁登记 |
| AC-M4-03 Redis 7.x | ⚠️ 红门禁接受 | 3.2.100 偏离书面接受（D-M4-03） |
| AC-M4-04 安全回归 | ✅ | 限流/矩阵/安全头/日志/扫描达标；残余 MIN-01/02/03 |
| AC-M4-05 性能报告 | ✅（附证据限定） | 普通读 6/6 P95<300ms；数字独立复算一致；证据二进制为 ebbafa8（MAJ-01） |
| AC-M4-06 故障演练 | ⚠️ 部分 | AI 停机/恢复实测 PASS；Redis/DB/DashScope 未实测 + runbook 需修正（MAJ-02） |
| AC-M4-07 Playwright | ✅（Edge 替代） | 5/5 PASS，chromium 阻塞已登记；G7 接受 |
| AC-M4-08 测试卫生 | ✅ | G4-01 修复；5 轮稳定；清理/UUID 化正确 |
| AC-M4-09 可观测 | ✅ | 清单 + 真实端点抽查原始记录核对 |
| AC-M4-10 交付包 | ⚠️ 3/4 | M4 zip 待生成；脚本 baseline/README 待更新（MAJ-04） |
| AC-M4-11 文档/答辩 | ⚠️ 未完成 | 演示脚本/答辩提纲缺失、README/交付 README 过旧（MAJ-05） |
| AC-M4-12 门禁 | 🚧 进行中 | G4 并行；G5=本报告；G6/G7 待 |

### 6.2 结论

- **G6（条件可）**：本审查 **0 blocking**。G6 前置：①G4 在 `8f9e1a8` 的正式回执（五条命令 + ai verify + 前端三命令，最好含不带 `-SkipBuild` 的 perf/drill 复跑）；②MAJ-01/04/05 修复或明确登记；③MAJ-03 人工决策（实现最小 profile 或书面接受 T4.2 偏差）。MAJ-02 的 runbook 修正在 G6 前完成成本低，建议一并。
- **G7（不建议直接进入）**：完成 §5 十二项书面接受 + M4 zip/文档（MAJ-04/05）收口后，方可提交人类发布审批；否则 G7 无法在证据层面自洽（交付包缺 1、压测/演练证据非 M4 HEAD、AC-M4-02/06/10/11 未闭合）。

---

## 7. 审查边界与可复核证据位置

- 本审查为**静态 + 只读**：未执行构建/测试/E2E（G4 并行），因此：G4 回执、G6/G7 判定不得引用本报告替代执行证据；`622` 的“当前 HEAD 干净环境全量”仍以 G4 为准（本报告核验的是审查期间的原始日志与代码内容一致）。
- 可复核原始证据（本机 `%TEMP%`，易失，建议按 MIN-08 归档）：`m4-full-run1..5.log`（622 五轮）、`m4-perf\samples-20261205-203925.json`、`m4-head-build\build-business.log`（558 基线构建）、`m4-drill\drill-20261205-204030.log`、`campuslearn-playwright\playwright-report\index.html`+`screenshots\*.png`+`test-results\.last-run.json`、`m4-e2e-run\observability-checks2.txt`、`m4-jars\campuslearn-core-0.1.0-SNAPSHOT.jar`。
- 本文件是本次审查唯一仓库写入；未触碰代码/测试/配置/其他文档与用户文件（`CampusLearn_AI_PRD.md`、`docs/resume/`）。
