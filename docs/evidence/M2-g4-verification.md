# M2 G4 独立验证报告（AI 答疑可信）

> 验证人：**独立验证 Agent（M2 G4）**，未参与 M2 编码/测试/证据编写，独立上下文。
> 验证对象：**HEAD `0462fe2`**（`[AI] docs: record m2 t2.10/t2.14 completion`，M2 编码完成）；开始验证时 `git status --short` 为空（干净）。
> 验证时间：2026-12-03 22:08 – 22:30（Asia/Shanghai）；命令均在新开的干净 `pwsh` 进程中执行，不采信任何自述回显。
> 铁律遵守：**未修改任何代码/测试/配置/脚本/契约**；未 `git add/commit/checkout/reset`；未删除/跳过测试；未触碰 8080 业务实例。**唯一写入仓库的文件是本证据文件。**
> 说明：`eval-m2.ps1` / `e2e-m2-chat.ps1` 默认会覆盖已被跟踪的 `docs/evidence/M2-eval-report.md`、`docs/evidence/M2-e2e.md`。为遵守"只允许写一个文件"及"git status 除本证据外干净"的约束，本次以既有参数 **`-ReportPath` 将脚本报告重定向到 `%TEMP%\m2-g4\`**（脚本断言/逻辑/阈值零改动），原始报告内容已摘录进本文件，仓库内旧证据文件未被改动。

---

## 0. 结论摘要

**Verdict: PASS WITH RISKS**（0 blocking / 0 major；无失败、无跳过；残余风险见 §8）。

| # | 验证项 | 命令 | 结果 | 关键回显 |
| --- | --- | --- | --- | --- |
| 1 | 后端编译 | `.\mvnw.cmd clean compile` | **PASS** | exit 0 · BUILD SUCCESS · 10.211 s |
| 2 | 后端单测 | `.\mvnw.cmd test` | **PASS** | exit 0 · `Tests run: 449, Failures: 0, Errors: 0, Skipped: 0` · 72 类 · 43.035 s |
| 3 | 后端 verify | `.\mvnw.cmd verify` | **PASS** | exit 0 · `Tests run: 449, Failures: 0, Errors: 0, Skipped: 0` · BUILD SUCCESS · 38.422 s |
| 4 | 后端全量打包 | `.\mvnw.cmd clean package` | **PASS** | exit 0 · `Tests run: 449, ... Skipped: 0` · BUILD SUCCESS · 51.016 s · jar **63,231,980 B（60.30 MB）** |
| 5 | ai-service 独立构建 | `cd ai-service; .\mvnw.cmd clean verify` | **PASS** | exit 0 · `Tests run: 247, Failures: 0, Errors: 0, Skipped: 0` · BUILD SUCCESS · 01:00 min · jar **100,202,560 B（95.56 MB）** · 43 类 |
| 6 | 前端类型检查 | `npm run type-check` | **PASS** | exit 0（无输出 = 0 类型错误） |
| 7 | 前端单测 | `npm run test` | **PASS** | exit 0 · **Test Files 55 passed (55)** · **Tests 399 passed (399)** · 31.59 s |
| 8 | 前端生产构建 | `npm run build`（含 vue-tsc） | **PASS** | exit 0 · 93 个 dist 文件 · gzip 合计 **350.24 kB** · `mock-pay` 命中 **0** |
| 9 | 真实评测（Round 4） | `.\scripts\eval-m2.ps1 -Round 4` | **PASS** | P 引用命中 **100.00%（74/74）**、P 无引用 **0.00%（0/74）**、N 兜底 **100.00%（26/26）** · 0 HTTP 失败 · exit 0 |
| 10 | 业务 `/ai` E2E + 降级演练 | `.\scripts\e2e-m2-chat.ps1` | **PASS** | **5/5 用例 PASS** · 构建内嵌测试 449/0/0/0 · 8080 未触碰 · 18080/8081 已释放 · exit 0 |
| 11 | 红线/卫生（密钥、skip、H2、pom、OpenAPI） | grep / git / 构建回显 | **PASS** | 见 §6 |
| 12 | 测试数核对（449 / 247 / 399） | surefire XML 汇总 + vitest | **一致** | 449（72 类）/ 247（43 类）/ 399（55 文件），与口径**完全一致** |

**建议：可进入 G5（审查）/G6（交付）**；G5 需一并确认 §8 中环境限制与残余风险（尤其 Testcontainers 缺口、语料/FAQ 人工抽检、P95 延迟）。

---

## 1. 环境与基线

### 1.1 基线记录（原文回显）

```powershell
PS> git rev-parse --short HEAD
0462fe2
PS> git status --short
（空 —— 干净）
PS> git log -1 --oneline
0462fe2 [AI] docs: record m2 t2.10/t2.14 completion
```

- 系统默认 `java` 为 11.0.16.1、`JAVA_HOME` 指向无效目录 `D:\JAVA\Java`（详见 §1.6 环境注意）。
- Maven：wrapper **3.9.9**（根与 ai-service 的 `distributionUrl` 均为 apache-maven-3.9.9-bin.zip）。
- OS：Windows 11 家庭中文版，Build 22631。

### 1.2 构建环境（`. .\scripts\mvn-env.ps1` 后）

```text
[mvn-env] loaded .env.local keys: 20
[mvn-env] JAVA_HOME=D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1
java version "21.0.12.1" 2026-08-18 LTS
node v20.19.6 / npm 10.8.2
```

### 1.3 依赖中间件独立连通性/版本核验（不使用 Test-NetConnection；.NET TcpClient + 客户端查询）

| 组件 | 端口 | 结果 | 独立实测 |
| --- | --- | --- | --- |
| MySQL | 3306 | OPEN | `8.0.46`，`utf8mb4_0900_ai_ci`，库 `campuslearn` / `campuslearn_test` |
| Redis | 6379 | OPEN | `3.2.100`（standalone；D-04 已批准的本地偏离，交付基线仍 7.x） |
| PostgreSQL + pgvector | 5432 | OPEN | `PostgreSQL 18.7`，pgvector `0.8.7` |
| 8080 他人业务实例 | 8080 | LISTENING（全程未触碰） | 预先存在进程 PID 11664（创建于 18:08:19，早于本次验证）；本次所有脚本仅做 TCP 监听探测，**未发任何 HTTP 请求、未停进程** |

> 密钥/密码一律只从 `.env.local` 注入进程环境（20 个键，已 `gitignore`），**本证据不记录任何密钥/密码值**。`.env.local` 键名（仅名字）：`DASHSCOPE_API_KEY / DB_* / DB_TEST_* / DEV_ADMIN_PASSWORD / DEV_TEACHER_PASSWORD / INTERNAL_SIGN_SECRET / PAYMENT_CALLBACK_SECRET / PG_* / REDIS_*`。
> 本次运行前已确认：`AI_READ_TIMEOUT_MS` 等临时覆盖**均未设置**，`.env.local` 亦不含该键（业务 `app.ai.read-timeout-ms` 生效默认值 **25000ms**，见 `campuslearn-core/src/main/resources/application.yml:109`；这是 M2 T2.14 修复轮 R-2 的处置结果）。

### 1.4 环境限制

- **Docker 未安装**（`docker` 命令不存在）→ 本工程**无 Testcontainers 容器化集成测试**，集成测试跑在本地真实 MySQL 8.0 / PG 18.7 / Redis（D-04/`docs/00-environment.md` §2.4 已登记为"发布前红色门禁项"）。
- **真实 OSS 未使用**：本次评测/E2E 使用 `local` profile 的本地 KB 种子（PG/pgvector 6 文档/63 chunk）与本地 mock-pay；OSS 上传/回源链路未在本轮端到端验证（单测覆盖）。
- **未配置 Ollama 等本地模型兜底**（P1 范围，不阻塞 M2 出口）。

### 1.5 工作区并发产物说明（非本 Agent 写入）

验证过程中（22:21–22:22）工作区出现并发 G5 审查 Agent 产出的 untracked 文件 `docs/reviews/M2-review.md`（创建 22:21:02，正文声明"M2 G5 独立审查"）。该文件**不是本次 G4 写入**，也不影响本次验证（本文件是 G4 唯一写入）。最终 `git status --short` 显示：

```text
?? docs/reviews/M2-review.md     # 并发 G5 审查产物，非 G4 写入
?? docs/evidence/M2-g4-verification.md  # 本证据文件
```

对已跟踪文件：**零修改、零删除**（`git status` 无 `M`/`D` 行；HEAD 仍 `0462fe2`）。

### 1.6 关于首次 ai-service 构建的环境性失败（如实记录）

第一次在**未 source** `scripts/mvn-env.ps1` 的 shell 中执行 `cd ai-service; .\mvnw.cmd clean verify`，返回 exit 1：

```text
Error: JAVA_HOME is set to an invalid directory.
JAVA_HOME = "D:\JAVA\Java"
```

原因：本机系统级 `JAVA_HOME` 指向无效目录（`docs/00-environment.md:15` 已记录）。按任务要求先 `. .\scripts\mvn-env.ps1` 后**重跑成功**（§2.5）。这是**环境前置条件**而非工程缺陷；脚本 `eval-m2.ps1`/`e2e-m2-chat.ps1` 自身均会 dot-source `mvn-env.ps1`。

---

## 2. 命令回显（真实执行，未使用 `-DskipTests`）

> 完整日志：`%TEMP%\m2-g4\01-clean-compile.log` … `05b-ai-clean-verify.log`、`06-fe-type-check.log` … `08-fe-build.log`。以下为关键原始回显。

### 2.1 业务单体「clean compile」

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd clean compile
```

