# M4 演示脚本（5–10 分钟）— CampusLearn AI 硬化版

> 任务：M4 T4.11「演示脚本 + 答辩提纲」（M4 Spec §3.1 文档/答辩；Plan T4.11；AC-M4-11）。
> 基线：HEAD `8f9e1a8`（`docs: add m4 security evidence`，2026-12-05T20:44:17+08:00），业务 **622** tests /
> ai-service **319** tests / 前端 **63 files · 491 tests** / Playwright Edge **5/5**；契约 v1.5.2；
> 业务 Flyway V1–V12、ai-service Flyway V1–V3。
> 用途：**M4 G7 发布评审 / 答辩现场演示**（8 分钟主脚本 + 2 分钟缓冲）。所有命令不打印密钥/token；
> 不触碰用户 IntelliJ 占用的 8080/8081（使用备用端口方案见 §2.2）。

---

## 1. 演示目标（讲清 4 件事）

1. **能演示的完整业务闭环**：登录 → 课程 → 购买（local 模拟支付，幂等）→ 学习（进度幂等）→ AI 答疑（带引用）。
2. **AI 是增强而非单点依赖**：AI 答疑有「引用强制 / 低置信 FAQ 兜底 / AI 服务不可用降级」三层；
   停掉 ai-service 后主站与推荐仍可用（演示高潮）。
3. **推荐可解释、可运营**：推荐规则召回 + LLM 只做重排解释（不阻塞主响应），管理端质量台/FAQ 形成运营闭环。
4. **可交付、可复现、可持续验证**：4 个交付 zip（M1.8/M2/M3 冻结 + M4 候选）、SHA256/MANIFEST 校验、
   622/319/491/5-5 测试基线、Playwright Edge 关键路径自动化、M4 安全硬化（限流/安全头/越权矩阵/日志脱敏）。

---

## 2. 前置条件

### 2.1 环境与数据

| 项 | 要求 |
| --- | --- |
| JDK / Maven | JDK 21 LTS；Maven Wrapper 3.9.x（**用 `.\mvnw.cmd`，禁止裸调 `mvn`**） |
| Node.js | 20.19+（前端 `npm ci` 后使用） |
| 中间件 | MySQL 8.0（`campuslearn`/`campuslearn_test`）、Redis（交付基线 7.x；本机可 3.2.100，D-04 已接受）、PostgreSQL + pgvector（`campuslearn_ai`/`campuslearn_ai_test`，`CREATE EXTENSION vector`） |
| 外部服务 | 阿里云 DashScope（`DASHSCOPE_API_KEY`，答疑/embedding/推荐解释）、OSS（资料/视频） |
| 环境变量 | `.env.local` 已按 `delivery/README.md` §6 键名自建；**不打印任何值** |
| 知识库 | 已执行 M2 种子（6 篇 Markdown 入库）；否则 AI 引用演示会退化为低置信兜底 |

```powershell
# 每个新 shell 先注入 JDK21 + .env.local 键值（不打印密钥）
. .\scripts\mvn-env.ps1
```

### 2.2 构建与启动（两种端口方案，二选一）

**方案 A：8080/8081 空闲（最简）**

```powershell
# 1) 构建（全测试，禁止 -DskipTests）
.\mvnw.cmd -pl campuslearn-core clean package
cd ai-service; .\mvnw.cmd clean package; cd ..
cd frontend; npm ci; npm run build; cd ..      # 或开发模式 npm run dev（5173，/api 代理 8080）

# 2) 启动 ai-service（8081，建议先启动）
java -jar ai-service\target\ai-service-0.1.0-SNAPSHOT.jar

# 3) 启动业务单体（8080，默认 local profile = 模拟支付 + 开发种子）
java -jar campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar

# 4) 前端开发模式（http://127.0.0.1:5173）
cd frontend; npm run dev
```

**方案 B：8080/8081 被占用（本机演示推荐，不 kill 用户进程）**

