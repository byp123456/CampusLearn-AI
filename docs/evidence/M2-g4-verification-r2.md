# M2 G4 独立验证报告 Round 2（G5 修复轮后）

> 验证人：**独立验证 Agent（M2 G4 Round 2）**，未参与 M2 编码、G5 修复与证据编写，独立上下文。
> 验证对象：**HEAD `a3d6e7b`**（`[AI] docs: add g5 business fix evidence`）；修复轮 commits：`a290c25`（意图评分/缓存 scope）、`16b8b1c`（异步 RAG 同步+删除重入）、`28b1625`（前端超时）、`a3d6e7b`（业务修复自证）；基线 `6fe5b20`，diff `6fe5b20..a3d6e7b` = 35 files / +2391 / −591。
> 验证时间：2026-12-03 22:52 – 23:10（Asia/Shanghai）；命令均在新开的干净 `pwsh` 进程中执行，不采信任何自述回显。
> 铁律遵守：**未修改任何代码/测试/配置/脚本/契约**；未 `git add/commit/checkout/reset`；未跳过/删除测试；未触碰 8080 业务实例。**唯一写入仓库的文件是本证据文件。**
> 报告重定向说明：`eval-m2.ps1` / `e2e-m2-chat.ps1` 默认会覆盖已跟踪的 `docs/evidence/M2-eval-report.md`、`docs/evidence/M2-e2e.md`。为遵守"只允许写一个文件"，本次用脚本既有参数 **`-ReportPath` 重定向到 `%TEMP%\m2-g4r2\`**（脚本断言/阈值/逻辑零改动），验证后 `git diff -- docs/evidence/M2-eval-report.md docs/evidence/M2-e2e.md` 为空（仓库内旧证据未被改动）。

---

## 0. 结论摘要

**Verdict: PASS WITH RISKS**（0 blocking / 0 本次新发现 major；强制门禁全绿，残余风险见 §8）。

| # | 验证项 | 命令 | 结果 | 关键回显 |
| --- | --- | --- | --- | --- |
| 1 | 业务编译 | `.\mvnw.cmd clean compile` | **PASS** | exit 0 · BUILD SUCCESS · 15.064 s |
| 2 | 业务单测 | `.\mvnw.cmd test` | **PASS** | exit 0 · `Tests run: 459, Failures: 0, Errors: 0, Skipped: 0`（73 类）· 01:07 min |
| 3 | 业务 verify | `.\mvnw.cmd verify` | **PASS** | exit 0 · 459/0/0/0 · BUILD SUCCESS · 43.325 s |
| 4 | 业务全量打包 | `.\mvnw.cmd clean package` | **PASS** | exit 0 · 459/0/0/0 · BUILD SUCCESS · 54.875 s · jar **63,241,946 B（60.31 MB）** |
| 5 | ai-service 独立构建 | `cd ai-service; .\mvnw.cmd clean verify` | **PASS** | exit 0 · `Tests run: 256, Failures: 0, Errors: 0, Skipped: 0`（43 类）· BUILD SUCCESS · 01:18 min · jar **100,209,242 B（95.57 MB）** |
| 6 | 前端类型检查 | `npm run type-check` | **PASS** | exit 0（无输出 = 0 类型错误）· 13 s |
| 7 | 前端单测 | `npm run test` | **PASS** | exit 0 · **Test Files 55 passed (55)** · **Tests 404 passed (404)** · 37.54 s |
| 8 | 前端生产构建 | `npm run build`（含 vue-tsc） | **PASS** | exit 0 · 93 个 dist 文件 · gzip 合计 **350.35 kB** · `mock-pay/mockPay` 命中 **0** |
| 9 | 真实评测（Round 6） | `.\scripts\eval-m2.ps1 -Round 6 -ReportPath "$env:TEMP\m2-g4r2\eval-round6.md"` | **PASS** | P 引用命中 **100.00%（74/74）**、P 无引用 **0（0/74）**、N 兜底 **100.00%（26/26）**、strict **100.00%（74/74）**、HTTP 失败 **0** · exit 0 |
| 10 | 业务 `/ai` E2E + 降级演练 | `.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure -ReportPath "$env:TEMP\m2-g4r2\e2e-r2.md"` | **PASS** | **5/5 用例 PASS** · 构建内嵌测试 459/0/0/0 · 8080 未触碰 · 18080/8081 已释放 · exit 0 |
| 11 | 红线/卫生（密钥、skip、H2、pom、OpenAPI） | grep / git / 构建回显 | **PASS** | 见 §7 |
| 12 | 测试数核对（459 / 256 / 404） | surefire XML 汇总 + vitest | **一致** | 459（73 类）/ 256（43 类）/ 404（55 文件），与任务预期**完全一致** |

**建议：可进入 G6（交付审查）；G7 人类签收前必须完成 §8 的 G7 前置项（语料/P 集人工抽检、FAQ 运营内容、风险书面接受），且 M2-MAJ-04 仍只部分闭环。**

---

## 1. 环境与基线

### 1.1 基线记录（原文回显）

```powershell
PS> git rev-parse HEAD
a3d6e7b2329fc101ebbf0040e0877316b62e24ad
PS> git status --porcelain
（空 —— 干净）
PS> git log --oneline -5
a3d6e7b [AI] docs: add g5 business fix evidence
28b1625 [AI] fix: extend ai chat request timeout
16b8b1c [AI] fix: async rag sync and allow reingest
a290c25 [AI] fix: robust intent fallback and scoped cache
6fe5b20 [AI] docs: record m2 g4/g5 gate findings
```

- OS：Windows 11 家庭中文版，Build 22631；Maven wrapper **3.9.9**（根与 ai-service 的 `distributionUrl` 一致）。
- 构建环境（`. .\scripts\mvn-env.ps1` 后）：`loaded .env.local keys: 20`；`JAVA_HOME=D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`；node v20.19.6 / npm 10.8.2。
- 端口预检：**8080 = LISTENING（他人实例，全程未触碰）**；8081 / 18080 = 空闲；MySQL 3306 / Redis 6379 / PostgreSQL 5432 = OPEN。

### 1.2 工作区并发说明（非本 Agent 写入）

- 开始验证时 `git status` 为空（干净）。验证期间（**23:00:36** 创建）并行运行的 **G5 Round 2 审查 Agent** 新增了未跟踪文件 `docs/reviews/M2-review-r2.md`（41,818 B）。该文件**不是本 Agent 写入**，本 Agent 未修改/删除它；本报告所有结论均来自本 Agent 独立重跑与只读检查，不依赖该文件内容。
- 因此 E2E 内嵌 git 快照显示「HEAD=a3d6e7b，未提交改动 1 条」，即上述并行文件；**我的验证命令全部在代码/测试/配置未变的前提下执行**（该文件仅 docs，不参与构建）。
- 本 Agent 唯一写入：`docs/evidence/M2-g4-verification-r2.md`（本文件）。

### 1.3 证据与日志路径（均在仓库外）

```text
临时目录：C:\Users\byp\AppData\Local\Temp\m2-g4r2\
  biz-1-clean-compile.log / biz-2-test.log / biz-3-verify.log / biz-4-clean-package.log
  ai-service-clean-verify.log
  fe-1-type-check.log / fe-2-test.log / fe-3-build.log
  eval-round6.console.log / eval-round6.md      ← Round 6 脚本报告（未写入仓库）
  e2e-r2.console.log / e2e-r2.md                ← E2E 脚本报告（未写入仓库）