```text
[INFO] Compiling 278 source files with javac [debug parameters release 21] to target\classes
[INFO] BUILD SUCCESS
[INFO] Total time:  10.211 s
EXITCODE=0
```

### 2.2 业务单体「test」

```powershell
.\mvnw.cmd test
```

```text
[INFO] Results:
[INFO] Tests run: 449, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  43.035 s
EXITCODE=0
```

### 2.3 业务单体「verify」

```powershell
.\mvnw.cmd verify
```

```text
[INFO] Tests run: 449, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  38.422 s
EXITCODE=0
```

### 2.4 业务单体「clean package」

```powershell
.\mvnw.cmd clean package
```

```text
[INFO] Tests run: 449, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  51.016 s
EXITCODE=0
JAR=C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
SIZE=63231980 bytes (60.30 MB)  TIME=2026-12-03 22:11:56
```

### 2.5 ai-service（第 5 条验证命令）

```powershell
. .\scripts\mvn-env.ps1
cd ai-service
.\mvnw.cmd clean verify
```

```text
[INFO] Tests run: 247, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
[INFO] BUILD SUCCESS
[INFO] Total time:  01:00 min
EXITCODE=0
JAR=C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar
SIZE=100202560 bytes (95.56 MB)  TIME=2026-12-03 22:13:10
```

