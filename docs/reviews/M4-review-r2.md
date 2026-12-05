# M4 硬化答辩 — 独立复审记录（G5 Round 2）

> 审查人：**独立复审 Agent（M4 G5 r2）**，未参与 M4 编码、未参与 r1 之后的任何修复/打包，独立上下文。
> 审查时间：2026-12-05 21:14–21:22（Asia/Shanghai）；基线 **HEAD `9db6497`**（`docs: close m4 g5 majors and add demo docs`）。
> 复审范围：`git diff 8f9e1a8..9db6497`（3 commits / 15 files / +2585 / −458），即 r1 之后的修复轮；另核对 gitignored 交付物
> （`delivery/*.zip`、`delivery/README.md`）与 `%TEMP%` 原始证据。修复轮提交：`848a0c8` perf/drill 脚本（2 文件）、`2749b76` 交付打包脚本（1 文件）、`9db6497` 文档/证据/演示材料（12 文件），提交时间均 21:13:16。
> 方法：**只读静态审查 + 独立复算**（源码/脚本逐行核对；独立重算 4 个 zip 的 SHA256/条目/MANIFEST/禁项/密钥；独立解析 perf 原始样本 JSON 按 nearest-rank 重算分位；独立核对 `%TEMP%` 下构建/运行日志与当前 `target/` jar；`git show/archive/diff/status` 交叉核对包内文件与 HEAD）。**未运行任何构建/测试/E2E/打包（含 `-VerifyOnly` 脚本执行，改用独立片段复核）；未 `git add/commit/checkout`；未修改任何代码/测试/配置/脚本文档（本文件是唯一仓库写入，新建未跟踪文件）。**
> 工作区事实：审查开始/结束 `git status` 仅用户既有 2 项（`M CampusLearn_AI_PRD.md`、`D docs/resume/CampusLearnAI-resume.md`），本轮修复未触碰；`delivery/` 被 gitignore（4 个 zip + README 本地存在）；G4/G5 r2 记录已落盘。
> **结论：APPROVE WITH FINDINGS（0 blocking / 3 major / 8 minor / 3 nit；其中 1 个 major 为 r1 MAJ-05 残项，2 个为 r2 新发现）。**
> **可进入 G6（条件可）**；**不建议直接进入 G7**：G7 前须完成 M4 候选包重打/书面接受、README/process 对齐、错误码勘误与 G7 接受项签收。

---

## 0. 结论摘要

| 维度 | 结论 |
| --- | --- |
| MAJ-01 证据绑定当前 HEAD | **闭环**：两脚本默认全量构建，证据记录 full HEAD/提交时间/构建窗口/业务 622/ai 319/jar SHA256/端口；r2 独立重算原始样本分位、核对构建日志（622/319 BUILD SUCCESS）与 drill jar 哈希（与当前 `target/` 一致），**未发现 558/旧 HEAD 硬编码**、未发现偷样本；残余：perf 运行 jar SHA 已被后续 drill 构建覆盖（不可复验）、drill runbook 有 3 处硬编码 `8f9e1a8`、证据为修复 Agent 自跑（非 G4 正式复跑，但 G4 已独立全量跑过旧脚本） |
| MAJ-02 未实测诚实化 | **闭环（证据级）**：删除「推荐主响应仍 200」等正向声明；DR-3A/3B/3C 均标「未实测/未验证」，补齐代码依据/影响面/复现前提/注入与恢复/判据；fail-closed 结论与代码一致（会话/限流异常未捕获）；AC-M4-06 改「部分通过」并交 G7 接受——口径合理。**但**修正文本把统一错误码写成 `9999`（代码实为 `INTERNAL_ERROR=7001`，过滤器/容器层由 `UnifiedErrorController` 兜底），且「由 GlobalExceptionHandler 兜底」的机制对过滤器层不准确 → **NEW-MAJ-01** |
| MAJ-03 Testcontainers 偏离 | **闭环（G7 签收条件）**：偏差（代码/profile 未落地）已明确写入 G7 待签材料（`delivery/README.md` §8-1、包内 `BUILD-INFO.md`、答辩提纲）；确认无 Testcontainers 依赖、无 H2、无 `@Disabled`、5 次全量 Skipped=0（不静默 skip）。残余：spec/plan/decisions/`00-environment` 未回填「AC-M4-02 代码未落地」偏差 |
| MAJ-04 M4 交付包 | **闭环**：第 4 个 zip 存在且可独立复核（SHA256/条目/MANIFEST/禁项/密钥全一致），四包清单与 `delivery/README.md`/`release-delivery.md` 一致，M1.8/M2/M3 冻结包 SHA/大小/条目未变，包内占位/自引用/历史计数说明诚实。**但**候选包生成于 21:11:33、早于修复提交 21:13:16 → 包内含**修复前**的 M4-perf/M4-drills/脚本/根 README（旧证据仍写 558/BUILD SUCCESS=True/推荐主响应仍 200）；重打流程只有文字决策、打包脚本 M4 profile 硬编码基线 HEAD 且无 HEAD 保护 → **NEW-MAJ-02** |
| MAJ-05 演示/文档收尾 | **部分闭环**：演示脚本（5–10 分钟 10 分镜）与答辩提纲（架构/幂等/事务/RAG/韧性/推荐/门禁/限制/Q&A）质量高、可执行；交付 README 全面更新；spec/plan/process M4 行、根 README 计数（622）已更新。**但** r1 明确点名的根 README 旧口径（ai-service「工程待 G1 创建」、M2/M3「交付包待生成」、§测试现状 322/347、契约 v1.3.1）与 `01-process.md:104-106`「交付包待生成」仍未修 → **NEW-MAJ-03**；演示/答辩文档另含 r1 后已过期的「MAJ-01/02/03 待处置」「根 README/process 未更新」表述（MIN-R2-03） |
| 新风险/回归 | M4 包「候选快照」与修复后 HEAD 分裂（NEW-MAJ-02）；文档错误码（NEW-MAJ-01）；README/process 残旧（NEW-MAJ-03）；drill 脚本硬编码 HEAD；perf-run jar 不可复验；%TEMP% 证据易失；历史材料「未 commit」表述已过期。**未见产品代码/测试/契约/配置回归** |
| 红线/架构 | RED-01～07 全部 PASS（修复轮仅 docs/scripts/README；无 pom/ai-service/order/前端/测试/契约改动；无密钥；无 skip/`@Disabled`；脚本语法 0 错误） |
| 计数一致性 | 622/319/491/Playwright 5-5/4 zip 与 G4 回执、新证据、交付文档一致；根 README §测试现状与 process 旧行仍为历史数字（NEW-MAJ-03） |
| 可进入 G6 | **条件可**：0 blocking；前置 = 本报告 NEW-MAJ-01/03 低成本修正 + NEW-MAJ-02 路径决定 + G5 r2 记录入库；无需重跑产品构建（修复提交不含产品代码，G4 在 `8f9e1a8` 的回执对产品基线仍有效） |
| 可进入 G7 | **不建议直接进入**：G7 前须（a）重打 M4 包至最终 HEAD 或书面接受候选快照并披露包内旧证据；（b）修 README/process/9999；（c）签收 §6 接受项 |

---

## 1. 范围、基线与独立证据核对

