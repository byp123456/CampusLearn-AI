# M3 G4 独立验证报告 Round 2（G5 修复轮后）

> 角色：**独立验证 Agent（M3 G4 Round 2）**，未参与 M3 编码 / G5 修复轮编码，不采信写码 Agent 自述；全部命令在**新开的干净 pwsh 进程**中重跑。
> 基线：**HEAD `32da501774db1360d9a8203ae248ba053f242d39`**（short `32da501`，`docs: record m3 g4/g5 gates and rerank fix`，2026-12-04 22:26:28 +08:00），分支 `master`。修复链对照基线 `771973a`：`4e9cd6e`（ai-service 慢调用 CB + 测试）→ `b16e133`（解释异步缓存 + 业务 CB）→ `66d56f8`（E2E-C 断言）→ `32da501`（Implements/OpenAPI/证据/门禁文档）。
> 铁律遵守：**未修改任何代码/测试/配置/契约/脚本/pom/前端**；未 `git add/commit/checkout/reset`；未删除或跳过测试；未使用 `-DskipTests`；未触碰用户未提交文件（`CampusLearn_AI_PRD.md` M、`docs/resume/CampusLearnAI-resume.md` D）；未触碰 8080/8081 用户 IntelliJ 实例；**唯一仓库写入是本证据文件**（构建产物 `target/`、`frontend/dist/` 均在 `.gitignore` 内）。
> 执行窗口：2026-12-04 22:26:42 → 22:45 左右（+08:00）。日志均在 `%TEMP%`（仓库外）。

## 0. 结论摘要

| 项 | 结果 |
| --- | --- |
| **结论** | **PASS WITH RISKS**（机械门禁全绿、无 blocking；G5 两项 major 的机制已闭环并由独立实测复核；但存在 1 项**配置校准类 major 风险**与 1 项**G1 文档基线矛盾**，须进入 G6/G7 台账，见 §8） |
| 业务命令 | `clean compile` / `test` / `verify` / `clean package` **全部 exit=0 / BUILD SUCCESS**；**Tests run: 558，Failures: 0，Errors: 0，Skipped: 0**（`test`/`verify`/`clean package` 三条一致；surefire XML 汇总 classes=89/tests=558/0/0/0）；jar `campuslearn-core-0.1.0-SNAPSHOT.jar` 63,343,550 B（60.4 MB） |
| ai-service | `clean verify` **exit=0 / BUILD SUCCESS**；**Tests run: 319，Failures: 0，Errors: 0，Skipped: 0**（surefire XML classes=54/tests=319/0/0/0）；jar `ai-service-0.1.0-SNAPSHOT.jar` 100,250,709 B（95.6 MB） |
| 前端 | `type-check` exit=0；`test` **63 files / 491 tests passed**（28.39s）；`build` exit=0（`vue-tsc && vite build`，built in 1.05s），dist 102 files / 1,089,002 B，**dist 内 mock-pay 命中 0** |
| M3 E2E | **独立复跑 8/8 PASS**（exit=0，216.3s；端口 18081/18080；E2E 内构建业务 558、ai-service 319 全绿）；**8080/8081 全局未触碰**，18080/18081 结束后已释放、无残留 java 进程 |
| E2E-C 异步解释 | **符合 v1.5.2 语义且实测 cache_hit**：首次 200、客户端 **83ms**（服务端日志 latencyMs=49）/`explainAvailable=false`/`fallback=false`/items=5；后台异步重排 **1974–2009ms 后**写缓存（同 traceId 日志）；轮询第 2 次 200、客户端 **35ms**（服务端 20ms）/`explainAvailable=true`/`explainText` 非空；中间轮询命中 `dedupe lock held`（SETNX 防抖生效，同 key 仅 1 次真实 AI 调用） |
| G5 修复抽查 | 主响应**不再同步等待 AI**（服务无 reranker 依赖 + 实测 83ms）；Redis 解释缓存 **key/TTL=300s/SETNX=10s** 代码+真实 Redis 实测一致（3 个真实 key，写入 22:36:11.9 → 22:41:17 TTL=-2 精确 300s 过期）；业务 CB `slowCall 1200ms/50%` + 超时计失败 + OPEN 跳过 AI（单测 13+3 用例）；ai-service `dashscope-rerank` 独立 1200ms/50%、`dashscope-chat` 保持 15s（8 用例含配置断言） |
| 红线 | RED-01～07 **未触碰**；RED-04 order 源码/迁移 **diff 为空**（`git diff 771973a..HEAD -- campuslearn-core/src/main/java/com/campuslearn/order`、`-- .../db` 均空；无 pom/frontend 变更） |
| 新发现（本验证独立观测） | **R2-MAJ-01（校准风险）**：业务+ai-service rerank CB 慢调用阈值 1200ms **低于本轮真实重排延迟 1852–2080ms**，minCalls=10/窗口 20/慢调用率 50% 下稳态约 10 次调用后双端 CB 会持续 OPEN，解释缓存可能“填不起来”（机制正确但阈值口径与既有 M2 教训相反）；**R2-MAJ-02（文档基线）**：G1 已批准的 `docs/spec/M3-recommend.md`/`docs/plan/M3-tdd.md` 仍写 600ms 同步预算与 `fallback=true`，与 v1.5.2 不一致（`Implements.md` v1.5.2 / OpenAPI v1.5.2 / `D-M3-11` 已更新） |
| 可进入 G6/G7 | **G6：可以**（机械回执全绿、证据落盘；G6 清单须纳入 §8 的 R2-MAJ-01/02）。**G7：不建议直接批准**（需人类对 CB 阈值口径决策/修复、G1 文档追认、M2 G7 补签、异步“首次无解释”UX 书面接受等前置） |