### 2.6 前端（`cd frontend`）

```powershell
npm run type-check   # → vue-tsc --noEmit，exit 0（无输出）
npm run test         # → vitest run
npm run build        # → vue-tsc --noEmit && vite build
```

```text
# type-check
> vue-tsc --noEmit
EXITCODE=0

# test
 Test Files  55 passed (55)
      Tests  399 passed (399)
   Duration  31.59s (transform 136.69s, setup 0ms, import 273.76s, tests 39.37s, environment 115.84s)
EXITCODE=0

# build
vite v8.4.0 building client environment for production...
✓ built in 1.10s
EXITCODE=0
DIST_FILES=93  DIST_TOTAL_BYTES=1044358  gzip 资产合计=350.24 kB（92 个带 gzip 的产物）
dist 内 `mock-pay` 命中：0（生产产物不含模拟支付入口；源码 5 处引用均在 dev/单测/动态导入分支，符合 AC-FE-07）
```

---

## 3. 真实评测独立复跑（T2.14 / Round 4）

### 3.1 命令与说明

```powershell
. .\scripts\mvn-env.ps1
.\scripts\eval-m2.ps1 -Round 4 -ReportPath "$env:TEMP\m2-g4\M2-eval-report-g4-round4.md"
```

> 参数说明：`-Round 4` 为任务指定轮次；**唯一附加参数 `-ReportPath` 仅把脚本自动生成的报告重定向到 TEMP**，避免覆盖仓库内已跟踪的 `docs/evidence/M2-eval-report.md`（脚本断言/阈值/评测集零改动）。原始 JSON：`%TEMP%\m2-eval\results-round4-20261203-221321.json`；执行日志：`%TEMP%\m2-eval\eval-20261203-221321.log`。

### 3.2 关键原始回显

```text
[eval] 8080（他人业务实例，本脚本不触碰）: LISTENING
[eval] 中间件端口 5432 : OPEN / 6379 : OPEN / 3306 : OPEN
[eval] ai-service jar: ...\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar（95.6 MB，构建于 2026-12-03 22:13:10）
[eval] TCP 可用 + 签名 GET /internal/v1/health 通过（11 s 内）：status=UP
[eval] health components: postgres=UP pgvector=UP redis=UP dashscope=UP(configured=True, circuitState=CLOSED)
[eval] 逐条评测完成：100 条，耗时 533 s
[eval] P 集引用命中率 100.00% = 74/74；无引用率 0.00% = 0/74；answer 关键词(≥2) 命中率 70.27%
[eval] N 集兜底正确率 100.00% = 26/26（FAQ=0, NONE=26）
[eval] 延迟（客户端）P 集 P50=6860ms P95=11959ms；N 集 P50=6ms P95=8ms；全部 P50=6106ms P95=11675ms
[eval] 门禁：citation≥90%=True；无引用=0=True；N 兜底≥90%=True；综合=True
[eval] 语料实测（PG/pgvector）：ACTIVE 文档 6，chunk 合计 63，version 1–1，逐课程 course1=11，course2=10，course3=10，course4=10，course5=12，course6=10
[eval] ai-service 日志诊断：answered=74，fallback(LOW_SIMILARITY=0, NO_CITATION=0, MODEL_FAILED=0, RETRIEVAL_FAILED=0)，lowconfCacheHit=0，WARN=1，ERROR=0
[eval] ai-service 已停止（pid=37944），端口 8081 已释放
EXITCODE=0
```

