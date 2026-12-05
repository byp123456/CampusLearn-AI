# M4 G4 独立验证报告（硬化：安全 / 压测 / 演练 / Playwright E2E / 交付包）

> 角色：**独立验证 Agent（M4 G4）**，未参与 M4 编码，不采信写码 Agent 自述；全部命令在**新开的干净 pwsh 进程**中独立重跑并留存原始日志。
> 基线：**HEAD `8f9e1a84758113909c7bbf22738e49fa50724be3`**（short `8f9e1a8`，`docs: add m4 security evidence`，2026-12-05 20:44:17 +0800，分支 `master`）；M4 实现窗口为 `ebbafa8..8f9e1a8`（6 commits / 49 files / +6431 / −72，只读核对）。
> 铁律遵守：**未修改任何代码/测试/配置/脚本/契约/pom/SQL/前端**；未 `git add/commit/checkout/reset`；未使用 `-DskipTests`/未跳过测试；未触碰用户未提交文件（`CampusLearn_AI_PRD.md` M、`docs/resume/CampusLearnAI-resume.md` D）；未触碰用户 IntelliJ 占用的 **8080/8081**；唯一写入仓库的文件是本证据。
> 执行窗口：2026-12-05 20:47:11 → 21:02 左右（+08:00）。构建产物（`target/`、`frontend/dist/`）在 `.gitignore` 内；E2E/脚本产物写 `%TEMP%`，未覆盖仓库既有证据（`M4-perf.md`/`M4-drills.md`/`M4-e2e.md` mtime 保持不变）。
> 环境红门禁：Docker/Testcontainers、Redis 7.x、Playwright chromium 下载均已由用户**书面接受**（D-M4-02/03/06）；本报告按"接受项"记录，**不用 H2/静默 skip 冒充**。

---

## 1. 执行摘要

| 项 | 结果 |
| --- | --- |
| **G4 结论** | **PASS WITH RISKS**（机械门禁全绿：0 blocking / 0 major；环境型接受项与残余风险已逐条登记，见 §11） |
| 业务五条命令 | `clean compile` / `test` / `verify` / `clean package` 全 **BUILD SUCCESS**；**622 tests / 0 fail / 0 error / 0 skip**（3 次全量）；另有 perf/drill 脚本内建 2 次全量 = **连续 5 次 622 全绿** |
| ai-service | `clean verify` **BUILD SUCCESS**；**319 tests / 0/0/0**（54 测试类）；perf/drill 内建再跑 2 次 319 全绿 |
| 前端 | `type-check` PASS；`test` **63 files / 491 tests PASS**（首轮在 3 个 Maven 全量构建并行时 1 例 5s 默认超时失败，干净复跑全绿，见 §5）；`build` PASS 且产物 **无 mock-pay**（AC-FE-07） |
| Playwright E2E | **5/5 PASS（23.0s）**，真实业务 18080 + 真实 ai-service 18081 + 真实 DashScope；系统 Edge **158.0.4370.45**（`channel=msedge`）；chromium 下载 BLOCKED BY ENV（接受项） |
| 压测（perf-smoke） | **PASS**：普通读 6/6 阶段 P95 < 300ms（最差 **33ms**，错误率 0%）；AI 答疑 n=5 P50 **4878ms** / P95 **5582ms**；AI 停机降级 5/5 **200+AI_BUSY**（P95 20ms）；核心读不受影响（P95 9ms） |
| 故障演练（drill-ai-outage） | **PASS**：停机 3/3 AI_BUSY + 主站核心接口 200；重启 **9s** 恢复；Redis/DB/DashScope 场景 runbook 承接（未实测，接受项） |
| 交付包 | `delivery/CampusLearn-AI-{M1.8,M2,M3}-20261205.zip` 大小/SHA256 **与 release-delivery.md 完全一致**；911 条目、禁止项 0、MANIFEST 910 行独立校验 0 不一致、密钥扫描 0；**M4 第 4 个 zip 尚未生成**（G7 前置，见 §11） |
| 安全抽查 | 新限流 7、越权矩阵 **45**、安全头 3、RateLimitService 12、AI 日志脱敏 14/33 全部 PASS；全量日志密钥/明文扫描 0 泄露（1 条低危日志卫生观察）；G4-01 测试库残留 `tl_/ai_/cs_/ct_` **= 0** |
| 卫生 / 红线 | `git status` 仅用户 2 项 + 并发 G5 产物（非本 Agent 写入）；pom parent/JDK/主版本 M4 窗口内 **零变更**；RED-01～07 全部未触碰（RED-04 `order` 模块 M4 窗口零改动） |
| OpenAPI 一致 | `OpenApiConsistencyTest` 通过（622 内，surefire 1/1 PASS） |

---

## 2. 环境基线

