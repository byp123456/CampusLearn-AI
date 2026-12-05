# M4 T4.4 安全回归 + T4.9 测试卫生 — 自证证据（2026-12-05）

> 任务：M4 **T4.4 安全回归**（新接口限流/安全头/越权矩阵/日志脱敏）+ **T4.9 测试卫生**（G4-01 修复）。
> 范围：仅 `campuslearn-core/src/main/**`（SecurityConfig/限流/配置最小改动）、`campuslearn-core/src/test/**`、本证据文件；**未改** frontend/delivery/scripts/契约/M4 Spec/用户文件；**未 git commit**。
> 前提：M4 G1 已批准；D-M4-02/03（Docker/Redis7）红门禁由用户书面接受，**未安装/未尝试 Docker/Redis7/容器**；Playwright 由其他 Agent 处理。
> 环境：Windows 11；JDK 21.0.12.1；Maven 3.9.9；真实 MySQL 8.0.46（`campuslearn_test`）+ 真实 Redis 3.2.100（D-04）+ PG 18.7；**未触碰**用户 8080/8081 实例；未打印任何密钥。
> 基线：业务 **558** tests / ai-service **319** tests（HEAD `ebbafa8`，`docs/evidence/M4-baseline-audit.md`）。

## 1. 改动清单

### 1.1 生产代码（最小改动）

| 文件 | 改动 | 说明 |
| --- | --- | --- |
| `campuslearn-core/src/main/java/com/campuslearn/common/ratelimit/RateLimitService.java` | 新增 5 个可配置项 + 3 个判限方法 | 推荐列表/埋点/质量台·FAQ 管理读（按 userId 令牌桶）；保留既有登录/注册/管理写/学习进度语义；配置非法值回退默认 |
| `campuslearn-core/src/main/java/com/campuslearn/config/RecommendRateLimitInterceptor.java` | **新增** | `GET /api/v1/recommendations` / `POST /api/v1/recommendations/events` 限流拦截器（匿名不判限，交给安全链 401） |
| `campuslearn-core/src/main/java/com/campuslearn/config/AiAdminReadRateLimitInterceptor.java` | **新增** | `/api/v1/admin/ai/**` GET 读限流（写操作仍由既有 `AdminWriteRateLimitInterceptor` 30 次/分钟判限，保证「读宽写严」） |
| `campuslearn-core/src/main/java/com/campuslearn/config/WebMvcConfig.java` | 注册 2 个新拦截器 | 推荐路径、`/api/v1/admin/ai/**` |
| `campuslearn-core/src/main/java/com/campuslearn/config/SecurityConfig.java` | 最小安全头 | `X-Content-Type-Options` / `X-Frame-Options` / `Referrer-Policy` / `Permissions-Policy`；**刻意不启用 CSP** |
| `campuslearn-core/src/main/resources/application.yml` | 新增 `app.rate-limit.recommend.*` / `app.rate-limit.admin-ai.*` | 阈值与窗口均可被环境变量覆盖 |

**未引入任何新依赖/新中间件**（`git status -- '**/pom.xml'` 为空），复用既有 Redis Lua 限流组件与拦截器机制。

### 1.2 测试代码

| 文件 | 改动 |
| --- | --- |
| `campuslearn-core/src/test/java/com/campuslearn/security/M4RateLimitApiTest.java` | **新增**（7 tests）：429/6001 与正常路径、响应头、key/TTL、用户隔离、读宽写严 |
| `campuslearn-core/src/test/java/com/campuslearn/security/M4AuthorizationMatrixTest.java` | **新增**（45 parameterized tests）：9 接口 × 5 身份矩阵 |
| `campuslearn-core/src/test/java/com/campuslearn/security/M4SecurityHeadersTest.java` | **新增**（3 tests）：首页/错误/401 响应头断言 + 无 CSP 断言 |
| `campuslearn-core/src/test/java/com/campuslearn/common/ratelimit/RateLimitServiceTest.java` | 5 → **12 tests**（+7）：新 key/阈值/窗口可配/配置回退 |
| `campuslearn-core/src/test/java/com/campuslearn/ai/service/AiChatServiceImplTest.java` | 13 → **14 tests**（+1）：成功+降级日志 question/token/password/secret 脱敏断言 |
| `campuslearn-core/src/test/java/com/campuslearn/ai/client/InternalAiClientTest.java` | 32 → **33 tests**（+1）：chat 失败日志不含 question/secret/签名 |
| G4-01 相关（见 §5） | `TeacherLearningApiContractTest`、`LearningApiContractTest`、`AiChatApiContractTest`、`RagContractFixture`、`CourseDetailCacheTest`、`CourseVideoMaskingApiTest`、`ChapterStatsRecalcTest`、`LearningFlowTest`、`LearningWriteAmplificationTest`、`PaymentAutoEnrollTest`、`RecommendApiContractTest`、`RecommendExplainCacheTtlContractTest`、`RecommendEventConcurrencyTest` |

