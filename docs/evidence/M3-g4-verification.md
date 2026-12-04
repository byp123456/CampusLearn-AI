# M3 G4 独立验证报告（推荐 / 埋点 / 质量台 / FAQ 闭环）

> 角色：独立验证 Agent（M3 G4），**未参与 M3 编码**，不采信写码 Agent 自述，全部命令在**新开的干净 pwsh 进程**中重跑。
> 基线：**HEAD `771973aae849cda685146bbf4a64187811fc85f7`**（short `771973a`，`docs: record m3 e2e and gate readiness`，2026-12-04 21:42:58 +0800），分支 `master`。
> 铁律遵守：**未修改任何代码/测试/配置/脚本/契约/pom/SQL/前端**；未 `git add/commit/checkout/reset`；未删除/跳过测试；未使用 `-DskipTests`；未触碰用户未提交文件（`CampusLearn_AI_PRD.md` M、`docs/resume/CampusLearnAI-resume.md` D）；未触碰 8080/8081 用户 IntelliJ 实例；唯一写入仓库的文件是本证据文件。构建产物（`target/`、`frontend/dist/`）在 `.gitignore` 内。
> 执行窗口：2026-12-04 21:43:14 → 2026-12-04 21:56 左右（+08:00）。

## 1. 执行摘要

| 项 | 结果 |
| --- | --- |
| 结论 | **PASS WITH RISKS**（机械门禁全绿；1 个既有测试隔离缺陷被观测并已定位，复跑通过，非 M3 引入） |
| 业务命令 | `clean compile` / `test` / `verify` / `clean package` 全部 exit=0 / BUILD SUCCESS；**Tests run: 542，Failures: 0，Errors: 0，Skipped: 0**（`test`/`verify`/`clean package` 三条跑测命令结果一致；`clean compile` 不跑测试；surefire XML 汇总 classes=86/tests=542/0/0/0） |
| ai-service | `clean verify` exit=0 / BUILD SUCCESS；**Tests run: 316，Failures: 0，Errors: 0，Skipped: 0**（surefire XML classes=53/tests=316/0/0/0） |
| 前端 | `type-check` exit=0；`test` **63 files / 491 tests passed**；`build` exit=0，dist 102 files / 1,089,002 B，**dist 内 mock-pay 命中 0** |
| M3 E2E | **独立复跑 8/8 PASS**（业务 18080 + ai-service 18081；8080/8081 未触碰）；E2E 内构建业务 542、ai-service 316 全绿 |
| 质量/推荐抽查 | scorer/recommender/events/rerank/质量台真实 PG 用例逐类通过；V12 迁移/唯一索引、降级链路、EXPLAIN 证据均可复核（详见 §7） |
| 红线 | RED-01～07 **未触碰**；RED-04 order 唯一索引/幂等与 M3 diff 无交集 |
| 新发现 | **G4-01（Major，非 M3 代码）**：M1.8 `TeacherLearningApiContractTest` 依赖真实 MySQL 测试库且不清理用户，历史残留 `tl_*` 达 5,112 行，`nanoTime` 后缀偶发撞 `users.uk_users_username` → 本次第 1 次 E2E 内业务构建 542 用例出现 1 Error；**保留日志、定位根因、E2E 复跑通过**（详见 §6.2/§9） |
| 可进入 G5/G6/G7 | **可以**（G5 独立审查、G6 Lead 门禁清单、G7 人类发布审批；建议 G7 一并书面接受 §9 风险与 G4-01 处置计划） |

## 2. 环境基线

| 项 | 值 |
| --- | --- |
| 工作目录 | `C:\Users\byp\Desktop\CampusLearn AI` |
| PowerShell | 7.5.5 |
| Git | 2.56.0.windows.2；HEAD=`771973a`；分支 `master` |
| JDK | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`；`java version "21.0.12.1"`（`. .\scripts\mvn-env.ps1` 注入，JDK21） |
| Node / npm | v20.19.6 / 10.8.2（`frontend/package.json` engines node>=20.19.0） |
| 中间件（.NET TcpClient 探测） | MySQL 3306 OPEN、Redis 6379 OPEN、PG 5432 OPEN（无 `Test-NetConnection`） |
| Docker CLI | 未安装（本项目测试按既有约定使用本机真实 MySQL/PG/Redis test 库；M3 未新增 Testcontainers/H2 依赖，pom 在 M3 无改动） |
| 端口（验证前） | **8080 LISTENING（用户 IntelliJ 实例，全程未触碰）**、**8081 LISTENING（用户 ai-service 实例，全程未触碰）**、18080/18081 空闲 |
| 端口（验证后） | 8080 True、8081 True（未被触碰）；18080/18081 False（已释放）；无本验证启动的残留 java 进程 |
| `.env.local` | 已 dot-source 注入 20 个 key（DB/REDIS/PG/DASHSCOPE/DEV_*/INTERNAL_SIGN_SECRET 等）；**值/密码/Token 不打印、不落盘**；`git check-ignore .env.local` → `.gitignore:17:.env.local`（密钥不入仓） |
| 临时覆盖 | **未设置** `AI_READ_TIMEOUT_MS` / `AI_RECOMMEND_*` 等临时环境覆盖；E2E 仅由脚本进程内注入 `AI_SERVICE_BASE_URL=http://127.0.0.1:18081` 并在 finally 恢复（脚本既有行为） |
| git status（开始时） | ` M CampusLearn_AI_PRD.md`、` D docs/resume/CampusLearnAI-resume.md`（**用户未提交文件，非本 Agent 改动，未触碰/未暂存**）；其余干净 |