### 3.3 质量门禁与指标（与任务要求对照）

| 指标 | 要求 | 实测 | 判定 |
| --- | --- | --- | --- |
| P 集引用命中率 | ≥ 90% | **100.00%（74/74）** | ✅ PASS |
| P 集无引用率 | = 0 | **0.00%（0/74）** | ✅ PASS |
| N 集兜底正确率 | ≥ 90% | **100.00%（26/26）** | ✅ PASS |
| HTTP 失败 | 0 | **0/100** | ✅ PASS |
| 综合门禁 | — | `all_pass=true` | ✅ PASS |

| 集合 | 条数 | HTTP 成功 | 引用命中 | 无引用 | P50 | P95 | 复合通过率* |
| --- | --- | --- | --- | --- | --- | --- | --- |
| P（可答） | 74 | 74 | **74** | **0** | 6860 ms | 11959 ms | 52/74 = 70.27% |
| N（兜底） | 26 | 26 | — | — | 6 ms | 8 ms | 26/26 = 100% |
| 合计 | 100 | 100 | — | — | 6106 ms | 11675 ms | — |

\* 复合通过 = 引用命中 **且** answer 关键词（≥2）命中；answer 关键词为**辅助指标**（字面匹配，模型同义改写会误判；any-hit 72/74=97.30%），**不入质量门禁**（与 `docs/spec/M2-eval-set.md` §1.1 一致）。

### 3.4 评测集自检（脚本内置，全部 PASS）

```text
| 条数（总/P/N） | PASS | total=100，P=74，N=26 |
| ID 唯一 | PASS | 重复 0 条 |
| P 集 document_title 与 README/清单/语料 H1 逐字节一致 | PASS | 不一致 0 条 |
| P 集 chunk_keywords 在对应语料字面命中 | PASS | 未命中 0 个 |
| P 集 6 门课分布均衡（每课 12–13） | PASS | 13/12/12/12/13/12 |
| P 集题型覆盖（≥5 类） | PASS | comparison=13，concept=19，mechanism=14，steps=13，troubleshooting=15 |
| N 集分类覆盖 | PASS | 6 类全覆盖 |
| P 集 citations_required=true / N 集允许 FAQ/NONE | PASS | 74/74、26/26 |
```

### 3.5 失败明细

- **引用层面失败：0 条**（P 集 74/74 全部 `fallback=false` + citations 非空 + `citation.title` 与期望全等；N 集 26/26 全部 `fallback=true` + `citations=[]` + `fallbackType=NONE`）。
- 22 条 P 条目仅**辅助 answer 关键词**命中不足（<2 个），全部属于模型同义改写类（R-5 已知项），**不影响引用门禁**；典型：`P-J1-05/P-D2-01/P-M3-02/P-V6-05` 等（完整清单见重定向报告 §4）。
- ai-service 运行日志 `ERROR=0`、fallback cause 全 0；唯一 `WARN` 为 Flyway "PostgreSQL 18.7 is newer than this version of Flyway"（见 §8 R-9）。
- 执行时间：22:13:21 → 22:22:27（启动 11s + 评测 533s）；exit 0。

**Round 4 迭代记录行（写入重定向报告 §7）**：P 引用命中 100.00% / P 无引用率 0.00% / N 兜底正确率 100.00% / P95=11675ms / 说明：G4 独立复跑（`-Round 4`，报告重定向 TEMP，未改仓库）。

---

## 4. 业务 `/ai` E2E 与降级演练独立复跑

### 4.1 命令与说明

```powershell
. .\scripts\mvn-env.ps1
.\scripts\e2e-m2-chat.ps1 -ReportPath "$env:TEMP\m2-g4\M2-e2e-g4-round4.md" -FailOnCaseFailure
```

> `-ReportPath` 同上（避免覆盖 `docs/evidence/M2-e2e.md`）；`-FailOnCaseFailure` 仅把"用例失败"映射为 exit 2（断言零改动，用于强化失败信号）。原始报告：`%TEMP%\m2-g4\M2-e2e-g4-round4.md`；原始响应：`%TEMP%\m2-e2e\e2e-responses-20261203-222258.json`；执行日志：`%TEMP%\m2-e2e\e2e-20261203-222258.log`。

### 4.2 关键原始回显