**测试计数：业务 558 → 622（+64），Failures 0 / Errors 0 / Skipped 0。** 增量 = 新增安全类 55（3+45+7）+ RateLimitServiceTest 7 + AiChatServiceImplTest 1 + InternalAiClientTest 1。

## 2. T4.4-1 新接口限流（复用 Redis Lua 令牌桶，429/6001）

### 2.1 阈值与 key（全部可配）

| 接口 | 维度/key | 默认阈值 | 窗口 | 配置项（环境变量） |
| --- | --- | --- | --- | --- |
| `GET /api/v1/recommendations` | userId / `rate:recommend:list:<userId>` | **120 次/分钟** | 60s（可配） | `app.rate-limit.recommend.list-per-minute`（`RATE_LIMIT_RECOMMEND_LIST_PER_MINUTE`） |
| `POST /api/v1/recommendations/events` | userId / `rate:recommend:events:<userId>`（与列表独立） | **120 次/分钟** | 60s（可配） | `app.rate-limit.recommend.events-per-minute`（`RATE_LIMIT_RECOMMEND_EVENTS_PER_MINUTE`） |
| 质量台/FAQ 管理**读**（`GET /api/v1/admin/ai/quality/*`、`GET /api/v1/admin/ai/faq`） | userId / `rate:admin-ai:read:<userId>` | **120 次/分钟**（较宽） | 60s（可配） | `app.rate-limit.admin-ai.read-per-minute` / `app.rate-limit.admin-ai.window-seconds` |
| FAQ 管理**写**（`POST/PUT/DELETE /api/v1/admin/ai/faq*`） | userId / `rate:admin:<userId>` | **30 次/分钟**（更严，沿用 M1） | 60s | `app.rate-limit.admin-writes-per-minute` |
| 推荐/FAQ/质量台窗口 | — | — | 可配 | `...recommend.window-seconds`、`...admin-ai.window-seconds` |

- 触发限流语义**不变**：HTTP **429** + 业务码 **6001** + `Retry-After` / `X-RateLimit-Limit` / `X-RateLimit-Remaining=0` / `X-RateLimit-Reset`（复用 `GlobalExceptionHandler#handleRateLimit`）。
- 匿名请求不落限流 key：安全链先返回 401/2001（避免 IP 维度桶）。
- 拦截器在 Controller/Service **之前**判限：被限流请求不触达业务 Service（测试用 mock 调用计数断言）。

### 2.2 测试证据（`M4RateLimitApiTest` 7 tests，全绿）

真实安全链 + 真实 `RateLimitService` + 真实 Redis Lua（`@TestPropertySource` 把阈值压到 1–3 次以便快速触发；生产默认不变）：

| 用例 | 断言 |
| --- | --- |
| `recommendListShouldReturn429AfterConfiguredLimit` | 2 次 200（无 `Retry-After`）→ 第 3 次 429/6001 + 4 个限流头（`X-RateLimit-Limit=2`）；`RecommendService` 恰被调用 2 次；Redis key `rate:recommend:list:<userId>` 存在且 TTL ≤ 60s |
| `recommendListShouldIsolateLimitPerUser` | 用户 A 用满后 429；同窗口用户 B 仍 200（key 按 userId 隔离） |
| `recommendEventsShouldReturn429AfterConfiguredLimit` | 2 次 200 → 第 3 次 429/6001；`RecommendEventService` 恰调用 2 次；key `rate:recommend:events:<userId>` |
| `qualityLowConfidenceShouldReturn429AfterConfiguredReadLimit` | 读 3 次 200 → 第 4 次 429/6001（`X-RateLimit-Limit=3`） |
| `qualityMetricsShouldReturn429AfterConfiguredReadLimit` | 同上（含 `from/to` ISO-8601 参数） |
| `faqListShouldReturn429AfterConfiguredReadLimit` | FAQ 读 3 次 200 → 第 4 次 429/6001 |
| `faqCreateShouldUseStricterAdminWriteLimit` | 写 1 次 201 → 第 2 次 429/6001（`X-RateLimit-Limit=1`）；**证明写阈值（1）严于读阈值（3）** |