## 1. 环境与基线

| 项 | 值 |
| --- | --- |
| 工作目录 | `C:\Users\byp\Desktop\CampusLearn AI` |
| PowerShell | 7.5.5 |
| Git | 2.56.0.windows.2；分支 `master`；HEAD=`32da501`（commit 2026-12-04T22:26:28+08:00） |
| JDK | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`；`java version "21.0.12.1" 2026-08-18 LTS`（`. .\scripts\mvn-env.ps1` 注入；脚本加载 `.env.local` 20 个 key，值不打印） |
| Maven | 3.9.9（wrapper） |
| Node / npm | v20.19.6 / 10.8.2（前端 `engines.node>=20.19.0`；前端用 npm，`package-lock.json`） |
| 中间件（.NET TcpClient 端口探测，未用 Test-NetConnection） | MySQL 3306=True、Redis 6379=True、PG 5432=True（真实中间件集成测试，无 H2） |
| Docker CLI | 未安装（本项目按既有约定用本机真实 MySQL/PG/Redis test 库；G5 未新增 Testcontainers/H2 依赖、pom 无变更） |
| 端口（验证前/后） | 8080=True / 8081=True（**用户 IntelliJ 实例，全局未触碰**：业务 pid 50116 起于 18:26:45、ai-service pid 31120 起于 18:34:16，验证前后不变）；18080/18081 验证前 False → E2E 期间被占用 → 验证后 False（已释放） |
| git status（开始时） | ` M CampusLearn_AI_PRD.md`、` D docs/resume/CampusLearnAI-resume.md`（**用户未提交文件，非本 Agent 改动，未触碰/未暂存**）；其余干净 |
| git status（结束时） | 上述 2 条用户文件 + `?? docs/reviews/M3-review-r2.md`（**并发的 G5 r2 审查产物，非本 Agent 写入**，mtime 22:37:02） + 本证据文件（唯一自主写入）。仓库 `docs/evidence/M3-e2e.md` SHA256 全程未变（`81D4B0DC22114A051A00AAF72B4987B2DB91BA7A8AA6AE9C91B5041D71BE1C82`，E2E 报告写入 `%TEMP%`，未覆盖仓库证据） |
| 临时覆盖 | 未设置任何 `AI_*`/`CB_*` 环境覆盖；E2E 仅脚本进程内注入 `AI_SERVICE_BASE_URL=http://127.0.0.1:18081` 并在 finally 恢复（脚本既有行为）；无 `-DskipTests` |

> 并发说明：验证期间另一 G5 r2 审查 Agent 于 22:37:02 写入 `docs/reviews/M3-review-r2.md`（40,634 B），本 Agent 未触碰、未以其替代本报告的证据；本报告结论仅基于本 Agent 实际运行结果（§6.5 的校准风险为本 Agent 独立从配置+实测延迟推导，与该并发审查的 NEW-MAJ-01 方向一致，但不引用其作为通过依据）。

## 2. 业务单体命令（干净 shell 独立重跑，未附加任何 skip 参数）

每条命令均为新开 pwsh 进程、先 `. .\scripts\mvn-env.ps1`，原文执行：

```powershell
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
```

| # | 命令 | exit | BUILD | 耗时 | surefire 汇总 | 完整日志 |
| --- | --- | --- | --- | --- | --- | --- |
| 1 | `.\mvnw.cmd clean compile` | 0 | SUCCESS（11.517 s；编译 **322** 源文件；无测试） | 11.5s | —（compile 不跑测试） | `%TEMP%\m3-g4r2\business-1-clean-compile.log` |
| 2 | `.\mvnw.cmd test` | 0 | SUCCESS（01:03 min；另编译 97 测试源文件） | 63s | **Tests run: 558, Failures: 0, Errors: 0, Skipped: 0** | `%TEMP%\m3-g4r2\business-2-test.log` |
| 3 | `.\mvnw.cmd verify` | 0 | SUCCESS（56.618 s） | 57s | **Tests run: 558, Failures: 0, Errors: 0, Skipped: 0** | `%TEMP%\m3-g4r2\business-3-verify.log` |
| 4 | `.\mvnw.cmd clean package` | 0 | SUCCESS（01:11 min） | 71s | **Tests run: 558, Failures: 0, Errors: 0, Skipped: 0** | `%TEMP%\m3-g4r2\business-4-clean-package.log` |

关键回显（原文摘录）：