```powershell
# 业务 18080 / ai-service 18081；前端用 production 构建 + preview（14173）
$env:AI_SERVICE_BASE_URL = 'http://127.0.0.1:18081'
$env:CORS_ALLOWED_ORIGINS = 'http://127.0.0.1:14173'    # 仅演示进程生效
$env:VITE_API_BASE_URL = 'http://127.0.0.1:18080/api/v1' # 前端构建期注入

Start-Process java -ArgumentList '-jar','ai-service\target\ai-service-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18081' -PassThru
Start-Process java -ArgumentList '-jar','campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18080' -PassThru
cd frontend; npm run build; npm run preview -- --port 14173 --strictPort
```

> 端口占用兜底说明：M2/M3/M4 的脚本化 E2E/压测/演练全部使用 18080/18081；M4 的 Playwright E2E 使用
> `npm run e2e`（自动 build + preview 14173，fixtures 透传 18080），**不要对 8080/8081 上的他人进程做 Stop-Process**。

### 2.3 演示账号（密码一律来自 `.env.local` 或现场注册，文档不写值）

| 账号 | 角色 | 用途 | 来源 |
| --- | --- | --- | --- |
| 现场注册学生（推荐） | STUDENT | 主流程：购买 → 学习 → AI 答疑（带 courseId） | 前端 `/register`；用户名 4–32 位字母/数字/下划线，密码 ≥8 且含大小写字母+数字 |
| `teacher_dev` | TEACHER | 登录/角色落位、教师视角（课程/学习管理） | `DevDataSeeder`（仅 local，密码 `DEV_TEACHER_PASSWORD`） |
| `admin_dev` | ADMIN | 管理端：质量台 `/admin/ai/quality`、FAQ `/admin/ai/faq` | `DevDataSeeder`（仅 local，密码 `DEV_ADMIN_PASSWORD`） |

### 2.4 演示前自检清单（2 分钟，任一失败换预案）

```powershell
$biz = 'http://127.0.0.1:8080'   # 方案 B 改为 18080
$ai  = 'http://127.0.0.1:8081'   # 方案 B 改为 18081
Invoke-RestMethod "$ai/actuator/health"                       # status=UP；dashscope.configured=true
Invoke-RestMethod "$biz/actuator/health/liveness"
Invoke-RestMethod "$biz/actuator/health/readiness"
Invoke-RestMethod "$biz/api/v1/courses?page=1&size=5"         # 课程列表 6 门种子数据
# 推荐接口需登录：可先按 §5 登录拿 token 后再验证（此处不打印 token）
```

- [ ] ai-service `/actuator/health` UP，`dashscope.configured=true`（否则 AI 演示直接走 AI_BUSY 降级，改为 §4.9 剧本）
- [ ] 业务健康 UP；课程列表返回 6 门 local 种子课程
- [ ] 知识库已 seed（6 篇）；FAQ 至少可新增（管理端有写权限）
- [ ] 演示学生账号已购买/开通目标课程（否则先走 §4.3 购买流程）
- [ ] 浏览器已登录目标账号；DevTools 保留 Network 面板（展示 200/401/429、fallback 字段）
- [ ] 录屏/截图目录就绪：`docs/demo/screenshots/`（占位清单见 §6）

---

## 3. 时间盒与分镜（主脚本 8 分钟）