> 说明：验证过程中出现 `?? docs/reviews/M3-review.md`（40 KB，mtime 21:52:52），为**并发的 G5 审查产物**，非本 Agent 写入，本 Agent 未触碰（见 §8.1 git 快照）。

## 3. 业务单体命令（干净 shell 独立重跑，未附加任何 skip 参数）

每条命令均为新开 pwsh 进程、先 `. .\scripts\mvn-env.ps1`，原文执行：

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
```

| # | 命令 | exit | BUILD | surefire 汇总 | 完整日志 |
| --- | --- | --- | --- | --- | --- |
| 1 | `.\mvnw.cmd clean compile` | 0 | SUCCESS（14.671 s；编译 320 源文件；无测试） | —（compile 不跑测试） | `%TEMP%\m3-g4\business-1-clean-compile.log` |
| 2 | `.\mvnw.cmd test` | 0 | SUCCESS（01:21 min） | **Tests run: 542, Failures: 0, Errors: 0, Skipped: 0** | `%TEMP%\m3-g4\business-2-test.log` |
| 3 | `.\mvnw.cmd verify` | 0 | SUCCESS（52.078 s） | **Tests run: 542, Failures: 0, Errors: 0, Skipped: 0** | `%TEMP%\m3-g4\business-3-verify.log` |
| 4 | `.\mvnw.cmd clean package` | 0 | SUCCESS（01:04 min） | **Tests run: 542, Failures: 0, Errors: 0, Skipped: 0** | `%TEMP%\m3-g4\business-4-clean-package.log` |

关键回显（原文摘录）：

```text
[INFO] --- compiler:3.13.0:compile (default-compile) @ campuslearn-core ---
[INFO] Compiling 320 source files with javac [debug parameters release 21] to target\classes
[INFO] BUILD SUCCESS
[INFO] Total time:  14.671 s

[INFO] Results:
[INFO] Tests run: 542, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- 最终 `clean package` 产物：`campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（**60.4 MB**，构建于 2026-12-04 21:47:52）。
- 交叉核对（最终 target 的 Surefire XML 求和，非仅解析摘要）：**classes=86，tests=542，failures=0，errors=0，skipped=0**（`target/surefire-reports/TEST-*.xml`）。
- 命令未使用 `-DskipTests` / `-Dmaven.test.skip`；0 skipped 与 XML 双重佐证。

## 4. ai-service（第五条后端验证命令）

```powershell
. .\scripts\mvn-env.ps1
cd ai-service
.\mvnw.cmd clean verify
```

| 项 | 结果 |
| --- | --- |
| exit / BUILD | 0 / BUILD SUCCESS（01:03 min） |
| surefire | **Tests run: 316, Failures: 0, Errors: 0, Skipped: 0** |
| XML 汇总 | classes=53，tests=316，failures=0，errors=0，skipped=0 |
| jar | `ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB，构建于 2026-12-04 21:46:06） |
| 日志 | `%TEMP%\m3-g4\ai-service-verify.log` |

## 5. 前端（`frontend/`）

| 命令 | exit | 结果 | 证据 |
| --- | --- | --- | --- |
| `npm run type-check` | 0 | `vue-tsc --noEmit` 无错误（10 s） | `%TEMP%\m3-g4\frontend-type-check.log` |
| `npm run test` | 0 | **Test Files 63 passed (63)；Tests 491 passed (491)**；Duration 37.56 s | `%TEMP%\m3-g4\frontend-test.log` |
| `npm run build` | 0 | `vue-tsc --noEmit && vite build` 成功（built in 2.24 s）；dist 102 files / 1,089,002 B | `%TEMP%\m3-g4\frontend-build.log` |