```text
[e2e] 8080（他人业务实例，本脚本不触碰）: LISTENING
[e2e] 端口预检：ai-service 8081=空闲，业务 18080=空闲；中间件 3306=OPEN 6379=OPEN 5432=OPEN
[e2e] git 快照：HEAD=0462fe2，未提交改动 1 条（只读快照，不 commit）
[e2e] 构建结果：exit=0，BUILD SUCCESS=True，耗时 52s
[e2e] 测试汇总：Tests run: 449, Failures: 0, Errors: 0, Skipped: 0
[e2e] ai-service 就绪（10s）：签名 health status=UP，postgres=UP，pgvector=UP，redis=UP，dashscope configured=True
[e2e] 业务单体就绪（9s）：/actuator/health status=UP；公网地址 http://127.0.0.1:18080
[e2e] 登录成功：userId=4 role=TEACHER token=<redacted len=32>
[e2e] [E2E-1] 正常答疑（courseId=2，P 集问题） → HTTP=200 code=0 PASS traceId=7a83706891c54adc
[e2e] [E2E-2] 低置信问题（今天天气怎么样） → HTTP=200 code=0 PASS traceId=36a238232ca14bd2
[e2e] [E2E-3] AI 服务停机降级（AI_BUSY） → HTTP=200 code=0 PASS traceId=afbad072bc294604
[e2e] [E2E-4] AI 停机时业务核心接口 → HTTP=200 code=0 PASS traceId=1411d3a1dc624249
[e2e] [E2E-R] 恢复演练（重启 ai-service 后可调用） → HTTP=200 code=0 PASS traceId=2238c35a497c45da
[e2e] 清理结果：18080=CLOSED，8081=CLOSED，8080 监听（未被本脚本触碰）=True
[e2e] 完成：用例 5/5 PASS，构建=True，测试=449
EXITCODE=0
```

### 4.3 用例结果（5/5 PASS）

| 用例 | 场景 | 期望 | 实测关键字段 | 结果 |
| --- | --- | --- | --- | --- |
| E2E-1 | 正常答疑（courseId=2） | 200 + code=0 + fallback=false + citations 非空且 title 全等 | 200；fallback=false；**citations=2**（title=`数据结构与算法（校招强化） · 知识库讲义`）；model=`qwen-plus`；confidence=0.66；server_latency=5604ms | ✅ PASS |
| E2E-2 | 低置信（今天天气怎么样） | 200 + fallback=true + citations=[] + type∈{NONE,FAQ} | 200；fallback=true；type=`NONE`；citations=0；answer=`未找到可靠内容，建议联系教师。`；latency=472ms | ✅ PASS |
| E2E-3 | 停 ai-service 后答疑 | 200（非 5xx）+ fallback=true + type=AI_BUSY + hotCourses 非空 | 200；fallback=true；type=`AI_BUSY`；citations=0；hotCourses=5；latency=9ms；circuitState=CLOSED | ✅ PASS |
| E2E-4 | 停 ai-service 时核心接口 | GET /api/v1/courses 200 + 列表非空 | 200；code=0；课程 5 条（total=10） | ✅ PASS |
| E2E-R | 恢复演练（重启 ai-service 后可调用） | 重启后 health 通过 + 答疑 200/code=0 | 重启 10s 就绪；200；code=0；fallback=false；citations=1；latency=5432ms | ✅ PASS |

- **AI 故障不拖垮主站**（AC-M2-08）与**降级可用性恢复**均实测成立；AI 停机时答疑返回契约化 `AI_BUSY + hotCourses` 而非 5xx。
- 8080 全程仅 TCP 监听探测（脚本预检/清理断言），**未发 HTTP、未停进程**；18080/8081 在 finally 中按 PID 清理并校验端口释放。
- 本次跑通同时验证了 M2 T2.14 修复轮 **R-2（业务→AI read timeout 默认 5000→25000ms）** 的有效性：**未设置任何 `AI_READ_TIMEOUT_MS`** 覆盖，E2E-1 仍正常返回引用（server_latency 5.6s）。

---

## 5. 测试数核对

| 层 | 文档口径 | 本次独立实测 | 差异 |
| --- | --- | --- | --- |
| 业务单体 | 449（`docs/00-environment.md:127`、`docs/01-process.md:105`、`docs/spec/M2-ai-chat.md:6`） | **449**（72 个 surefire 测试类，Failures/Errors/Skipped=0；`test`/`verify`/`package`/E2E 内嵌构建 4 次运行一致） | 0 |
| ai-service | 247 | **247**（43 个测试类，0/0/0） | 0 |
| 前端 | 399（55 files） | **399**（55 个 `*.spec.ts`，Test Files 55 passed） | 0 |

surefire XML 独立汇总（非仅 Maven 控制台）：

```text
BUSINESS_SUREFIRE_CLASSES=72 TESTS=449 FAILURES=0 ERRORS=0 SKIPPED=0
AI_SUREFIRE_CLASSES=43 TESTS=247 FAILURES=0 ERRORS=0 SKIPPED=0
FRONTEND_SPEC_FILES=55（vitest: 55 files / 399 tests passed）
```