| 项 | 值 |
| --- | --- |
| 机器 | Microsoft Windows 11 家庭中文版；12th Gen Intel(R) Core(TM) i7-12650H；RAM 15.7 GB；本机 loopback |
| Shell | PowerShell **7.5.5** |
| JDK | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`，`java version "21.0.12.1" 2026-08-18 LTS`（JDK21 锁定） |
| Maven | wrapper `3.9.9`（`.mvn/wrapper/maven-wrapper.properties` → apache-maven-3.9.9-bin.zip；wrapper 3.3.4） |
| git | 2.56.0.windows.2 |
| Node/npm | `v20.19.6` / `10.8.2`（frontend `engines.node >=20.19.0`） |
| 浏览器 | 系统 Microsoft Edge **158.0.4370.45**（Playwright `msedge` channel；chromium 未安装，环境阻塞接受） |
| 业务框架 | Spring Boot parent **3.3.13**（root + ai-service 两模块一致，M4 窗口未变） |
| 中间件 | MySQL **8.0.46**（`mysql --version` 客户端 `SELECT VERSION()`）；Redis **3.2.100**（raw RESP `INFO server`，D-04/D-M4-03 书面接受偏离）；PostgreSQL **18.7** + **pgvector 0.8.7**（`psql SELECT version()` / `pg_extension`）；3306/6379/5432 均在监听 |
| 8080/8081 | 用户 IntelliJ 实例（PID 22260 / 31208），**全程未触碰**：执行前后均 LISTENING 且 PID 不变 |
| 备用端口 | 业务 **18080** / ai-service **18081** / Playwright preview **14173**；执行前后均由本 Agent 脚本按 PID 启动并清理 |
| git 快照（执行前后一致） | HEAD=`8f9e1a8`；`git status --porcelain`：`M CampusLearn_AI_PRD.md`、`D docs/resume/CampusLearnAI-resume.md`（用户既有未提交项，未触碰）、`?? docs/reviews/M4-review.md`（**20:56:01 出现的并发 G5 审查产物，非本 Agent 写入，未触碰**） |
| 环境变量 | `. .\scripts\mvn-env.ps1` 注入 JDK21 + `.env.local` 20 个键（密码/密钥**从不打印**） |

---

## 3. 业务五条命令（干净 shell 独立重跑，未附加任何 skip 参数）

### 3.1 逐条命令与回显

工作目录 `C:\Users\byp\Desktop\CampusLearn AI`；每条命令前独立 dot-source `. .\scripts\mvn-env.ps1`。原始日志：`%TEMP%\m4-g4\biz-*.log`。

| # | 命令 | 退出码 | 耗时 | 测试 | 回显（关键行） |
| --- | --- | --- | ---: | --- | --- |
| 1 | `.\mvnw.cmd clean compile` | 0 | 27.742s | — | `Compiling 324 source files with javac [debug parameters release 21]` → `BUILD SUCCESS` |
| 2 | `.\mvnw.cmd test` | 0 | 2:39（159s） | **622 / 0 / 0 / 0** | `Tests run: 622, Failures: 0, Errors: 0, Skipped: 0` → `BUILD SUCCESS` |
| 3 | `.\mvnw.cmd verify` | 0 | 1:09（69s） | **622 / 0 / 0 / 0** | 同上 → `BUILD SUCCESS` |
| 4 | `.\mvnw.cmd clean package` | 0 | 1:09（69s） | **622 / 0 / 0 / 0** | 同上 → `BUILD SUCCESS`；产出 `campuslearn-core-0.1.0-SNAPSHOT.jar` 63,348,300 B（60.4 MB，20:53:33） |
| 5 | `cd ai-service; .\mvnw.cmd clean verify` | 0 | 2:49（169s） | **319 / 0 / 0 / 0** | `Tests run: 319, Failures: 0, Errors: 0, Skipped: 0` → `BUILD SUCCESS`；jar 100,250,868 B（95.6 MB，20:50:48） |

回显原文（节选）：

```text
# 业务 test / verify / clean package（三次完全一致）
[INFO] Tests run: 622, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
# ai-service clean verify
[INFO] Tests run: 319, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

补充核对：
- Maven 日志中 `[ERROR]`/`[WARNING]` 计数均为 **0**（biz-02/03/04）；
- 业务测试类数 **92**（surefire XML 统计）；ai-service 测试类数 **54**；
- `verify` 与本项目既有语义一致（该模块无 failsafe 独立集成阶段，集成测试由 surefire 内的真实 MySQL/PG/Redis 契约测试承担——SMOKE 证据见测试日志中真实 JDBC/Flyway 启动）。

### 3.2 连续全量稳定性（G4-01 独立复核）

| 轮次 | 触发命令 | Tests | Failures | Errors | Skipped | 说明 |
| --- | --- | ---: | ---: | ---: | ---: | --- |
| #1 | `mvnw test` | 622 | 0 | 0 | 0 | 干净 shell 串行 |
| #2 | `mvnw verify` | 622 | 0 | 0 | 0 | 串行 |
| #3 | `mvnw clean package` | 622 | 0 | 0 | 0 | 串行 |
| #4 | `perf-smoke.ps1` 内建 `clean package`（全测试） | 622 | 0 | 0 | 0 | 84s，独立进程 |
| #5 | `drill-ai-outage.ps1` 内建 `clean package`（全测试） | 622 | 0 | 0 | 0 | 67s，独立进程 |

**连续 5 次 622 tests 全绿（0 fail / 0 error / 0 skip）**，无唯一键冲突、无偶发 Error；测试库残留独立采样（`%TEMP%` 口径见 §9.3）为 0。ai-service 独立全量 **3 次**（`clean verify` + perf/drill 内建 `clean package`）均 319 全绿。