```text
[INFO] Compiling 322 source files with javac [debug parameters release 21] to target\classes   # clean compile
[INFO] Tests run: 558, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- 最终 `clean package` 产物：`campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（**63,343,550 B = 60.4 MB**，mtime 2026-12-04 22:30:44）。
- 交叉核对（最终 target 的 Surefire XML 求和，非仅解析摘要）：**classes=89，tests=558，failures=0，errors=0，skipped=0**（`campuslearn-core\target\surefire-reports\TEST-*.xml`）。
- 基线对照：G4 r1（`771973a`）为 542 tests / classes=86 → G5 修复轮 **+16 tests / +3 类**（`RecommendExplainAsyncServiceTest` 4、`RecommendExplainCacheTest` 6、`RecommendExplainCacheTtlContractTest` 1，其余为既有类增强），与自证 542→558 一致。
- 命令未使用 `-DskipTests` / `-Dmaven.test.skip`；surefire XML 中 `skipTests|maven.test.skip` 属性命中 = **0**，0 skipped 与 XML 双重佐证。
- 4 条命令总耗时 210.5s（Stopwatch）。

## 3. ai-service（第 5 条后端验证命令）

```powershell
. .\scripts\mvn-env.ps1
cd ai-service
.\mvnw.cmd clean verify
```

| 项 | 结果 |
| --- | --- |
| exit / BUILD | **0 / BUILD SUCCESS**（55.962 s；编译 116 主源文件 / 67 测试源文件） |
| surefire | **Tests run: 319, Failures: 0, Errors: 0, Skipped: 0** |
| XML 汇总 | classes=54，tests=319，failures=0，errors=0，skipped=0 |
| jar | `ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（**100,250,709 B = 95.6 MB**，mtime 2026-12-04 22:31:52） |
| 基线对照 | G4 r1 316 → **319（+3）**：`RecommendResilienceSlowCallTest` 2 + `RecommendRerankApiContractTest` +1（配置断言） |
| 日志 | `%TEMP%\m3-g4r2\ai-service-verify.log` |

## 4. 前端（`frontend/`，npm）

| 命令 | exit | 结果 | 证据 |
| --- | --- | --- | --- |
| `npm run type-check` | 0 | `vue-tsc --noEmit` 无错误 | `%TEMP%\m3-g4r2\frontend-type-check.log` |
| `npm run test` | 0 | **Test Files 63 passed (63)；Tests 491 passed (491)**；Duration 28.39s（Start at 22:32:10） | `%TEMP%\m3-g4r2\frontend-test.log` |
| `npm run build` | 0 | `vue-tsc --noEmit && vite build` 成功（✓ built in 1.05s） | `%TEMP%\m3-g4r2\frontend-build.log` |

- 前端 spec 文件实际数量 = **63**（与 491 tests 一并核对；G4 r1 同为 63/491，本轮前端无变更）。
- **`dist` 内 `mock-pay|mockpay|MockPay` 命中 = 0**（递归逐文件内容扫描 102 个文件，命中文档数 0；AC-FE-07 保持）。
- 产物：dist **102 files / 1,089,002 B**（与 G4 r1 完全一致）。

## 5. M3 E2E 独立复跑（本次重点）

### 5.1 命令与端口

```powershell
. .\scripts\mvn-env.ps1
.\scripts\e2e-m3.ps1 -AiPort 18081 -BizPort 18080 -ReportPath "$env:TEMP\m3-g4r2\e2e.md"
```

- 实际执行脚本自动预检：**8080 LISTENING（用户业务实例，未触碰）**；**8081 被用户 ai-service 实例占用（未触碰）** → 本次 ai-service 用 **18081**、业务用 **18080**；18080/18081 预检均空闲；中间件 3306/6379/5432=True。
- 报告写入**临时目录** `C:\Users\byp\AppData\Local\Temp\m3-g4r2\e2e.md`；**未覆盖仓库 `docs/evidence/M3-e2e.md`**（SHA256 前后一致，见 §1）。
- E2E 脚本真实构建业务 jar + ai-service jar（全测试、无 skip）+ 真实启动 + 真实 HTTP（真实 MySQL/PG(pgvector)/Redis/DashScope），非 mock。
- 运行时间：2026-12-04 22:32:55 → 22:36:31（总耗时 **216s / 216.3s Stopwatch**），exit=0。

### 5.2 结果：8/8 PASS

| 用例 | 场景 | HTTP | code | 结果 | traceId |
| --- | --- | --- | --- | --- | --- |
| E2E-A | 冷启动推荐（新学生 HOME，limit=5） | 200 | 0 | ✅ PASS | `8cd86858135b472d` |
| E2E-B | 行为/学习场景推荐（teacher LEARNING） | 200 | 0 | ✅ PASS | `85eb4d0928ed470e` |
| **E2E-C** | **LLM 解释异步缓存（首次不等待 + 二次命中/降级）** | **200** | 0 | ✅ PASS（**cache_hit**） | `c60c394ccf894eef` |
| E2E-D | 埋点幂等（同 eventId 单批重复 + 重发） | 200 | 0 | ✅ PASS（accepted=1/dup1 → 0/dup2；MySQL 仅 1 行） | `8b47d6db340a4e21` |
| E2E-E | 质量台（低置信兜底 + 列表 + 指标） | 200 | 0 | ✅ PASS | `e8df854ec712420c` |
| E2E-F | FAQ 闭环（新增 → 兜底 FAQ → 列表 → 删除） | 201 | 0 | ✅ PASS | `d230f353418e4933` |
| E2E-G | AI 停机降级（推荐规则结果 + 核心接口 + 恢复） | 200 | 0 | ✅ PASS | `0a0c75e988234893` |
| E2E-H | 权限（STUDENT / 未登录访问质量台） | 403 | 2002 | ✅ PASS | `14df052705dd48d8` |

- **E2E 内构建测试数**：业务构建 `.\mvnw.cmd -pl campuslearn-core clean package` **exit=0，Tests run: 558, Failures: 0, Errors: 0, Skipped: 0**（86s，jar 60.4 MB，22:34:22）；ai-service 构建 `.\mvnw.cmd clean package` **exit=0，Tests run: 319, Failures: 0, Errors: 0, Skipped: 0**（83s，jar 95.6 MB，22:35:45）。
- 启动：ai-service 11s 就绪（签名 health status=UP，postgres/pgvector/redis=UP，dashscope configured=True）；业务单体 11s 就绪（/actuator/health UP）；Flyway V12 success=1、`recommend_events` 表存在=1。
- 数据清理：测试 FAQ 已删、测试埋点行 1→0、冷启动用户 200→FROZEN、会话登出（teacher/admin 200，student 401 属服务端已吊销会话的预期）；残留仅 PG 低置信质量数据（只增不删，设计内）与 Redis 低置信缓存（TTL 600s 自动过期）。

### 5.3 E2E-C 异步解释语义（重点复核，真实回显）

| 请求 | HTTP | 客户端耗时 | 服务端 latencyMs | explainAvailable | fallback | itemCount | traceId |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 首次（缓存 miss，立即返回 + 异步提交） | 200 | **83ms** | 49 | **false** | **false** | 5 | `c60c394ccf894eef` |
| 中间轮询（缓存未就绪，防抖命中） | 200 | 17ms（服务端日志） | 17 | false | false | 5 | `a005d56d101f4bb0` |
| 第二次（轮询 2 次后，缓存命中） | 200 | **35ms** | 20 | **true**（`explainText` 非空） | false | 5 | `7a502d72ad694af1` |

- 后台异步重排真实发生（首次响应返回后约 2s）：
  - 业务日志：`recommend rerank applied ... explainAvailable=true costMs=2008 circuitState=CLOSED` → `recommend explain async cached ... written=true costMs=2009`（traceId=`c60c394ccf894eef`）；
  - ai-service 日志：`recommend rerank completed traceId=c60c394ccf894eef latencyMs=1974 circuitState=CLOSED`。
- **SETNX 防抖生效**：首个请求后、缓存写入前的轮询请求日志为 `recommend explain async skipped: dedupe lock held`；整个 COURSE_DETAIL 场景 ai-service 只收到 **1 次** rerank 调用（同 traceId），未因轮询产生重复 AI 调用。
- 结论：主响应**不等待 LLM**（83ms/49ms，断言 <1000ms 通过），首次 `explainAvailable=false/fallback=false`；二次命中缓存 `explainAvailable=true` 且 `explainText` 非空；`fallback` 未因解释未就绪置 true——与 `Implements.md` v1.5.2 §7/§7.1/§11.2、`docs/openapi/v1.yaml` v1.5.2 语义一致。E2E-C 报告结论字段 `outcome=cache_hit`、`first_within_1000ms=true`、`first_semantics_ok=true`、`second_semantics_ok=true`、`is_5xx=false`。

### 5.4 Redis 解释缓存 key / TTL / SETNX 实测（独立于代码阅读的真实 Redis 取证）

用 .NET TcpClient 直连本机 Redis（`REDIS_HOST/REDIS_PORT`，未打印任何密钥）执行只读命令：

- `PING` → `+PONG`。
- E2E 结束后 `KEYS recommend:explain:*` → **3 个真实 key**（格式与代码 `RecommendExplainCache#key` 完全一致：`recommend:explain:{userId}:{scene}:{courseId|0}:{sha256(排序后 courseId 列表)}`）：