评测原始 JSON：C:\Users\byp\AppData\Local\Temp\m2-eval\results-round6-20261203-225651.json
E2E 原始响应：C:\Users\byp\AppData\Local\Temp\m2-e2e\e2e-responses-20261203-230612.json
```

---

## 2. 业务单体五条命令（真实执行，未使用 `-DskipTests`）

执行方式：干净 `pwsh` 进程 → `. .\scripts\mvn-env.ps1` → 依次运行（同一条命令链，任一步失败即中止）。**四个 Maven 步骤全部 exit 0 / BUILD SUCCESS / 0 fail / 0 error / 0 skip。**

### 2.1 `.\mvnw.cmd clean compile`

```text
=== BUSINESS 1-clean-compile exit=0 elapsed=17s ===
[INFO] Reactor Build Order: ...
[INFO] BUILD SUCCESS
[INFO] Total time:  15.064 s
[INFO] Finished at: 2026-12-03T22:53:50+08:00
```

### 2.2 `.\mvnw.cmd test`

```text
=== BUSINESS 2-test exit=0 elapsed=71s ===
[INFO] Tests run: 459, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  01:07 min
```

- surefire XML 汇总：**73 个测试类 / 459 tests / 0 failures / 0 errors / 0 skipped**（与 expected 459 一致；G4 r1 基线 449，G5 修复轮净增 10）。
- 关键类含：`RagAdminApiContractTest`（14）、`RagSyncHookIntegrationTest`（8）、`RagSyncDispatcherTest`（5，新增）、`RagDocumentPagingExplainTest`（5）、`OpenApiConsistencyTest`（1）、`ArchitectureTest`（11）等，全部 0 fail。

### 2.3 `.\mvnw.cmd verify`

```text
=== BUSINESS 3-verify exit=0 elapsed=45s ===
[INFO] Tests run: 459, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: ...\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  43.325 s
```

### 2.4 `.\mvnw.cmd clean package`

```text
=== BUSINESS 4-clean-package exit=0 elapsed=56s ===
[INFO] Tests run: 459, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: ...\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  54.875 s
```

- 产物：`campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar`，**63,241,946 B（60.31 MB）**，2026-12-03 22:56:43。
- 失败扫描：4 个日志中 `BUILD FAILURE` / `Failures: [1-9]` / `Errors: [1-9]` / `Skipped: [1-9]` / `[ERROR]` 命中 **0**。

---

## 3. ai-service 独立构建（第 5 条验证命令）

```powershell
cd ai-service
.\mvnw.cmd clean verify
```

```text
=== AI-SERVICE clean verify exit=0 elapsed=80s ===
[INFO] Tests run: 256, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: ...\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  01:18 min
```

- surefire XML 汇总：**43 个测试类 / 256 tests / 0 failures / 0 errors / 0 skipped**（expected 256 一致；G4 r1 基线 247，净增 9）。
- 产物：`ai-service/target/ai-service-0.1.0-SNAPSHOT.jar`，**100,209,242 B（95.57 MB）**，2026-12-03 22:54:53。
- 日志中 `WARN` 行仅来自故意触发的降级路径（如 Fake 嵌入失败、参数校验 1001），`ERROR` 0；`Skipped: [1-9]` 0 命中。

---

## 4. 前端（`cd frontend`）

| 命令 | 结果 | 回显 |
| --- | --- | --- |
| `npm run type-check` | **PASS** | exit 0；仅打印脚本头，无任何 TS 错误（13 s） |
| `npm run test` | **PASS** | exit 0；`Test Files 55 passed (55)`；`Tests 404 passed (404)`；Duration 37.54 s（55 个 `.spec.ts`） |
| `npm run build` | **PASS** | exit 0；`vue-tsc --noEmit && vite build`；`✓ built in 1.40s` |

- dist：**93 个文件**（58 `.js` / 33 `.css` / 1 `.html` / 1 `.svg`）；构建日志 gzip 行 **92 条**，gzip 合计 **350.35 kB**（G4 r1 350.24 kB，量级一致）。
- `mock-pay` / `mockPay` 在 dist 的 js 中命中 **0**（dist 中无 mock 命名的产物）。
- 前端测试数 399（G4 r1）→ **404**（+5），与 G5 MAJ-05 修复的 5 个超时用例吻合（见 §6.5）。

---

## 5. 真实评测独立复跑（Round 6）

### 5.1 命令与说明

```powershell
.\scripts\eval-m2.ps1 -Round 6 -ReportPath "$env:TEMP\m2-g4r2\eval-round6.md"
```

- 脚本行为：dot-source `mvn-env.ps1` → 评测集自检 → 启动**本次新构建**的 ai-service jar（local profile / **8081**，启动 11s，签名 `GET /internal/v1/health` status=UP）→ 逐条真实签名调用 `POST /internal/v1/chat`（DashScope **qwen-plus** + `text-embedding-v3` 1024 维）→ 停止本次启动的进程（8081 已释放，8080 未触碰）→ 输出报告/JSON。
- 执行时间：2026-12-03 22:56:51 → 23:05:56（启动 11s + 评测 532s）；**exit 0**。

### 5.2 门禁指标（对照 M2-eval-set §1.1）

| 指标 | 目标 | 实测 | 判定 |
| --- | --- | --- | --- |
| P 集引用命中率（primary，title 全等） | ≥ 90% | **100.00%（74/74）** | ✅ PASS |
| P 集无引用率 | = 0 | **0.00%（0/74）** | ✅ PASS |
| N 集兜底正确率 | ≥ 90% | **100.00%（26/26）** | ✅ PASS |
| 综合判定 | — | gates.all_pass = **true** | ✅ PASS |

- **strict 引用命中率（G5 增强，辅助，不参与门禁）：100.00%（74/74）**（title 全等 + 期望 chunk/answer 关键词命中 snippet/answer）。
- P 集按课程 primary/strict 全部 100%：course1 13/13、course2 12/12、course3 12/12、course4 12/12、course5 13/13、course6 12/12。
- N 集兜底类型：`FAQ=0`、`NONE=26`（分类 content-depth/course-fit/resource-support/structure-pace/update-service/value-advance 各 5/5/5/6/2/3 全正确）。
- **HTTP 失败 0 条**；请求体/响应 `traceId` 一致 **100/100**；ai-service 日志：`answered=74`、fallback（LOW_SIMILARITY/NO_CITATION/MODEL_FAILED/RETRIEVAL_FAILED）=0、lowconfCacheHit=0、WARN=1 / ERROR=0。
- 辅助指标：P 集 answer 关键词(≥2) 命中率 **68.92%（51/74）**、任一命中 95.95%；该指标**不是门禁**（G4 r1 已说明，其口径偏严）。

### 5.3 延迟（客户端端到端）

| 集合 | P50 | P95 |
| --- | --- | --- |
| P（可答） | 6814 ms | **11418 ms** |
| N（不可答/兜底） | 6 ms | 9 ms |
| 全部 | 5970 ms | 10724 ms |

单条最长 **14660 ms**（course3 一条 P），仍在业务 read 25s / 前端 30s 预算内；服务端延迟 P50=6810 / P95=11412 ms（与客户端基本一致）。

### 5.4 语料/配置留证（脚本内置 + 独立只读 DB 实测）

```text
语料实测（PG/pgvector）：ACTIVE 文档 6，chunk 合计 63，version 1–1
逐课程 course1=11，course2=10，course3=10，course4=10，course5=12，course6=10
模型/embedding：qwen-plus / text-embedding-v3（1024 维）
检索参数：topK=5，similarity-threshold=0.5，ef_search=40，chunk=800/overlap=100
```

### 5.5 评测集自检（脚本内置，9/9 PASS）

条数（总/P/N=100/74/26）、ID 唯一、P 标题与 README/清单/语料 H1 逐字节一致、P 的 chunk_keywords 语料字面命中、P 6 门课分布均衡（13/12/12/12/13/12）、P 题型覆盖 5 类、N 分类覆盖 6 类、P citations_required=true 74/74、N citations_required=false 且允许 FAQ/NONE 26/26 —— **全部 PASS**。

### 5.6 与 Round 5（仓库旧报告）对比

| 指标 | Round 5（仓库） | Round 6（本次独立） |
| --- | --- | --- |
| P 引用命中 | 100.00%（74/74） | **100.00%（74/74）** |
| P 无引用 | 0 | **0** |
| N 兜底 | 100.00%（26/26） | **100.00%（26/26）** |
| strict 引用命中 | 100.00% | **100.00%** |
| P 综合 pass（含 answer 关键词） | 66.22%（49/74） | 68.92%（51/74） |
| P P95 / 单条最长 | 11304 ms / 14406 ms | 11418 ms / 14660 ms |

结论：Round 6 与 G5 修复轮证据量级一致、略优，**无回归**；差异可归因于 DashScope 生成随机性与关键词判定的辅助口径。

---

## 6. 业务 `/ai` E2E 独立复跑（含降级/恢复演练）

### 6.1 命令与环境约束

```powershell
.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure -ReportPath "$env:TEMP\m2-g4r2\e2e-r2.md"
```

- **确认无临时超时覆盖**：本次干净 shell 中 `Get-ChildItem Env: | ? Name -match 'AI_|READ_TIMEOUT'` **无任何匹配**；`.env.local` 键清单不含 `AI_READ_TIMEOUT_MS`；脚本内未设置覆盖；业务 `application.yml` 默认 `read-timeout-ms: ${AI_READ_TIMEOUT_MS:25000}`（25s）。因此本次 5/5 为**默认配置**下的真实结果（区别于历史证据中使用 `AI_READ_TIMEOUT_MS=20000` 覆盖的调试跑）。
- 脚本自建：`.\mvnw.cmd -pl campuslearn-core clean package`（全测试，禁止 skip）→ 启动 ai-service（local/8081）+ 业务单体（local/**18080**）→ 真实 HTTP 用例 → finally 清理本脚本启动的进程并按 PID 停止。
- 执行时间：2026-12-03 23:06:12 → 23:07:53（101s）；**exit 0（-FailOnCaseFailure 未触发）**。

### 6.2 结果

```text
构建结果：exit=0，BUILD SUCCESS=True，耗时 56s
测试汇总：Tests run: 459, Failures: 0, Errors: 0, Skipped: 0
业务 jar：campuslearn-core-0.1.0-SNAPSHOT.jar（60.3 MB，构建于 2026-12-03 23:07:09）
ai-service 就绪（10s）：签名 health status=UP，postgres=UP，pgvector=UP，redis=UP，dashscope configured=True
业务单体就绪（9s）：/actuator/health status=UP，公网地址 http://127.0.0.1:18080
登录 teacher_dev：userId=4 role=TEACHER token=<redacted len=32>
学习档案：共 2 门；course2 已开通=True（获取路径=none）
[E2E-1] 正常答疑（courseId=2，P 集问题） → HTTP=200 code=0 PASS traceId=a36425070c4e4539
[E2E-2] 低置信问题（今天天气怎么样） → HTTP=200 code=0 PASS traceId=e5becef5bf2e43f5
[E2E-3] AI 服务停机降级（AI_BUSY） → HTTP=200 code=0 PASS traceId=8ff76c9afb704648
[E2E-4] AI 停机时业务核心接口 → HTTP=200 code=0 PASS traceId=a28f1046d8eb44ba
[E2E-R] 恢复演练（重启 ai-service 后可调用） → HTTP=200 code=0 PASS traceId=d8286d1ae5794fa5
清理结果：18080=CLOSED，8081=CLOSED，8080 监听（未被本脚本触碰）=True
完成：用例 5/5 PASS，构建=True，测试=459；失败明细见报告。
```

**5/5 PASS**，关键字段独立核对：

| 用例 | 关键字段（来自真实 HTTP 响应） |
| --- | --- |
| E2E-1 正常答疑 | `fallback=false`、`fallbackType=NONE`、`citations=1`（title=`数据结构与算法（校招强化） · 知识库讲义`、similarity=0.6591）、`model=qwen-plus`、`confidence=0.66`、`server_latency_ms=5400` |
| E2E-2 低置信 | `fallback=true`、`fallbackType=NONE`、`citations=[]`、`confidence=0.36`、answer=「未找到可靠内容，建议联系教师。」（FAQ 库为空时允许） |
| E2E-3 AI_BUSY 降级 | HTTP **200**（非 5xx）、`fallback=true`、`fallbackType=AI_BUSY`、`citations=[]`、`hotCourses=5` 条、`circuitState=CLOSED` |
| E2E-4 核心接口 | ai-service 停机时 `GET /api/v1/courses` → HTTP 200、`records=5`（AI 故障不拖垮主站） |
| E2E-R 恢复 | ai-service 重启 9s 后签名 health 通过，`POST /api/v1/ai/chat` → HTTP 200、`fallback=false`、`citations=1` |

### 6.3 端口/进程清理与 8080 未触碰

- 运行前：8080=LISTENING（他人），8081/18080=空闲；运行后：**8081=CLOSED、18080=CLOSED、8080=LISTENING（未变，未触碰）**。
- 独立复核 `Get-CimInstance Win32_Process Name='java.exe'`：仅剩 8080 他人实例（PID 11664，18:08 启动）与一个既有 Maven 进程（PID 48124，17:43 启动），**无本 Agent 验证过程遗留的 8081/18080 进程**。
- E2E 报告中的 git 快照：`HEAD=a3d6e7b，未提交改动 1 条` = 并行 G5 r2 审查 Agent 的未跟踪 `docs/reviews/M2-review-r2.md`（见 §1.2），与本 Agent 无关。

### 6.4 观察到的问题（minor，文档类）

- E2E 脚本生成报告的「§8 未决项与风险」含**静态模板残留** R-1/R-2（称 `ChatPromptBuilder` 源码级阻塞、P 集引用命中率 0%）。该文本来自脚本固定字符串（`scripts/e2e-m2-chat.ps1:1040-1041`），与本次实测（E2E-1 有引用、P 引用 74/74）**不符**，属脚本报告模板未更新（不影响用例判定，但会误导报告读者）。建议在 G6/G8 前更新脚本模板。
- R-3（FAQ 库为空）本次实测仍成立：`faq_entries` 表 **0 行**（只读 SQL 实测），N 集全为 `NONE` 兜底 —— 属允许口径，但 FAQ 类型的兜底文案/关键字在 M2 从未被真实评测过。

---

## 7. G5 修复行为专项抽查（只读/运行测试，未改代码）

### 7.1 MAJ-01：咨询意图检测未见正/负例

- 实现：`ai-service/src/main/java/com/campuslearn/ai/chat/intent/ConsultationIntentDetector.java` 已由"关键词/正则硬命中"重写为**可解释评分模型**：服务信号得分 − 技术词抑制（`TECH_PENALTY_CAP=3`）≥ `DECISION_THRESHOLD=5` 判定为咨询；`evaluate()` 返回分数/命中标签，`isConsultation()` 为薄封装。
- 测试：`ConsultationIntentDetectorTest` 在 clean verify 中 **6/6 PASS**（surefire：tests=6, failures=0, errors=0, skipped=0），覆盖：
  1. 评测集 N 集 **26/26 命中**（真实评测集原文）；
  2. 评测集 P 集 **74/74 不误判**；
  3. **未见正例 28 条召回 ≥90%**（注释标注 G5 基线 2/25=8%）；
  4. **未见技术负例 26 条误判率 ≤5%**（注释标注 G5 基线 7/21=33%；含 r1 审查列出的 7 条误判例 + 5 条指定示例）；
  5. 可解释性（技术词抑制、扣分封顶不误杀含 Windows/Mac/Linux 的合法咨询）；
  6. 规则边界（null/空白 0 分，强信号/上下文/技术/总规则数下限断言，规则集中维护）。
- 代码侧补充证据：ChatService 在缓存/检索/模型前短路（`isConsultation` → FAQ/NONE 兜底），且该分支不写低置信质量数据/缓存。
- **残余风险**：detector 仍为规则模型；未见正/负例集现已入仓（可被后续调参），"规则拟定前构造"的声明无法由外部验证者独立证明；N 门禁（26/26）实质仍由该规则短路保证，未度量通用低置信判别能力（r1 MAJ-04/MAJ-01 残余）。

### 7.2 MAJ-06：低置信缓存 scope key

- 实现：`LowConfidenceCache` 的 key 规则为
  - 指定课程：`ai:lowconf:{courseId}:{sha256(normalized question)}`（T2.7 口径不变）；
  - 未指定课程：`ai:lowconf:global:{scopeHash}:{sha256(normalized question)}`，`scopeHash = sha256(sorted distinct accessibleCourseIds 逗号连接)` 前 16 位 hex。
  `ChatService` 读写均传入 `accessibleCourseIds`，使缓存 FAQ 与选择 FAQ 的可访问范围一致（MAJ-06 的跨课程 FAQ 泄露路径被切断）。
- 测试（clean verify 全绿）：
  - `LowConfidenceCacheTest` **11/11 PASS**：有/无 courseId key 格式、scopeHash 排序去重与范围隔离（不同范围 → 不同 key）、问题归一化、JSON 往返、TTL 来自配置（仅 GET/SETEX）、损坏值/Redis 异常降级、开关关闭不触达 Redis、缓存值不含 user/trace/session 等敏感字段；
  - `LowConfidenceCacheIntegrationTest` **7/7 PASS**（真实 Redis db1）：scope 隔离与读写真实行为；
  - `ChatServiceTest` **18/18 PASS**，含 `lowConfidenceCacheUsesAccessibleScopeWhenCourseIdAbsent`（无 courseId 时 get/put 均携带 accessible 列表）及缓存命中/写失败/读失败降级等。
- **残余风险**：缓存 TTL 内不感知 FAQ 运营变更（设计如此）；无 courseId 且可访问范围不同的用户之间已隔离，但"同 scope 不同用户"共享 FAQ 属允许范围（FAQ 为课程级运营内容）。

### 7.3 MAJ-02：业务删除后重入（RAG 删除→重新入库）

- 实现：`V11__rag_document_reingest.sql` 删除 `uk_course_doc_file`，新增生成列 `active_file_id = IF(deleted=0, file_id, NULL)` + 唯一索引 `uk_course_doc_active_file(course_id, active_file_id)`（软删行 NULL 不冲突，保留审计行）+ 普通索引 `idx_course_docs_course_file(course_id, file_id)`；`RagCourseDocumentServiceImpl.prepareIngest` 改为"只复用未删行；无未删行则插入新行（新 documentId）"，并发唯一键冲突回查复用。
- 测试（业务 test/verify 全绿，真实 MySQL）：
  - `RagAdminApiContractTest#reIngestAfterDeleteCreatesNewDocumentId`（类 14/14 PASS）：首入→删除（软删 + 异步内部删除 `timeout(3000)`）→再次入库返回**新 documentId**、内部 `RagIngestCommand.documentId` 为新 id、旧 DELETED 行标题/hash/任务 id 原样、未删重复入库仍幂等（同课程+文件总行数 2、未删行 1）。
  - `RagDocumentPagingExplainTest` 5/5 PASS：V11 结构断言 + `prepareIngest` 查询 EXPLAIN。
  - 既有 `repeatedIngestReusesSameBusinessDocument` 保持全绿。