**测试数一致，无需解释差异。** 另发现 1 处**陈旧证据文案（minor，非代码问题）**：`docs/evidence/M2-e2e.md:292` 写"Tests run: 447"，而当前 HEAD 的 E2E 内嵌构建实测为 **449**；`docs/evidence/M2-eval-report.md` §11 的迭代记录只到第 3 轮（本轮 Round 4 报告已按约束重定向到 TEMP，未回写仓库）。建议 G6 前回填/刷新（不影响门禁）。

---

## 6. 红线与卫生检查

### 6.1 git 工作区

```text
$ git rev-parse --short HEAD   → 0462fe2（与基线一致，未产生提交）
$ git status --short
?? docs/reviews/M2-review.md            # 并发 G5 审查产物（非 G4 写入）
?? docs/evidence/M2-g4-verification.md  # 本证据文件
```

- 已跟踪文件**零修改**；构建产物 `target/`、`frontend/dist/` 均在 `.gitignore` 内。
- 本 Agent 仅在最初与结束时读取 git 状态，未执行 `git add/commit/checkout/reset`。

### 6.2 密钥/密码（RED-06）

| 检查 | 结果 |
| --- | --- |
| 全仓库跟踪文件 `sk-[A-Za-z0-9]{8,}` | **0 命中** |
| `.env.local` | **未跟踪**（gitignore），值从未打印/写入证据 |
| 跟踪的 yml/properties 字面凭据 | 仅 `ai-service/src/test/resources/application-test.yml` 中 **`test-key` / `test-internal-sign-secret`（测试专用假值，文件内注释明确"非真实凭据"）**；其余均为 `${...}` 占位 |
| Java 内硬编码 password/secret 字面量 | **0 命中** |

### 6.3 跳过测试 / H2（RED-05）

| 检查 | 结果 |
| --- | --- |
| `-DskipTests` / `maven.test.skip` | `pom.xml`、`scripts/`、`src/` **0 处**（全仓命中仅出现在 `AGENTS.md`、PRD、`Implements.md`、`README.md`、`docs/**` 的"禁止"说明及 `scripts/e2e-m2-chat.ps1:900` 的报告文案中） |
| `@Disabled` / `@Ignore` | 测试源码 **0 命中** |
| H2 / `jdbc:h2` / `com.h2database` | **0 命中**（集成测试使用真实本地中间件） |
| 构建回显 Skipped | test/verify/package/E2E 构建**全部 `Skipped: 0`** |

### 6.4 pom.xml 版本锁定（AGENTS §2）

与 M2 前基线 `ce66c44` 对比：**根 `pom.xml` 零改动**（parent Spring Boot `3.3.13`、JDK `21` 不变）；`campuslearn-core/pom.xml` 仅 +13 行 = Resilience4j `2.2.0` 属性 + `resilience4j-circuitbreaker` 依赖（D-M2-06 已批准，AGENTS §2 允许 Resilience4j 2.x）；`ai-service/pom.xml` 为**新增独立工程**（D-M2-02 已批准），其版本为 Boot `3.3.13` / JDK `21` / Spring AI `1.0.0-M6` + Spring AI Alibaba `1.0.0-M6.1`（D-M2-01 已批准）/ Resilience4j `2.2.0` / 其余由 Boot BOM 管理（Flyway、PostgreSQL 驱动等）。

**结论：无未经批准的 parent/JDK/组件主版本变更。** M2 新增依赖均可在 `docs/decisions.md` §3.3（D-M2-01/02/04/06）与 `docs/evidence/self-M2-T2.*` 中找到批准与引入依据。

### 6.5 OpenAPI 一致性

- `docs/openapi/v1.yaml`：**45 paths / 53 operations，`info.version: 1.4.0`**（与 M2 契约 v1.4 一致）。
- `OpenApiConsistencyTest`（业务测试，`yamlShouldMatchControllerMappings`）：在 `test`/`verify`/`clean package` 三次运行中均为 **1 test PASS、0 fail**（yaml 声明与真实 `/api/v1` HandlerMapping 双向覆盖）。
- yaml 与 `docs/spec/M2-ai-chat.md` 契约版本一致（v1.4.0）。

### 6.6 其他红线抽查（M2 相关）

| 红线 | 检查方式 | 结果 |
| --- | --- | --- |
| RED-01（Nacos/Gateway/OpenFeign/Sentinel/Seata） | grep pom/源码 import | 仅 `ai-service/pom.xml` 对 Nacos **传递依赖做显式 exclude**（D-M2-09 批准）；无任何治理组件依赖/import；`NacosExclusionTest` 3 tests PASS |
| RED-02（业务 MySQL 与 PG 合并） | 配置核对 | 业务 `application.yml` datasource 为 `${DB_URL:}` 占位（`.env.local` 注入 MySQL 3306）；ai-service `application.yml` 为 `${PG_URL}` + `org.postgresql.Driver`（PG 5432），两实例分离；`.env.local` 中 `DB_*` 与 `PG_*` 独立 |
| RED-03（ai-service 直连业务 MySQL） | grep ai-service | **0 处** `jdbc:mysql`/`mysql-connector`/`com.mysql` 引用（仅 `AiServiceApplicationTests` 断言该 JDBC 驱动类**不存在**）；数据源 driver=`org.postgresql.Driver` |
| RED-07（synchronized 内远程调用） | grep `synchronized` | ai-service 主代码与业务 `com.campuslearn.ai` 包中 `synchronized` **仅出现在注释/JavaDoc**（0 处实际使用）；熔断/限流用 Resilience4j 与 Lua 原子脚本 |
| 本次写入范围 | 对比 git status | 仅新增本证据文件；评测/E2E 报告按约束重定向 TEMP；未改任何配置/脚本/契约 |