`RateLimitServiceTest` 追加 7 tests：新 key/阈值确认（`rate:recommend:list:<id>`、`rate:recommend:events:<id>`、`rate:admin-ai:read:<id>`）、**阈值/窗口可配**（如 30 次/120 秒 ⇒ 补充速率 0.25/s；6 次/30 秒 ⇒ 0.2/s）、配置非正数回退默认。

## 3. T4.4-2 安全响应头（MockMvc 断言）

`SecurityConfig` 增加（不启用 CSP，避免破坏 Vite SPA 前端）：

| 响应头 | 值 |
| --- | --- |
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` |
| `Referrer-Policy` | `no-referrer` |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=(), payment=(), usb=()` |
| `Content-Security-Policy` | **不设置**（刻意；CSP 会破坏现有前端内联样式/脚本，登记 P1 残余风险） |

`M4SecurityHeadersTest`（3 tests，全绿）：① 公开接口 200 响应齐备上述头 + 断言无 CSP；② 业务错误响应（404/3001）仍携带安全头；③ 安全链 401（匿名访问推荐）仍携带安全头且响应体为统一 401/2001。

## 4. T4.4-3 越权矩阵回归（契约 `Implements.md` v1.5.2 §15）

`M4AuthorizationMatrixTest`：参数化 **9 接口 × 5 身份 = 45 用例**，真实安全链（`app.test.security.permit-all=false`）+ Mock `SessionTokenService` 提供 Bearer 会话；Service 层 mock 隔离业务（**不真调 ai-service**）；2xx 断言对应 Service 恰调用 1 次，401/403 断言零调用。

| 接口（M2/M3 新增） | 匿名 | STUDENT | TEACHER | OPERATOR | ADMIN |
| --- | --- | --- | --- | --- | --- |
| `POST /api/v1/ai/chat` | 401/2001 | 200 | 200 | 200 | 200 |
| `GET /api/v1/admin/rag/documents` | 401 | 403/2002 | **200**（教师本人课程范围由 Service 归属校验） | 200 | 200 |
| `POST /api/v1/admin/rag/search`（检索调试） | 401 | 403 | 403/2002 | 200 | 200 |
| `GET /api/v1/admin/ai/faq` | 401 | 403 | 403 | 200 | 200 |
| `POST /api/v1/admin/ai/faq` | 401 | 403 | 403 | 201 | 201 |
| `GET /api/v1/admin/ai/quality/low-confidence` | 401 | 403 | 403 | 200 | 200 |
| `GET /api/v1/admin/ai/quality/metrics` | 401 | 403 | 403 | 200 | 200 |
| `GET /api/v1/recommendations` | 401 | 200 | 200 | 200 | 200 |
| `POST /api/v1/recommendations/events` | 401 | 200 | 200 | 200 | 200 |

> 口径说明：RAG 管理按 §15 分层——文档列表/入库允许 TEACHER（仅本人课程，越权由 Service 返回 2002），**检索调试仅 OPERATOR/ADMIN**（教师 403）；FAQ/质量台仅 OPERATOR/ADMIN（教师/学生 403）。与既有 M2/M3 G5 实现一致。

## 5. T4.4-4 日志脱敏抽查

### 5.1 扫描命令与结果（真实执行）

1. **日志语句敏感词扫描**（`campuslearn-core/src/main/java` 全部 `log.*(...)`，多行语句 800 字符窗口，关键词 question/password/passwd/token/secret/phone/email/idCard/accessKey）→ **5 处命中，均为安全形态**：

| 文件 | 命中 | 判定 |
| --- | --- | --- |
| `ai/config/InternalAiConfig.java:39,41` | 字符串 `app.ai.internal-sign.secret` / `INTERNAL_SIGN_SECRET` | 仅配置项/环境变量**名称**，非值 |
| `ai/service/AiChatServiceImpl.java:172,200` | `questionHash=`、`questionLength=` | 仅问题 **sha256 摘要前 16 位 + 长度**，无明文 |
| `user/bootstrap/DevDataSeeder.java:55` | `DEV_ADMIN_PASSWORD` / `DEV_TEACHER_PASSWORD` | 仅环境变量**名称**（local profile 种子），非值 |

2. **密钥/硬编码扫描**：`git grep -I -n -E "sk-[A-Za-z0-9]{10,}|AKIA[0-9A-Z]{16}"` → **0 命中**；`.env.local` 未被跟踪（`git ls-files .env.local` 为空）；`campuslearn-core/src/main`/`ai-service/src/main` 中 `password/secret/access-key-secret` 仅出现为构造参数变量赋值（无字面量密钥）。