- 契约：`RagCourseDocumentApi.prepareIngest` Javadoc 已同步"未删复用、已删新建"语义。
- **残余风险**：每轮重入会累积一条历史 DELETED 行；删除↔在途入库窄竞态（r1 MIN-02）未修；RAG admin/FAQ **无真实 HTTP 全链路 E2E**（r1 MIN-14），本次 E2E 仅覆盖 `/ai/chat`；ai-service 侧旧 DELETED documentId 的 3001 语义保持（业务侧已不再复用）。

### 7.4 MAJ-03：异步同步（RAG 同步钩子不阻塞主接口）

- 实现：`RagSyncDispatcher`（新增，business 侧）用**有界线程池**（`app.ai.sync.pool-size/queue-capacity`，守护线程，AbortPolicy）+ **虚拟线程承载远程调用** + `join(timeout-ms)` 有界超时 + traceId 透传，失败/超时/队列满/disabled 均只 warn、不重试、不回压主业务线程；`RagSyncListener`（AFTER_COMMIT）只提交任务立即返回；`RagAdminServiceImpl` 删除路径同样异步提交。
- 测试（业务 test/verify 全绿）：
  - `RagSyncDispatcherTest`（新增）**5/5 PASS**：提交立即返回且最终调用、远程失败只 warn、慢调用受 timeout 约束、队列满拒绝不阻塞、enabled=false 丢弃；
  - `RagSyncHookIntegrationTest` **8/8 PASS**，含 **2 条 ai-service 挂起（mock 客户端 `Thread.sleep(3000)`）非阻塞时序用例**：课程下架 / 文档删除接口返回耗时断言 **< `NON_BLOCKING_MAX_MILLIS = 1500ms`**，且客户端最终被调用（`verify(timeout(5000))`）；
  - `RagAdminApiContractTest` 删除用例改为异步断言（`timeout(3000)`）。