---

## 7. 与 M2 关键验收点的对应（独立重跑结论）

| 验收点 | 本次独立证据 | 结论 |
| --- | --- | --- |
| 答疑必须带引用（AC-M2 质量门禁） | 评测 Round 4：P 引用命中 74/74，无引用 0/74；E2E-1 citations=2（title 全等） | ✅ |
| 低置信不裸调模型、走兜底 | 评测 N 26/26 `fallback=true + citations=[]`；E2E-2 `未找到可靠内容` 兜底 | ✅ |
| 模型超时/故障降级可执行（非空 fallback） | E2E-3：停 ai-service → 200 + `AI_BUSY` + hotCourses=5（非 5xx）；恢复后 E2E-R 200 | ✅ |
| AI 故障不拖垮主站 | E2E-4：停 ai-service 时 `GET /api/v1/courses` 200 + 数据 | ✅ |
| 内部签名/健康链路 | 评测/E2E 均通过签名 `GET /internal/v1/health`（postgres/pgvector/redis/dashscope=UP），`traceId` 贯穿（评测 traceid_match=100/100） | ✅ |
| 无跳过测试 | 4 次业务构建 + ai-service + 前端全部 0 skip | ✅ |
| 文档/契约一致 | OpenAPI 45/53 v1.4.0 + 一致性测试三次 PASS | ✅ |

---

## 8. 环境限制、失败/跳过清单与残余风险

**失败/跳过清单（本次实测）**：业务/ai-service/前端测试 **0 fail / 0 error / 0 skip**；评测 **0 HTTP 失败 / 0 引用失败 / 0 N 失败**；E2E **5/5 PASS**；无 `BLOCKED BY ENV` 项（评测/E2E 全部真实依赖可用）。

| 编号 | 风险/限制 | 影响 | 建议/处置 | 等级 |
| --- | --- | --- | --- | --- |
| R-1 | **真实模型延迟高**：P 集 P50≈6.9s / P95≈12.0s（单条峰值 17.7s），原型目标"正常答疑 P95<3s"未达 | 首响应慢；生产若超时配置不当会误降级（R-2 已修复默认 25s） | 质量门禁不考核延迟；G5/G6 后考虑 SSE 流式（P1）、上下文/输出压缩、模型选型调优，并复跑评测留证 | 中（产品体验） |
| R-2 | 业务→AI read timeout 默认已改 **25000ms**（T2.14 R-2 处置） | 本次无覆盖实测 E2E-1 通过；生产仍需确保部署配置 ≥ 真实 P95 | G5 复核 yml 默认值与远端部署配置；保持不变 | 低（已处置） |
| R-3 | `spring-ai-alibaba 1.0.0-M6.1` 的 `DashScopeChatOptions#getMaxTokens()` 恒 null（历史发现，G4 未重新反编译验证） | `max_tokens` 配置可能不生效，回答长度回落服务端默认；不影响引用/兜底 | 交 G5 复核；修复需上游升级/审批（AGENTS §2） | 低 |
| R-4 | **FAQ 库为空**（T2.12 未启用运营 FAQ） | N 集兜底类型只有 `NONE`，FAQ 兜底链路未在真实 HTTP 层验证（单测/集成测试已覆盖） | FAQ 内容确认后补库并复跑评测；M2 允许 NONE | 低 |
| R-5 | **Redis 3.2.100** vs AGENTS §2 基线 7.x（D-04 已批准本地偏离） | 命令兼容性风险（M2 所需命令实测可用） | M4 前用 7.x 补跑集成/E2E | 低（已批准） |
| R-6 | **Docker 缺失 → 无 Testcontainers**：集成测试跑本地真实 MySQL/PG/Redis（非 H2，实质满足"真实中间件"） | 与 AGENTS §1 "Testcontainers"字面要求存在差距；`docs/00-environment.md` §2.4 已登记为**发布前红色门禁项** | Docker 就绪后新增 Testcontainers 依赖与容器化集成测试并补跑 `verify`；交付前必须闭环 | 中（发布门禁） |
| R-7 | **真实 OSS 未使用**：本轮用 local profile 本地 KB 种子 + mock-pay；OSS 上传/回源链路未端到端验证 | 上线前 OSS 路径需回归（M1.8 已有单测级覆盖） | G7/发布前用真实 OSS 凭据跑通上传→RAG ingest→答疑链路 | 中（发布门禁） |
| R-8 | **语料/FAQ 人工抽检未完成**（`docs/00-environment.md` B-09 已登记） | 引用正确性依赖人工语义抽检；自动评测只验证 title/chunk 锚点 | G7 前人工抽检 6 篇语料与 FAQ 内容并签字 | 中（质量门禁） |
| R-9 | Flyway 10.10.0 对 PostgreSQL 18.7 提示 "upgrade recommended"（迁移实测成功，`RagSchemaMigrationTest` 13 tests PASS） | 依赖升级提示，非失败 | 保持 Boot 管理版本；M4 前评估 Flyway/PG 版本搭配 | 低 |
| R-10 | 环境陷阱：系统级 `JAVA_HOME` 指向无效 `D:\JAVA\Java`，ai-service 构建必须先 dot-source `scripts/mvn-env.ps1` | 新环境/CI 直接裸跑 wrapper 会失败（§1.6 实测） | 文档/CI 显式 source `mvn-env.ps1`；建议后续在 README 校验步骤强调 | 低（环境） |
| R-11 | 并发 G5 审查在同一工作区写入 untracked `docs/reviews/M2-review.md` | 不影响 G4 结果；但工作区"除本证据外干净"的字面要求被并发产物干扰 | 由 G6 统一提交/处理；G4 未触碰该文件 | 提示级 |
| R-12 | 证据文档陈旧：`docs/evidence/M2-e2e.md:292` 测试数 447（当前 449）、e2e 脚本报告模板仍带历史 R-1/R-2 文案（本次实测 5/5 PASS） | 只影响文档一致性，不影响代码/门禁 | G6 前刷新证据文档计数与模板文案 | 低（文档） |

