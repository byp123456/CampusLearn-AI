# M4 G5 修复记录 — MAJ-01 / MAJ-02（压测/演练证据溯源 + 故障语义诚实化）

> 修复人：**M4 G5 修复 Agent（独立上下文）**；执行时间：2026-12-05 21:03–21:13（Asia/Shanghai）。
> 修复基线：**HEAD `8f9e1a84758113909c7bbf22738e49fa50724be3`**（short `8f9e1a8`，提交时间 2026-12-05T20:44:17+08:00）。
> 依据：`docs/reviews/M4-review.md` MAJ-01（证据二进制为 M4 前旧 jar、报告硬编码 558）与 MAJ-02（Redis/DB/DashScope 未实测、DR-3A 与代码 fail-closed 冲突）。
> 边界：只改 `scripts/perf-smoke.ps1`、`scripts/drill-ai-outage.ps1`、`docs/evidence/M4-perf.md`、`docs/evidence/M4-drills.md`，并新建本文件；**不 commit**；未改业务/前端/契约/M4 Spec/其他文档/用户文件；8080/8081（用户 IntelliJ）全程未触碰，备用端口 18080/18081。

---

## 1. 修复结论摘要

| 项 | 结论 |
| --- | --- |
| **MAJ-01** 证据对应被审 HEAD | **已修复**：两脚本默认路径**本次重新全量构建**（无 `-SkipBuild`/无缓存 jar），报告头记录 full HEAD、HEAD 提交时间、构建起止时间、业务 622 / ai-service 319 tests、jar SHA256/大小、端口环境；删除硬编码 558 与旧 HEAD 断言；`-SkipBuild` 模式不再写成 BUILD SUCCESS=True，且明示「非 HEAD 证据」。 |
| **MAJ-02** 故障语义诚实化 | **已修复（证据/runbook 级）**：删除「Redis 故障时推荐主响应仍 200」等未证实声明；按代码静态分析明确 Redis 故障下会话鉴权/限流 **fail-closed（预计 5xx/7001）**，缓存 fail-open 仅在通过安全链/限流后生效、不构成可用性兜底；Redis/DB/DashScope 全部标注**未实测、未验证（runbook-only）**；runbook 补齐复现前提/影响面/注入与恢复步骤/通过判据；演练结论改为「部分通过（AC-M4-06 部分满足）」，需 G7 书面接受。 |
| 压测实测（HEAD 构建产物） | 普通读 **6/6 阶段 P95 < 300ms**（P95: 21/15/17/20/41/9 ms，最差 41ms）；AI 真实 DashScope n=5（P50 5274ms / P95 5451ms，引用 5/5）；AI 停机降级 5/5 = 200+AI_BUSY，核心读不受影响。 |
| 演练实测（HEAD 构建产物） | AI 停机 3/3 = 200+AI_BUSY（hotCourses=5）、推荐/核心读/详情/学习均 200；重启 9s 恢复，第 1 次尝试即正常回答；进程/端口清理完成（18080/18081 已释放，8080/8081 未触碰）。 |
| 未闭环（如实登记） | Redis/DB/DashScope 故障仍未实测（共享环境破坏性注入，需 G7 书面接受）；MAJ-02 审查建议中「限流 Redis 异常单测」不在本轮授权边界（不改业务/测试代码），需 G7 登记或后续轮次处理。 |

---

## 2. MAJ-01 修复：证据必须对应 HEAD `8f9e1a8` 的构建产物

### 2.1 脚本改动（两脚本同口径）

`scripts/perf-smoke.ps1` / `scripts/drill-ai-outage.ps1`：