- **残余风险**：**异步尽力、无 outbox/重试/对账**——进程崩溃、队列满、超时均会丢失同步（SLO 语义变更），r1 MAJ-03 已登记由 G7 书面接受；MIN-13（PENDING 崩溃窗口）、MIN-02（删除竞态）未闭环；集成测试用 mock 客户端模拟挂起，非真实 ai-service 慢响应联调。

### 7.5 MAJ-05：前端 AI 答疑 timeout 30s

- 实现：`frontend/src/api/ai.ts` 新增 `AI_CHAT_TIMEOUT_MS = 30_000`，`postAiChat` 通过单请求 `timeout` 覆写（全局 axios 默认仍为 `REQUEST_TIMEOUT_MS = 15_000`，未改）；`errors.ts`/`http.ts` 将 Axios `ECONNABORTED`/`ETIMEDOUT` 细分为友好「请求超时」文案（不暴露技术细节，沿用 `NETWORK_ERROR_CODE`，不新增契约错误码）。
- 测试（本次 `npm run test` 全绿，404/55）：新增 5 用例全部在运行记录中通过：
  - `src/api/ai.spec.ts` L131「单请求超时 30s：覆盖全局 15s 且 > 业务 25s」、L254「ECONNABORTED 友好文案」；
  - `src/api/http.spec.ts` L182「ECONNABORTED→友好超时文案+isTimeout」、L198「Node http 适配器 ETIMEDOUT 同样细分」；
  - `src/views/ai/aiChat.spec.ts` L210「超时展示『请求超时』而非『网络异常』，不露技术细节」。