```text
recommend:explain:4:LEARNING:0:a518256d0a49fb64ed5d5c8668ef9d93cfd5c408c71866e9fceef3963efcb7f8
recommend:explain:39:HOME:0:acaf8301c740b2d93f1250f69ec11f0114f5ebd1ff93fe576539605de2b167a1
recommend:explain:4:COURSE_DETAIL:1:3d3ceefc25cb6104a5b5f3204448e1c35dffe04ba06e808dabfccc29c271223f
```

- 值结构（COURSE_DETAIL key，真实内容）：`{"ranking":[11,5,12,15,3],"explanation":"按规则分从高到低排序，优先推荐热门课程中得分更高的E2E免费学习课和AI应用开发课。"}` —— 与 `CachedExplain(ranking, explanation)` 完全一致。
- **TTL=300s 精确生效**：三 key 写于 22:36:11.8–11.9（业务日志 `written=true costMs=...`）；验证中（约 22:41:06）`TTL` 剩余 **4–5s**；22:41:17 复核 `TTL=-2` / `PTTL=-2`（**已过期**），与 22:36:11 起算 300s 完全吻合。默认值来自 `app.ai.recommend.explain-cache-ttl-seconds=${AI_RECOMMEND_EXPLAIN_CACHE_TTL_SECONDS:300}`。
- SETNX 防抖 TTL 10s（`recommend:explain:*:submit`）由代码 + E2E 日志 `dedupe lock held` + `RecommendExplainCacheTest.submitLock` 单测共同佐证（验证时 submit key 已按 10s TTL 过期，属预期）。
- 结论：**key 格式 / TTL 300s / SETNX 10s 防抖**与 v1.5.2 契约及自证一致，且为真实 Redis 实测而非仅单测。