- 前端 spec 文件实际数量 = **63**（与 491 tests 一并核对）。
- **`dist` 内 `mock-pay|mockpay|MockPay` 命中 = 0**：生产产物不含 mock-pay 请求入口（AC-FE-07）。源码中 `frontend/src/api/mockPay.ts` 为 M1 既有 local-only 动态导入分支（`isMockPayEnabled('local')`，M3 未改动），构建时被 Rollup 丢弃。

## 6. M3 E2E 独立复跑（本次重点）

### 6.1 方式与端口

```powershell
. .\scripts\mvn-env.ps1
.\scripts\e2e-m3.ps1 -AiPort 18081 -BizPort 18080 `
  -ReportPath "$env:TEMP\m3-g4\e2e-m3-g4.md" -FailOnCaseFailure
```

- 检测到 **8081 被用户实例占用** → 按任务要求改用备用 ai-service 端口 **18081**（脚本自动记录“8081 已被他人实例占用（未触碰），本次 ai-service 使用 18081”）；业务端口 **18080**；**8080/8081 全程未触碰**（执行前后均 LISTENING）。
- 报告写入**临时目录** `%TEMP%\m3-g4\e2e-m3-g4.md`，**未覆盖仓库 `docs/evidence/M3-e2e.md`**（git status 该文件 UNCHANGED）。
- E2E 脚本真实构建业务 jar + ai-service jar（全测试，无 skip）+ 真实启动 + 真实 HTTP（真实 MySQL/PG(pgvector)/Redis/DashScope），不做 mock。

### 6.2 第 1 次尝试：E2E 内业务构建失败（已保留证据、已定位）

| 项 | 值 |
| --- | --- |
| 时间 / 退出码 | 21:48:21 → 21:49:27，脚本 exit=1（断言“业务构建失败”即中止，未启动服务） |
| 失败现象 | `Tests run: 542, Failures: 0, Errors: 1, Skipped: 0`；`BUILD FAILURE` |
| 失败用例 | `TeacherLearningApiContractTest.createChapterShouldReturn200ForOwnerTeacher` → `setUp:80 -> insertUser:457` |
| 异常 | `DuplicateKeyException: Duplicate entry 'tl_teacher_62370100' for key 'users.uk_users_username'` |
| 根因（只读核查） | 该 M1.8 契约测试用 `String.valueOf(System.nanoTime())` 末 8 位拼用户名、且**不清理 users 表**；真实 MySQL test 库 `campuslearn_test.users` 已累积 **5,112 行 `tl_*` 测试用户**（12-02: 837；12-03: 2,790；12-04: 1,485），撞上 12-03 21:18 残留行 `id=4932 tl_teacher_62370100`；按每次运行 ~93 次插入估算，当前残留规模下碰撞概率约 0.5%/次运行 |
| 是否 M3 引入 | **否**：`TeacherLearningApiContractTest` 最后修改于 `ce66c44`（M1.8 G5 fix），M3 diff 未触碰；M3 的 542 用例集合仅因多次运行累积残留而触发 |
| 证据 | `%TEMP%\m3-g4\e2e-m3-attempt1-buildfailed.log`、`%TEMP%\m3-g4\e2e-attempt1-business-build.log`（原样保留，未删改） |

### 6.3 第 2 次尝试：**8/8 PASS**

| 项 | 值 |
| --- | --- |
| 时间 / 耗时 | 2026-12-04 21:50:14 → 21:53:13（179 s），exit=0 |
| 业务构建 | `.\mvnw.cmd -pl campuslearn-core clean package`，BUILD SUCCESS=True，66 s，**Tests run: 542, Failures: 0, Errors: 0, Skipped: 0** |
| ai-service 构建 | `cd ai-service; .\mvnw.cmd clean package`，BUILD SUCCESS=True，66 s，**Tests run: 316, Failures: 0, Errors: 0, Skipped: 0** |
| jar | 业务 60.4 MB（21:51:23）；ai-service 95.6 MB（21:52:29） |
| 启动 | ai-service 11 s；业务单体 11 s |
| health | ai-service 签名 health status=UP，postgres=UP，pgvector=UP，redis=UP，dashscope configured=True；业务 `/actuator/health` status=UP |
| Flyway V12 | V12 success=1；`recommend_events` 表存在=1（启动自动迁移） |
| 身份 | teacher_dev userId=4（TEACHER）、admin_dev userId=3（ADMIN）、新注册冷启动学生 userId=37（STUDENT，major=计算机科学与技术，interestTags=java,spring,微服务，密码随机不落盘） |
| 报告/日志 | `%TEMP%\m3-g4\e2e-m3-g4.md`；脚本日志 `%TEMP%\m3-e2e\e2e-20261204-215014.log`；原始响应 `%TEMP%\m3-e2e\e2e-responses-20261204-215014.json` |

**用例 a–h（真实 HTTP）**：

| 用例 | 场景 | HTTP/code | 关键结果 | 判定 |
| --- | --- | --- | --- | --- |
| E2E-A | 冷启动推荐（新学生 HOME，limit=5） | 200/0 | items=5；reasonType 分布 RULE_TAG=1（score 1.0）+ RULE_HOT=4；无已购/下架违规；fallback=true；trace `c37df92ce1384223` | ✅ PASS |
| E2E-B | 行为/学习场景推荐（teacher LEARNING） | 200/0 | items=5；reasonType=RULE_HOT×5；排除已开通命中=0；fallback=true；trace `811a85f965fa44d6` | ✅ PASS |
| E2E-C | LLM 重排（同请求） | 200/0 | explainAvailable=false、fallback=true、explainText=null；客户端 631 ms（预算 600 ms，断言 <5 s）；非 5xx；trace `06b1c2602a4b48e8` | ✅ PASS |
| E2E-D | 埋点幂等（同 eventId 单批重复 + 重发） | 200/0 ×2 | #1 accepted=1/duplicated=1；#2 accepted=0/duplicated=2；MySQL `recommend_events` 该 eventId 行数=1；trace `f6a722d03eb148cf` | ✅ PASS |
| E2E-E | 质量台（低置信兜底 + 列表 + 指标） | 200/0 | chat fallback=true、confidence=0.44；低置信列表 total=19、records=5、含本 traceId=true；metrics 6 字段+note 齐备；trace `5b7ea2c0fd094e52` | ✅ PASS |
| E2E-F | FAQ 闭环（新增 → 兜底 → 列表 → 删除） | 201/0 | FAQ id=6；新问题 chat fallback=true、fallbackType=FAQ、faqs≥1；列表可见；删除成功且删除后不可见；trace `87d24e364c3e4d6f` | ✅ PASS |
| E2E-G | AI 停机降级（推荐 + 核心接口 + 恢复） | 200/0 | 停 ai-service 后推荐 200、fallback=true、items=5（规则理由）；`GET /api/v1/courses` 200；重启 11 s 恢复；非 5xx；trace `01abe36b96cd465c` | ✅ PASS |
| E2E-H | 权限（STUDENT / 匿名 → 质量台） | 403/2002、401/2001 | STUDENT 403/2002；匿名 401/2001（现有安全语义）；trace `21241970fc2344e2` | ✅ PASS |

- E2E-C 说明：631 ms > 600 ms 预算属**设计允许的降级路径**（REC-03 / D-M3-04：LLM 只做重排解释、不阻塞主响应；超预算保留规则结果，`fallback=true/explainAvailable=false`）；这与既有 `M3-e2e.md`（612 ms，同样降级）及 Spec §7.1 一致，不视为失败。
- E2E-E metrics 真实值（近似口径，见 note）：chatTotal=2、fallbackCount=10（区间计数）、noCitationCount=0、dashscopeFailureCount=0、circuitOpenCount=0、p95LatencyMs=2810。
- 清理结果：测试 FAQ 删除（created=6 已删）、埋点事件 before=1→after=0、冷启动用户 PATCH FROZEN（无删除 API，行保留为登记残留）、teacher/admin/student 登出（student 因先 FROZEN 返回 401 属预期）。
- 进程清理：脚本仅停自身 PID；**18080=CLOSED、18081=CLOSED**；**8080 监听=True（未被触碰）**；保留进程=False；无残留 java。

## 7. 质量/推荐行为抽查（只读源码 + 运行既有测试，未改代码）

### 7.1 推荐单测 / 契约（业务 542 内，逐类 surefire XML 计数，全部 0 fail/0 skip）

| 测试类 | tests | 覆盖/关键方法 |
| --- | --- | --- |
| `recommend.scorer.RecommendScorerTest` | 14 | 冷启动公式（0.55/0.25/0.20）、交并比、专业、热门归一、稳定排序、行为相似三因子 |
| `recommend.service.RecommendServiceImplTest` | 11 | 冷启动/行为+补位/排除已开通与当前/limit 收敛/无候选/权益·画像异常降级/重排成功 |
| `recommend.service.RecommendRerankerTest` | 11 | 成功重排、部分/越界/重复 ranking、**超时预算 `rerank_timeoutFallsBackWithinBudget`[3.012 s]**、**熔断 `rerank_circuitOpenFallsBack`**、异常/ai 兜底、开关关闭 |
| `recommend.service.RecommendEventServiceImplTest` | 5 | accepted/duplicated 口径、写失败仍 ack、时区转换、参数校验 |
| `recommend.RecommendEventConcurrencyTest`（真实 MySQL） | 2 | **并发同 eventId 仅 1 行**、批内重复仅 1 行 |
| `recommend.RecommendCandidateExplainTest`（真实 MySQL） | 3 | **V12 表结构 + 三个索引断言**、候选查询 EXPLAIN（FORCE INDEX 无 filesort） |
| `recommend.RecommendApiContractTest`（真实 MySQL+安全链） | 12 | 冷启动/标签优先/排除已开通/COURSE_DETAIL/行为相似/limit 收敛/鉴权参数/重排成功/**异常降级 `rerankExceptionDegrades`**/**超时降级 `rerankTimeoutDegradesWithinBudget`[0.644 s]**/埋点幂等/时间容忍 |
| `recommend.RecommendNoCandidateContractTest` | 1 | 无候选 → 200 + 空数组 + fallback=true |
| `recommend.config.RecommendRerankConfigTest` | 3 | 600 ms 预算/候选 10/独立 CB 50%·20·30 s/越界收敛 |
| `ai.client.RecommendRerankClientTest` | 2 | 内部签名头/路径/body/响应解析/降级响应 |
| `contract.OpenApiConsistencyTest` | 1 | OpenAPI v1.5.1 与 Controller 路由**双向一致**（未文档化=空、悬空=空） |
| `architecture.ArchitectureTest` / `ModuleStructureTest` | 11 / 1 | Controller 不依赖 Mapper/Entity；模块边界（recommend 只经 api 跨模块） |
| `config.ApplicationContextTest` | 4 | 独立 CB `aiServiceRecommend` 与 `aiServiceChat` Bean 装配 |

### 7.2 ai-service rerank 降级测试（316 内，逐类 XML 计数）

| 测试类 | tests | 关键降级方法（通过） |
| --- | --- | --- |
| `recommend.RecommendRerankServiceTest` | 6 | `modelFailureFallsBack`、`invalidOutputFallsBack`、`invalidRankingFallsBack`、`validOutputApplied` |
| `recommend.RecommendRerankApiContractTest`（真实签名 + Redis nonce + Fake ChatModel） | 7 | `modelFailureFallsBack`、`invalidJsonOutputFallsBack`、`unknownCourseIdFallsBack`、**`circuitOpenFallsBackWithoutModelCall`**、`validRerankReturnsRankingAndExplanation` |
| `recommend.RecommendRerankParserTest` | 5 | 噪声 JSON/非法输出/字符串 courseId/top-N 截断 |
| `recommend.RecommendPromptBuilderTest` | 2 | prompt 只允许重排+解释 |

### 7.3 质量台（真实 PG test 库 + 真实 Redis db1）

| 测试类 | tests | 覆盖 |
| --- | --- | --- |
| `quality.QualityApiContractTest`（`RagTestBase`：真实签名过滤器 + 真实 Redis nonce + **真实 PG test 库**，无 H2） | 8 | 低置信分页 DESC/字段/筛选（from/to/courseId/fallbackType）、1001/1002、签名 2010、**metrics 6 字段 + note 口径 + 增量 + 熔断采样 + p95** |
| `quality.QualityQueryServiceTest` | 21 | 默认分页/行映射/ISO 换算/筛选/非法参数/深翻页/指标数据源与 note/开放区间 |
| `quality.LowConfidenceQualityRepositoryTest` | 4 | 动态 WHERE、参数绑定顺序、COUNT 口径 |
| `quality.QualityExplainTest`（**真实 PG，`EXPLAIN (ANALYZE, BUFFERS)`，`@Transactional` 回滚**） | 2 | 列表命中索引无 Seq Scan；区间 COUNT 命中 `idx_low_confidence_queries_created_at` |
| `quality.QualityChatMetricsTest` / `QualityChatServiceMetricsTest` | 3 / 2 | 计数器注册/累计、timer P95 客户端分位、chatTotal 含参数校验失败、dashscopeFailure 仅模型失败 |
| 业务侧 `ai.client.QualityClientTest` / `ai.service.AiQualityAdminServiceImplTest` / `contract.AiQualityAdminApiContractTest` | 4 / 7 / 8 | 内部客户端签名/字段、转发/错误映射、真实安全链权限（STUDENT 403/2002、匿名 401/2001、内部不可用 503） |

### 7.4 事件表 V12 迁移 / 唯一索引 / EXPLAIN 证据可信度

- 迁移文件 `campuslearn-core/src/main/resources/db/migration/V12__recommend_events.sql`：`UNIQUE KEY uk_recommend_events_event_id(event_id)`、`idx_recommend_events_user_created(user_id, created_at)`、`idx_recommend_events_scene_course_created(scene, course_id, created_at)` —— 与 Spec §5.1 一致（人工只读核对 + `RecommendCandidateExplainTest` 断言 + E2E 实测 V12 success=1/表存在）。
- 幂等实测：E2E-D 单批 2 条同 eventId 连发 2 次 + MySQL 行数=1；`RecommendEventConcurrencyTest` 2 例并发/批内重复均只落 1 行。
- `EXPLAIN` 证据（`docs/evidence/self-M3-backend-recommend.md` §3.5、`self-M3-backend-quality.md` §4）**可信度评估：高（未重跑，按要求只读核对）**：
  - 对应测试类真实存在且断言/打印计划（`RecommendCandidateExplainTest` 断言含 `idx_courses_status_hot`、不含 filesort；`QualityExplainTest` 断言不含 Seq Scan、命中 INDEX，且 seed 400 行 + `ANALYZE` + `SET LOCAL enable_seqscan=off`）；
  - 计划形态与 SQL 自洽：MySQL 候选查询 `WHERE status=? ... ORDER BY student_count DESC, id DESC LIMIT 30` → `idx_courses_status_hot` 反向索引扫描无 filesort 合理；PG 列表 `ORDER BY id DESC LIMIT/OFFSET` → pkey 反向扫描、COUNT → 时间索引 Bitmap Index Scan 合理；
  - 计划打印在 Surefire `system-out`，证据文件给出的文本与 jar/测试结构一致，未见伪造迹象。**建议 G5 可视需要随机抽 1 条重跑**（本轮未重跑）。

## 8. 卫生 / 红线自查

### 8.1 git 快照与写入范围

- 开始时 `git status --porcelain`：` M CampusLearn_AI_PRD.md`、` D docs/resume/CampusLearnAI-resume.md`（用户未提交文件，**未触碰**）。
- 验证期间并发的 `?? docs/reviews/M3-review.md`（40 KB，21:52:52）**非本 Agent 写入**、未触碰。
- 本 Agent 唯一写入：`?? docs/evidence/M3-g4-verification.md`（本文件）。
- 其余 tracked 文件**零改动**（`git status` 排除已知文件后为空；构建产物 `target/`、`frontend/dist/` 均被 `.gitignore` 忽略）；仓库 `docs/evidence/M3-e2e.md` **UNCHANGED**（E2E 报告只写临时目录）。

### 8.2 跳过/禁用/H2/依赖/密钥

| 检查 | 方法与结果 | 判定 |
| --- | --- | --- |
| 跳过测试（RED-05） | 所有命令原文无 `-DskipTests`/`-Dmaven.test.skip`；全仓 grep 命中仅在 `AGENTS.md`/PRD/Implements/README/docs 的“禁止”说明及 E2E 脚本注释；三次业务命令 + 两次 E2E 构建 `Skipped=0` | PASS |
| `@Disabled` / `@Ignore` | `git grep` 于 `campuslearn-core/src/test`、`ai-service/src/test`、`frontend/src` → **0 命中** | PASS |
| H2 | 依赖/配置/源码中无 H2（仅 2 处“禁止 H2”注释）；集成测试使用真实 MySQL（`DB_TEST_URL`）与 PG（`PG_TEST_URL`）+ 真实 Redis db1；`application-test.yml` 明确“禁止 H2”并配置真实中间件 | PASS |
| pom parent / JDK / 主版本 | **M3 对 `pom.xml`/`campuslearn-core/pom.xml`/`ai-service/pom.xml`/`frontend/package.json` 零改动**（`git diff e20b550..HEAD` 为空）；当前 parent `spring-boot-starter-parent 3.3.13`、`java.version=21`、`maven.compiler.release=21`（与 AGENTS §2 锁定一致）；无未批准主版本变更 | PASS |
| OpenAPI 一致 | `OpenApiConsistencyTest` 在业务 542 内通过；`docs/openapi/v1.yaml` version=**1.5.1**，49 路径含 M3 六条（recommendations、events、quality low-confidence、metrics、faq、faq/{faqId}） | PASS |
| 硬编码密钥（RED-06） | tracked 文件 `sk-[A-Za-z0-9]{8,}` → **0 命中**；`*.yml` 全部为 `${ENV}` 占位；`application-test.yml` 的 `test-key`/`test-internal-sign-secret` 为文件内注明“测试专用假 Key/假密钥”（非真实凭据）；`.env.local` 已被 gitignore | PASS |
| 跟踪文件无密码 | 配置密钥全部环境变量注入（DB/REDIS/PG/DASHSCOPE/INTERNAL_SIGN_SECRET/OSS/PAYMENT）；日志/证据不打印密码与 Token（E2E 登录 token 均 `<redacted len=32>`） | PASS |
| 无 `-DskipTests`/H2 的新增依赖 | M3 pom diff 为空；RED-01 禁用的 Nacos/Gateway/OpenFeign/Sentinel/Seata/MQ/ES 未新增（ai-service pom 仅保留 M2 既有的 Nacos 传递依赖 exclude + `NacosExclusionTest`，非 M3 改动） | PASS |

### 8.3 红线 RED-01～07

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 无 Nacos/Gateway/Feign/Sentinel/Seata | **未触碰** | M3 pom 零改动；全仓配置无新增治理组件；ai-service 仅沿用 M2 Nacos exclude |
| RED-02 业务 MySQL 与 PG 不合并 | **未触碰** | M3 未改数据源；ai-service 独立 PG+pgvector |
| RED-03 ai-service 不连业务 MySQL | **未触碰** | ai-service `application.yml` 仅 `${PG_URL}` + PG driver；ai-service pom 无 MySQL 驱动/MyBatis；M3 新增 recommend/quality 只读自身 PG |
| RED-04 order 唯一索引/下单幂等 | **未触碰** | `git diff e20b550..HEAD -- campuslearn-core/src/main/java/com/campuslearn/order` 与 `V3__orders.sql` 均**无改动**（V3 最后修改于 M1 `ddf8433`）；M3 迁移仅新增 `V12__recommend_events.sql`；order 最近提交 `ce66c44`（M1.8 G5 fix），M3 未触碰 |
| RED-05 不删/不跳过测试 | **未触碰** | 全量实跑：业务 542×4、ai 316×2、前端 491、E2E 8/8；无 skip/`@Disabled` |
| RED-06 无硬编码密钥 | **未触碰** | 见 §8.2；密钥仅环境变量 |
| RED-07 synchronized 包裹远程调用 | **未触碰** | M3 新增 `recommend/**`、`quality/**` 无 `synchronized`（仅 `RecommendResilience` javadoc 提到禁止）；业务 rerank 用 `CompletableFuture` + 虚拟线程，AI 调用在事务外 |

### 8.4 M3 改动范围（只读核对）

- `git diff e20b550..HEAD`（M3 起点 → HEAD）：**125 files changed，17,309 insertions(+)，81 deletions(-)**，新增 104 个文件；主要落在 `campuslearn-core/src/main/java/com/campuslearn/recommend/**`、`ai-service/.../recommend/**`、`.../quality/**`、跨模块只读 API、V12 迁移、前端推荐区块/管理端 AI 页、OpenAPI/Implements/证据/E2E 脚本；**未包含** order 模块、pom、学习写链路调用推荐等红线路径。

## 9. 缺陷与风险登记

| 编号 | 级别 | 事项 | 影响 / 建议 |
| --- | --- | --- | --- |
| **G4-01** | **Major（新发现，非 M3 代码，不阻塞）** | M1.8 `TeacherLearningApiContractTest` 使用真实 MySQL `campuslearn_test.users` 且**不清理用户**；用户名取 `System.nanoTime()` 末 8 位，历史残留达 5,112 行 `tl_*`，本次造成 1/4 业务构建失败（542 用例 1 Error，E2E 第 1 次尝试中止），复跑通过 | 测试套件可复现性风险，随残留增长缓慢上升（当前 ~0.5%/次运行）。建议（M4 硬化/测试基建，非 M3 阻塞）：① `@BeforeEach/@AfterEach` 按 `tl_%` 前缀清理或在唯一后缀加 UUID；② CI 每次初始化 test 库/schema；③ 该测试最后修改于 M1.8，M3 无需改动 |
| R-1 | Minor（设计已登记） | 冷启动候选池 `onShelfCandidates` 取“学习人数 Top N”，兴趣标签课程若不在热门 Top N 内可能不进入召回（Spec §4 / D-M3-02；`self-M3-backend-recommend.md` §4.1） | 无行为数据阶段禁止 CF/embedding（AGENTS §6.3）；后续 T3.14 离线评估后再扩展召回 |
| R-2 | Minor（设计已登记） | LLM rerank 真实模型延迟通常超业务 600 ms 预算 → 真实链路多为 `fallback=true/explainAvailable=false`（本轮 631 ms 降级，与既有 M3-e2e 612 ms 一致） | REC-03/D-M3-04 设计允许：不阻塞主响应、不空推荐、不 5xx；成功路径由 ai-service 单测/契约覆盖 |
| R-3 | Minor（P0 口径） | 质量台指标为诚实近似口径（进程启动累计 / 区间计数 / 采样 CB 状态 / 近似 P95），非精确 BI | Spec §8 / D-M3-06 明确规定；前端 note/tooltip 展示；G7 书面接受“近似指标” |
| R-4 | 环境 | 8080/8081 被用户 IntelliJ 实例占用 | 本次全程未触碰，E2E 使用 18080/18081；后续 CI 需固定备用端口策略 |
| R-5 | P1 延期 | 教师答疑/审核状态机（D-L-16）未做（D-M3-08 P1，Spec §3.2） | 不阻塞 M3 P0；建议 M3.5/M4 前单独阶段 |
| R-6 | 流程 | M2 G7 发布审批未签（`M2-g7-checklist.md` 有 53 个未勾选框） | M3 G7 发布审批需与 M2 G7 补签一并进行（Spec §13/Plan §6） |
| R-7 | 数据残留（登记） | E2E 演示数据：PG `low_confidence_queries` 只增不删（本轮 2 条）、冷启动测试学生 FROZEN 保留（无删除 API）、Redis 低置信缓存 TTL 自动过期、V12 为预期 schema 迁移（非残留） | 与既有 `M3-e2e.md` §6 一致；不在本轮清理范围 |
| R-8 | 工作区并发 | 验证期间出现 `docs/reviews/M3-review.md`（G5 并发产物，未跟踪） | 非本 Agent 写入/未触碰；证据提交时按实际 git status 记录 |

## 10. 结论

- **Verdict：PASS WITH RISKS。** 机械门禁全部通过：业务四命令 + ai-service verify（542 / 316 tests，0 fail / 0 error / **0 skip**）、前端三命令（63 files / 491 tests，构建成功且 dist 无 mock-pay）、M3 E2E 独立复跑 **8/8 PASS**（真实构建/启动/HTTP/中间件，8080/8081 未触碰，端口已释放）、OpenAPI v1.5.1 一致、推荐/埋点/重排降级/质量台真实 PG 用例逐类全绿、V12 迁移与唯一索引/幂等实测通过、RED-01～07 未触碰、无新增依赖/无硬编码密钥/无 H2/无 skip。
- **无 blocking 缺陷。** 唯一新发现 **G4-01（Major，M1.8 存量测试隔离缺陷）**：真实测试库用户残留 + `nanoTime` 用户名导致本次 1/4 构建偶发 `DuplicateKey`，已保留失败日志、定位根因并在复跑中通过；**非 M3 代码**，不影响 M3 功能正确性，但建议登记并纳入 M4/测试基建整改。
- **可进入 G5/G6/G7**：G5 独立审查（当前已有并发 `M3-review.md` 产出）、G6 Lead 门禁清单、G7 人类发布审批；建议 G7 一并书面接受 R-1～R-8 与 G4-01 处置计划，并补签 M2 G7。

## 11. 复现命令与证据路径

```powershell
# 0) 环境
cd "C:\Users\byp\Desktop\CampusLearn AI"
. .\scripts\mvn-env.ps1

# 1) 业务四命令（干净 shell，逐条）
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package

# 2) ai-service
cd ai-service; .\mvnw.cmd clean verify; cd ..

# 3) 前端
cd frontend; npm run type-check; npm run test; npm run build; cd ..

# 4) M3 E2E（8081 被占用 → 备用 ai-service 端口 18081；报告写临时目录，不覆盖仓库证据）
.\scripts\e2e-m3.ps1 -AiPort 18081 -BizPort 18080 `
  -ReportPath "$env:TEMP\m3-g4\e2e-m3-g4.md" -FailOnCaseFailure
```

| 证据 | 路径 |
| --- | --- |
| 业务命令日志 | `%TEMP%\m3-g4\business-{1-clean-compile,2-test,3-verify,4-clean-package}.log` |
| ai-service 日志 | `%TEMP%\m3-g4\ai-service-verify.log` |
| 前端日志 | `%TEMP%\m3-g4\frontend-{type-check,test,build}.log` |
| E2E 成功报告 | `%TEMP%\m3-g4\e2e-m3-g4.md`（8/8 PASS） |
| E2E 成功运行日志/原始响应 | `%TEMP%\m3-e2e\e2e-20261204-215014.log`、`e2e-responses-20261204-215014.json` |
| E2E 第 1 次失败（G4-01）复现证据 | `%TEMP%\m3-g4\e2e-m3-attempt1-buildfailed.log`、`e2e-attempt1-business-build.log` |
| 仓库既有 E2E 证据（未覆盖） | `docs/evidence/M3-e2e.md`（UNCHANGED） |
| 既有实现证据（只读参考） | `docs/evidence/self-M3-backend-recommend.md`、`self-M3-backend-quality.md`、`self-M3-frontend-*.md` |

---

_本报告为 M3 G4 独立验证唯一仓库写入文件；所有命令在本机真实执行并保留完整日志；不包含任何密码/Token/密钥明文。_