- 超时层级：前端 30s > 业务→AI read 25s > ai-service→DashScope read 20s，倒挂已消除。
- **残余风险**：jsdom 单测只断言 `config.timeout` 与错误归一；"真实浏览器下 16–20s 慢回答仍成功展示"需真实联调验证（未在本次 E2E 覆盖）。

---

## 8. 卫生 / 红线检查

| 检查项 | 结果 | 证据 |
| --- | --- | --- |
| git 工作区 | **PASS（解释性说明）** | 开始 `git status` 为空；验证期间并行 Agent 新增未跟踪 `docs/reviews/M2-review-r2.md`（非本 Agent 写入）；本 Agent 仅新增本证据文件；无代码/测试/配置修改（`git diff` 为空） |
| 密钥/密码（RED-06） | **PASS** | `git grep -nE 'sk-[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{16}'`（代码/配置，排除 docs/*.md）= **0 命中**；无硬编码 `*_PASSWORD/_KEY/_SECRET` 赋值；`.env.local` 未被跟踪且被 `.gitignore` 第 16–18 行忽略；所有密钥经环境变量注入、日志不打印 |
| 跳过测试（RED-05） | **PASS** | 全仓 grep `-DskipTests`/`skipTests`：仅 `scripts/e2e-m2-chat.ps1:900` 报告文字「禁止 -DskipTests」；所有构建/测试命令均未带 skip；`@Disabled`/`junit.*Disabled` **0 命中**；0 skipped 由 surefire 回显证实 |
| H2 模拟（AGENTS 测试纪律） | **PASS** | 全仓 grep `jdbc:h2`/`com.h2database` **0 命中**；`<h2>` 命中均为前端 HTML 标签；集成测试注释明确"禁止 H2"，实际连接真实 MySQL/PG/Redis |
| pom parent/JDK/主版本（AGENTS §2） | **PASS** | `git diff 0462fe2..HEAD -- '*.xml'` **为空**（G5 修复轮未改任何 pom）；根 pom parent `spring-boot-starter-parent 3.3.13`、`java.version=21`；MyBatis-Plus 3.5.19、Spring AI Alibaba 1.0.0-M6.1、Resilience4j 2.2.0 均未变更 |
| OpenAPI 一致性 | **PASS** | `OpenApiConsistencyTest`（业务 `@SpringBootTest`，双向校验 yaml↔Controller 路径+方法）在 459 中 **1/1 PASS**（surefire XML：tests=1 failures=0 errors=0 skipped=0） |
| 8080 他人实例 | **PASS** | 验证前后均 LISTENING；所有命令未连接/启停 8080；E2E/评测均用 18080/8081 |
| 端口/进程清理 | **PASS** | 运行后 8081/18080 CLOSED、8080 LISTENING；无本 Agent 遗留 java 进程 |
| 环境变量覆盖 | **PASS** | 本次 shell 无 `AI_*`/`READ_TIMEOUT` 覆盖；`.env.local` 无 `AI_READ_TIMEOUT_MS`；脚本未覆盖；业务 yml 默认 25s |
| 仓库证据文件保护 | **PASS** | 评测/E2E 报告均 `-ReportPath` 重定向 `%TEMP%`；`git diff -- docs/evidence/M2-eval-report.md docs/evidence/M2-e2e.md` 为空 |

---

## 9. 测试总数核对

| 组件 | 本次实测 | 任务预期 | 一致性 |
| --- | --- | --- | --- |
| 业务单体（`campuslearn-core`） | **459**（73 类，0/0/0） | 459 | ✅ |
| ai-service | **256**（43 类，0/0/0） | 256 | ✅ |
| 前端（Vitest） | **404**（55 文件，0 fail） | 55 files / 404 tests | ✅ |
| E2E 内嵌业务构建 | **459**（0/0/0） | — | ✅ 与主构建一致 |
| 合计（三组件） | **1119** | — | — |

- 增量与 G5 修复轮相符：业务 449→459（+10）、ai-service 247→256（+9）、前端 399→404（+5）。
- 全流程 **0 fail / 0 error / 0 skip**；`-DskipTests` 0 处。

---

## 10. 残余风险（G6/G7 需知悉）

| # | 风险 | 影响 | 建议/责任 |
| --- | --- | --- | --- |
| R-1 | **语料与 P 集人工抽检未完成**（r1 MAJ-04 仅部分闭环：strict/per-course 指标已加，人工抽检仍缺） | 100% 门禁建立在未人工抽检的 Agent 生成语料/题目上 | **G7 人类前置**：抽检 docs/kb 6 篇 + P 集 ≥30 条并留证；若修订需重新 seed + 重跑评测 |
| R-2 | **FAQ 运营内容为空**（本次只读实测 `faq_entries` = 0 行） | N 集全部 `NONE` 兜底；`FAQ` 类型兜底与 FAQ 关键词从未被真实评测 | G7 前运营补 FAQ 后复跑评测（脚本已支持） |
| R-3 | **咨询意图为规则模型且未见集已入仓**（N 门禁由规则短路保证） | 未见表述误判/漏判风险仍在；无法独立证明"盲测" | G7 书面接受并登记 decisions；后续建独立 holdout 集 |
| R-4 | **P 集 answer 关键词（≥2）辅助命中率 68.92%**（任一命中 95.95%） | 回答内容对期望知识点的覆盖仍不足；非门禁 | 记录为质量演进指标；人工抽检验证答案质量 |
| R-5 | **延迟尾部**：P95 11418 ms、单条最长 14660 ms（真实 DashScope） | 慢回答体验与前端 30s 预算（已对齐）；无并发/压测数据 | G7 知悉；如要求 SLO 需压测与限流验证 |
| R-6 | **异步 RAG 同步无 outbox/重试/对账**（MAJ-03 修复为"异步尽力"） | 进程崩溃/队列满/超时会丢同步；T+1min/T+5min SLO 语义变更 | G7 书面接受；建议后续加轻量对账 |
| R-7 | **删除↔在途入库竞态（r1 MIN-02）、PENDING 崩溃窗口（MIN-13）未修** | 极低概率检索到已删文档 / 业务行永久 PENDING | G7 接受或后续迭代修复 |
| R-8 | **检索失败仍写低置信缓存/质量数据（r1 MIN-01）未修**（`isLowConfidenceQualitySignal` 对 CLOSED 状态下的 RETRIEVAL_FAILED 仍为 true） | 依赖瞬时故障可能被缓存 10min（可用性风险） | 后续 minor 修复（不阻塞 M2） |
| R-9 | **RAG admin/FAQ 无真实 HTTP 全链路 E2E（r1 MIN-14）、前端无真实浏览器 E2E** | 跨服务真实链路（签名客户端 → 运行中 ai-service）仍未联调；超时行为仅 jsdom 单测 | G7 接受或补联调；本次 E2E 覆盖 `/ai/chat` 主链路 |
| R-10 | **契约/文档漂移**：超时口径（MIN-04）、§12.2 指标（MIN-06）、fileType PPTX（MIN-08）、health 字段（MIN-09）、§8.3 列表语义（MIN-11） | 文档与实现不一致 | G8 前回填（只加不删） |
| R-11 | **真实 OSS 未验证**：语料 seed/评测走本地 PG/pgvector，未走真实 OSS 上传→下载→解析→入库全链路 | 对象存储鉴权/网络路径风险未验证 | G7/G8 联调（需 OSS 环境） |
| R-12 | **Testcontainers/Docker 未使用**：集成测试依赖本机真实 MySQL 8/Redis 7/PG 18/pgvector 0.8.7（非容器），无 Docker CLI | CI 可移植性/一条命令复现性未证明 | 记录环境限制；CI 搭建时再评估 |
| R-13 | **E2E 脚本报告模板残留旧 R-1/R-2 文本**（称 ChatPromptBuilder 阻塞、P 命中 0%，与当前实测矛盾） | 报告读者可能误读 | G6/G8 更新 `scripts/e2e-m2-chat.ps1:1036-1044` 静态文本（不影响门禁） |
| R-14 | **验证期间存在并行写入者**（G5 r2 审查 Agent 新建 docs/reviews/M2-review-r2.md） | 未影响构建/测试（仅 docs）；最终工作区将含该未跟踪文件，Git 快照如记录 | Lead 在 G6 合并前确认工作区归属 |

---

## 11. 验证边界与声明

- 本 Agent **未参与** M2 编码、G5 修复、测试与证据编写；本报告全部数字来自**独立干净 shell 重跑**或**只读代码/产物检查**。
- 未修改任何代码/测试/配置/脚本/契约；未 `git add/commit/checkout`；未删除或跳过测试；未触碰 8080；仓库内唯一新增文件是本证据。
- 评测/E2E 的脚本报告被重定向至 `%TEMP%`，仓库内旧 `M2-eval-report.md` / `M2-e2e.md` 保持 HEAD 版本不变（`git diff` 为空），故本报告引用的是本次独立产出的原始回显。
- 唯一"外部数据"：并行 G5 r2 审查 Agent 的 `docs/reviews/M2-review-r2.md` —— 仅作为工作区环境事实记录，未作为本报告证据来源。

## 12. 结论

**Verdict: PASS WITH RISKS**（0 blocking / 0 本次新发现 major）

- 所有必做验证均通过且数字与预期一致：业务 **459**（0/0/0）、ai-service **256**（0/0/0）、前端 **404/55**（0 fail）、评测 Round 6 门禁 **P 引用 100% / 无引用 0 / N 兜底 100% / strict 100% / 0 HTTP 失败**、E2E **5/5 PASS**（默认配置、8080 未触碰、端口已清理）。
- G5 修复的 5 项代码侧 major（MAJ-01/02/03/05/06）经独立测试/只读核对**均已闭环并有回归测试**；MAJ-04 仍只部分闭环（人工抽检属人类阻塞）。
- **可进入 G6（交付审查）**；**G7 人类签收前**须完成：语料/P 集人工抽检（R-1）、FAQ 运营内容补齐后复跑评测（R-2）、对 R-3~R-12 的书面接受与契约回填计划（G8）。

---

### 附：复现命令

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
cd ai-service; .\mvnw.cmd clean verify
cd ..\frontend; npm run type-check; npm run test; npm run build
cd ..
.\scripts\eval-m2.ps1 -Round 6 -ReportPath "$env:TEMP\m2-g4r2\eval-round6.md"
.\scripts\e2e-m2-chat.ps1 -FailOnCaseFailure -ReportPath "$env:TEMP\m2-g4r2\e2e-r2.md"
```