### 1.1 审查范围

- `git diff 8f9e1a8..9db6497` 文件清单：`README.md`、`docs/01-process.md`、`docs/spec/M4-hardening.md`、`docs/plan/M4-tdd.md`、`docs/evidence/{M4-perf,M4-drills,release-delivery,self-M4-g5-fix,M4-g4-verification}.md`、`docs/demo/{M4-demo-script,M4-defense-outline}.md`、`docs/reviews/M4-review.md`（r1 报告入库）、`scripts/{perf-smoke,drill-ai-outage,package-delivery}.ps1`。
- **产品代码零变更**：`git diff --name-only 8f9e1a8..9db6497 -- 'campuslearn-core/src/**' 'ai-service/**' 'frontend/**' '*pom.xml' 'Implements.md' 'docs/openapi/**'` → 空；无测试文件变更、无 order 模块变更、无 Flyway/配置变更。修复轮可归类为「脚本 + 证据 + 文档 + 交付物」。
- 交付物（gitignored，不在 diff）：`delivery/CampusLearn-AI-{M1.8,M2,M3,M4}-20261205.zip` 4 个 + `delivery/README.md`（25,877 B，含 M4 行回填）。
- r1 报告为 `docs/reviews/M4-review.md`（本重复审其 5 项 major）。

### 1.2 关键证据独立核对（不采信自述）