| 时间 | 分镜 | 画面/操作 | 讲解要点 | 截图 |
| --- | --- | --- | --- | --- |
| 0:00–0:30 | ① 开场：交付与基线 | 终端展示 `delivery/` 4 个 zip + `git rev-parse HEAD` + 测试基线表 | 4 包 = M1.8/M2/M3（冻结 ebbafa8）+ M4（8f9e1a8 候选）；622/319/491/Edge 5-5 | `01-delivery-zips.png` |
| 0:30–1:10 | ② 登录与角色 | `/login` 登录 `teacher_dev`（或学生）→ 角色落位；DevTools 看响应头安全头 | 角色路由守卫只是体验层，权限以服务端 401/403 为准 | `02-login.png` |
| 1:10–2:20 | ③ 课程 → 购买 → 学习 | `/courses` → 课程详情 → 下单 → 订单详情「模拟支付」→「我的学习」出现课程 | 订单幂等键 + 唯一索引 + 模拟回调 HMAC；支付成功自动开通学习 | `03-purchase.png`、`04-learning.png` |
| 2:20–2:50 | ④ 学习进度幂等 | 学习详情拖动进度 → 刷新；Network 重复提交同一章节进度 | 百分比只增不减、状态单向前进、重复/乱序上报不报错 | `05-progress-idempotent.png` |
| 2:50–3:50 | ⑤ AI 答疑：引用 | `/ai` 提问「RAG 与微调相比有什么优缺点？什么场景更适合用 RAG？」 | citations（文档/ chunk/相似度/摘要）、confidence、model、latencyMs、traceId；引用强制=合格回答 | `06-ai-citations.png` |
| 3:50–4:30 | ⑥ AI 答疑：低置信兜底 | 先 `/admin/ai/faq` 新增 1 条 FAQ，再提与课程无关的问题 | fallback=true、fallbackType=FAQ/NONE、faqs[]；低置信不硬编模型回答 | `07-ai-faq-fallback.png` |
| 4:30–5:20 | ⑦ 推荐：规则召回 + LLM 解释 | `/courses` 顶部「为你推荐」、课程详情相关课程；刷新观察 explainAvailable 变化 | 主响应不等 LLM（首次 explainAvailable=false，后台约 2s 写 Redis TTL 300s，二次有解释）；理由 reasonType | `08-recommend.png` |
| 5:20–6:00 | ⑧ 管理端质量台 + FAQ | `admin_dev` 登录 → `/admin/ai/quality`（低置信列表/指标）→ `/admin/ai/faq` 增改删 | 运营闭环：低置信 query → 人工整理 FAQ；管理写 30 次/分钟限流 | `09-admin-ai-quality.png`、`10-admin-ai-faq.png` |
| 6:00–7:20 | ⑨ 甩掉 AI：降级与恢复（高潮） | 按 PID 停 18081/8081 的 **ai-service**（不碰 8080）→ 再提问 → 推荐/核心读仍 200 → 重启 ai-service 恢复 | 业务降级 200 + fallback=true + AI_BUSY + citations=0 + hotCourses；主站不依赖 AI | `11-ai-outage-degraded.png`、`12-ai-recovered.png` |
| 7:20–8:00 | ⑩ 收尾：门禁与交付 | 展示测试数字、安全门禁（限流/越权矩阵/安全头/日志脱敏）、已知限制与 G7 待签项 | 可复现：一条命令校验 4 包 SHA256/MANIFEST；限制如实登记 | `13-baseline-gates.png` |

---

## 4. 分镜详解

### 4.1 ① 开场：交付与基线（30s）

```powershell
git rev-parse HEAD                                   # 期望 8f9e1a8…
Get-ChildItem delivery\*.zip | ForEach-Object { "$($_.Name) $($_.Length)" }
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -VerifyOnly -Milestones M1.8,M2,M3,M4 -Date 20261205
```

讲解：M1.8/M2/M3 三个包已冻结发布（快照 `ebbafa8`，SHA256 已写入发布证据，脚本禁止重打包）；
M4 包基于 HEAD `8f9e1a8` 全量工作树 + 交付物白名单生成（G7 前候选包）。
`-VerifyOnly` 对 4 包只读校验禁止项/MANIFEST/密钥，冻结包逐项比对发布 SHA256。

### 4.2 ② 登录与角色（40s）

1. 浏览器打开 `http://127.0.0.1:5173`（方案 B：`http://127.0.0.1:14173`）→ `/login`。
2. 用 `teacher_dev` 或现场注册学生登录；观察右上角角色落位、`/admin` 入口对 STUDENT 不可见。
3. DevTools Network 选中登录响应：可见统一响应 `{code,message,data,traceId}`；
   响应头含 `X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`（M4 安全头）。
4. 可选：连续错密码触发登录限流（5 次/分钟）→ `429/6001` + `Retry-After`（**不要多试，避免锁演示账号**）。

### 4.3 ③ 课程 → 购买 → 学习（70s）

**UI 路径**：`/courses` → 点「AI 应用开发：RAG 与向量检索」（courseId=5）→ 确认下单 → `/orders` → 订单详情
→「模拟支付」（local profile 按钮）→ 状态变 PAID → `/learning` 出现该课程。

