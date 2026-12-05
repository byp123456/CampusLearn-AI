# M4 Playwright E2E 关键路径（T4.8 / AC-M4-07）

> 依据：`docs/spec/M4-hardening.md` §5.4 / AC-M4-07、`dsh` 交付约束（只改前端测试配置/E2E，不改后端与业务代码）、`docs/evidence/M3-e2e.md`（真实 HTTP E2E 基线）。
> 方式：`@playwright/test` + **真实业务单体（备用端口 18080）/ ai-service（18081）/ 真实 MySQL/PG/Redis/DashScope**；前端 `npm run build` 产物由 `vite preview` 托管（14173），页面 `/api/v1` 请求经 Playwright 路由转发到业务单体；不 mock 业务接口、不伪造结果。
> 结论：**5/5 关键路径通过**（2026-12-05 20:36，29.9s）。Chromium 浏览器二进制下载 **BLOCKED BY ENV**（网络），改用系统 Microsoft Edge 的 Playwright 官方 channel `msedge` 执行；不虚构 chromium 安装成功。

## 1. 执行摘要

| 项 | 值 |
| --- | --- |
| 执行时间 | 2026-12-05 20:35:52 → 20:36:22 +08:00（Playwright 报告生成时间），用例总耗时 **29.9s** |
| 命令 | `cd frontend; npm run e2e`（webServer 自动 `npm run build` + `vite preview --port 14173`） |
| 结果 | **5 passed / 0 failed / 0 skipped**（1 worker，串行） |
| 浏览器 | **系统 Microsoft Edge 158.0.4370.45**（Playwright channel=`msedge`，headless）；chromium 未安装（见 §3） |
| 前端 | `http://127.0.0.1:14173`（`vite preview`，生产构建 `dist/`；构建含 `vue-tsc --noEmit` 通过） |
| 后端 | 业务单体 `http://127.0.0.1:18080`（local profile）+ ai-service `http://127.0.0.1:18081`；**8080/8081 用户 IntelliJ 实例全程未触碰** |
| 登录态 | globalSetup 通过真实 `POST /api/v1/auth/login` 登录 teacher_dev / admin_dev，写 Playwright storageState（临时目录，不入仓） |
| 产物 | HTML 报告 `%TEMP%\campuslearn-playwright\playwright-report\index.html`；截图 `…\screenshots\*.png`；失败时自动截图/trace |
| 运行时 | Node v20.19.6；npm 10.8.2；`@playwright/test` **1.65.2**（精确版本锁定） |
| 前端单测回归 | `npm test`（Vitest）：**63 files / 491 tests passed**（E2E 新增文件不在 vitest include 范围，未影响既有 491 测试基线） |

## 2. 环境与前置条件

| 项 | 要求/事实 |
| --- | --- |
| Playwright | `frontend/package.json` devDependencies 新增 `@playwright/test: 1.65.2`；lock 更新（`npm install` 成功，3 个包） |
| 浏览器通道 | `E2E_BROWSER_CHANNEL` 可配：默认 `msedge`（系统 Edge）；若本机成功安装 chromium，可设为 `chromium` 切回 Playwright 自带浏览器 |
| 前端服务 | `playwright.config.ts` webServer：`npm run build && npm run preview -- --port 14173 --strictPort`；复用已启动实例（`reuseExistingServer`） |
| 后端服务 | **需预先启动**（8080/8081 被占用，故用 18080/18081）：`java -jar campuslearn-core-*.jar --spring.profiles.active=local --server.port=18080`；`AI_SERVICE_BASE_URL=http://127.0.0.1:18081`；`java -jar ai-service-*.jar --spring.profiles.active=local --server.port=18081` |
| 环境变量 | 先执行 `. .\scripts\mvn-env.ps1` 注入 `DEV_TEACHER_PASSWORD / DEV_ADMIN_PASSWORD`（**值不落盘/不打印**）；E2E 从这里读取，缺失时 globalSetup 显式失败（不会假跳过） |
| 可覆盖项 | `E2E_FRONTEND_PORT/E2E_FRONTEND_URL`（默认 14173）、`E2E_BIZ_BASE_URL`（默认 `http://127.0.0.1:18080`）、`E2E_ARTIFACTS_DIR`（默认系统临时目录）、`E2E_TEACHER_ACCOUNT/E2E_ADMIN_ACCOUNT`（默认 teacher_dev/admin_dev） |
| 登录限流 | 登录接口 5 次/分钟/IP（契约 §1.7）：globalSetup 仅登录 2 次（teacher/admin）+ 登录用例 1 次真实 UI 登录 = 3 次/轮；**连续两轮之间请间隔 > 60s**，否则可能 429/6001 |