| 项 | 独立核对方式 | 结果 |
| --- | --- | --- |
| 4 个交付包 SHA256/大小 | 自行 `Get-FileHash`（不复用脚本） | ✅ M1.8 `6cb8dfae…`/2,548,350；M2 `4a1da901…`/2,548,345；M3 `0e0c0d95…`/2,548,349；M4 `3e54b4d0…`/2,732,945；与 `delivery/README.md` §2、`release-delivery.md` §3/§6.1 完全一致 |
| M4 zip 结构/完整性 | 独立读取 zip：条目 937、压缩前求和 6,861,070（=证据值）、MANIFEST 936 行逐文件重算 | ✅ 缺失 0 / 哈希不一致 0 / 多余 0 / 格式错误 0；压缩前字节数与证据一致 |
| M4 zip 禁止项/密钥 | 独立扫描条目名与文本内容 | ✅ `.env*`/target/node_modules/dist/logs/.git/docs/resume/delivery*.zip/*.log|pid = 0；`sk-*`/AKIA/PEM = 0；绝对路径/`..` = 0 |
| 冻结包未被覆盖 | 3 个冻结 zip 的 SHA256/大小 + mtime | ✅ 与历史值相同，mtime 20:25:57/20:25:59/20:26:00（修复窗口前），**未重打包** |
| M4 zip 内容来源 | 对 `git archive 8f9e1a8` 与 zip 内同名条目逐文件 SHA256 比对；独立片段重算包内 `BUILD-INFO.md`=`9767a28f…`、包内 `delivery/README.md`=`2488d293…`/24,892 B（=release-delivery §6.7） | ✅ 包主体=8f9e1a8 提交快照 + 6 个白名单工作区文件；白名单文件（打包脚本 `dea0c44c…`、两份 demo、G4 回执、r1 报告）与当前 HEAD/工作区一致；**用户未提交 PRD 修改/delivery resume 删除状态未入包**（包内 PRD=HEAD 版本，与当前 HEAD 归档逐字节一致） |
| M4 zip 白名单声明 | 对照 `release-delivery.md` §4.2/§6.7、包内 BUILD-INFO 列表 | ✅ 白名单恰 6 个文件，与声明一致；包内 README 的 M4 清单行为「（打包后回填）」占位（诚实，非伪造数值） |
| perf 原始样本 | 读 `%TEMP%\m4-perf\samples-20261205-210620.json`（含 git/build 溯源），独立 nearest-rank 重算 | ✅ R1–R6 P50/P95 = 15/21、4/15、10/17、14/20、15/41、6/9 ms；AI n=5 P50 5274/P95 5451 ms；降级 5/5 P95 31 ms；错误 0；与 `M4-perf.md` 逐项一致；预热样本单列不入样本（脚本 `perf-smoke.ps1:444` 预热断言、未计入 n）——**无偷样本** |
| perf 构建合法性 | 读 `%TEMP%\m4-perf\build-business-20261205-210620.log`（mtime 21:07:31）与 `build-ai-service-…`（21:08:19） | ✅ 均 `Tests run: 622/319, 0/0/0` + `BUILD SUCCESS`；脚本 `:570-577,620-627` 有「BUILD SUCCESS+Tests run 可解析+jar 构建时间不早于本次构建开始」硬断言，不满足即 throw |
| drill 证据与二进制 | 读 `%TEMP%\m4-drill\drill-20261205-210917.log`；将证据 jar SHA256 与当前 `target/` 实算比对 | ✅ 停机 3/3 200+AI_BUSY（hotCourses=5）、推荐/核心读/详情/学习 200、重启 9s 恢复、traceId 串联、18080/18081 释放、8080/8081 未触碰，与 `M4-drills.md` 一致；当前业务 jar（63,348,300 B/`01ed8bfe…`，21:10:29）与 ai jar（100,250,868 B/`f491670b…`，21:11:18）**与证据记录完全一致**（perf 两次 jar 已被 drill 构建覆盖，见 MIN-R2-06） |
| G4 回执真实性 | 读 `%TEMP%\m4-g4\` 原始日志：`biz-02-test.log` 622/BUILD SUCCESS、`ai-clean-verify.log` 319、`fe-test-rerun.log` 63 files/491 tests、`e2e-playwright.log` 5 passed (23.0s)、`perf.md`/`drills.md` 独立输出；与入库 `M4-g4-verification.md` 交叉 | ✅ G4 回执（`8f9e1a8`、622/319/491、5/5、PASS WITH RISKS）与原始日志一致，可采信为 G4 正式回执 |
| 测试卫生/H2/skip | 全树扫描 | ✅ `@Disabled/@Ignore` 0；`-DskipTests/maven.test.skip` 无实际使用（仅脚本注释「禁止」）；无 `com.h2database`、无 `org.testcontainers` 依赖、无 container profile 代码；5 次全量 Skipped=0 |
| 修复脚本语法/完整性 | `[Parser]::ParseFile` 静态解析 + 逐行读 diff | ✅ 3 个脚本 PARSE_ERRORS=0；diff 为「新增溯源/断言 + 删除硬编码 558/BUILD SUCCESS=True」，未发现弱化既有 P95/AI_BUSY/恢复断言（断言仍在 `Assert-Perf/Assert-Drill` 中 throw） |
| 558/旧 HEAD 扫描 | grep perf/drill 脚本与新证据 | ✅ 4 个文件中 `558` = 0 命中；`ebbafa8` 不再出现（除 package profile 的冻结包历史说明）；**但** drill 脚本 generated runbook 文本仍硬编码 `8f9e1a8`（MIN-R2-01）、package profile 硬编码 M4 基线 HEAD（NEW-MAJ-02） |
| 错误码静态核对 | 读 `ErrorCode.java`/`GlobalExceptionHandler.java`/`UnifiedErrorController.java` | ⚠️ `INTERNAL_ERROR(7001, 500)`（`ErrorCode.java:18`）；`GlobalExceptionHandler:260-264` 通用异常→7001；过滤器/容器层错误走 `UnifiedErrorController`（`/error`，5xx→INTERNAL_ERROR 7001）；**全仓主代码无 `9999`** → NEW-MAJ-01 |
| 契约/依赖/架构 | diff 扫描 | ✅ `Implements.md`/OpenAPI 零 diff；无 pom 变更；无 ai-service 变更；无 order 变更；无跨模块 Mapper/Entity/事务/远程调用新增（修复轮无 Java 代码） |

### 1.3 环境事实

- Windows 11 / JDK 21.0.12.1 / PowerShell 7.5.5；本机真实 MySQL 8.0.46 / Redis 3.2.100（D-04 偏离）/ PG 18.7+pgvector；8080/8081 为他人 IntelliJ 实例（本轮全程未触碰，脚本用 18080/18081）。
- 修复轮执行期间（21:06–21:12）有并行打包 Agent；21:11:33 生成 M4 候选包、21:13:16 修复提交落库，**打包早于提交**是 NEW-MAJ-02 的根因（非造假，属时序/流程缺口）。

---

## 2. r1 5 项 major 闭环复核

| 编号 | r1 关闭条件 | 本轮处置证据（r2 复核） | 结论 |
| --- | --- | --- | --- |
| **MAJ-01** 证据须对应被审 HEAD | ①以不带 `-SkipBuild` 复跑两脚本并重生成证据；②报告头按 `$BuildInfo.skipped` 条件生成、删 558；③skipped 不再写 BUILD SUCCESS=True | 两脚本默认路径重新全量构建（`perf-smoke.ps1` 21:06:23→21:07:31、`drill` 21:09:21→21:10:29/21:11:18）；新证据记录 full HEAD `8f9e1a8…`、构建窗口、622/319、jar SHA256/大小、端口、源码干净度；`-SkipBuild` 分支 `build_success=$null`、报告显著标 SKIPBUILD；`558`/旧 HEAD 断言已删；**r2 独立重算样本分位、核对构建日志/jar 哈希，全部一致** | ✅ **闭环**（残余 MIN-R2-01/06） |
| **MAJ-02** Redis/DB/DashScope 诚实化 | ①修正 DR-3A/3B 预期与影响面（登录 Redis 故障 5xx、限流 fail-closed）；②补限流 Redis 异常单测或登记；③G7 书面接受未实测 | DR-3A 正向「推荐主响应仍 200」已删（仅剩「不能声称」负向警示）；DR-3A/3B/3C 全部标「未实测、未验证（runbook-only）」并补齐代码依据/影响面/复现前提/注入与恢复/判据；演练结论改「部分通过（AC-M4-06 部分满足）」；限流 Redis 异常单测未补但已登记（self-M4-g5-fix §5-3）；G7 清单已列 | ✅ **闭环（证据/runbook 级）**；**但**错误码/异常出口写错 → NEW-MAJ-01（G6 低成本修正） |
| **MAJ-03** Testcontainers 偏离登记 | ①实现最小依赖/profile，或②G7 明确接受「T4.2 代码亦未落地」并登记（不能只写环境红门禁） | 明确登记：`delivery/README.md` §8-1「M4 未落地 Testcontainers 依赖/container profile 代码（MAJ-03）…G7 待签（含人工决策）」、包内 BUILD-INFO「Testcontainers/container profile 代码未落地（MAJ-03）」、答辩提纲 §7「需 G6/G7 决策（实现最小骨架或接受偏差）」；复核无 H2/静默 skip（5 次全量 Skipped=0） | ✅ **闭环（以 G7 书面签收为条件）**；残余 MIN-R2-05（spec/plan/decisions 未回填） |
| **MAJ-04** M4 候选包/脚本/README | ①脚本 baseline 更新 M4 并 `-Milestones M4` 生成第 4 个 zip；②同步 README/证据并重算 SHA256；③自引用/占位/计数修正 | 脚本扩展 M4 profile、冻结保护、`-VerifyOnly`、`-Force`、白名单+`frontend/e2e`；`delivery/CampusLearn-AI-M4-20261205.zip` 存在，r2 独立复核 SHA256/937 条目/936 MANIFEST/0 禁项/0 密钥/压缩前字节；四包清单与 README/证据一致；冻结包未重打；包内 README 占位与 §10 自引用说明诚实；包内计数 937/935+2 与 MANIFEST 936 正确 | ✅ **闭环**（候选包内容时效 → NEW-MAJ-02；重打流程 → NEW-MAJ-02） |
| **MAJ-05** T4.11 演示/答辩 + 文档对齐 | 演示脚本、答辩提纲、已知限制/接受项清单；README/交付 README/process 全量对齐 M4 口径 | 演示脚本（10 分镜 + 备用 API + 13 截图占位 + 故障预案/清理）、答辩提纲（架构/关键设计/测试门禁/性能口径/限制/P1/Q&A/证据索引）均已交付且可执行；`delivery/README.md` 全面更新（4 包/622/319/491/Edge/新限流 env/G7 待签 15 项）；spec/plan/process M4 行、根 README 计数 622 已更新 | ⚠️ **部分闭环**：根 README `:6/:7/:90-92/:99/:103` 与 `docs/01-process.md:104-106` 仍为 r1 点名的旧口径 → **NEW-MAJ-03**；演示/答辩文档含过期表述 → MIN-R2-03 |

---

## 3. 重点项逐项结论

### 3.1 MAJ-01：证据绑定 HEAD / 数据可信 / 无偷样本（闭环）

- **绑定关系**：`M4-perf.md` §1/§2/§7、`M4-drills.md` §1/§2/§11 记录 full HEAD `8f9e1a84758113909c7bbf22738e49fa50724be3`、HEAD 提交时间 20:44:17、构建窗口、业务 622/ai 319（0/0/0）、jar 路径/大小/构建时间/SHA256、端口环境、源码-HEAD 一致性。r2 已用 `%TEMP%` 原始日志 + 当前 target jar 交叉验证，非仅采信文档。
- **当前 HEAD 与证据 HEAD 的关系**：修复提交 `848a0c8..9db6497` 仅 scripts/docs，**产品代码零变更**（§1.1 已证）；因此证据/构建/测试结论对最终产品基线仍然有效。建议 G6 记录「产品基线 `8f9e1a8` ↔ 文档/脚本 HEAD `9db6497`」映射，避免 G7 被问「证据为何不是最终 HEAD」。
- **`-SkipBuild` 语义**：默认路径必全量构建（断言失败即 throw）；`-SkipBuild` 仅调试，报告不再写 BUILD SUCCESS=True，并标「非 HEAD 证据」；正式证据均未使用该开关。
- **残余**：①drill 脚本生成的 runbook 文本硬编码「非本轮 HEAD 8f9e1a8」（`drill-ai-outage.ps1:1065,1421,1483` → `M4-drills.md:174,249,305`），若在最终 HEAD 重跑会与报告 §1 动态 HEAD 冲突（MIN-R2-01）；②perf 运行的业务/ai jar SHA（`5a7009…`/`9e34fb…`）已被 drill 全量构建覆盖，`target/` 里已不可复验；drill 的 `01ed8bfe…`/`f491670…` 可复验（MIN-R2-06）；③修复轮证据由修复 Agent 自跑（非 G4/G6 正式复跑），但 G4 在 20:55/20:57 已用旧脚本对 `8f9e1a8` 做过独立全量构建复跑（622/319），且 r2 已独立核算原始样本，可信度成立。

### 3.2 MAJ-02：未实测标注 / AC-M4-06 口径（闭环；错误码需勘误）

- **已删除/收紧的未证实声明**（r2 抽查）：`推荐主响应仍 200` 仅以「不能声称/不得声称」否定形式出现；旧「Redis/DB 场景 runbook 就绪/通过」改为「部分通过」；DR-3C 明确「M2/M3 历史证据不是本轮 HEAD 重跑」。
- **fail-closed 结论与代码一致**：`BearerTokenAuthenticationFilter`→`SessionTokenService.getSession` 的 Redis GET 未捕获；`RedisRateLimiter.execute` 不 catch；Redis 故障预计 5xx 统一错误体。`AiChatServiceImpl` 限流先于 AI 调用抛→500 正确；缓存层 fail-open 不构成可用性兜底——方向正确。
- **错误码勘误（NEW-MAJ-01）**：代码 `INTERNAL_ERROR(7001, 500)`（`common/error/ErrorCode.java:18`）；Dispatcher 层由 `GlobalExceptionHandler:260-264`→7001；**过滤器/容器层错误由 `UnifiedErrorController`（`/error`）映射，5xx→INTERNAL_ERROR（7001）**。证据/脚本/答辩提纲中的「500/9999」（`M4-drills.md` 10 处、`self-M4-g5-fix.md` 8 处、`M4-defense-outline.md:109`、`drill-ai-outage.ps1:987/993/…` 共 10 处）与代码不符；r1 报告本身也用了「9999」简写，本轮沿袭。**修正建议**：统一改为「HTTP 5xx + 统一错误体（code=7001 INTERNAL_ERROR）」，并写明过滤器层由 `UnifiedErrorController` 兜底、Dispatcher 层由 `GlobalExceptionHandler`；或写「5xx 统一错误体，具体 code 以 ErrorCode 为准」避免再错。
- **AC-M4-06 口径**：`部分通过`（仅 AI 停机/恢复实测）+ Redis/DB/DashScope runbook-only + G7 书面接受——与事实相符，合理；但 spec AC 表未回填「部分」（MIN-R2-05）。**限流 Redis 异常专项单测**仍未补（登记于 self-M4-g5-fix §5-3、G7 接受项），符合本轮「不改业务/测试」边界。

### 3.3 MAJ-03：Testcontainers 偏离登记 / H2 与静默 skip（闭环，G7 签收）

- **登记点**：`delivery/README.md` §8-1（G7 待签）、M4 包内 `BUILD-INFO.md` 已知限制、`docs/demo/M4-defense-outline.md:203`、G4 回执 §11.2 A1；措辞均明确「代码未落地」而非仅「环境红门禁」。
- **事实复核**：HEAD 全树无 `org.testcontainers` 依赖/pom、无 `container` profile/容器测试代码（`git grep` 0）；Docker 未安装；集成测试用本机真实 MySQL/PG/Redis（非 H2）；无 `@Disabled`；5 次全量 `Skipped=0`；`docs/00-environment.md` D-01 仍如实写「尚未引入」。
- **残余**：`docs/spec/M4-hardening.md:110（AC-M4-02）`、`:75-77`、`docs/plan/M4-tdd.md:98`、`docs/decisions.md D-M4-02`、`docs/00-environment.md` D-01 未回填「M4 采用红门禁+G7 接受代码未落地偏差」，且 `M4-tdd.md:107` 仍写「MAJ-03 环境红门禁 G7 接受」（易读成纯环境项）→ MIN-R2-05。**G7 签收单必须写明接受 AC-M4-02「容器测试代码/profile 未落地」偏差。**

### 3.4 MAJ-04：M4 候选 zip / 四包 / 冻结包 / 重打流程

- **已闭环部分**：M4 zip 存在（`3e54b4d0…`/2,732,945 B/937 条目/936 MANIFEST/压缩前 6,861,070 B），r2 独立复算全部一致；4 包清单与 `delivery/README.md` §2、`release-delivery.md` §3/§6.1 一致；M1.8/M2/M3 冻结包 SHA/大小/条目未变、mtime 未变、脚本冻结保护与 `-Force` 保护实现正确（静态核对 `package-delivery.ps1:787-801,958-980`）且 `-VerifyOnly` 为只读；M4 包内占位/自引用说明诚实（包内 README M4 行=「打包后回填」、§10 说明外部权威值/历史 910/908 勘误/确定性边界）；包内白名单 6 文件 SHA256 与外部证据一致；用户未提交改动未入包。
- **NEW-MAJ-02（内容时效 + 重打缺口）**：M4 包生成于 21:11:33（HEAD 仍 `8f9e1a8`），修复提交 21:13:16 才落库。结果是：
  1. 包内 `scripts/perf-smoke.ps1`、`scripts/drill-ai-outage.ps1` 为**修复前版本**（zip 哈希 `cb635b0b…`/`6a1ca6e9…`，与 `git archive 8f9e1a8` 一致；当前 HEAD 版本已不同）；
  2. 包内 `docs/evidence/M4-perf.md`/`M4-drills.md` 为**修复前证据**（含 `558`、`BUILD SUCCESS=True`、`-SkipBuild`，M4-drills 仍写「推荐解释缓存 fail-open：…推荐主响应仍 200」与结论「通过」）——即 r1 MAJ-01/02 的问题在交付物内仍然存在；
  3. 包内根 `README.md`/`docs/01-process.md`/spec/plan 为旧口径（558/待生成/实施中）。
  包内 BUILD-INFO 与包外 release-delivery §9-2/§9-4 已披露该差异并说明「G6 完成后、G7 签收前决定：接受当前快照或重打」，**披露是诚实的**，但 G7 若把当前包当最终发布物，将与「已修复」的仓库状态不一致，也会把 r1 判定为误导的证据重新发给评审者。
  4. **重打流程不完整**：`package-delivery.ps1:168-174` 的 M4 profile 硬编码 `CodeBaseline='git HEAD 8f9e1a8 …'`、`BusinessTests='622 tests（M4 G4 在 8f9e1a8 实测…）'`、`ReleaseStatus` 固定，且脚本无「当前 HEAD 必须等于 M4 预期基线」的保护；若在最终 HEAD（如 `9db6497`）重打，BUILD-INFO 会出现「打包内容基线 HEAD 8f9e1a8」与「实际 HEAD 9db6497」自相矛盾。`release-delivery.md:317/319` 只有「决定接受或重打并同步更新 README/本证据」的文字，未给出可执行重打 checklist（如：确认最终 HEAD → 更新 M4 profile CodeBaseline/ReleaseStatus → 运行 `-Milestones M4 -Date <final> -Force` → 回填 delivery README §2/§10 与 release-delivery §3/§6 → 复核 SHA/条目/禁项/密钥 → 重算确定性）。
- **G7 建议（二选一，推荐前者）**：
  - **重打**：在最终 HEAD（含 r2/G6 修复）提交后重打 M4 包，README/evidence 的 M4 行同步更新（新 SHA/大小/条目），并考虑把 `M4-review-r2.md`/G6 记录纳入白名单；重打前先修 NEW-MAJ-02 点的脚本 HEAD 保护。
  - **书面接受候选快照**：明确「M4 交付包内容基线=`8f9e1a8`，晚于该基线的 r1-major 修复（scripts/evidence/docs）不在包内；包内 M4-perf/M4-drills 为修复前版本，仅作历史证据，考核以仓库 `9db6497` 后文档为准」——须写入 G7 签收单，并建议把包内旧证据标注为 superseded。
- **验收事实**：AC-M4-10「4 zip + SHA256/清单 + 解压启动说明」的资产已齐；「解压即启动」端到端验证未做（release-delivery §9-7 已登记，G7 接受或补做）。

### 3.5 MAJ-05：演示脚本/答辩提纲/文档对齐

- **演示脚本**（`docs/demo/M4-demo-script.md`，358 行）：前置环境/两种端口方案/账号/自检清单/10 分镜/13 张截图占位/备用 PowerShell API/故障预案/演示后清理/安全红线齐全；操作路径与真实实现（购买→学习→AI 引用→低置信 FAQ→推荐→管理端→停 AI 降级→恢复）匹配 M2/M3/M4 证据；命令不打印密钥、按端口 PID 停进程、不触碰 8080/8081。**可执行性良好**。
- **答辩提纲**（`docs/demo/M4-defense-outline.md`，267 行）：一句话定位/架构图/红线/里程碑/关键设计/测试门禁（G1–G7）/性能与演练口径/已知限制/P1/10 条 Q&A/证据索引/复现命令齐全，覆盖 r1 要求的答辩材料。
- **交付 README**（gitignored）：4 包清单/基线/占位说明/自引用/环境变量模板（含 M4 新限流键名）/启动顺序/已知限制 15 项/G7 待签齐全。
- **仍不满足 r1 关闭条件**（NEW-MAJ-03）：
  - `README.md:6`「ai-service … 工程待 G1 审批后创建」（实际 M2/M3 已实现并发布）；
  - `README.md:7`「（M2/M3 交付包待生成）」与「M4 硬化答辩 G1 已批准、实施中」（实际 4 包已生成、M4 已到 G5 r2）；
  - `README.md:90-92` 测试现状仍 322/347（M1.8 口径）、M2 待 G1；
  - `README.md:99` 契约 v1.3.1（实际 v1.5.2）；`:103` M2「待 G1 审批」；
  - `docs/01-process.md:104-106` M1.8/M2/M3 仍「已发布（交付包待生成）」（实际已生成/冻结）；
  - `delivery/README.md:14-15`「当前代码基线 HEAD 8f9e1a8」（当前 HEAD `9db6497`）；`:279` MAJ-01 行仍描述「原证据 -SkipBuild」而未提本轮已修复；`:290` 称「根 README/process 未对齐」在本轮已部分更新后需复核。
- **演示/答辩文档的过期表述（MIN-R2-03）**：`M4-demo-script.md:4` 与 `:128` 的基线/期望 HEAD 仍 `8f9e1a8`（当前 `9db6497`）；`M4-defense-outline.md:170/194/201-203/212/240` 仍写「MAJ-01/02/03 由 G6 处置或 G7 接受」「根 README/process 未更新」「G4 复跑口径」——修复已发生/README 已部分更新，且 §6 引用 G4 运行数字（33ms/4.9–5.6s/P95 20ms）与当前仓库证据 `M4-perf.md`（41ms/5274–5451ms/31ms）不一致且未标注来源；`docs/demo/screenshots/` 目录不存在（文档已声明「占位、待补拍」，可接受但需在 G7 明确）。

### 3.6 新风险 / 回归 / 剩余 minor（O1/O2 等）

- **未见产品代码/测试/契约/配置回归**：修复轮 0 个产品文件；G4 的 622/319/491/5-5 证据仍对产品基线有效。
- **M4 包与 HEAD 分裂**（NEW-MAJ-02，详见 3.4）是最大新风险；其次是文档错误码（NEW-MAJ-01）与 README/process 残旧（NEW-MAJ-03）。
- **脚本/文档误导面**：drill runbook 硬编码 `8f9e1a8`（MIN-R2-01）；`M4-drills.md`/`self-M4-g5-fix.md` 的「9999」；演示/答辩文档过期表述（MIN-R2-03）；历史记录里「未 commit」在已提交后易误读（MIN-R2-04）。
- **证据易失**：perf/drill/e2e 原始日志/样本仍在 `%TEMP%`（r1 MIN-08 未处置；新增证据同样），G7 复核依赖本机临时目录；perf 运行 jar 已不可复验（MIN-R2-06/07）。
- **r1 minor/nit 状态**：MIN-01（RAG 管理读限流、限流 Redis 异常测试）、MIN-04（OSS/契约 §17.5）、MIN-05（Playwright mock-pay→学习、E2E CORS 变通）、MIN-06（`M4-baseline-audit.md:4` 仍写 HEAD `ebbc8a4`、spec §1 旧基线）、MIN-07（rerank 1200ms vs 实现 4000ms 契约漂移）、MIN-08（原始证据未归档）、MIN-09（同库并行测试清理）、NIT-01/02/03；G4-O1（Spring 随机安全密码日志）、G4-O2（Vitest 并行超时）、G4-O3（M4 包——本轮已补，可关闭）。**均不在本轮授权边界，G6 登记/G7 接受或留待后续。**
- **同一时间戳提交**：3 个修复提交 committer time 均 21:13:16（NIT-R2-01）；提交主题 `docs: close m4 g5 majors` 实际 MAJ-05 只部分闭环，措辞偏乐观（不改历史，仅记录）。

### 3.7 计数一致性 / P1 边界

- 计数一致：业务 622（92 类）/ ai-service 319（54 类）/ 前端 63 files·491 tests / Playwright 5/5 / 交付包 4 个；与 G4 回执、M4-perf/M4-drills、release-delivery、delivery README、演示/答辩材料一致（根 README §测试现状/process 旧行除外 → NEW-MAJ-03）。
- P1 边界：CSP、httpOnly Cookie、SSE 流式、OSS 私有化/签名 URL、RAG 管理读限流、WAF/渗透等均保留 P1 且文档如实标注，未发现把 P1 宣称已完成/已验证；`docs/demo`、delivery README §8 均按 P1/G7 接受口径撰写。

---

## 4. 新问题清单（r2）

### 4.1 Major（3）

| 编号 | 级别 | 文件:行 | 证据/影响 | 建议 / 关闭条件 |
| --- | --- | --- | --- | --- |
| **NEW-MAJ-01** | major（证据准确性） | `docs/evidence/M4-drills.md:187,192,193,198,210,221,230,286,303,304`；`docs/evidence/self-M4-g5-fix.md:15,86,87,88,97,98,135,136`；`docs/demo/M4-defense-outline.md:109`；`scripts/drill-ai-outage.ps1:987,993,994,1000,1014,1029,1040,1457,1481,1482` | 修正文本把统一错误码写成 `500/9999`、把过滤器层异常说成 `GlobalExceptionHandler` 兜底；实际 `INTERNAL_ERROR=(7001,500)`（`ErrorCode.java:18`），过滤器/容器层由 `UnifiedErrorController`（`/error`，5xx→7001）处理，`GlobalExceptionHandler:260-264` 仅覆盖 Dispatcher 层；主代码无 9999。r1 亦用「9999」简写，本轮沿袭 | 统一改为「HTTP 5xx + 统一错误体（code=7001 INTERNAL_ERROR；过滤器/容器层由 UnifiedErrorController、Dispatcher 层由 GlobalExceptionHandler 兜底）」或「5xx 统一错误体，具体 code 以 ErrorCode 为准」；同步修正 `self-M4-g5-fix`/答辩提纲/脚本；G6 复核 grep `9999`=0。**不阻塞 G6，须 G7 前关闭** |
| **NEW-MAJ-02** | major（交付物/G7） | `delivery/CampusLearn-AI-M4-20261205.zip`（gitignored）；`scripts/package-delivery.ps1:168-174,598-599,705`；`docs/evidence/release-delivery.md:317-319`；`delivery/README.md:14,279,290` | M4 候选包基于 21:11:33 的 `8f9e1a8`+白名单生成，晚于 21:13:16 修复提交：包内 perf/drill 脚本与 M4-perf/M4-drills 为**修复前版本**（旧证据含 558/BUILD SUCCESS=True/推荐主响应仍 200/结论「通过」），根 README/process/spec/plan 亦为旧口径；BUILD-INFO 已披露 MAJ-01 并说明候选包，但包内证据与披露矛盾。重打流程仅有文字决策，M4 profile 硬编码 `CodeBaseline=HEAD 8f9e1a8` 且无 HEAD 校验 → 最终 HEAD 重打会出现 BUILD-INFO「基线 8f9e1a8 / 实际 HEAD 9db6497」矛盾 | G7 前二选一并书面记录：①（推荐）修脚本 HEAD 保护/基线动态化后，在最终 HEAD 重打 M4 包并同步 `delivery/README.md` §2/§10 与 `release-delivery.md` §3/§6 的 SHA/条目/大小，纳入 r2/G6 记录；②书面接受候选快照并声明包内旧证据 superseded（不推荐作为正式发布物）。G7 签收单必须写明选择 |
| **NEW-MAJ-03** | major（r1 MAJ-05 残项） | `README.md:6,7,90-92,99,103`；`docs/01-process.md:104-106`；`delivery/README.md:14-15,279,290`；`docs/demo/M4-demo-script.md:4,128`；`docs/demo/M4-defense-outline.md:170,194,201-203,212,240` | r1 MAJ-05 关闭条件要求「README/交付 README/process 全量对齐 M4 口径」，实际仅改根 README 计数/M4 行与 process M4 行；ai-service「工程待创建」、M2/M3「交付包待生成」、README §测试现状 322/347、契约 v1.3.1、M2「待 G1」、process M1.8/M2/M3「交付包待生成」仍在；演示/答辩材料含修复后已过期表述；delivery README 的「当前 HEAD 8f9e1a8」「MAJ-01 原证据」未随修复更新 | G6 低成本统一：README/process 六处 + delivery README 三处 + demo/defense 五处；若时间不足，G7 书面接受并列出「已知文档不精确清单」（建议修完，成本约 15 分钟）。**不阻塞 G6；G7 前关闭或书面接受** |

### 4.2 Minor（8）

| 编号 | 文件:行 | 说明 | 建议 |
| --- | --- | --- | --- |
| **MIN-R2-01** | `scripts/drill-ai-outage.ps1:1065,1421,1483`；生成物 `docs/evidence/M4-drills.md:174,249,305` | runbook 静态文本硬编码「非本轮 HEAD 8f9e1a8」；若在最终 HEAD 重跑，报告 §1 动态 HEAD 与该文本冲突（与 MAJ-01「不再硬编码旧 HEAD」同类） | 改为 `$script:GitSnapshot.head_short` 插值；重新生成或手改证据；G6 一并处理 |
| **MIN-R2-02** | `scripts/package-delivery.ps1:168-174,598-599,705` | M4 profile 的基线/测试/发布状态为静态字符串；无 `当前 HEAD == 预期基线` 校验；重打时 BUILD-INFO 双 HEAD 字段可能矛盾（NEW-MAJ-02 的机制部分） | 增加 `-ExpectedHead`/自动校验或把 CodeBaseline 改为「payload HEAD + 动态提交信息」；重打 checklist 写入 release-delivery |
| **MIN-R2-03** | 演示/答辩：`M4-demo-script.md:4,128,297`；`M4-defense-outline.md:6,109,170,194,201-203,212,240` | 基线/期望 HEAD 仍 8f9e1a8（当前 9db6497）；仍写「MAJ-01/02/03 待处置」「根 README/process 未更新」；§6 引用 G4 数字（33ms/4.9–5.6s/P95 20ms）与仓库 `M4-perf.md`（41ms/5274–5451ms/31ms）不一致且未注明来源；`docs/demo/screenshots/` 不存在（已声明占位） | G6 更新为最终 HEAD/已修复口径，数字标注「G4 20:55 复跑」或改用仓库证据；截图目录可选补拍/在 G7 说明 |
| **MIN-R2-04** | `docs/evidence/release-delivery.md:10,362`；`docs/evidence/self-M4-g5-fix.md:127,151`；`docs/evidence/M4-g4-verification.md:22,310,333` | 历史快照写「未 git commit/未 commit」（实际 9db6497 已提交）；G4 回执写「M4 第 4 个 zip 尚未生成」（之后 21:11 已生成，且该回执在包内）——历史记录本身可信，但当前读者易误读 | 追加「G6 已提交/包已生成于 <时间>」注记（不改历史事实）；包内旧回执在 G7 重打时更新或注明快照时点 |
| **MIN-R2-05** | `docs/spec/M4-hardening.md:75-77,109-110,114`；`docs/plan/M4-tdd.md:98,107`；`docs/decisions.md:151`（D-M4-02）；`docs/00-environment.md:99-101`（D-01） | AC-M4-02 代码未落地偏差/AC-M4-06 部分通过/AC-M4-01「558+」旧基线未回填；plan T4.12 仍写「MAJ-03 环境红门禁 G7 接受」（易读成纯环境项） | 在 spec AC 表/plan 行/decisions D-M4-02/00-environment D-01 各加一行「M4 采用红门禁+G7 书面接受代码未落地偏差（MAJ-03）」；spec AC 状态行注明 622 |
| **MIN-R2-06** | `docs/evidence/M4-perf.md:19-20`；`self-M4-g5-fix.md:49-50` | perf 运行 jar SHA（`5a7009…`/`9e34fb…`）已被后续 drill 构建覆盖，无法独立复验；drill 的 jar（`01ed8bfe…`/`f491670…`）可复验 | 今后脚本把运行 jar 复制到 `%TEMP%` 运行目录并在证据中给出副本路径/哈希（drill 已有 `jar_run_path` 概念可复用）；本次记录不可复验事实即可 |
| **MIN-R2-07** | `M4-perf.md:25,106-109`；`M4-drills.md:311-314`；`M4-g4-verification.md:377-385` | r1 MIN-08 未处置：原始样本/日志/截图只在 `%TEMP%`，新增修复轮证据同样；G7 复核依赖本机临时目录 | G7 前把关键摘要（样本 JSON、构建日志尾、E2E `.last-run.json`/截图、drill/perf 日志）归档到 `docs/evidence/attachments/` 或包外证据目录并在证据中引用（可仅摘要，避免膨胀） |
| **MIN-R2-08** | `delivery/README.md:14-15,279,290` | 交付 README「当前代码基线 HEAD 8f9e1a8」「MAJ-01 原证据运行 -SkipBuild」仍描述修复前状态（外部权威 README，G7 直接使用） | 与 NEW-MAJ-03 一并更新为最终 HEAD +「MAJ-01/02 已由 G5 修复轮重生成证据」；或 G7 重打时同步 |

### 4.3 Nit（3）

| 编号 | 文件 | 说明 | 建议 |
| --- | --- | --- | --- |
| **NIT-R2-01** | git log | 3 个修复提交 committer time 均 21:13:16；`9db6497` 主题「close m4 g5 majors」与事实（MAJ-05 部分、MAJ-03/04 需 G7 签收）略有出入 | 不改历史；G6 记录中写明 5 项处置状态即可 |
| **NIT-R2-02** | `docs/demo/M4-demo-script.md:93,98` | 自检清单写「课程列表 6 门种子」，但压测环境实见 total=10（历史演示/压测数据叠加）；现场可能疑惑 | 改为「至少 6 门 local 种子课程」，或演示前用新库/只读确认 |
| **NIT-R2-03** | `frontend/playwright.config.ts:55-59`；`docs/demo/M4-demo-script.md:297` | r1 NIT-01 未改：project 名 `chromium-e2e` 实际跑 Edge channel；13 张截图占位目录不存在（文档已声明） | NIT 级可留待 G8；G7 答辩前说明实际浏览器为 Edge 即可 |

---

## 5. 红线核查（修复 diff `8f9e1a8..9db6497`）

| 红线/约束 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata/MQ/ES | **PASS** | diff 无 pom/依赖；无产品 Java 代码 |
| RED-02 业务 MySQL 与 pgvector PG 不混用 | **PASS** | 无数据源/配置变更；ai-service 零 diff |
| RED-03 ai-service 不直连业务 MySQL | **PASS** | `git diff -- ai-service` 为空 |
| RED-04 不改 order 唯一索引/幂等逻辑 | **PASS** | diff 无 `order/**`、无迁移/pom 变更 |
| RED-05 不删除/跳过测试（`-DskipTests`） | **PASS（附注）** | 无测试文件变更/`@Disabled`/实际 `-DskipTests`；脚本 `-SkipBuild` 为调试开关，正式证据均全量构建（perf/drill 各 2 次「业务+ai」全量构建 + G4 五条命令内构建） |
| RED-06 不硬编码密钥/Token/密码 | **PASS** | diff 密钥扫描 0；新文档/脚本仅 `$env:` 引用；M4 zip 密钥扫描 0 |
| RED-07 不在 `synchronized` 内远程调用 | **PASS** | 修复轮无 Java 代码 |
| AGENTS §5.3 日志脱敏/traceId | **PASS** | 证据/脚本不打印密钥，示例 `token=<redacted>`；既有 M4 脱敏测试未被改动 |
| 架构边界（模块化单体/命名/跨模块） | **PASS** | 无新增模块/跨模块依赖 |
| 契约无改动 | **PASS** | `Implements.md`/`docs/openapi/**` 零 diff；契约 v1.5.2 与包内一致 |
| 版本锁定（JDK21/Boot 3.3.13） | **PASS** | 无 pom/JDK 变更 |
| 产品代码/测试冻结 | **PASS** | 修复轮 15 文件全为 docs/scripts/README；`campuslearn-core/src/**`、`ai-service/**`、`frontend/**` 零 diff |

---

## 6. G7 人类书面接受清单（r2 更新版）

> 在 r1 §5 的 12 项基础上：更新 2 项口径（G7-01 增加 AC-M4-02 代码未落地偏差、G7-06 更正错误码为 7001），新增 4 项（★ G7-11~G7-14）。G7 签收单应逐项勾选/签字。

| # | 接受项 | 事实/依据 | 关联 |
| --- | --- | --- | --- |
| G7-01 | Docker/Testcontainers 环境红门禁 **+ AC-M4-02「容器测试代码/profile 未落地」偏差** | Docker 未安装；无 Testcontainers 依赖/container profile；集成测试用本机真实 MySQL/PG/Redis（非 H2、无静默 skip）；已登记于 delivery README/BUILD-INFO/答辩提纲 | D-M4-02、AC-M4-02、MAJ-03 |
| G7-02 | Redis 3.2.100 偏离交付基线 7.x；7.x 未复跑 | Lua 按 3.2 兼容实现；交付说明登记 | D-04/D-M4-03、AC-M4-03 |
| G7-03 | Playwright chromium 下载 BLOCKED，改系统 Edge `msedge` 官方 channel 5/5 | `M4-e2e.md` §3；Edge 158.0.4370.45；chromium 专属未验证 | D-M4-06、AC-M4-07 |
| G7-04 | OSS Bucket 公共读、无签名 URL/防盗链；契约 §17.5 未回填 | D-M4-04 选择「公共读+说明」；G8/P1 回填 | D-M4-04、MIN-04 |
| G7-05 | token 存 localStorage（httpOnly Cookie P1）、CSP 未启用（M4-SEC-R2）、HSTS 本地不适用 | D-FE-03/D-M4-07；无 CSP 为避免破坏 Vite SPA | D-M4-07 |
| G7-06 | Redis 故障 / DB 不可用 / DashScope 慢熔断 **未实测**，仅 runbook（未验证）；Redis 故障下会话/限流 fail-closed（预计 5xx 统一错误体，**code=7001 而非 9999**）；AC-M4-06 部分满足 | `M4-drills.md` §8/§10；r2 已核对代码（NEW-MAJ-01 勘误后） | AC-M4-06、MAJ-02 |
| G7-07 | AI 答疑非流式：仓库证据 P50 5274 / P95 5451 ms（G4 独立复跑 4878/5582 ms），未达 PRD「首 token<3s」；SSE 为 P1 | `M4-perf.md` §4；口径说明明确不可直接比较 | AC-M4-05 |
| G7-08 | 压测/演练代表性限制：单机 loopback、样本 30/40/10 + AI 5 + 停机 3、无 soak、Light concurrency=4；不构成容量结论；证据产品基线 `8f9e1a8`（修复提交不改产品代码） | `M4-perf.md` §6、`M4-drills.md` §10；G6 记录映射 | AC-M4-05/06 |
| G7-09 | RAG 管理读接口未新增限流（M4-SEC-R4）；限流 Redis 异常专项单测未补（G7 登记） | `self-M4-security.md` R4；`self-M4-g5-fix.md` §5-3 | M4-SEC-R4、MAJ-02 |
| G7-10 | M1.8/M2/M3 三包冻结于 `ebbafa8`（SHA256 已写入发布证据，脚本禁止重打包）；M4 候选包当前快照 `8f9e1a8` | 冻结包未重打、SHA 未变；M4 候选包 | AC-M4-10、MAJ-04 |
| ★ G7-11 | **M4 候选交付包内容时效决定**：接受「包内容基线 8f9e1a8 + 6 白名单工作区文件」而不重打（包内 perf/drill 脚本与证据为修复前版本，已由 BUILD-INFO/release-delivery 披露，包内旧证据不作为权威），**或** G7 前重打至最终 HEAD 并更新 SHA/README/证据（推荐） | NEW-MAJ-02；候选包 937 条目/`3e54b4d0…`；重打 checklist 见 §3.4 | AC-M4-10、MAJ-04 |
| ★ G7-12 | **M4 包/G4/G5 记录快照差异**：包内 G4 回执写「M4 zip 尚未生成」、包内含 r1 报告但无 G5 r2/G6 记录；重打时纳入或书面接受（含包内 README 占位、历史 910/908 勘误、自引用说明） | `M4-g4-verification.md:22/310`；包内 README §10 | MIN-R2-04、MAJ-04 |
| ★ G7-13 | **文档残余不精确**若 G6 未全修则接受：根 README/process/delivery README 的旧口径与演示/答辩证文过期表述（NEW-MAJ-03/MIN-R2-03/MIN-R2-08） | 建议 G6 修完，成本低 | MAJ-05、NEW-MAJ-03 |
| ★ G7-14 | **原始证据仅存 `%TEMP%`**（MIN-08 未处置）、perf 运行 jar SHA 不可复验（MIN-R2-06/07） | 建议 G7 前归档摘要 | MIN-08 |
| G7-15 | Playwright 未覆盖 mock-pay→学习路径；E2E CORS fixtures 变通（非白名单端口需配置 `CORS_ALLOWED_ORIGINS`）；无 soak/长稳 | MIN-05；`M4-e2e.md` | AC-M4-07/05 |
| G7-16 | 测试卫生/CI 残余：同库并行清理互删风险（MIN-09，CI 串行/分库）；Spring 启动日志随机安全密码（G4-O1，不可认证）；Vitest 并行负载下 5s 超时（G4-O2，干净复跑 491 全绿）；G4-O3（M4 包）本轮已关闭 | G4 §11；M4 review MIN-09 | G4-O1/O2/O3 |
| G7-17 | 既有运营接受项延续：M2 语料 6 篇/P 集 30 条人工抽检/FAQ 9 条口径；M3 首次无异步解释（83–123ms）等 | M2/M3 G7 记录 | M2/M3 G7 |

---

## 7. 门禁判定

### 7.1 AC-M4 状态对照（r2 更新）

| AC | 状态 | 说明 |
| --- | --- | --- |
| AC-M4-01 基础验证 | ✅ | G4 回执入库（`M4-g4-verification.md`）+ 原始日志 622/319/491 全绿；无 skip/H2 |
| AC-M4-02 Testcontainers | ⚠️ 红门禁 + G7 接受代码未落地偏差 | 已登记（MAJ-03）；spec/decisions 回填 minor |
| AC-M4-03 Redis 7.x | ⚠️ 红门禁接受 | 3.2.100 运行，7.x 未复跑 |
| AC-M4-04 安全回归 | ✅ | r1 已核；修复轮无代码变更；残余 MIN-01（RAG 管理读限流、Redis 异常测试） |
| AC-M4-05 性能报告 | ✅（附证据限定） | 仓库证据已全量构建并记录 622/319/jar/HEAD；6/6 P95<300ms；数据独立复算一致；jar 复验限制 MIN-R2-06 |
| AC-M4-06 故障演练 | ⚠️ 部分 | AI 停机/恢复实测；Redis/DB/DashScope runbook-only + fail-closed（G7-06）；口径合理 |
| AC-M4-07 Playwright | ✅（Edge 替代） | 5/5（Edge 官方 channel），chromium 阻塞登记；MIN-05 残余 |
| AC-M4-08 测试卫生 | ✅ | 5 次 622 全绿；无唯一键冲突；G4-O2 前端并行超时已如实记录 |
| AC-M4-09 可观测 | ✅ | r1 已核真实端点/清单；修复轮无变更 |
| AC-M4-10 交付包 | ✅ 资产齐 / ⚠️ G7 重打或接受 | 4 zip + SHA/MANIFEST/4 包一致；M4 候选包内容时效见 NEW-MAJ-02 |
| AC-M4-11 文档/答辩 | ⚠️ 部分 | 演示脚本/答辩提纲/交付 README 完成；根 README/process 残旧（NEW-MAJ-03） |
| AC-M4-12 门禁 | 🚧 | G4 ✅；G5 r1 ✅、G5 r2=本报告；G6/G7 待 |

### 7.2 G6 / G7 结论

- **G6（条件可，建议进入）**：0 blocking。前置（低成本、无需改产品代码）：
  1. 本报告 NEW-MAJ-01（9999→7001/异常出口）与 NEW-MAJ-03（README/process/demo/交付 README 对齐）修正；
  2. NEW-MAJ-02 路径决定：修 script HEAD 保护并在最终 HEAD 重打 M4（推荐），或书面接受候选快照；
  3. `docs/reviews/M4-review-r2.md` 入库 + G6 处置记录落盘；
  4. 记录「产品基线 `8f9e1a8` ↔ 修复 HEAD `9db6497`（仅 docs/scripts）」映射；G4 回执对产品基线继续有效（无需重跑 5 条命令；如 G6 希望保险，可只重跑两条脚本——当前脚本默认全量构建，约 3 分钟/条）。
- **G7（不建议直接进入）**：G7 前须完成：NEW-MAJ-02 的包决定与执行（重打并同步 SHA/README/证据，或签收候选快照并披露）；NEW-MAJ-01/03 关闭；§6 清单逐项书面签收（尤其 G7-01/06/11/12/13/14）；`delivery/README.md` 更新到最终 HEAD；演示环境补拍/说明截图占位。AC-M4-02/06/10/11 的接受口径必须在 G7 记录中逐条体现。

---

## 8. 审查边界与可复核证据位置

- 本复审为**只读静态 + 独立复算**：未运行构建/测试/E2E/打包脚本、未执行 `package-delivery.ps1`（包括 `-VerifyOnly`，改用独立 PowerShell 片段复核）；因此 **G6/G7 判定不得用本报告替代执行证据**；本报告验证的是「文档/证据/交付物与 HEAD/原始日志的一致性」。
- 可复核原始证据（本机 `%TEMP%`，易失；建议按 MIN-08 归档）：
  - perf：`m4-perf\samples-20261205-210620.json`、`perf-20261205-210620.log`、`build-business-20261205-210620.log`、`build-ai-service-20261205-210620.log`、`business-ai-service-*.out.log`；
  - drill：`m4-drill\drill-20261205-210917.log`、`build-*-20261205-210917.log`、服务日志 3 份；
  - G4：`m4-g4\biz-*.log`、`ai-clean-verify.log`、`fe-*.log`、`e2e-playwright.log`、`perf.md`、`drills.md`；
  - 交付物：`delivery/*.zip` + `delivery/README.md`（gitignored）；包内 `BUILD-INFO.md`/`MANIFEST.sha256`。
- 本文件是本次复审唯一仓库写入（新建未跟踪）；未修改任何代码/测试/配置/其他文档，未触碰用户文件（`CampusLearn_AI_PRD.md`、`docs/resume/`）；未对 `delivery/` 做任何写操作。