### 5.5 端口/进程清理与 8080/8081 未触碰

- 结束清理：`已停止 business pid=36252`、`已停止 ai-service-recover pid=12292`；`18080=CLOSED，18081=CLOSED`。
- 验证后独立复查：8080=True、8081=True（用户实例存活，pid 50116/31120 起始时间不变）；18080=False、18081=False；无本验证启动的残留 java 进程（仅剩用户 3 个 java 进程：DataGrip 33520、业务 50116、ai-service 31120）。
- 8081 用户 ai-service 实例全程未被重启/停止（E2E 停机演练只停本脚本启动的 18081 进程；恢复进程实际参数为 `--server.port=18081`，见 §5.6）。

### 5.6 观察到的小问题（minor，非阻塞）

1. **E2E 恢复演练日志文案硬编码 8081**：`scripts/e2e-m3.ps1:1514` 打印 `恢复演练：重启 ai-service（local/8081）`，但实际启动参数为 `--server.port=$AiPort`（本次 18081）。仅日志文案误导，不影响行为/证据；建议改为动态端口。
2. **E2E-C 二次断言允许“降级 false”**（脚本 `secondSemanticsOk` 允许 `explainAvailable=true` 或 `false`）：本次真实运行命中 `cache_hit` 故核心用户价值已由实测证明，但该断言在“缓存永不填充/双端 CB 常态 OPEN”时仍可能 PASS，守护力偏弱（建议 AI 可用时强制二次为 true）。
3. 采样噪声：恢复演练日志 `ai-service 已恢复（11s）` 为脚本轮询口径，可接受。

## 6. G5 修复抽查（MAJ-01 异步解释 / MAJ-02 慢调用熔断）

### 6.1 推荐主响应不再同步等待 AI（PASS）

- 代码：`RecommendServiceImpl` 构造器**不注入 `RecommendReranker`**，主链路只做规则召回 + `RecommendExplainCache.get` + `RecommendExplainAsyncService.schedule`；命中缓存则应用 ranking+解释，未命中**立即返回**规则结果（`RecommendServiceImpl.java:68-69,122-159`）。
- 单测：`RecommendApiContractTest.asyncExplainCacheAppliedOnSecondRequest`（mock AI 慢 300ms，首次断言 <1s 且 false/false，二次 true/text 且 <1s）；`RecommendServiceImplTest`（miss 立即返回、<300ms 断言、缓存命中应用 ranking）。
- 实测（本轮 E2E）：首次 83ms（服务端 49ms），后台 2009ms 后才完成重排/写缓存 → **主响应与 AI 时延解耦**；对比 G4 r1 的“固定等 ≈600ms”，修复目标达成。

### 6.2 Redis 解释缓存 key / TTL / SETNX（PASS）

- `RecommendExplainCache`：key=`recommend:explain:{userId}:{scene}:{courseId|0}:{sha256(排序后 courseId 列表)}`（顺序无关）；TTL `explain-cache-ttl-seconds`（默认 300s）；SETNX 防抖 key 后缀 `:submit`、TTL `dedupe-seconds`（默认 10s）；读写/序列化/Redis 异常一律 fail-open（`get` 返回 empty、`put` 返回 false、`tryAcquireSubmitLock` 返回 false 且不提交异步，避免打爆 AI）；`applyRanking` 校验 ranking 与当前 items 集合完全一致（无重复/越界），非法则 evict 按 miss 处理。
- 配置：`app.ai.recommend.async-budget-ms=3000`、`explain-cache-ttl-seconds=300`、`dedupe-seconds=10`、`async-executor.pool-size=4/queue-capacity=64`（全部 `${ENV:default}` 可覆盖；`RecommendRerankProperties` 有边界收敛）。
- 单测/契约：`RecommendExplainCacheTest`（6：key 隔离/顺序无关/JSON/TTL/Redis 故障 fail-open/SETNX/ranking 校验）、`RecommendExplainAsyncServiceTest`（4：成功写缓存、防抖/开关/空候选跳过、降级/异常不写、执行器拒绝不抛错）、`RecommendExplainCacheTtlContractTest`（1，**真实 Redis TTL=1s**：命中→过期→重新 miss→异步再生→再命中）；**真实 Redis 实测见 §5.4**（key 格式、值结构、300s 过期）。

### 6.3 业务 CB 慢调用 1200ms/50% + 超时计失败 + OPEN 跳过 AI（PASS）