## 3. Playwright 浏览器安装事实（BLOCKED BY ENV，不伪造）

| 步骤 | 命令 | 结果 |
| --- | --- | --- |
| 安装依赖 | `cd frontend; npm install -D @playwright/test` | ✅ 成功（added 3 packages，5s） |
| 下载 chromium（第 1 次） | `npx playwright install chromium` | ❌ **卡住**：>18 分钟下载文件 0 字节（`%TEMP%\playwright-download-*\playwright-download-chromium-win64-1255.zip`=0B），终止 |
| 下载 chromium（第 2 次，DEBUG=pw:install） | `npx playwright install chromium` | ❌ 再次长时间无进展（0 字节），终止 |
| 网络诊断 | 对 `https://cdn.playwright.dev/dbazure/download/playwright/builds/chromium/1255/chromium-win64.zip` 探测 | CDN 可解析（307 → `playwright.download.prss.microsoft.com`），但直链下载返回 **HTTP 400 / 0 字节**；Node 下载器无进展 |
| 决定 | 记录 **BLOCKED BY ENV**，不做虚假 chromium 安装声明 | 使用系统 Edge 的官方 Playwright channel `msedge` 执行（下方验证） |
| 替代验证 | `node -e "chromium.launch({channel:'msedge',headless:true})..."` | ✅ 成功，`browser.version()=158.0.4370.45` |

说明：`channel: 'msedge'` 是 Playwright 官方支持的浏览器通道（等价于用系统 Edge 内核），不是 mock/伪造；配置已支持在 chromium 安装成功后用 `E2E_BROWSER_CHANNEL=chromium` 切回。**chromium 专属行为（下载器/版本配对/headless shell）本轮未验证，如实登记为环境阻塞。**

## 4. 新增/修改文件与架构

| 文件 | 作用 |
| --- | --- |
| `frontend/playwright.config.ts` | E2E 配置：testDir=`e2e`、单 worker 串行、timeout 120s、expect 20s、失败截图/trace、HTML 报告、webServer（build+preview 14173）、globalSetup、浏览器通道 env 开关 |
| `frontend/e2e/global-setup.ts` | 真实 API 登录 teacher/admin → 写 storageState（localStorage 会话键 `campuslearn.auth.session`）到系统临时目录；缺密码显式失败 |
| `frontend/e2e/auth-state.ts` | 登录态文件路径常量（放系统临时目录，Token 不入仓） |
| `frontend/e2e/fixtures.ts` | API 转发 fixture：拦截 `**/api/v1/**` → `route.fetch` 到业务 18080（浏览器仍同源，无需改 vite 代理/后端 CORS）；**剥离 Origin/Host/Content-Length/Accept-Encoding**（见 §7 首轮失败修复） |
| `frontend/e2e/auth.spec.ts` | 关键路径 1：登录页真实 UI 登录 → 角色落位 `/admin/courses` + 顶部身份「教师」 |
| `frontend/e2e/courses.spec.ts` | 关键路径 2：课程列表真实数据 → 点击进入详情 → 标题一致 + 简介/章节/学习入口可见 |
| `frontend/e2e/recommend.spec.ts` | 关键路径 3：首页「为你推荐」+ 详情页「相关课程」：区块可见、items>0、推荐理由非空、点击可跳详情 |
| `frontend/e2e/ai-chat.spec.ts` | 关键路径 4：`/ai` 提交问题 → 真实 DashScope 回答（置信度/引用或兜底均判可用，不白屏） |
| `frontend/e2e/admin-ai.spec.ts` | 关键路径 5：管理端 AI 质量台（指标面板 + 低置信列表/空态）+ FAQ 管理（列表/空态、新增按钮） |
| `frontend/package.json` [+lock] | devDependencies 新增 `@playwright/test: 1.65.2`；scripts 新增 `"e2e": "playwright test"` |

设计要点：
1. **不修改 `vite.config.ts`**（其 `/api` 代理固定 8080）与任何后端/前端产品代码：API 转发放在 Playwright 测试进程（Node 侧），浏览器视角仍是同源请求；
2. **不写测试数据**：5 条路径只读 + 1 次真实 AI 调用；不下单、不新增/删除 FAQ、不做学习进度写操作；
3. 独立浏览器上下文 + storageState 复用，登录限流友好；
4. 失败自动截图 + trace（`retain-on-failure`），HTML 报告可回放。