---

## 9. G5/G6 建议

1. **门禁结论：可进入 G5。** M2 质量门禁（P≥90%、无引用=0、N≥90%）、业务 `/ai` E2E 5/5、业务 449 / ai-service 247 / 前端 399 测试全绿（0 fail/0 error/0 skip）、红线未触碰，均经独立干净 shell 重跑确认。
2. **G5 重点**：结合 `docs/reviews/M2-review.md`（并发 G5 已产出）复核 R-1/R-3 等产品级风险；确认 R-2 修复已入交付配置；检查 M2 新增依赖（D-M2-01/02/06）与契约 v1.4 的批准链完整。
3. **G6/发布前必须闭环**：R-6（Testcontainers）、R-7（真实 OSS）、R-8（语料/FAQ 人工抽检）、R-5（Redis 7.x 复跑）；R-1 延迟优化列为后续迭代（不阻塞 M2 出口）。
4. **G7 前**：刷新 `docs/evidence/M2-e2e.md` / `M2-eval-report.md` 至当前 HEAD 的实测计数（449/247/399，Round 4 报告可按流程入库）。

---

## 10. 证据与日志清单

| 类型 | 路径（本机） |
| --- | --- |
| 本证据文件 | `docs/evidence/M2-g4-verification.md`（本文，唯一写入仓库文件） |
| 业务构建日志 | `%TEMP%\m2-g4\01-clean-compile.log` / `02-test.log` / `03-verify.log` / `04-clean-package.log` |
| ai-service 构建日志 | `%TEMP%\m2-g4\05b-ai-clean-verify.log`（另 `05-ai-clean-verify.log` 为未 source 环境脚本的失败尝试，如实保留） |
| 前端日志 | `%TEMP%\m2-g4\06-fe-type-check.log` / `07-fe-test.log` / `08-fe-build.log` |
| 评测报告（重定向） | `%TEMP%\m2-g4\M2-eval-report-g4-round4.md`；JSON `%TEMP%\m2-eval\results-round4-20261203-221321.json`；日志 `%TEMP%\m2-eval\eval-20261203-221321.log` |
| E2E 报告（重定向） | `%TEMP%\m2-g4\M2-e2e-g4-round4.md`；原始响应 `%TEMP%\m2-e2e\e2e-responses-20261203-222258.json`；日志 `%TEMP%\m2-e2e\e2e-20261203-222258.log` |
| 运行产物 | `campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（63,231,980 B @22:11:56；E2E 重建 @22:23:51）；`ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（100,202,560 B @22:13:10）；`frontend\dist\`（93 文件 / 1,043,358 B） |

---

_本报告由 G4 独立验证 Agent 于 2026-12-03 22:08–22:30 在干净 shell 中真实执行并生成；未修改任何代码/测试/配置/脚本/契约，未 `git add/commit/checkout/reset`，未触碰 8080 他人实例。_