**讲解要点**：
- 下单必须带 `Idempotency-Key`；同 Key 同体返回首次结果（重放），异体 4003，并发冲突 4003（DB 权威 + Redis 预判）；
- 模拟支付复用真实支付回调链路（HMAC-SHA256 验签 + `paymentNo` 幂等 + 金额校验），仅 local profile 注册；
- 支付成功自动开通学习（可重复回调幂等，不重复开通）。

**API 备用命令**（UI 异常时；PowerShell，变量不打印）：

```powershell
$base = 'http://127.0.0.1:8080/api/v1'      # 方案 B：18080
$body = @{ account = 'teacher_dev'; password = $env:DEV_TEACHER_PASSWORD } | ConvertTo-Json
$token = (Invoke-RestMethod -Method Post -Uri "$base/auth/login" -ContentType 'application/json' -Body $body).data.token
$H = @{ Authorization = "Bearer $token"; 'Idempotency-Key' = [guid]::NewGuid().ToString() }
$order = Invoke-RestMethod -Method Post -Uri "$base/orders" -Headers $H -ContentType 'application/json' -Body (@{ courseId = 5 } | ConvertTo-Json)
Invoke-RestMethod -Method Post -Uri "$base/orders/$($order.data.orderId)/mock-pay" -Headers @{ Authorization = "Bearer $token" }
Invoke-RestMethod "$base/learning/courses" -Headers @{ Authorization = "Bearer $token" }
```

> 注意：教师账号用自己的课程做学习演示时，若业务侧限制「不可购买本人课程」，改用现场注册学生账号（推荐主路径）。

### 4.4 ④ 学习进度幂等（30s）

**UI**：`/learning/5` 打开章节 → 播放/拖动进度条（30s 心跳节流）→ 刷新页面进度不回退。

**讲解要点**（对应 AGENTS §5.6）：
- `user_id + chapter_id` 唯一索引 + 服务端单调合并：百分比只增不减、状态单向前进、播放位置后写覆盖；
- 重复/乱序上报不报错，返回合并后的最新状态；完成状态只能服务端推导、完成不可回退；
- 写放大控制：默认 ≥30s 或进度/状态变化才落库；限流 120 次/分钟；
- 学习信号在同一事务内写 `learning_signals`（本地 outbox），提交后异步聚合画像；**学习链路不同步调用 AI/推荐**。

### 4.5 ⑤ AI 答疑：引用（60s）

**UI**：登录学生 → `/ai` → 「RAG 与微调相比有什么优缺点？什么场景更适合用 RAG？」（指定课程 courseId=5）。

**预期画面**（正常路径）：
- `fallback=false`、`fallbackType=NONE`、`citations[]` 至少 1 条（`documentId/chunkId/courseId/title/similarity/snippet`）；
- `confidence`（top1 相似度口径）、`model`（如 `qwen-plus`）、`latencyMs`、外层 `traceId`；
- 回答正文引用知识库讲义内容，不裸调模型。

**讲解要点**：检索（pgvector top-k=5，相似度阈值 0.5）→ 组装 prompt（带标题/片段）→ 模型生成 → 引用返回；
相似度不足不得强行生成，转 FAQ/「未找到可靠内容」兜底；低置信 query 短时缓存（Redis）防打爆。

### 4.6 ⑥ AI 答疑：低置信 / FAQ 兜底（40s）

1. `admin_dev` 打开 `/admin/ai/faq` → 新增 FAQ：
   - question：`期末考试如何安排？`
   - answer：`期末考试安排以课程公告为准，可在课程详情页查看；如需调整请联系任课教师。`
   - courseId：留空（全局）或填 5。
2. 切回学生 `/ai`，提问与知识库无关的问题：`期末考试如何安排？`（或 `今天天气怎么样？`）。
3. 预期：`fallback=true`，`fallbackType=FAQ`（或 `NONE` 未找到），`faqs[]` 非空（展示新 FAQ），`citations=[]`。