## 5. 关键路径结果（5/5 通过）

| # | 用例 | 结果 | 耗时 | 关键断言 |
| --- | --- | --- | ---: | --- |
| 1 | 登录：teacher_dev 通过登录页登录并按角色落位（`auth.spec.ts`） | ✅ PASS | 991ms | 真实登录接口 200；跳转 `/admin/courses`；顶部显示「演示教师 / 教师」；「登录成功」提示 |
| 2 | 课程列表 → 详情：真实数据渲染（`courses.spec.ts`） | ✅ PASS | 1.8s | 列表标题「找到下一门想学的课」；「共 10 门课程」；卡片可点；详情标题与卡片一致；课程简介/章节/学习入口可见 |
| 3 | 推荐区块：为你推荐 + 相关课程（`recommend.spec.ts`） | ✅ PASS | 1.3s | `data-test=recommend-section` 可见；HOME「为你推荐」items≥1；理由非空；点击进详情；详情「相关课程」items≥1 |
| 4 | AI 答疑：结构化回答（`ai-chat.spec.ts`） | ✅ PASS | 6.5s | 用户气泡回显问题；AI 气泡出现；「置信度」标签存在；回答含「引用来源」（本轮真实命中 2 条引用，模型 qwen-plus，traceId `9ef144b475fe4b77`） |
| 5 | 管理端：AI 质量台 + FAQ 管理（`admin-ai.spec.ts`） | ✅ PASS | 2.1s | 质量台标题/指标面板/低置信列表（26 条，含 traceId 列）可见；FAQ 管理页标题 + 新增按钮 + 表格/空态可见 |

总计：**5 passed (29.9s)**，无失败、无跳过。Playwright 输出（摘要）：

```text
Running 5 tests using 1 worker
  ok 1 [chromium-e2e] › e2e\admin-ai.spec.ts:18:1 › 管理端：AI 质量台与 FAQ 管理可访问并渲染 (2.1s)
  ok 2 [chromium-e2e] › e2e\ai-chat.spec.ts:23:1 › AI 答疑：提交问题返回结构化回答（引用或兜底，均非白屏） (6.5s)
  ok 3 [chromium-e2e] › e2e\auth.spec.ts:10:1 › 登录：teacher_dev 通过登录页登录并按角色落位 (991ms)
  ok 4 [chromium-e2e] › e2e\courses.spec.ts:11:1 › 课程列表 → 详情：真实数据渲染，标题一致且无错误态 (1.8s)
  ok 5 [chromium-e2e] › e2e\recommend.spec.ts:18:1 › 推荐区块：为你推荐（相关课程）渲染 (1.3s)
  5 passed (29.9s)
```

## 6. 截图 / 报告 / trace 路径

| 产物 | 路径（本机） | 说明 |
| --- | --- | --- |
| HTML 报告 | `C:\Users\byp\AppData\Local\Temp\campuslearn-playwright\playwright-report\index.html` | Playwright 报告（通过用例、耗时、stdout/std err） |
| AI 答疑截图 | `C:\Users\byp\AppData\Local\Temp\campuslearn-playwright\screenshots\ai-answer.png` | 真实回答：引用来源 2 条（数据结构与算法·知识库讲义，相似度 66%/54%）、模型 qwen-plus、耗时 5342ms、traceId `9ef144b475fe4b77` |
| 推荐截图 | `…\screenshots\recommend-detail.png` | 详情页「相关课程」区块 |
| 质量台截图 | `…\screenshots\admin-ai-quality.png` | 指标面板 + 低置信列表（26 条，含 traceId 列） |
| FAQ 管理截图 | `…\screenshots\admin-ai-faq.png` | FAQ 管理页 |
| 失败截图/trace | `…\test-results\<case>\test-failed-*.png` / `trace.zip`（配置 `screenshot: only-on-failure`、`trace: retain-on-failure`） | 首轮失败时已实际生成（见 §7）；复跑通过后 Playwright 清理旧产物，仅保留 `.last-run.json`；可 `npx playwright show-trace <trace.zip>` 回放 |

## 7. 首轮失败与修复（如实记录）

首轮全量运行：**3 passed / 2 failed**（`auth.spec.ts` 登录后仍停留 `/login`；`ai-chat.spec.ts` 发送后未出现 loading 气泡、无回答）。