3. **全量构建运行日志（INFO/WARN）明文扫描**：对 622 用例完整运行日志检索 `P@ssw0rd`、`sk-live-secret`、`我的密码`、`敏感的用户提问内容`、`矩阵测试问题`、`限流FAQ问题`、`password=`、`secret=` → **全部 0 命中**；同日志中 chat 日志仅出现 `questionHash=`（示例：`ai chat degraded ... questionHash=060042ad`）。

### 5.2 测试断言（Logback `ListAppender`）

- `AiChatServiceImplTest#logsNeverLeakQuestionTokenPasswordOrSecret`：question 中拼接 `P@ssw0rd-2026`、`token=sk-live-secret-ABC`、`secret=内部签名密钥`，分别走**成功路径（INFO）**与**降级路径（WARN）**，断言日志含 `questionHash=`/`traceId`/`fallbackType`，且不含任何上述明文。
- `InternalAiClientTest#chat_logsNeverLeakQuestionOrCredentialsOnFailure`：出站请求体确实包含 question 明文（`sentBody contains`），但 ai 客户端失败日志只含 method/path/status/traceId/costMs，不含 question/内部签名 secret；既有 `logsNeverLeakSecretSignatureOrBody` 继续覆盖 RAG 检索 query。
- `AiChatServiceImplTest#logsContainTraceIdButNotQuestionPlaintext`（既有）保持绿。

**未发现需修复的日志泄露**（现有 M2/M3 脱敏实现已达标，本轮仅补测试与证据）。

## 6. T4.9 G4-01 测试卫生（唯一键冲突）

### 6.1 根因（沿用 M3 G4 记录）

- `TeacherLearningApiContractTest` 使用真实 MySQL `campuslearn_test`，用户名 = 前缀 + `System.nanoTime()` **末 8 位**，且历史运行**不清理 users**；
- 截至 M3 G4，`tl_*` 残留用户达 **5,112 行**；`nanoTime` 末位跨运行可重复 → 曾撞 `users.uk_users_username`：`DuplicateKeyException: Duplicate entry 'tl_teacher_62370100' for key 'users.uk_users_username'`（`docs/evidence/M3-g4-verification.md` §6.2，542 用例 1 Error）。

### 6.2 修复内容

1. **`TeacherLearningApiContractTest`**：
   - 用户名后缀 `nanoTime` 末 8 位 → **UUID 前 10 位 hex**（`tl_teacher_<uuid10>` ≤ 32 字符），碰撞概率从"残留量相关"降为可忽略（2^40 空间）；
   - 新增 `@BeforeEach/@AfterEach cleanupOwnTestData()`：按 `username LIKE 'tl\_%'` 清理本测试用户及其 `learning_records/learning_signals/learning_chapter_progress/learning_enrollments/user_learning_profiles/orders/idempotency_records`、所属课程/章节；**首次运行即按前缀清除历史残留（M3 G4 记录 5,112 行）**；不触碰其他契约测试数据（`\_` 转义字面下划线）。
2. **同类 `nanoTime` 用户名测试统一 UUID 化**（共 13 个测试文件/夹具）：`LearningApiContractTest`、`AiChatApiContractTest`、`RagContractFixture`、`CourseDetailCacheTest`、`CourseVideoMaskingApiTest`、`ChapterStatsRecalcTest`、`LearningFlowTest`、`LearningWriteAmplificationTest`、`PaymentAutoEnrollTest`、`RecommendApiContractTest`、`RecommendExplainCacheTtlContractTest`、`RecommendEventConcurrencyTest`（`git grep -n "insertUser(.*nanoTime\|nanoTime().substring"` → **0 命中**）。
3. **补充清理**：`LearningApiContractTest`、`AiChatApiContractTest` 增加 `@AfterEach` 按本测试前缀清理 users 及依赖数据（M3 系列测试原本已按前缀清理）。

### 6.3 残留数据实测（`campuslearn_test`，仅计数，不打印凭据）

```sql
SELECT COUNT(*) FROM users WHERE username LIKE 'tl\_%';   -- 修复前（M3 G4 记录 2026-12-04）: 5112
-- 修复后（本任务运行结束即时采样，2026-12-05）:
--   tl_* = 0, ai_* = 0, cs_*/ct_* = 0；tl_* 教师课程 = 0
```

> 注：本任务与其他 M4 Agent 并行在同一工作区/同一 `campuslearn_test` 库执行（任务期间检测到其他 Agent 在 18080/18081 运行 E2E 构建），残留计数采样可能受并行进程瞬时影响；因此以「运行结束后即时采样」为准（#2–#5 均为 0），且用户名 UUID 化后唯一键冲突已与残留量解耦（2^40 空间，不再依赖清理完整性）。