**讲解要点**：低置信兜底是「可执行路径」而非空方法——已由 `AiChatServiceImplTest` / 契约测试覆盖；
FAQ 由 ai-service `faq_entries` 表提供（course_id 为空=全局）。

### 4.7 ⑦ 推荐：规则召回 + LLM 解释（50s）

**UI**：`/courses` 顶部「为你推荐」（scene=HOME）→ 鼠标点击一门课（埋点 CLICK）→ 课程详情「相关课程」（scene=COURSE_DETAIL）。

**预期画面**：5 条 items，含 `reason`（如「与你关注的标签「Java」匹配」）与 `reasonType`（RULE_TAG/RULE_HOT/SIMILAR_COURSE）；
`explainAvailable` 首次可能为 false（后台异步生成解释并写 Redis TTL 300s），刷新后变 true，`explainText` 出现。

**讲解要点**：LLM 只做 Top-5 重排 + 理由生成，不进入召回主链路、不阻塞主响应（异步预算 3000ms）；
LLM 失败/熔断时 items 仍非空、`explainAvailable=false`；推荐限流 120 次/分钟（列表与埋点独立桶）。

### 4.8 ⑧ 管理端质量台 + FAQ（40s）

`admin_dev` 登录：
- `/admin/ai/quality`：低置信 query 列表（按时间/课程/fallbackType 筛选）+ 降级/熔断指标（含口径 note）；
- `/admin/ai/faq`：列表 → 新增（已演示）→ 编辑 → 删除（写操作沿用管理写限流 30 次/分钟）。

**讲解要点**：运营闭环 = 质量台发现低置信 query → 人工整理 FAQ → 答疑兜底直接命中；
质量指标为近似口径（自启动累计/直方图近似，无 MQ），JSON 指标与页面一致。

### 4.9 ⑨ 甩掉 AI：降级与恢复（演示高潮，80s）

**停掉演示用 ai-service（务必按端口 PID 精确停，禁止按进程名 kill）**：

```powershell
# 方案 B：18081；方案 A：8081。只停监听该端口的 java 进程
$aiPid = (Get-NetTCPConnection -LocalPort 18081 -State Listen -ErrorAction Stop | Select-Object -First 1).OwningProcess
"停止演示 ai-service PID=$aiPid"
Stop-Process -Id $aiPid
# 确认端口已关闭（预期无监听）
Get-NetTCPConnection -LocalPort 18081 -State Listen -ErrorAction SilentlyContinue
```

**观察（浏览器 / API）**：
1. 学生 `/ai` 再提问（如「Redis 分布式锁怎么实现？」）→ **仍 HTTP 200**，但 `fallback=true`、`fallbackType=AI_BUSY`、
   `citations=[]`、`answer` 为兜底文案、附带 `hotCourses[]`（热门课程入口）、`circuitState`（如 OPEN）；
2. `/courses` 顶部推荐仍 200（items 非空、`explainAvailable=false`），课程/订单/学习接口全部正常；
3. 讲解：业务→ai-service 熔断（failureRate 50%/窗口 20/open 30s，慢调用阈值 15s）+ 降级热门课程，
   **主站不依赖 AI**；日志仅记录 traceId/fallbackType/latencyMs/问题哈希，不打印问题明文。

**重启恢复**：

```powershell
Start-Process java -ArgumentList '-jar','ai-service\target\ai-service-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18081' -PassThru
# 等待 /actuator/health=UP（约 10s）后再次提问 → fallback=false、citations 恢复
```

> 真实证据：M4 演练脚本 `scripts/drill-ai-outage.ps1` 实测停机 3/3 样本 `200 + AI_BUSY + citations=0`、
> 重启约 9s 恢复（`docs/evidence/M4-drills.md`、`docs/evidence/M4-g4-verification.md` §7.2）。

### 4.10 ⑩ 收尾：门禁与交付（40s）

- 测试基线：业务 **622**（连续 5 轮 0/0/0，92 测试类）/ ai-service **319**（54 类）/ 前端 **491**（63 文件）/ Playwright Edge **5/5**；
- 安全门禁：限流（推荐 120/min、质量台读 120/min、问答 20/min、管理写 30/min、登录 5/min）、
  越权矩阵 9 接口 × 5 身份 = 45 用例、4 个安全头、日志脱敏 ListAppender 断言、密钥扫描 0；