- 配置：`RecommendRerankConfig` 用 `CircuitBreakerConfig.custom()` 装配独立 `aiServiceRecommend`：failureRate 50%、COUNT_BASED 窗口 20、minCalls 10、open 30s、half-open 3，**slowCallDurationThreshold=1200ms、slowCallRateThreshold=50%**；`application.yml` `app.ai.recommend.circuit-breaker.slow-call-duration-ms=${AI_RECOMMEND_CB_SLOW_CALL_MS:1200}`、`slow-call-rate-threshold=${AI_RECOMMEND_CB_SLOW_CALL_RATE:50}`。
- 计费：`RecommendReranker.rerank` 把“后台预算等待”整体包进 `circuitBreaker.executeSupplier(...)`；`CompletableFuture.get(async-budget-ms)` 超时抛 `RerankTimeoutException`（CB 记失败），慢成功按真实耗时记慢调用；`CallNotPermittedException`（OPEN）→ 快速降级、不调 AI、不写缓存。
- 测试：`RecommendRerankerTest` 13（含 `rerank_slowSuccessfulCallsOpenCircuit` 150ms 慢成功 2 次→OPEN、第三次 `verify(times(2))` 不再调用；`rerank_timeoutFallsBackAndCountsCircuitFailure` 失败计数=1；`rerank_timeoutsOpenCircuitAndSkipAi`；`rerank_circuitOpenFallsBack`）；`RecommendRerankConfigTest` 3（1200ms/50%、3000ms/300s/10s/4·64 装配断言）。
- 实测（本轮 E2E）：3 次真实重排延迟 **1852 / 2080 / 1974 ms**（均 >1200ms，会被计为慢调用），`circuitState=CLOSED`（未达 minCalls=10），与配置机制一致。

### 6.4 ai-service rerank 慢调用配置（PASS）

- `ai-service/src/main/resources/application.yml`：default（答疑 `dashscope-chat`/`dashscope-embedding`）`slow-call-duration-threshold: 15s`、`slow-call-rate-threshold: 50`、minCalls 10/窗口 20/open 30s；**独立实例 `dashscope-rerank` 覆盖 `slow-call-duration-threshold: 1200ms`、`slow-call-rate-threshold: 50`**（base-config: default 合并且不改答疑）；`RecommendRerankService` 只包裹 ChatModel 调用，CB OPEN 时捕获 `CallNotPermittedException` 返回 200 兜底（不调模型、不 5xx）。
- 测试：`RecommendResilienceSlowCallTest` 2（慢而成功 2 次→OPEN、OPEN 后 ChatModel 调用次数停在 2；低于阈值保持 CLOSED 且慢调用计数 0）；`RecommendRerankApiContractTest` 8（含配置断言 1200ms/50% 且 `dashscope-chat` 仍 15s）。

### 6.5 配置与真实延迟的校准风险（本验证独立发现，非机制缺陷）

- 事实：本轮 E2E 实测 ai-service rerank 延迟 **1852 / 2080 / 1974 ms**（业务侧日志 costMs=1914–2414ms，含等待/序列化开销），而业务与 ai-service 的慢调用阈值均为 **1200ms**；两者 minCalls=10、窗口 20、慢调用率阈值 50%、open 30s。
- 推导（Resilience4j 语义：慢成功也计入慢调用率）：正常流量下同用户/场景第 11 次左右调用起，窗口内慢调用率≈100% ≥50% → **双端 rerank CB 进入 OPEN**；OPEN 后异步重排被跳过且不写缓存（30s 窗口），随后 half-open 只放行少量探测，若仍慢则再次 OPEN。后果是**解释缓存长期“冷”，`explainAvailable=true` 在稳态真实环境中可能难以出现**（机制本身工作正常，但阈值口径把“正常慢”当“异常慢”）。
- 该风险与 ai-service 同文件既有 M2 教训相反（`application.yml:124-127` 注释明确“慢阈值必须高于真实 P95，否则会把正常慢调用误判并过早 OPEN”，答疑因此从 5s 调到 15s），而 rerank 反向下调到 1200ms。
- 影响定级：major（用户价值/配置校准），**不构成契约违反**（推荐仍 200 + 非空 + 语义正确），本轮机械门禁不受影响 → 不影响本报告 PASS WITH RISKS 结论，但应作为 G6 输入、G7 前置决策项（§8 R2-MAJ-01）。
- 另：`docs/evidence/self-M3-g5-fix.md` §5 将 1200ms 解释为“与真实 qwen-plus 重排 ≈1.5–2.0s 匹配”，本轮实测表明 1200ms 实为**小于**真实延迟而非匹配。

## 7. 卫生与红线