根因（实测确认）：浏览器同源 **POST 也会携带 `Origin: http://127.0.0.1:14173`**；`fixtures.ts` 用 `route.fetch` 转发到业务 18080 时，后端 Spring `CorsFilter` 按 `CORS_ALLOWED_ORIGINS`（默认仅 `localhost:5173/127.0.0.1:5173`）判定跨域并返回 **403 Invalid CORS request**。用 `curl` 对照验证：

```text
POST /api/v1/auth/login 携带 Origin: http://127.0.0.1:14173  → HTTP 403
POST /api/v1/auth/login 不携带 Origin                          → HTTP 401（无 CORS 拦截，进入业务校验）
POST /api/v1/auth/login 携带 Origin: http://127.0.0.1:5173    → HTTP 401（白名单内）
```

修复：`fixtures.ts` 转发前剥离 `Origin/Host/Content-Length/Accept-Encoding`（其余头含 `Authorization` 原样保留），使请求等价于 Node 侧直连；**不改后端 CORS、不改 vite 配置**。修复后复跑 **5/5 通过**。

首轮失败截图/trace 已按配置生成（路径为 `%TEMP%\campuslearn-playwright\test-results\auth-*`、`ai-chat-*`），但复跑通过时 Playwright 清理了旧 `test-results`；失败原因与修复已在本节留证，不伪造当前失败产物。

## 8. 数据残留与风险

| 项 | 情况 |
| --- | --- |
| 登录会话 | globalSetup 2 次 + 登录用例 1 次；服务端会话 TTL 7200s（Redis），storageState 存 `%TEMP%\campuslearn-e2e-auth\`（**Token 不入仓库**），脚本每次运行重建 |
| 推荐埋点 | 页面渲染推荐区块会上报 `recommend_events`（EXPOSURE/CLICK，业务预期行为，只增不删）；不影响业务数据正确性 |
| AI 答疑 | 仅 1 次真实 DashScope 调用；本轮正常命中引用，未新增 `low_confidence_queries`；若未来命中低置信/兜底，会按设计新增一条质量台观测数据 |
| 业务写操作 | **无**：未下单、未支付、未 enroll、未改 FAQ、未改学习进度 |
| 8080/8081 | 全程未触碰（用户 IntelliJ 实例）；E2E 仅用 14173/18080/18081 |
| chromium | BLOCKED BY ENV（§3）；用系统 Edge channel 执行；chromium 专属验证未做 |

## 9. AC-M4-07 判定

- 要求：Playwright 关键路径 **≥5 条自动化通过**（或记录环境阻塞并由 G7 接受）。
- 结果：**5/5 通过**（登录、课程列表→详情、推荐区块、AI 答疑、管理端质量台/FAQ），真实后端 + 真实 AI；截图/报告可复核。
- 环境阻塞：**chromium 浏览器二进制下载 BLOCKED BY ENV**，已登记；执行使用系统 Edge 官方 channel，不影响关键路径验证结论。若 G7 要求 chromium 专属证据，需网络恢复后执行 `npx playwright install chromium` 并 `E2E_BROWSER_CHANNEL=chromium npm run e2e` 复跑。

## 10. 复现命令

```powershell
# 0) 注入 JDK21 + .env.local（密码/密钥不打印）
. .\scripts\mvn-env.ps1

# 1) 启动业务 18080 + ai-service 18081（8080/8081 不触碰，按 PID 管理）
#    可用 M4 压测/演练脚本的启动模式，或手工：
$env:AI_SERVICE_BASE_URL = 'http://127.0.0.1:18081'
Start-Process java -ArgumentList '-jar','ai-service\target\ai-service-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18081' -PassThru
Start-Process java -ArgumentList '-jar','campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar','--spring.profiles.active=local','--server.port=18080' -PassThru

# 2) 运行 E2E（webServer 自动 build + preview 14173；登录态由 globalSetup 生成）
cd frontend
npm run e2e

# 3) 查看报告
start "$env:TEMP\campuslearn-playwright\playwright-report\index.html"

# 可选：chromium 安装成功后切回 Playwright 自带浏览器
# npx playwright install chromium
# $env:E2E_BROWSER_CHANNEL='chromium'; npm run e2e
```

预期：`5 passed`（约 30–60s；AI 答疑真实调用 DashScope，单条最长按 120s 超时保护）。