- 交付：4 个 zip + SHA256/MANIFEST（见 `delivery/README.md` §2 与 `docs/evidence/release-delivery.md`）；
- 已知限制与 G7 待签项：`delivery/README.md` §8（Redis/DB/DashScope 未实测、Testcontainers 红门禁、
  Redis 3.2 偏离、Edge 替代 chromium、OSS 公共读、CSP/token P1、AI 非流式延迟等）。

---

## 5. 备用 API 命令（UI 不可用时的等价演示）

```powershell
$base = 'http://127.0.0.1:8080/api/v1'      # 方案 B：18080
$body = @{ account = 'teacher_dev'; password = $env:DEV_TEACHER_PASSWORD } | ConvertTo-Json
$token = (Invoke-RestMethod -Method Post -Uri "$base/auth/login" -ContentType 'application/json' -Body $body).data.token
$H = @{ Authorization = "Bearer $token" }

# AI 答疑（引用）
$chatBody = @{ question = 'RAG 与微调相比有什么优缺点？什么场景更适合用 RAG？'; courseId = 5 } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$base/ai/chat" -Headers $H -ContentType 'application/json' -Body $chatBody

# 推荐（HOME / 课程详情）
Invoke-RestMethod "$base/recommendations?scene=HOME&limit=5" -Headers $H
Invoke-RestMethod "$base/recommendations?scene=COURSE_DETAIL&courseId=5&limit=5" -Headers $H

# 管理端质量台 / FAQ（admin_dev token；OPERATOR/ADMIN）
$adminBody = @{ account = 'admin_dev'; password = $env:DEV_ADMIN_PASSWORD } | ConvertTo-Json
$adminToken = (Invoke-RestMethod -Method Post -Uri "$base/auth/login" -ContentType 'application/json' -Body $adminBody).data.token
$AH = @{ Authorization = "Bearer $adminToken" }
Invoke-RestMethod "$base/admin/ai/quality/metrics" -Headers $AH
Invoke-RestMethod "$base/admin/ai/quality/low-confidence?page=1&pageSize=10" -Headers $AH
Invoke-RestMethod -Method Post -Uri "$base/admin/ai/faq" -Headers $AH -ContentType 'application/json' `
  -Body (@{ question = '期末考试如何安排？'; answer = '期末考试安排以课程公告为准，可在课程详情页查看。' } | ConvertTo-Json)

# 学习进度（幂等：重复提交同一章节，百分比不回退）
Invoke-RestMethod -Method Put -Uri "$base/learning/courses/5/chapters/1/progress" -Headers $H -ContentType 'application/json' `
  -Body (@{ progressPercent = 60; positionSec = 120; durationSec = 60 } | ConvertTo-Json)
```

---

## 6. 截图占位清单

存放目录：`docs/demo/screenshots/`（**当前为占位，待演示环境补拍**；文件名与分镜编号对应）。
截图要求：1440×900、隐藏 token/密码/密钥、保留 URL 与关键字段（citations/fallback/traceId）。