### 6.4 连续全量运行稳定性（`.\mvnw.cmd -pl campuslearn-core test`）

| 轮次 | Tests | Failures | Errors | Skipped | 耗时 | TeacherLearning 用例 | 运行后 `tl_*` 残留（即时采样） |
| --- | --- | --- | --- | --- | --- | --- | --- |
| #1 | 622 | 0 | 0 | 0 | 69s | 31/31 PASS | 见注（并行 Agent 采样窗口） |
| #2 | 622 | 0 | 0 | 0 | 77s | 31/31 PASS | 0 |
| #3 | 622 | 0 | 0 | 0 | 65s | 31/31 PASS | 0 |
| #4 | 622 | 0 | 0 | 0 | 64s | 31/31 PASS | 0 |
| #5 | 622 | 0 | 0 | 0 | 72s | 31/31 PASS | 0 |

- 另单独运行 `-Dtest=TeacherLearningApiContractTest` 31/31 PASS，运行后 `tl_*`=0、`tl_*` 教师课程=0。
- 5 轮全量均 BUILD SUCCESS（#1–#5；#1 为修复后首轮、#5 为最终确认轮）；无 H2、无 `-DskipTests`、无静默 skip（Skipped=0）。
- 关于 #1：为修复后首轮，`@BeforeEach` 首次即按前缀清除历史残留（基线 5,112 行，M3 G4 记录）；该轮结束后的残留采样曾受同库并行 Agent 进程影响，故以 #2–#5 的即时采样为准。

## 7. 验证命令与回显

```powershell
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core test
```

回显（第 5 轮，2026-12-05）：

```text
[INFO] Tests run: 622, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- 测试类数：89 → **92**（+3 新增安全测试类）；测试数 **622**（基线 558，+64）。
- 真实中间件：MySQL 8.0.46（`jdbc:mysql://127.0.0.1:3306/campuslearn_test`，Flyway V1–V12 已应用）+ Redis 3.2.100（database=1）；**无 H2**。
- **ai-service 未改任何代码/测试**（`git status` 无 ai-service 变更），按任务口径**未重跑**，保留 M4 基线 **319 tests**（`M4-baseline-audit.md`）。
- 未安装/未使用 Docker/Redis7/Testcontainers（D-M4-02/03 红门禁由用户书面接受）。

## 8. 残余风险（登记）

| 编号 | 风险 | 级别/处置 |
| --- | --- | --- |
| M4-SEC-R1 | 前端 token 仍存 localStorage（D-FE-03 XSS 风险），httpOnly Cookie 改造为 P1（T4.14） | 已登记，不阻塞 M4 |
| M4-SEC-R2 | **未启用 CSP**（刻意，避免破坏 Vite SPA 前端加载）；完整 CSP/WAF/渗透测试为 P1 | 已登记，安全头最小集已落地 |
| M4-SEC-R3 | OSS Bucket 公共读、视频/文档直链公开（D-M4-04 由 G7 决定） | 非本任务范围；按 M4 G7 接受项处理 |
| M4-SEC-R4 | `/api/v1/admin/rag/**` **读**接口未新增专用限流（本任务限流范围 = 推荐/埋点/质量台/FAQ；RAG 写操作仍受管理端 30 次/分钟；读为 OPERATOR/ADMIN 高信任角色） | 低风险；如需可后续沿用 `AiAdminReadRateLimitInterceptor` 扩展 |
| M4-SEC-R5 | 限流依赖 Redis：Redis 故障时既有 `RedisRateLimiter` 抛异常（登录/管理写等既有语义相同，非本轮引入）；故障演练/T4.7 另行登记 | 与既有语义一致，不阻塞 |
| M4-SEC-R6 | 未配置 HSTS：本地 HTTP 环境无意义（Spring 仅在 secure 请求自动加 HSTS）；生产 HTTPS 由部署层配置 | 环境限制 |

## 9. 结论

- **T4.4 全部验收项完成**：新接口限流（429/6001、阈值/窗口可配、读写分级）+ 安全头（MockMvc 断言）+ 越权矩阵（9 接口 × 5 身份 45 用例）+ 日志脱敏（扫描 0 泄露、ListAppender 断言）。
- **T4.9 G4-01 已修复**：UUID 唯一用户名 + 前后清理，历史 5,112 行残留清零；业务全量 **连续 5 轮 622 tests 全绿（0 failure/0 error/0 skip）**。
- 无 blocking 缺陷；建议**可进入 M4 G4 独立验证**（G4 需在干净环境复跑本任务的 622 用例与扫描命令；Docker/Redis7/Playwright 红门禁继续按用户书面接受处理）。