| 项 | 证据/结果 |
| --- | --- |
| 仓库写入 | 仅本文件；构建产物在 `.gitignore`（target/dist）；用户文件 `CampusLearn_AI_PRD.md`/`docs/resume/...` 未触碰；仓库 `docs/evidence/M3-e2e.md` SHA256 未变；并发 `docs/reviews/M3-review-r2.md` 非本 Agent 写入 |
| 密钥/敏感信息 | `git diff 771973a..HEAD` 内 `sk-*`/直写密码类模式命中 = **0**；全仓 tracked 文件 `sk-[A-Za-z0-9]{8,}` = **0**；`.env.local` 被 `.gitignore` 忽略（`git check-ignore` → `.env.local`）；本报告与命令回显均未打印密钥/Token/密码 |
| 跳过/禁用/H2 | 源码树（`campuslearn-core/src`、`ai-service/src`、`frontend/src`、`scripts`）内 `@Disabled`/`@Ignore`/`jdbc:h2`/`H2Dialect` = **0**；`-DskipTests`/`-Dmaven.test.skip` 仅出现在文档字符串/注释（脚本报告文案），本验证未使用；三轮 surefire 均 `Skipped: 0` 且 XML 汇总 skipped=0 |
| OpenAPI 一致性 | `com.campuslearn.contract.OpenApiConsistencyTest` 在 `test`/`verify`/`clean package` 三轮均通过（1 test）；`docs/openapi/v1.yaml` v1.5.2 的 `explainAvailable`/`fallback` 描述与实现一致（§5.3） |
| RED-01 | G5 diff 内 `nacos`/`gateway`/`openfeign`/`sentinel`/`seata` 命中=0；无 pom 变更；ai-service `NacosExclusionTest` 3 tests 通过 |
| RED-02/RED-03 | 无数据源/依赖变更（diff 无 pom/配置数据源变更）；ai-service 仍不连业务 MySQL；测试真实 MySQL/PG 分离 |
| **RED-04（重点）** | `git diff 771973a..HEAD` 对 `campuslearn-core/src/main/java/com/campuslearn/order` **为空**、对 `campuslearn-core/src/main/resources/db`（Flyway 迁移）**为空** → 下单幂等/唯一索引未触碰；order 相关测试 27 个全绿（6+2+2+4+9+4） |
| RED-05 | 全量测试真实执行：业务 558、ai-service 319、E2E 8/8；无 skip/H2 |
| RED-06 | 无新增硬编码密钥；配置均 `${ENV:default}` 占位；`.env.local` 不入仓 |
| RED-07 | G5 变更源码/配置 diff 内 `synchronized` 命中=0；异步任务用有界线程池 + 虚拟线程 `CompletableFuture`，未在 synchronized 内做远程调用 |
| AGENTS §5.2 | 未新增/修改查询 SQL（diff 无 mapper/XML/迁移），EXPLAIN 要求不适用 |
| AGENTS §6.3 | LLM 只做重排解释、不进入召回主链路、不阻塞主响应（§6.1）；学习链路未调用推荐/AI（diff 无 learning/**） |

## 8. 残余风险（G6/G7 台账输入）

| 编号 | 事项 | 级别 | 本轮证据/说明 | 处置建议 |
| --- | --- | --- | --- | --- |
| **R2-MAJ-01** | **rerank CB 慢调用阈值 1200ms < 真实重排 1852–2080ms**，minCalls 10 + 慢调用率 50% 下双端 CB 稳态会 OPEN，解释缓存可能填不起来（“解释可用”退化为低概率事件） | major（校准，非契约违反） | §6.5（配置 + E2E 实测延迟 + Resilience4j 语义）；并发 G5 r2 审查独立提出同方向 NEW-MAJ-01 | G7 前二选一：① 阈值上调（业务侧至 ≥异步预算 3000ms 或不把慢成功计入；ai-service rerank 调至正常 P95 之上如 4000–5000ms，答疑保持 15s），并补“正常 1.5–2s 连续 ≥10 次不 OPEN”回归测试；② 人类书面接受“保护优先、解释真实环境基本不可用”，并同步修正契约/产品口径（含质量台 `circuitOpenCount` 误读风险） |
| **R2-MAJ-02** | G1 已批准 Spec/Plan 仍写 600ms 同步预算 + LLM 失败 `fallback=true`（含 AC-M3-04），与 v1.5.2 异步语义/`fallback` 收窄矛盾 | major（文档一致性/门禁依据） | `docs/spec/M3-recommend.md:29,44,82,93,156,170,209,256`、`docs/plan/M3-tdd.md:34,86`、`docs/decisions.md:135`（D-M3-04 未更新）vs `Implements.md` v1.5.2、OpenAPI v1.5.2、`D-M3-11` | G7 前更新 Spec/Plan 至 v0.2 并由人类追认 D-M3-11（G1 变更）；G6/G7 台账注明“本轮测试/E2E 按 v1.5.2 语义验收，AC-M3-04 已由 D-M3-11 取代” |
| R2-01 | **首次请求无解释**（`explainAvailable=false`）为异步固有语义；首访用户可能长期未见解释 | 产品取舍（G7 接受） | §5.3；契约 v1.5.2 已明确；E2E-C 实测 | G7 书面接受 UX；如需首次即可用需改同步语义（与 REC-03 冲突，需另行确认） |
| R2-02 | 在途 DashScope 调用无法被 `CompletableFuture.cancel` 中断 | 残余（低） | 已移出主响应链路，超时计 CB、OPEN 不再发起、受内部 AI 客户端 read timeout（配置 25s）收敛；有界池 4/64 + 虚拟线程 | G7 知悉；高并发压测登记连接占用 |
| R2-03 | 候选池 top-N 限制（`limit*3`，上限 `MAX_CANDIDATES`）+ rerank 只对 ≤10 规则候选重排 → 召回质量取决于规则池 | 既有设计（低） | `RecommendServiceImpl` candidateLimit；G4 r1 已登记 | 后续质量优化（M4/后续里程碑），非本轮阻塞 |
| R2-04 | 质量台指标为 P0 近似口径（进程累计/近似 P95/当前熔断采样） | 已知（低） | E2E-E metrics.note；`D-M3-06` | G7 知悉；前端展示 note |
| R2-05 | `explain` 链路主响应新增 2 次同步 Redis 往返（GET+SETNX），fail-open 只覆盖异常不覆盖“慢 Redis” | minor | 代码审查；本轮 E2E 延迟 20–83ms 正常 | 后续可加短超时/异步防抖；压测登记 |
| R2-06 | 防抖锁在提交失败/执行器拒绝/异步失败时不释放（10s TTL 内同 key 不再重试） | minor | `RecommendExplainAsyncService.schedule` 未在失败路径删锁 | 失败路径释放锁或缩短 TTL |
| R2-07 | E2E-C 二次断言允许降级 false（守护力偏弱）；恢复演练日志文案硬编码 8081 | minor | §5.6 | AI 可用时强制二次 true；日志改动态端口 |
| R2-08 | 端口占用：8080/8081 被用户 IntelliJ 实例占用，E2E 必须用 18080/18081 | 环境（已管理） | 本报告全程未触碰用户实例；18080/18081 已清理 | 保持；CI 环境需保证 18080/18081 空闲 |
| R2-09 | **G4-01（M1.8 `TeacherLearningApiContractTest` 依赖真实 MySQL 测试库、用户残留 5,112 行 + `nanoTime` 后缀偶发撞 `users.uk_users_username`）未处置** | major（既有，非 M3 代码） | G4 r1 登记；本轮 558 用例共执行 4 次（test / verify / clean package / E2E 内构建）全绿（未复现），但根因仍在 | 后续整改（测试数据清理/唯一后缀），G7 台账保留 |
| R2-10 | 教师答疑 P1（D-M3-08）未实现；M2 G7 人类签字仍空 | 范围/门禁（登记） | 与 M3 P0 出口无关，不阻塞 G6 | G7 补齐 M2 G7 签字；P1 押后登记 |
| R2-11 | 文档/证据漂移：仓库 `docs/evidence/M3-e2e.md` 仍为 r1 旧语义（542/316、600ms/`fallback=true`）；`self-M3-g5-fix.md` 写“未 git commit”但实际已随 `32da501` 提交；README/01-process 行未同步 | minor（可追溯性） | 本轮仅新增本 r2 回执（未改旧文件） | G6/G7 前由文档 owner 更新/标注“r1 历史证据已被 v1.5.2 取代”；本 r2 证据已落盘仓库 |

## 9. 可进入 G6/G7 的判断

- **业务/G4 机械回执：全绿**。业务 4 条命令 exit=0、558/0/0/0；ai-service 319/0/0/0；前端 63/491 + build（无 mock-pay）；M3 E2E 8/8（含 E2E-C 异步解释 cache_hit）；红色红线未触碰；证据在仓库 `docs/evidence/M3-g4-verification-r2.md`（基线明确 `32da501`）。
- **G6：可以进入**（以本 r2 回执为 G5 修复后 `32da501` 的正式 G4 证据）。G6 门禁清单须显式纳入 R2-MAJ-01（阈值校准）与 R2-MAJ-02（G1 文档追认）。
- **G7：不建议直接批准**。建议前置：① R2-MAJ-01 决策（调阈值+回归测试，或人类书面接受解释低可用）；② R2-MAJ-02 Spec/Plan 更新与 D-M3-11 追认；③ M2 G7 补签；④ 异步“首次无解释”UX 官方接受；⑤ R2-09（G4-01）整改计划登记。

## 10. 复现命令与证据路径（均为本 Agent 实际执行）

```powershell
# 环境
cd "C:\Users\byp\Desktop\CampusLearn AI"
. .\scripts\mvn-env.ps1

# 业务（§2）
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package

# ai-service（§3）
cd ai-service; .\mvnw.cmd clean verify; cd ..

# 前端（§4）
cd frontend; npm run type-check; npm run test; npm run build; cd ..

# M3 E2E 独立复跑（§5；报告写临时目录，不覆盖仓库证据）
.\scripts\e2e-m3.ps1 -AiPort 18081 -BizPort 18080 -ReportPath "$env:TEMP\m3-g4r2\e2e.md"
```

| 证据 | 路径 |
| --- | --- |
| 业务日志 | `%TEMP%\m3-g4r2\business-{1-clean-compile,2-test,3-verify,4-clean-package}.log` |
| ai-service 日志 | `%TEMP%\m3-g4r2\ai-service-verify.log` |
| 前端日志 | `%TEMP%\m3-g4r2\frontend-{type-check,test,build}.log` |
| E2E 报告/日志 | `%TEMP%\m3-g4r2\e2e.md`、`%TEMP%\m3-g4r2\e2e-run.log`；服务/构建日志 `%TEMP%\m3-e2e\`（本次时间戳 `20261204-223255`） |
| 构建产物 | `campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（60.4 MB）、`ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB）、`frontend\dist\`（102 files / 1,089,002 B） |

## 11. 本报告声明

- 本 Agent 未参与 M3 编码与 G5 修复轮编码，未修改任何代码/测试/配置/契约/脚本/前端/pom，未 `git add/commit/checkout/reset`，未删除或跳过测试，未触碰 8080/8081 用户实例与用户未提交文件；**唯一仓库写入即本文件**。
- 本报告所有测试数、E2E 用例结果、Redis 实测、端口状态均来自本 Agent 本轮实际命令回显/日志/HTTP 响应，不采信写码 Agent 自述；并发 G5 r2 审查产物仅作交叉参考且已在 §1 标注。
- 结论：**PASS WITH RISKS**（无 blocking；机械门禁全绿；R2-MAJ-01/02 两项 major 风险须作为 G6/G7 输入）。