| # | 文件（占位） | 画面 | 关联证据 |
| --- | --- | --- | --- |
| 01 | `01-delivery-zips.png` | `delivery/` 4 个 zip + `-VerifyOnly` 校验输出 + `git rev-parse HEAD` | `docs/evidence/release-delivery.md` |
| 02 | `02-login.png` | 登录页 + 登录成功角色落位 + 安全响应头 | `docs/evidence/self-M4-security.md` |
| 03 | `03-purchase.png` | 课程详情下单 + 订单详情「模拟支付」成功 | `docs/evidence/M1-e2e.md` |
| 04 | `04-learning.png` | 我的学习 / 学习详情章节与进度 | `docs/evidence/M1.7-*` |
| 05 | `05-progress-idempotent.png` | 同一章节重复上报（Network）与刷新后进度不回退 | AGENTS §5.6、契约 §19 |
| 06 | `06-ai-citations.png` | AI 答疑回答 + citations（相似度/片段）+ traceId | `docs/evidence/M4-e2e.md`（ai-answer.png） |
| 07 | `07-ai-faq-fallback.png` | 低置信/FAQ 兜底 + faqs[] | `docs/evidence/M2-eval-report.md` |
| 08 | `08-recommend.png` | HOME 推荐 + 理由 + 详情相关课程 | `docs/evidence/M3-g7-checklist.md` |
| 09 | `09-admin-ai-quality.png` | 质量台低置信列表 + 指标 | `docs/evidence/M3-*` |
| 10 | `10-admin-ai-faq.png` | FAQ 列表/新增 | `docs/evidence/M3-*` |
| 11 | `11-ai-outage-degraded.png` | 停 ai-service 后答疑 `200+AI_BUSY`、主站仍可用 | `docs/evidence/M4-drills.md` |
| 12 | `12-ai-recovered.png` | 重启 ai-service 后答疑恢复引用 | `docs/evidence/M4-drills.md` |
| 13 | `13-baseline-gates.png` | 622/319/491/Edge 5-5 基线 + 安全门禁摘要 | `docs/evidence/M4-g4-verification.md` |

> 可选自动补拍：`cd frontend; npm run e2e`（Playwright，Edge channel，5/5，约 23s），产物在
> `%TEMP%\campuslearn-playwright\playwright-report\` 与 `screenshots\`，可挑选入 `docs/demo/screenshots/`。

---

## 7. 故障预案（演示现场）

| 现象 | 处置 |
| --- | --- |
| DashScope 超时/额度不足 | 正常走 FAQ/AI_BUSY 兜底：把 §4.5 改为「降级演示」，讲清 200+fallback 语义；不要现场重试打爆 |
| ai-service 启动失败（PG/Redis 未起） | 先按 §2.4 检查中间件；`/actuator/health` 未 UP 时跳过 §4.5–4.8，只演示业务闭环 + §4.9 降级 |
| 8080/8081 被占用 | 切方案 B（18080/18081 + 14173）；**禁止 kill 用户进程** |
| 前端 dev 代理不生效（方案 A） | 检查 `frontend/vite.config.ts` 代理 8080；或改用方案 B 的 build+preview |
| 演示账号已购买/无进度变化 | 换一门未购课程或新注册学生；或重置为「已购」状态并直接演示学习/AI |
| 限流 429（频繁演示） | 等待窗口（60s）或换账号；讲解 429/6001 + 4 个限流响应头 |
| 数据被并行任务污染 | 演示前重新跑 `scripts/seed-kb.ps1`（幂等）与确认课程列表 6 门；必要时用新注册账号隔离 |

---

## 8. 演示后清理

```powershell
# 按 PID 停止本次演示启动的业务/ai-service（不要按进程名 kill 用户 IntelliJ）
Get-NetTCPConnection -LocalPort 18080,18081 -State Listen -ErrorAction SilentlyContinue |
  Select-Object -ExpandProperty OwningProcess -Unique | ForEach-Object { Stop-Process -Id $_ }
# 前端 preview 进程同理按其端口 PID 停止
Get-NetTCPConnection -LocalPort 14173 -State Listen -ErrorAction SilentlyContinue |
  Select-Object -ExpandProperty OwningProcess -Unique | ForEach-Object { Stop-Process -Id $_ }
# 确认 8080/8081 未被触碰（用户 IntelliJ 实例仍在）
Get-NetTCPConnection -LocalPort 8080,8081 -State Listen -ErrorAction SilentlyContinue
```

- 不删除演示数据（local 库允许残留；测试数据由测试自清理）；
- 不修改 `.env.local`、不提交任何文件；截图入 `docs/demo/screenshots/` 后再随文档提交。

---

## 9. 安全与红线

- **不打印**任何密钥/密码/token（命令用 `$env:*` 与变量；截图打码 localStorage token）；
- 不执行 `git add/commit`；不改源码/契约/M4 Spec/用户文件；
- 不触碰 8080/8081 上用户 IntelliJ 进程；停服务必须按端口 PID 精确停止；
- 生产 profile 不加载模拟支付/开发种子；OSS 公共读与 token localStorage 属已登记 P1/G7 接受项。