### 3.3 产物

| 产物 | 大小 | 构建时间 | 备注 |
| --- | ---: | --- | --- |
| `campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar` | 63,348,300 B（60.4 MB） | 主序列 20:53:33；脚本重跑后 20:59:21 | Spring Boot fat jar；不同构建 SHA256 不保证逐字节一致（内嵌构建时间戳），大小/启动/E2E 已实测 |
| `ai-service/target/ai-service-0.1.0-SNAPSHOT.jar` | 100,250,868 B（95.6 MB） | 主序列 20:50:48；脚本重跑后 21:00:10 | 同上；由 18081 实测启动 |

---

## 4. ai-service（第五条后端命令）

- 命令：`cd ai-service; .\mvnw.cmd clean verify`（干净 shell，JDK21 + `.env.local`）。
- 结果：`BUILD SUCCESS`；**Tests run: 319, Failures: 0, Errors: 0, Skipped: 0**（54 类）；真实 PG test 库（`campuslearn_ai_test`）+ 真实 Redis db1 + 假 Embedding/ChatModel（测试禁止外网/H2，见 `application-test.yml` 声明）。
- 红线依赖核对（见 §10.3）：`NacosExclusionTest` **3/3 PASS**（`nacosClientIsAbsent` / `nacosConfigStarterIsAbsent` / `dashscopeAndPgVectorCoreClassesPresent`）→ RED-01/classpath 干净。
- ai-service 在 perf/drill 脚本内建 `clean package`（全测试）亦各 **319 全绿**。

---

## 5. 前端（`frontend/`）

| 命令 | 结果 | 耗时 | 证据 |
| --- | --- | ---: | --- |
| `npm run type-check`（`vue-tsc --noEmit`） | **PASS**（exit 0） | 19s | `%TEMP%\m4-g4\fe-type-check.log` |
| `npm test`（Vitest run） | 首轮 **1 failed / 490 passed**（并行负载下 5s 默认超时）；**干净复跑 63/63 files、491/491 tests PASS** | 25.3s（复跑） | `fe-test.log` / `fe-test-rerun.log` |
| `npm run build` | **PASS**（exit 0；`vue-tsc` + `vite build`，构建 1.05s） | 13s | `fe-build.log`；`dist/` 102 文件 1,089,002 B |

**首轮失败如实记录（非 M4 代码缺陷）**：首轮前端测试与业务 `mvnw test`、ai-service `clean verify` 三套全量构建并行，Vitest 报告 `transform 752.89s / environment 290.22s`（干净复跑为 `transform 104.32s / tests 41.77s`）；`src/views/learning/LearningDetail.spec.ts:245` 组件测试触发 **5s 默认 testTimeout**。单独复跑同一 HEAD 源码 **491/491 全绿**。登记为**低危残余风险**（CI 若并行跑重负载构建，建议提高 `testTimeout` 或串行化），不构成 M4 缺陷。

**build 无 mock-pay（AC-FE-07）**：对 `dist/` 全量文本扫描 `mock-pay|mockPay` → **0 命中**；生产构建不含模拟支付请求入口（local dev 才动态加载 `@/api/mockPay`），与 `mock-pay-fix.md` 设计一致。

---

## 6. Playwright E2E（5/5 PASS，真实后端 + 真实 AI）

### 6.1 方式

1. 从 **HEAD 8f9e1a8 全量构建产物**启动：业务 `java -jar campuslearn-core-*.jar --spring.profiles.active=local --server.port=18080`（进程内 `AI_SERVICE_BASE_URL=http://127.0.0.1:18081`）+ ai-service `java -jar ai-service-*.jar --spring.profiles.active=local --server.port=18081`；**8080/8081 用户实例未触碰**。
2. 就绪探测：ai-service `/actuator/health` 200（启动 10.8s）；业务 `/actuator/health` 200。
3. `cd frontend; npm run e2e`（webServer 自动 `npm run build` + `vite preview --port 14173 --strictPort`；API 由 `e2e/fixtures.ts` 透传 18080）。
4. 结束后按 PID 停止两个进程；端口 18080/18081/14173 全部释放；8080/8081 PID 不变。

### 6.2 结果（exit 0，`5 passed (23.0s)`）

```text
Running 5 tests using 1 worker
  ok 1 [chromium-e2e] › e2e\admin-ai.spec.ts:18:1 › 管理端：AI 质量台与 FAQ 管理可访问并渲染 (1.7s)
  ok 2 [chromium-e2e] › e2e\ai-chat.spec.ts:23:1 › AI 答疑：提交问题返回结构化回答（引用或兜底，均非白屏） (6.2s)
  ok 3 [chromium-e2e] › e2e\auth.spec.ts:10:1 › 登录：teacher_dev 通过登录页登录并按角色落位 (697ms)
  ok 4 [chromium-e2e] › e2e\courses.spec.ts:11:1 › 课程列表 → 详情：真实数据渲染，标题一致且无错误态 (1.2s)
  ok 5 [chromium-e2e] › e2e\recommend.spec.ts:18:1 › 推荐区块：为你推荐（HOME）与相关课程（详情）渲染 (1.1s)
  5 passed (23.0s)
```