1. **git 溯源**：由仅 `rev-parse --short HEAD` 扩展为记录 `git rev-parse HEAD`（full 40 位）、HEAD 提交时间、未提交改动条数，并单独统计 `campuslearn-core`/`ai-service`/`pom.xml` 的源码改动（`code_clean_vs_head`），用于证明构建源码与 HEAD 一致。
2. **默认全量构建 + 新鲜度断言**：默认路径执行 `.\mvnw.cmd -pl campuslearn-core clean package` 与 `cd ai-service; .\mvnw.cmd clean package`（全测试，无 skip）；断言 `BUILD SUCCESS`、`Tests run` 汇总可从日志解析（不得以 n/a 充当测试证据）、jar 文件时间不早于本次构建开始（防止旧缓存 jar 冒充 HEAD 产物）。
3. **报告溯源字段**：`M4-perf.md` / `M4-drills.md` §1 记录 full/short HEAD、HEAD 提交时间、`FULL_BUILD` 证据模式、构建窗口、Tests run（业务/ai-service）、jar 路径/大小/构建时间/**完整 SHA256**、端口环境；原始样本 JSON（perf）同步写入 git/build 溯源信息。
4. **删除硬编码旧数据**：移除两脚本报告中硬编码的「HEAD 业务全量构建 558 tests」和旧 HEAD 描述；测试数一律读取本次构建日志的实际 `Tests run`。
5. **`-SkipBuild` 诚实化**：跳过构建时不再输出 `BUILD SUCCESS=True`（改为 `n/a（跳过）` + `build_success=null`），报告显著标注「SKIPBUILD，非 HEAD 构建证据，不得作为 M4 正式证据」并记录 jar 是否早于本次运行（`jar_predates_run`）。
6. **保留原有断言**：P95 < 300ms、AI_BUSY 契约、推荐/核心读 200、重启恢复、端口清理、8080/8081 不触碰等全部保留。

### 2.2 重跑命令与结果（默认路径，未使用 `-SkipBuild`）

| # | 命令 | 时间窗口 | 耗时 | 退出码 |
| --- | --- | --- | --- | --- |
| 1 | `.\scripts\perf-smoke.ps1` | 2026-12-05 21:06:20 → 21:09:11 | 172s | 0 |
| 2 | `.\scripts\drill-ai-outage.ps1` | 2026-12-05 21:09:17 → 21:12:04 | 166s | 0 |

两次运行的构建与溯源（均写入对应证据 §1）：

| 项 | perf-smoke 本次 | drill 本次 |
| --- | --- | --- |
| git HEAD | `8f9e1a84758113909c7bbf22738e49fa50724be3` | 同左 |
| 业务构建 | BUILD SUCCESS，67s，Tests run: **622**，Failures/Errors/Skipped = 0/0/0 | BUILD SUCCESS，68s，Tests run: **622**，0/0/0 |
| ai-service 构建 | BUILD SUCCESS，49s，Tests run: **319**，0/0/0 | BUILD SUCCESS，49s，Tests run: **319**，0/0/0 |
| 业务 jar | 60.4 MB，2026-12-05 21:07:31，sha256 `5a700903201dba42254020aeba61d42c0e9d4d2e80c8d9914f6657d4a4e310c7` | 60.4 MB，2026-12-05 21:10:29，sha256 `01ed8bfee74de90505e6c86d8672adc3054a35cfad72cc04ffbdf35cd48d0ed4` |
| ai-service jar | 95.6 MB，2026-12-05 21:08:19，sha256 `9e34fb586220c99da964c92b59c14a6c7dcdee1c93b8eaeb3ca36d7a2a7746d8` | 95.6 MB，2026-12-05 21:11:18，sha256 `f491670b78ebc14bff2cb51a74e763a154565dbb3fd2248639299728b1631282` |
| 源码-HEAD 一致性 | `campuslearn-core`/`ai-service`/`pom.xml` 未提交改动 **0** 条 | 同左 |
| 端口环境 | 18080（业务）/18081（ai-service）执行前空闲；8080/8081 LISTENING（他人实例，未触碰） | 同左 |

> 说明：工作区「全部未提交改动 N 条」包含用户 PRD/resume 与并行 G5/其他修复 Agent 的脚本改动；关键判据是 `campuslearn-core`/`ai-service`/`pom.xml` 源码改动为 0，故本次构建产物对应 HEAD `8f9e1a8`。

### 2.3 压测实测结果（`docs/evidence/M4-perf.md`）

| 阶段 | 接口 | n | 并发 | 错误率 | P50 | P95 | 目标 | 结论 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- | --- |
| R1 | GET /api/v1/courses | 30 | 1 | 0% | 15.0 ms | **21.0 ms** | <300ms | PASS |
| R2 | GET /api/v1/courses/{id} | 30 | 1 | 0% | 4.0 ms | **15.0 ms** | <300ms | PASS |
| R3 | GET /api/v1/learning/courses | 30 | 1 | 0% | 10.0 ms | **17.0 ms** | <300ms | PASS |
| R4 | GET /api/v1/recommendations | 30 | 1 | 0% | 14.0 ms | **20.0 ms** | <300ms | PASS |
| R5 | 轻并发 GET /courses | 40 | 4 | 0% | 15.0 ms | **41.0 ms** | <300ms | PASS |
| R6 | AI 停机期间 GET /courses | 10 | 1 | 0% | 6.0 ms | **9.0 ms** | <300ms | PASS |

- **普通读 6/6 P95 < 300ms（最差 41ms）**；AI 真实 DashScope 采样 5 次：4525–5451 ms（P50 5274 / P95 5451），fallback=0，有引用 5/5；AI 停机降级 5/5 = HTTP 200 + `fallback=true` + `fallbackType=AI_BUSY` + citations=0。
- 清理：18080/18081 已释放=True；8080/8081 执行后仍 LISTENING（未触碰）。

### 2.4 演练实测结果（`docs/evidence/M4-drills.md`）

- 基线（全在线）：AI 答疑 200/5378ms/fallback=False/citations=1/confidence=0.66；推荐 200 items=5；核心读 200。
- 演练① AI 停机：3/3 = HTTP 200 + AI_BUSY + citations=0 + hotCourses=5；推荐 200 items=5、核心读/课程详情/我的学习均 200；停机窗口 2s。
- 演练② 重启恢复：ai-service 9s 就绪，恢复后第 1 次尝试即正常回答（5307ms，fallback=False，citations=1）；推荐/核心读 200。
- 清理：18080/18081 已释放=True（含恢复进程按 PID 停止）；8080/8081 未触碰。
- **演练③ Redis/DB/DashScope：未实测（runbook-only，未验证）**，见 §3。

---

## 3. MAJ-02 修复：删除未证实声明，未实测场景诚实标注

### 3.1 被删除/修正的未证实声明

| 原报告声明（修复前） | 修复后处理 |
| --- | --- |
| 「推荐解释缓存为 fail-open：**Redis 不可用时推荐主响应仍 200 + 规则 items 非空**，仅 explainAvailable=false/fallback=true」 | **删除**。推荐列表需 Bearer 会话（Redis）且经推荐限流（Redis），故障时预计在安全链/限流即失败（5xx/7001），**不可能保证 200**；缓存 fail-open 仅在请求已通过安全链/限流后才有意义，不能作为可用性兜底。标注「未实测，需 G7 接受」。 |
| 「会话鉴权依赖 Redis：Redis 不可用时已登录请求预计 **401/2001 或 500**」 | **收紧为代码依据结论**：`BearerTokenAuthenticationFilter` → `SessionTokenService.getSession` 的 Redis 异常未在会话层捕获，预计由 `GlobalExceptionHandler` 兜底为 **HTTP 500 / code 7001**；登录接口的登录限流（`RateLimitService.checkLogin` → Lua）同为 fail-closed。仍标注「预计，未实测」。 |
| 「限流组件异常语义**需按代码复核**」 | **给出明确静态结论**：`RedisRateLimiter.execute` 不做 catch → `RateLimitService` 抛出 → `GlobalExceptionHandler` 通用 500/7001（fail-closed）。AI 答疑限流在调用 ai-service 前执行，故 Redis 故障时 AI 答疑预计 500 而非 AI_BUSY（未实测）。 |
| 演练③「M2/M3 **已对 DashScope 慢/熔断做过单测+E2E 验证**」易被读成本轮已验证 | 改为**历史证据参考**：明确「不是本轮 HEAD `8f9e1a8` 的重跑结果，仅作参考」；DR-3C 标为未实测 runbook。 |
| 演练结论「**通过**：AI 停机可演示……Redis/DB 场景 **runbook 就绪**」 | 改为「**部分通过（AC-M4-06 部分满足）**：仅 AI 停机/恢复实测通过；Redis/DB/DashScope 未实测（runbook-only，未验证），不得据此声称这些场景已通过」。 |
| 报告头/§1 固定写「真实构建（默认全测试，禁止 skip）」但实际 `-SkipBuild`、复用 M4 前 jar | 修复为**条件化输出**：本次为 `FULL_BUILD`；若用 `-SkipBuild` 则显著标注 SKIPBUILD 且不写 BUILD SUCCESS=True；删除 558 硬编码（MAJ-01）。 |

### 3.2 Redis 故障 fail-closed 的代码依据（静态核对，未实测）

| 环节 | 代码位置 | 行为 |
| --- | --- | --- |
| 会话鉴权 | `BearerTokenAuthenticationFilter.java:47` → `SessionTokenService.java:51-63` | Redis GET 异常未捕获 → 请求失败（预计 500/7001） |
| 限流 | `RateLimitService.java:59-117` → `RedisRateLimiter.java:86-88` → `GlobalExceptionHandler.java:260-264` | Lua 执行异常向上抛出 → 统一 500/7001（fail-closed） |
| AI 答疑限流 | `AiChatServiceImpl.java:138-147` | Redis 判限异常先于 AI 调用抛出 → 500，非 AI_BUSY |
| 推荐解释缓存 | `RecommendExplainCache.java:74-125` | 读/写/防抖锁 fail-open（仅缓存层） |
| AI 低置信缓存 | `ai-service/.../LowConfidenceCache.java:37` | 读写异常只 warn（fail-open） |
| ai-service 健康/内部签名 | `HealthService.java:78`、`InternalSignatureFilter.java:156-167` | Redis DOWN → 健康整体 DOWN；nonce 存储不可用 → 拒绝内部调用 |

### 3.3 runbook 结构（`M4-drills.md` §8）

DR-3A（Redis）、DR-3B（业务 DB）、DR-3C（DashScope）均补齐并明确「本轮实测：否（未实测、未验证）」：

1. **代码依据**（静态核对，未实测）；
2. **影响面**（代码静态分析，未经实测确认）；
3. **预期行为**（每条均带「未实测」标记，明确不得作为通过依据）；
4. **复现前提**（隔离实例/独立端口、配置覆盖、基线、只读约束，禁止共享实例破坏性注入）；
5. **降级/故障注入与观察步骤**（记录真实状态码/字段/traceId，不伪造）；
6. **恢复步骤与通过判据**（恢复耗时、统一错误结构、无伪数据、恢复后 200）；
7. §8.4 单列「未实测场景的已知影响面（需 G7 书面接受）」，明确 Redis fail-closed 影响面。

---

## 4. 验证命令与结果（终检）

| 检查 | 结果 |
| --- | --- |
| `Select-String -Pattern '558' scripts/perf-smoke.ps1,scripts/drill-ai-outage.ps1,docs/evidence/M4-perf.md,docs/evidence/M4-drills.md` | **0 命中**（旧测试基线硬编码已删除） |
| 两证据中 HEAD full `8f9e1a84758113909c7bbf22738e49fa50724be3` / `Tests run: 622` / `Tests run: 319` / jar `sha256=` | 均存在并逐项核对（12 处关键溯源命中） |
| 两证据中「推荐主响应仍 200」 | 仅以**否定/警示**形式出现（「不能声称/不得声称」），无正向声明 |
| 两脚本 `[Parser]::ParseFile` 语法检查 | 均通过 |
| 端口 8080/8081/18080/18081（执行后） | 8080=LISTENING、8081=LISTENING（他人实例未触碰）；18080/18081=CLOSED（已清理） |
| `git log --oneline -1` | `8f9e1a8 docs: add m4 security evidence`（**未 commit**） |
| 本轮改动文件 | 仅 §7 所列允许范围（另有并行 Agent 对 `scripts/package-delivery.ps1` 的改动，非本修复产生/未触碰） |

---

## 5. 未闭环 / 残余风险（如实登记，需 G7 或后续处理）

1. **Redis/DB/DashScope 故障仍未实测**：共享环境禁止破坏性注入；本轮已修正描述并给出 runbook，但**未验证**。AC-M4-06 仅 AI 停机/恢复实测通过（部分满足）。
2. **Redis fail-closed 风险需书面接受**：Redis 故障时已登录接口（登录、推荐、AI 答疑、学习进度等）预计 5xx/7001；若要求 Redis 故障时仍可提供公开只读，需要额外的 fail-open/隔离设计，属后续决策。
3. **限流 Redis 异常专项单测未补**（MAJ-02 审查建议②之一）：本轮边界不允许改业务/测试代码，需后续轮次补 mock `RedisRateLimiter` 抛异常 → 500/7001 语义的单测，或由 G7 登记接受。
4. **MAJ-03/04/05 与 MIN-* 不在本轮范围**：未处理（含 Testcontainers、交付包、答辩文档、RAG 管理读限流等）。
5. **证据代表性限制（既有）**：单机 loopback、样本量小（普通读 30/40/10、AI 5、停机 3）、无 soak；AI 为非流式，不能与 PRD 首 token<3s 直接比较；不构成容量结论。
6. **原始证据在 `%TEMP%`（MIN-08 未处置）**：样本 JSON/日志/服务日志易失，复核前请勿清理；建议后续按 MIN-08 归档关键摘要。

---

## 6. 证据位置

- 压测报告（已重生成，对应 HEAD `8f9e1a8`）：`docs/evidence/M4-perf.md`
- 演练报告（已重生成，含修正后 runbook）：`docs/evidence/M4-drills.md`
- 本次原始样本（含 git/build 溯源 JSON）：`%TEMP%\m4-perf\samples-20261205-210620.json`
- 本次运行/构建/服务日志：`%TEMP%\m4-perf\*20261205-210620*`、`%TEMP%\m4-drill\*20261205-210917*`
- 本记录：`docs/evidence/self-M4-g5-fix.md`

## 7. 本轮变更文件清单（未 commit）

| 文件 | 变更 |
| --- | --- |
| `scripts/perf-smoke.ps1` | HEAD full/提交时间/源码干净度快照；默认全量构建断言（BUILD SUCCESS、Tests run 可解析、jar 新鲜度）；报告记录构建窗口/测试数/jar 完整 SHA256/端口环境；删除 558/旧 HEAD 硬编码；`-SkipBuild` 不再虚报 BUILD SUCCESS；原始 JSON 增加溯源。保留全部既有断言。 |
| `scripts/drill-ai-outage.ps1` | 同上溯源/构建修复；重写 DR-3A/3B/3C runbook（代码依据/影响面/未实测预期/复现前提/注入与恢复步骤/判据）；报告 §1/§8/§10 与命令说明诚实化；删除 558/未证实声明。 |
| `docs/evidence/M4-perf.md` | 由脚本默认全量构建重生成（HEAD `8f9e1a8`，业务 622 / ai 319，jar SHA256/构建时间/端口齐全；P95 全达标；无 558）。 |
| `docs/evidence/M4-drills.md` | 由脚本默认全量构建重生成（HEAD `8f9e1a8`，622/319，jar SHA256；AI 停机/恢复实测；Redis/DB/DashScope 明确未实测，runbook 修正；结论改为部分通过）。 |
| `docs/evidence/self-M4-g5-fix.md` | 本记录（新建）。 |