| 项 | 证据 |
| --- | --- |
| 浏览器 | 系统 Microsoft Edge **158.0.4370.45**（`E2E_BROWSER_CHANNEL` 默认 `msedge`；官方 Playwright channel，非 mock）。chromium 二进制下载 **BLOCKED BY ENV**（用户接受；`npx playwright install chromium` 网络受阻，未虚构安装成功） |
| 登录态 | globalSetup 通过真实 `POST /api/v1/auth/login` 登录 `teacher_dev`（userId=4）/`admin_dev`（userId=3）→ storageState 写 `%TEMP%\campuslearn-e2e-auth\`（Token 不入仓） |
| 真实 AI | `ai-chat` 用例真实 DashScope：业务日志 `traceId=5c73eeab6f674755 fallback=false fallbackType=NONE latencyMs=5098 questionHash=148eb335aad…`；ai-service 日志同 traceId `chat answered`；无明文问题/密钥 |
| 真实推荐 | ai-service 日志 `recommend rerank completed` 场景 HOME / COURSE_DETAIL |
| 产物 | HTML 报告 `%TEMP%\campuslearn-playwright\playwright-report\index.html`（533,870 B）；截图 `screenshots\ai-answer.png`、`recommend-detail.png`、`admin-ai-quality.png`、`admin-ai-faq.png` |
| 清理 | `PORTS_AFTER 18080=0 18081=0 14173=0`；用户 8080=1/8081=1 监听不变 |
| 数据影响 | 只读路径 + 1 次真实 AI 调用；未下单/未支付/未改 FAQ/未写学习进度（与 M4-e2e 设计一致） |

---

## 7. M4 脚本独立复跑

### 7.1 `perf-smoke.ps1`（全量构建 + 真实压测）

命令（严格按任务书；报告写 `%TEMP%`，**不覆盖仓库 `docs/evidence/M4-perf.md`**，mtime 保持 20:40:30）：

```powershell
. .\scripts\mvn-env.ps1
.\scripts\perf-smoke.ps1 -BizPort 18080 -AiPort 18081 -ReportPath "$env:TEMP\m4-g4\perf.md"
```

结果：**exit 0，总耗时 186s**；内建业务 `clean package`（622 全绿，84s）与 ai-service `clean package`（319 全绿，47s）；报告 `%TEMP%\m4-g4\perf.md`。

普通读采样（nearest-rank P95；目标 P95 < 300ms）：

| 阶段 | 接口 | 认证 | n | 并发 | 错误率 | P50 | **P95** | max | 结论 |
| --- | --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| R1 | GET /api/v1/courses | 公开 | 30 | 1 | 0% | 13.0 ms | **22.0 ms** | 26.0 | PASS |
| R2 | GET /api/v1/courses/{id} | 公开 | 30 | 1 | 0% | 5.0 ms | **15.0 ms** | 15.0 | PASS |
| R3 | GET /api/v1/learning/courses | teacher | 30 | 1 | 0% | 10.0 ms | **15.0 ms** | 17.0 | PASS |
| R4 | GET /api/v1/recommendations?scene=HOME | teacher | 30 | 1 | 0% | 13.0 ms | **17.0 ms** | 18.0 | PASS |
| R5 | GET /api/v1/courses（轻并发） | 公开 | 40 | 4 | 0% | 13.0 ms | **33.0 ms** | 36.0 | PASS |
| R6 | GET /api/v1/courses（AI 停机期间） | 公开 | 10 | 1 | 0% | 6.0 ms | **9.0 ms** | 9.0 | PASS |

→ **6/6 阶段 P95 < 300ms、错误率 0%，最差 P95 = 33.0ms（R5）→ AC-M4-05 PASS**。

AI 答疑（真实 DashScope，n=5）：HTTP 200 ×5，fallback 0，有引用 5/5；时延 4396 / 5582 / 4454 / 5207 / 4878 ms，**P50=4878 ms，P95=5582 ms**（非流式端到端口径，不可与 PRD「首 token <3s」直接比较，SSE 为 P1 未实现，见 §11）。

AI 降级（停 ai-service 后）：5/5 样本 **HTTP 200 + fallback=true + fallbackType=AI_BUSY + citations=0**，耗时 20/9/9/8/12 ms（P95=20ms）；同窗口 `GET /api/v1/courses` 仍 200、P95=9ms → 主站不依赖 AI（AC-M4-06）。

清理：18080/18081 端口均释放；`8080/8081 未触碰（监听 True/True）`；原始样本 `%TEMP%\m4-perf\samples-20261205-205502.json`。

### 7.2 `drill-ai-outage.ps1`（AI 停机 → 降级 → 重启恢复）

命令（`ReportPath` 重定向到 `%TEMP%`，**不覆盖仓库 `docs/evidence/M4-drills.md`**，mtime 保持 20:41:45）：

```powershell
. .\scripts\mvn-env.ps1
.\scripts\drill-ai-outage.ps1 -BizPort 18080 -AiPort 18081 -ReportPath "$env:TEMP\m4-g4\drills.md"
```

结果：**exit 0，总耗时 163s**；内建业务 622 全绿（67s）+ ai-service 319 全绿（48s）；报告 `%TEMP%\m4-g4\drills.md`。

| 阶段 | 证据 | 结论 |
| --- | --- | --- |
| 基线（全在线） | AI 答疑 200 / 5389ms / citations=1 / fallback=false；推荐 200 items=5（explainAvailable=False，解释缓存未命中，按实际记录）；`GET /api/v1/courses` 200 total=10 | PASS |
| 演练① AI 停机（按 PID 停本脚本 ai-service，停机窗口 2s） | AI 答疑 3/3 **HTTP 200 + fallback=true + AI_BUSY + citations=0**（19/32/15ms）；推荐 200 items=5（RULE_HOT×5）；`/courses`、`/courses/2`、`/learning/courses` 均 200 | PASS |
| 演练② 重启恢复 | ai-service 重启 **9s** 就绪；恢复后第 1 次尝试即正常回答（200/5376ms/citations=1/fallback=false）；推荐/核心读 200 | PASS |
| traceId 串联 | 基线 `417c731d93474e3c`（业务日志 2 行 / ai-service 1 行）；恢复 `3c12aeeb5fa84a46`（业务 2 / ai-service 1）→ 跨服务可串联 | PASS |
| 演练③ Redis/DB/DashScope | **未实测**（共享环境破坏性注入由 M4 书面接受；runbook 已就绪） | 接受项 |
| 清理 | 18080/18081 已释放；8080/8081 未触碰（True/True） | PASS |

---

## 8. 交付包校验（只读，未重新生成/未覆盖）

独立重算（`Get-FileHash` + .NET ZipFile；未复用 `scripts/package-delivery.ps1` 逻辑；脚本无只读校验模式，故按文档 §10 手工独立校验）：

| 里程碑 | 大小（bytes） | SHA256（独立重算） | 与 release-delivery.md 一致 | 条目 | 目录条目 | 压缩前 | 禁止项 | BUILD-INFO/MANIFEST |
| --- | ---: | --- | --- | ---: | ---: | ---: | ---: | --- |
| M1.8 | 2,548,350 | `6cb8dfae52eb7d953f56b467c06c3ba6d0b616a09c34fb266e2d14ac6fa6333f` | ✅ | 911 | 0 | 6,378,319 | **0** | 1/1 |
| M2 | 2,548,345 | `4a1da901c2069240cd017b1ca3c26f4678a485eafd372c9a1228c27147551470` | ✅ | 911 | 0 | 6,378,315 | **0** | 1/1 |
| M3 | 2,548,349 | `0e0c0d952388c992f82cfb7abd37ac4a2057b28b8bc3d3d4e4d2c6b4e382669a` | ✅ | 911 | 0 | 6,378,315 | **0** | 1/1 |

- **MANIFEST 独立校验（M3 全量 910 行）**：格式错误 0 / 缺失 0 / 哈希不一致 0 / 未登记条目 0（`CHECKED=910`）。
- **禁止项扫描**：`.env*`、`target/`、`node_modules/`、`dist/`、`logs/`、`.git/`、`docs/resume/`、`delivery/*.zip`、`*.log|*.pid` → **0 命中**。
- **密钥明文扫描**（每包 909 个文本条目，`sk-长串 / AKIA / PEM 私钥块`）→ **0 命中**（只输出计数，不打印值）。
- **包内 `BUILD-INFO.md`**：基线 HEAD `ebbafa8`（M1.8/M2/M3 同批 G7 发布快照）、业务 558 / ai-service 319 / 前端 491 tests、契约 v1.5.2、Flyway V1–V12 / V1–V3、G7 环境红门禁接受说明，与发布文档一致；包内容为**发布 HEAD 快照**（不含 M4 硬化改动，属设计预期，见 release-delivery.md §9 风险 2）。
- 历史包 `CampusLearn-AI-M1-20261201.zip`（740,204 B）与 `CampusLearn-AI-M1.7-20261201.zip`（907,602 B）原样保留、未重打包。
- **风险/待办**：**M4 第 4 个交付 zip 不存在**（`delivery/` 仅有 M1/M1.7/M1.8/M2/M3 + README）。按 D-M4-01 顺序"M4 G7 签收后生成 M4 包"，属于 **G7 前置待办**，不阻塞 G4；AC-M4-10 最终验收需补齐并重算 SHA/清单。

---

## 9. 安全抽查（只读源码 + 运行既有测试，未改代码）

### 9.1 新接口限流 / 安全头 / 越权矩阵（surefire 逐类 XML 独立计数）

| 测试类 | tests | fail/error/skip | 覆盖 |
| --- | ---: | --- | --- |
| `M4RateLimitApiTest` | **7** | 0/0/0 | 推荐列表 429/6001 + 限流头/key/TTL、用户隔离；推荐埋点独立桶；质量台低置信/指标读限流；FAQ 读限流；FAQ 写更严（读写分级） |
| `M4AuthorizationMatrixTest` | **45** | 0/0/0 | 9 接口 × 5 身份（匿名/STUDENT/TEACHER/OPERATOR/ADMIN）参数化越权矩阵 |
| `M4SecurityHeadersTest` | **3** | 0/0/0 | 公开 200 / 业务错误 / 安全链 401 均带 `X-Content-Type-Options`、`X-Frame-Options`、`Referrer-Policy`、`Permissions-Policy`，并断言无 CSP（刻意） |
| `RateLimitServiceTest` | 12 | 0/0/0 | 新增 key/阈值/窗口可配 + 非法值回退 |
| `AiChatServiceImplTest` | 14 | 0/0/0 | 成功/降级日志 question/token/password/secret 脱敏断言 |
| `InternalAiClientTest` | 33 | 0/0/0 | 出站失败日志不含 question/内部签名 secret/请求体 |

补充核对：推荐限流 120/min（列表与埋点独立桶）、质量台/FAQ 读 120/min、FAQ 写沿用管理写 30/min；配置项均可用环境变量覆盖（`application.yml` `app.rate-limit.recommend.*` / `admin-ai.*`），拦截器注册于 `WebMvcConfig`（`/api/v1/recommendations/**`、`/api/v1/admin/ai/**`）。

### 9.2 日志脱敏扫描（全量运行日志 + 源码只读）

- 扫描范围：本次 9 个 Maven/前端/E2E 运行日志（业务 test/verify/package、ai-service verify、E2E 业务/ai-service 日志等）。
- 高危模式：`sk-*` 长串 / `AKIA…` / PEM 私钥 / `Bearer eyJ…` → **0 命中**。
- **`.env.local` 全部密钥类值内存比对**（DB_PASSWORD、PG_PASSWORD、DASHSCOPE_API_KEY、INTERNAL_SIGN_SECRET、PAYMENT_CALLBACK_SECRET、DEV_*_PASSWORD 共 7 个；**只输出计数、不打印值**）→ 每个 key 在全部日志中出现 **0 次**。
- INFO/WARN 中 `secret=` / 内部签名 / 支付回调密钥明文 → **0 命中**。
- **低危观察（M4-G4-O1）**：Spring Boot 在部分测试切片与运行实例启动时打印 `Using generated security password: <随机 UUID>`（每次全量约 17 行；E2E 业务启动 1 行）。该凭据为 Spring 自动生成的**每次启动随机值**、非配置密钥且不入仓；`SecurityConfig` 已 `httpBasic/formLogin` 均 disable，**不可用于 API 认证**，不构成凭据泄露，但与"日志无 password 明文"的严格口径有偏差。建议 P1：通过 `spring.security.user`/排除 `UserDetailsServiceAutoConfiguration` 消除该行（不阻塞 M4）。

### 9.3 G4-01 测试卫生独立复核

- 源码核对：`TeacherLearningApiContractTest` 用户名后缀 `UUID.randomUUID()` 前 10 位 hex（`tl_teacher_<uuid10>`），`@BeforeEach/@AfterEach cleanupOwnTestData` 存在（3 处）；全测试树 `git grep "nanoTime().substring / insertUser(…nanoTime)"` → **0 命中**；13 个契约/并发测试夹具已 UUID 化。
- 独立数据采样（只读，`campuslearn_test`，只输出计数）：`users_total=6207`；`tl_* = 0`、`ai_* = 0`、`cs_* = 0`、`ct_* = 0` → 与 `self-M4-security.md` 结论一致。
- 连续全量：§3.2 的 **5 次 622 全绿**（无唯一键冲突复现）。

### 9.4 Docker / Redis 7 / H2 / skip / 密钥核对

| 项 | 事实 |
| --- | --- |
| Docker / Testcontainers | HEAD 全树无 `testcontainers` 依赖、无 `Dockerfile`/`docker-compose*`、无 `container` profile/容器测试代码；Docker 未安装（环境红门禁，用户书面接受 D-M4-02） |
| Redis 7 | 未安装；实际运行 Redis **3.2.100**（D-04/D-M4-03 书面接受偏离）；交付目标 7.x 未复跑 |
| H2 | 无 `com.h2database` 依赖、非文档代码 0 引用；测试配置使用真实 MySQL/PG/Redis（注释仅"禁止 H2"） |
| skip/禁用 | 全测试树 `@Disabled`/`@Ignore`/`Assumptions.*` → **0 命中**；所有 5 次全量 `Skipped: 0`；脚本注释明确"禁止 -DskipTests"，实际命令未使用 |
| 密钥入库 | `git grep` HEAD 非文档全树 `sk-*|AKIA|PEM` → **0 命中**；`.env.local` 未被跟踪；仅 `frontend/.env.development|production` 被跟踪且仅含 `VITE_API_BASE_URL=/api/v1`、`VITE_APP_ENV`（非密钥，交付包按规则排除） |
| OpenAPI 一致 | `OpenApiConsistencyTest`（T1.23，yaml paths ↔ Controller mappings 双向一致）**1/1 PASS** |

---

## 10. 卫生 / 红线自查

### 10.1 git 快照与写入范围

- HEAD 全程 `8f9e1a84758113909c7bbf22738e49fa50724be3` 未变；`git diff HEAD` 无任何跟踪文件改动。
- `git status --porcelain`（本 Agent 完成时）：
  - ` M CampusLearn_AI_PRD.md`、` D docs/resume/CampusLearnAI-resume.md`（用户既有未提交项，**未触碰**）；
  - `?? docs/reviews/M4-review.md`（**20:56:01 并发 G5 审查 Agent 产物，非本 Agent 写入，未触碰**；与 M3 G4 时并发 `M3-review.md` 相同模式）；
  - 本 Agent 唯一仓库写入：`docs/evidence/M4-g4-verification.md`（本文件）。
- 仓库既有 M4 证据 mtime 未被覆盖：`M4-e2e.md` 20:39:43、`M4-perf.md` 20:40:30、`M4-drills.md` 20:41:45（均早于本次验证开始 20:47:11）。
- 构建产物 `target/`、`frontend/dist/` 在 `.gitignore` 内；E2E/压测/演练产物在 `%TEMP%`（含 token/密码状态的目录不落仓）。

### 10.2 pom / JDK / 主版本

- `git diff ebbafa8..8f9e1a8 -- pom.xml campuslearn-core/pom.xml ai-service/pom.xml` → **空**（M4 窗口无父 POM/JDK/依赖主版本变更）。
- 现状：JDK 21（`java.version=21`，release 21）；Spring Boot 3.3.13；MyBatis-Plus 3.5.19；MapStruct 1.6.3；Resilience4j 2.2.0（M2 已批准新增，子模块属性）；无未批准升级。

### 10.3 RED-01～07

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 Nacos/Gateway/Feign/Sentinel/Seata | **未触碰** | poms 无这些依赖（仅 ai-service 对 spring-ai-alibaba 传递的 nacos 相关包做 **exclude**，注释 D-M2-09）；`NacosExclusionTest` 3/3 PASS 断言 classpath 无 Nacos |
| RED-02 MySQL 与 PG 合并 | **未触碰** | 业务 MySQL 3306（`campuslearn*`）、ai-service 独立 PG 5432（`campuslearn_ai*`）两实例；ai-service 配置仅 PG |
| RED-03 ai-service 直连业务 MySQL | **未触碰** | `ai-service/pom.xml` 无 mysql connector；`ai-service/src/main/resources` 无 `jdbc:mysql/campuslearn` 业务数据源 |
| RED-04 order 唯一索引/幂等逻辑 | **未触碰** | M4 窗口 `git diff --stat ebbafa8..8f9e1a8 -- campuslearn-core/src/main/java/com/campuslearn/order` → 空；order 模块最后一次改动 `ce66c44`（M1.8 G5，早于 M4 基线） |
| RED-05 删除/跳过测试 | **未触碰** | 无 `-DskipTests`/`maven.test.skip`；无 `@Disabled`；5 次全量 Skipped=0（见 §3.2） |
| RED-06 硬编码密钥 | **未触碰** | HEAD 非文档扫描 0 命中；`.env.local` 未跟踪；运行/构建日志密钥值 0 泄露（§9.2） |
| RED-07 synchronized 内远程调用 | **未触碰** | 生产代码仅 `AliyunOssStorage.client()` 的懒加载 `synchronized` 构造 OSS client（无网络 I/O；`putObject` 远程调用在锁外）；其余远程/Redis/AI 路径均有"禁止 synchronized"注释与 ReentrantLock/Lua 实现 |

---

## 11. 缺陷、风险与接受项登记

### 11.1 本 Agent 独立发现

| 编号 | 级别 | 项 | 处置建议 |
| --- | --- | --- | --- |
| M4-G4-O1 | minor（日志卫生） | 启动/测试日志出现 Spring 自动生成 `Using generated security password: <随机UUID>`（每进程随机、非配置密钥；httpBasic/formLogin 已禁用 → 不可认证） | P1：`spring.security.user.name/password` 或排除 `UserDetailsServiceAutoConfiguration` 消除；不阻塞 |
| M4-G4-O2 | minor（测试稳定性） | 前端 Vitest 默认 5s timeout，在三套全量 Maven 构建并行时 `LearningDetail.spec.ts` 1 例超时；干净复跑 491/491 全绿 | CI 提高 `testTimeout` 或串行化重负载构建；不阻塞 |
| M4-G4-O3 | 待办（G7 前置） | 交付目录无 **M4 第 4 个 zip**（AC-M4-10 目标 4 包） | M4 G7 签收后按 `scripts/package-delivery.ps1 -Milestones M4 -Date <日期>` 生成并回填 README/证据 SHA；不阻塞 G4/G6 |

### 11.2 环境型接受项（用户已书面接受，不算失败）

| # | 接受项 | 本报告事实 |
| --- | --- | --- |
| A1 | **Docker/Testcontainers 不安装**（D-M4-02） | Docker 未安装；HEAD 无 Testcontainers 依赖/container profile/容器测试代码（偏离 Spec §5.1"代码/profile 就绪"，由环境红门禁接受覆盖）；未用 H2/静默 skip 冒充 |
| A2 | **Redis 7.x 不安装**（D-M4-03/D-04） | 实际 Redis **3.2.100** 运行；7.x 关键集成未复跑，书面接受 |
| A3 | **Playwright chromium 下载阻塞**（D-M4-06） | 用系统 Edge 158.0.4370.45 官方 channel 完成 5/5 关键路径；chromium 专属（下载器/版本配对/headless shell）未验证 |
| A4 | **OSS 公共读**（D-M4-04） | 未改签名 URL，直链公开；G7 接受项 |
| A5 | **httpOnly Cookie 改造 P1**（D-FE-03/T4.14） | token 仍 localStorage；已登记 XSS 风险 |
| A6 | **CSP 未启用**（P1） | 仅最小安全头；完整 CSP/WAF/渗透测试 P1 |
| A7 | **Redis/DB/DashScope 故障注入未实测** | 共享环境破坏性注入避免；runbook 就绪（drill §演练③）；AC-M4-06 以接受项 + runbook 承接 |
| A8 | **AI 非流式延迟** | 真实 P50 4878ms / P95 5582ms（完整答案端到端），不可与 PRD 首 token <3s 比较；SSE 流式 P1 未实现 |
| A9 | **RAG 管理读无专用限流**（M4-SEC-R4） | 由 OPERATOR/ADMIN 高信任角色 + 管理写 30/min 承接；低风险遗留 |
| A10 | **Redis 故障时限流异常语义**（M4-SEC-R5） | 与既有语义一致，未本轮引入；随 A7 runbook 处理 |

---

## 12. 结论与门禁建议

1. **G4 判定：PASS WITH RISKS**。M4 硬化全部机械门禁在 `8f9e1a8` 干净 shell 独立重跑通过：业务 622×5 全绿、ai-service 319×3 全绿、前端 491 全绿（build 无 mock-pay）、Playwright 5/5、压测 P95 目标全达标、AI 停机降级/恢复可执行、交付包 3 个 SHA/清单/禁止项/密钥全部一致、安全回归（限流/安全头/越权 45/脱敏）全绿、红线与版本锁定未触碰。
2. **blocking = 0；major = 0**（本 Agent 口径）；独立 minor/待办 3 项（O1/O2/O3）与 10 项环境/既有接受项已登记，均可由 **G6 明确接受并写入交付说明**。
3. **可进入 G5/G6**：G5 独立审查已并发产出 `docs/reviews/M4-review.md`（非本 Agent 写入）；建议 G6 将本报告 §11 接受项与 O1–O3 处置一并登记。**G7 前必须关闭/显式接受**：环境门禁 4 项（A1–A4）、M4 第 4 个交付包（O3）、以及 A5–A10 残余风险披露。
4. 未发现本轮 M4 改动引入的回归：M4 窗口主代码仅改 `campuslearn-core` 安全/限流相关 **6 个文件**（`RateLimitService`、`RecommendRateLimitInterceptor`、`AiAdminReadRateLimitInterceptor`、`SecurityConfig`、`WebMvcConfig`、`application.yml`）+ 测试 + 文档/脚本/前端 E2E 配置（另 root `README.md` 一行同步）；pom/JDK/order/RED 均未触碰（§10）。

---

## 13. 复现命令与证据路径

```powershell
# 0) 环境（每次新 shell）
cd 'C:\Users\byp\Desktop\CampusLearn AI'
. .\scripts\mvn-env.ps1

# 1) 业务五条（干净串行；禁止任何 skip 参数）
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
cd ai-service; .\mvnw.cmd clean verify; cd ..

# 2) 前端三命令
cd frontend
npm run type-check
npm test
npm run build
cd ..

# 3) Playwright E2E（备用端口；8080/8081 不触碰）
$env:AI_SERVICE_BASE_URL='http://127.0.0.1:18081'
Start-Process java -ArgumentList '-jar','ai-service\target\ai-service-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18081' -PassThru
Start-Process java -ArgumentList '-jar','campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18080' -PassThru
# 待 /actuator/health UP 后：
cd frontend; npm run e2e; cd ..
# 结束后按 PID 停止上述两个进程

# 4) M4 脚本独立复跑（报告写 %TEMP%，不覆盖仓库证据）
.\scripts\perf-smoke.ps1 -BizPort 18080 -AiPort 18081 -ReportPath "$env:TEMP\m4-g4\perf.md"
.\scripts\drill-ai-outage.ps1 -BizPort 18080 -AiPort 18081 -ReportPath "$env:TEMP\m4-g4\drills.md"

# 5) 交付包只读校验（示例）
Get-FileHash -LiteralPath .\delivery\CampusLearn-AI-M3-20261205.zip -Algorithm SHA256
```

**证据位置**

| 类型 | 路径 |
| --- | --- |
| 业务日志 | `%TEMP%\m4-g4\biz-01-clean-compile.log` / `biz-02-test.log` / `biz-03-verify.log` / `biz-04-clean-package.log` |
| ai-service 日志 | `%TEMP%\m4-g4\ai-clean-verify.log` |
| 前端日志 | `%TEMP%\m4-g4\fe-type-check.log` / `fe-test.log` / `fe-test-rerun.log` / `fe-build.log` |
| E2E | `%TEMP%\m4-g4\e2e-playwright.log`、业务/ai-service 启动日志、`%TEMP%\campuslearn-playwright\playwright-report\index.html`、`screenshots\*.png` |
| 压测 | `%TEMP%\m4-g4\perf.md` + `%TEMP%\m4-perf\samples-20261205-205502.json` |
| 演练 | `%TEMP%\m4-g4\drills.md` + `%TEMP%\m4-drill\*` |
| surefire | `campuslearn-core/target/surefire-reports/`（92 类/622）、`ai-service/target/surefire-reports/`（54 类/319） |
| 交付包 | `delivery/CampusLearn-AI-{M1.8,M2,M3}-20261205.zip`（独立重算 SHA 见 §8） |
