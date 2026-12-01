# M1.5 前端第一段（F1–F5）自验证据

- 日期：2026-11-30
- 执行：前端编码 Agent（DSH 子 Agent）
- 范围：F1 工程脚手架、F2 请求/鉴权/路由底座、F3 登录/注册、F4 课程列表、F5 课程详情骨架 + Vitest 单测
- 状态：**F1–F5 完成；F6 及以后未实现**。后端 M1 并行开发中，`frontend/` 尚无真实 API 可联调，页面按「真实接口路径 + loading/空态/错误态」渲染，不伪造成功数据。
- 写入范围：仅 `frontend/**` 与本文件；未修改后端、根 `pom.xml`、其它 `docs/` 文件；未执行 `git commit`。

---

## 1. 环境与依赖

| 项 | 值 |
| --- | --- |
| Node | v20.19.6 |
| npm | 10.8.2 |
| registry | `https://registry.npmmirror.com` |
| npm cache | `C:\Users\byp\Desktop\CAMPUS~1\.npm-cache`（命令前注入 `npm_config_cache`） |
| 端口 | 5173（开发代理 `/api` → `http://127.0.0.1:8080`；后端未启动） |

### 1.1 精确版本（`frontend/package.json`，无 `^`/`~`）

| 依赖 | 版本 | 用途 |
| --- | --- | --- |
| vue | 3.5.13 | UI 框架（Composition API + `<script setup lang="ts">`） |
| vue-router | 4.5.0 | 路由（契约要求 Vue Router 4） |
| pinia | 2.3.0 | `auth` 全局状态 |
| element-plus | 2.9.5 | 唯一 UI 库，按需引入 |
| @element-plus/icons-vue | 2.3.1 | 按需图标 |
| axios | 1.7.9 | HTTP + 拦截器 |
| vite | 8.4.0 | 构建（Rolldown/Oxc，见 §7） |
| @vitejs/plugin-vue | 6.0.11 | SFC 编译 |
| unplugin-vue-components | 32.1.0 | Element Plus 按需注册 + 样式 |
| typescript | 5.9.3 | 类型 |
| vue-tsc | 3.3.14 | SFC 类型检查（`npm run type-check`） |
| vitest | 4.1.12 | 单测 |
| @vue/test-utils | 2.4.6 | 组件测试 |
| jsdom | 26.0.0 | 单测 DOM 环境 |
| @types/node | 22.13.1 | Vite 配置类型 |

`package-lock.json` 已生成（137,455 bytes），`npm ci` 可重复安装 258 个包。

### 1.2 版本选择说明

- 规格只锁定「Vue 3 + Vite + Element Plus + Pinia + Vue Router 4 + Axios + Vitest + vue-tsc」，未锁定 Vite/Vitest 主版本；本机 Node 20.19.6 满足 Vite 8 的 `^20.19.0 || >=22.12.0`。
- **选用 Vite 8.4.0 而非 Vite 6/7**：Vite 8 使用 Rolldown/Oxc 原生绑定（依赖树中不再有 `esbuild` 子进程）；本机 DSH 沙箱禁止带管道的子进程通信（`spawn EPERM`），Vite 6/7 + Vitest 3 的 esbuild 服务无法启动。实测 Vite 6.1.0 + Vitest 3.0.5 在此环境不可用，升级后 F1–F5 全部命令通过（Vite 8 仍是 Vite，构建行为与 `vite build` 一致）。
- `@vue/test-utils` 固定 2.4.6：2.6.0 引入 `js-beautify@2 → nopt@10`，其 engines 要求 Node 22+（本机 20.19.6 会出现 EBADENGINE 警告）；2.4.6 无该问题。

---

## 2. 验证命令与回显

所有命令在 `C:\Users\byp\Desktop\CampusLearn AI\frontend` 下执行，并已注入 `npm_config_cache`。

### 2.1 `npm ci`

```text
npm warn deprecated whatwg-encoding@3.1.1: Use @exodus/bytes instead ...
added 258 packages in 16s
EXITCODE=0
```

> 唯一警告来自 jsdom 的传递依赖 `whatwg-encoding`（弃用提示，非错误）。安装脚本由项目级 `.npmrc` 关闭（§7.1）。

### 2.2 `npm run type-check`

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

EXITCODE=0
```

### 2.3 `npm run test`

```text
 RUN  v4.1.12 C:/Users/byp/Desktop/CampusLearn AI/frontend

 ✓ src/views/auth/authRules.spec.ts (10 tests)
 ✓ src/api/response.spec.ts (19 tests)
 ✓ src/utils/idempotency.spec.ts (4 tests)
 ✓ src/utils/token.spec.ts (7 tests)
 ✓ src/utils/money.spec.ts (7 tests)
 ✓ src/layouts/menu.spec.ts (4 tests)
 ✓ src/router/guard.spec.ts (9 tests)
 ✓ src/views/course/courseQuery.spec.ts (13 tests)
 ✓ src/stores/auth.spec.ts (8 tests)
 ✓ src/api/http.spec.ts (9 tests)
 ✓ src/views/course/components/CourseCard.spec.ts (2 tests)

 Test Files  11 passed (11)
      Tests  92 passed (92)
EXITCODE=0
```

### 2.4 `npm run build`（含 `vue-tsc --noEmit` 前置）

```text
> campuslearn-frontend@0.1.0 build
> vue-tsc --noEmit && vite build

vite v8.4.0 building client environment for production...
✓ 1558 modules transformed.
dist/index.html                            0.67 kB │ gzip:   0.46 kB
dist/assets/index-Dp5yKEp0.css            56.69 kB │ gzip:   9.48 kB
dist/assets/index-DuXE8VVN.js            306.43 kB │ gzip: 111.91 kB
...（懒加载路由 chunk 见 §3）
✓ built in 906ms
EXITCODE=0
```

### 2.5 开发服务器冒烟（非浏览器）

```text
VITE v8.4.0 ready in 533 ms
➜ Local: http://127.0.0.1:5173/

GET /                        -> 200
GET /src/main.ts             -> 200（2,655 bytes，已编译）
GET /src/views/course/CourseList.vue -> 200（43,832 bytes，已编译，含 unplugin 组件解析）
```

冒烟后已关闭 dev server，端口 5173 无残留进程。

---

## 3. 构建产物（gzip 前，交付要求）

| 指标 | 数值 |
| --- | --- |
| `dist/` 文件数 | 26 |
| `dist/` 原始总大小 | **550,048 bytes / 537.16 KB** |
| `dist/` 全量 gzip 后 | **184,052 bytes / 179.74 KB**（远低于 1.5 MB 门禁） |
| 主 JS `index-DuXE8VVN.js` | 306,438 bytes（gzip 111.91 KB） |
| 主 CSS `index-Dp5yKEp0.css` | 56,698 bytes（gzip 9.48 KB） |
| 首屏之外 | 登录/注册/列表/详情/403/404 均为路由懒加载 chunk；Element Plus 按需引入 |

体积控制手段：`unplugin-vue-components` + `ElementPlusResolver({ importStyle: 'css' })`（仅引入用到的组件与样式）；路由懒加载；未引入第二套 UI/状态库。

---

## 4. 单测清单（11 个文件 / 92 用例，0 skip）

| 文件 | 用例 | 覆盖点 |
| --- | --- | --- |
| `src/utils/money.spec.ts` | 7 | 分→元（两位小数、千分位、负数、NaN/Infinity）、元→分（拒绝负数/三位小数/科学计数法，数字输入无浮点误差）、往返一致 |
| `src/api/response.spec.ts` | 19 | `unwrap` 成功/失败、HTTP 200 + 非 0 code、缺失响应体、`errors[]` 提取与过滤、traceId 响应体优先/响应头兜底、错误码文案 1001/2001/2002/2003/3001/4001/4002/4003/5001/6001 |
| `src/api/http.spec.ts` | 9 | 请求拦截器 `Authorization: Bearer`、未登录不附加；401 清 token + 跳转回调（登录接口 401 除外）；429 + `Retry-After`；非契约错误体按 HTTP 状态兜底；网络异常 `NETWORK_ERROR`；`Retry-After` 秒数/HTTP-date 解析；查询参数收敛 |
| `src/utils/token.spec.ts` | 7 | localStorage 会话存取、过期清理、非法 JSON/缺 token 清理、非法 user 结构降级、`expiresIn` → `expiresAt` |
| `src/stores/auth.spec.ts` | 8 | 登录成功持久化、登录失败不落盘、启动恢复、登出失败仍清本地、未登录不调退出接口、`syncSession` 过期清理、`refreshProfile` 回填角色、`hasAnyRole` |
| `src/router/guard.spec.ts` | 9 | 游客公开页、未登录跳登录带 redirect、学生→管理端 403、教师/运营/管理员放行、guestOnly 按角色落位（学生 `/courses`、管理员 `/admin`） |
| `src/views/auth/authRules.spec.ts` | 10 | username 4–32/字符集、password 8–64+大小写+数字、email、nickname/major、interestTags 数量/长度/归一、确认密码规则、Element Plus 规则对象 |
| `src/views/course/courseQuery.spec.ts` | 13 | URL query 解析/默认值/非法枚举回退/pageSize 上限 100、URL 构造省略默认值、往返一致、元→分 API 参数、价格区间校验、筛选激活判断 |
| `src/views/course/components/CourseCard.spec.ts` | 2 | 卡片渲染标题/教师/价格/难度/人数/状态；缺失字段占位且无 NaN |
| `src/layouts/menu.spec.ts` | 4 | 侧边菜单按角色显隐（GUEST/STUDENT/TEACHER/OPERATOR/ADMIN） |
| `src/utils/idempotency.spec.ts` | 4 | UUID v4 格式、重试复用同一 Key、成功后 reset、Key 不重复 |

---

## 5. 文件清单（交付）

```text
frontend/
├── .env.development            # VITE_API_BASE_URL=/api/v1, VITE_APP_ENV=local
├── .env.production             # VITE_API_BASE_URL=/api/v1, VITE_APP_ENV=production
├── .gitignore
├── .npmrc                      # ignore-scripts（沙箱适配，见 §7.1）
├── index.html
├── package.json / package-lock.json
├── tsconfig.json
├── vite.config.ts              # /api 代理 8080、按需引入、Vitest 配置
├── components.d.ts             # unplugin-vue-components 生成（提交，保证类型提示）
├── public/favicon.svg
└── src/
    ├── main.ts / App.vue / env.d.ts
    ├── styles/index.css
    ├── api/
    │   ├── types.ts            # 契约字段/枚举（§1.2/1.3/1.5/3/4/5/10/13/17）
    │   ├── errors.ts           # ErrorCodes + 文案 + ApiError
    │   ├── response.ts         # unwrap / errors[] / traceId
    │   ├── http.ts             # Axios 实例 + 拦截器 + apiRequest
    │   ├── auth.ts / user.ts / course.ts
    │   └── order.ts / admin.ts # F6–F9 typed 占位（本段不渲染页面）
    ├── utils/                  # money / token / idempotency / datetime / feedback
    ├── stores/auth.ts          # Pinia（token 存 localStorage，D-FE-03）
    ├── router/
    │   ├── routes.ts           # 路由表 + RouteMeta 扩展
    │   ├── guard.ts            # 纯函数角色矩阵决策
    │   └── index.ts            # 守卫挂载、标题
    ├── config/                 # 难度/排序/状态/角色展示、ADMIN_ROLES、落位
    ├── layouts/MainLayout.vue  # Header + 按角色侧边菜单 + 用户下拉
    └── views/
        ├── auth/LoginView.vue / RegisterView.vue / authRules.ts
        ├── course/CourseList.vue / CourseDetail.vue / courseQuery.ts
        │   └── components/CourseCard.vue
        ├── common/ComingSoonView.vue   # /admin 占位（F8/F9）
        └── error/ForbiddenView.vue / NotFoundView.vue
```

---

## 6. 实现与契约对齐

### 6.1 接口映射（`src/api/*`）

| 模块 | 方法与路径 | 状态 |
| --- | --- | --- |
| 认证 | `POST /api/v1/auth/register`、`POST /api/v1/auth/login`、`POST /api/v1/auth/logout` | F3 已接入 |
| 用户 | `GET /api/v1/users/me`、`PUT /api/v1/users/me` | typed，资料页属后续段 |
| 课程 | `GET /api/v1/courses`、`GET /api/v1/courses/{courseId}` | F4/F5 已接入 |
| 订单 | `POST /api/v1/orders`（`Idempotency-Key`）、`GET /api/v1/orders`、`GET /api/v1/orders/{id}`、`POST /api/v1/orders/{id}/cancel` | typed 占位（F6/F7） |
| 管理端 | `GET /api/v1/admin/users`、`PATCH /api/v1/admin/users/{id}/status`、`GET /api/v1/admin/orders`、`GET /api/v1/admin/audit-logs` | typed 占位（F8/F9） |

字段名、枚举（Role/CourseStatus/Difficulty/OrderStatus 等）严格按 `Implements.md` §17.3；金额类型为 integer 分。

### 6.2 统一响应与错误映射

- `unwrap<T>()`：`code === 0` 返回 `data`；非 0 抛 `ApiError`，保留 `errors[]` 与 `traceId`（响应体优先，响应头 `X-Trace-Id` 兜底）。
- 错误码文案覆盖：1001/1002/2001/2002/2003/3001/3002/4001/4002/4003/5001/6001/7001/7002/7003；另设本地 `NETWORK_ERROR=-1`（无 HTTP 响应），不冒充契约码。
- 后端 `message` 可直接展示，优先于前端兜底文案；429 用 `Retry-After` 生成「请在 N 秒后重试」。
- traceId 在列表/详情错误面板中展示，便于排障与答辩演示。

### 6.3 Axios 拦截器

- 请求：已登录时附加 `Authorization: Bearer <token>`；未登录不附加。
- 响应错误：统一转 `ApiError`；**401（非 login/register 接口）→ 清 localStorage 会话 + 通过 `main.ts` 注入的回调跳 `/login?redirect=...`**；登录接口的 401 属于 2001「账号或密码错误」，不跳转。
- 429：保留 `Retry-After` 秒数；网络错误显示「网络异常」。
- HTTP 200 但 `code !== 0` 也按业务失败处理（防御性）。

### 6.4 鉴权与路由

- `auth` store：`token/expiresAt/user` 持久化到 `localStorage['campuslearn.auth.session']`（D-FE-03）；登录按 `expiresIn` 计算本地过期时间；`syncSession()` 每次导航前清理过期会话；登出即使接口失败也必须清本地。
- 路由 meta：`requiresAuth`、`guestOnly`、`roles`、`title`；守卫为纯函数 `resolveRouteAccess`，便于单测。
- 角色矩阵：游客→`/login?redirect=`；学生访问 `/admin`→`/403`；TEACHER/OPERATOR/ADMIN 放行；已登录访问 `/login` 按角色落位（学生 `/courses`，管理类 `/admin`）。
- 主布局：Header（品牌、导航、用户下拉/登录注册）+ 侧边菜单（`courses` 全员、`orders` 学生/管理员但 F7 占位禁用、`admin` 教师/运营/管理员）。`/admin` 目前是 `ComingSoonView` 占位页，**不含管理端功能**，用于验证角色守卫与 403。
- 前端仅体验层权限；页面仍在服务端 401/403 时降级（不绕过）。

### 6.5 表单规则（镜像后端 §3.1）

- username：4–32，`^[a-zA-Z0-9_]+$`；
- password：8–64，含大写 + 小写 + 数字；
- email：格式 + ≤128；
- nickname ≤32、major ≤64；
- interestTags ≤10 个、每个 ≤16，提交前去空白/去空项/大小写不敏感去重；
- 登录仅校验必填，账号密码错误由后端 2001 统一文案；
- 确认密码规则、密码强度即时提示；
- 服务端 `errors[]` 在注册页以 `el-alert` 列表展示并保留 traceId。

### 6.6 课程列表（F4）

- 筛选：keyword、category、major、difficulty、minPrice/maxPrice（元输入 → API 分）、sort（hot/new/price_asc/price_desc）、page/pageSize。
- URL 同步：筛选、排序、分页写入 `/courses?...`；默认值省略；刷新/前进后退可复现；非法枚举回退默认值；pageSize 上限 100。
- 分页：总数/页码/每页条数/跳页；深翻页 `page * pageSize <= 10000` 前端预先拦截提示。
- 三态：skeleton loading、空态（清空筛选按钮）、错误态（message + traceId + 重试）；请求序号防止旧响应覆盖新结果。
- 课程卡片：封面/占位、状态标签、难度、标签、价格（分转元）、在学人数、教师。

> `category` 在契约中注明「枚举配置」，但未给出枚举值；为避免猜测，本段用文本输入，待后端课程库确认取值后改为 `el-select`（已登记遗留项）。

### 6.7 课程详情（F5）

- 面包屑、封面、标题、教师、在学人数、更新时间、难度/状态标签、标签、简介。
- 章节列表（按 `sortOrder` 排序；空态提示）；知识库文档数（仅当后端返回 `documentSummary.documentCount` 时展示）。
- 价格与下单入口：未登录点击「登录后购买」→ 提示并跳登录（带 redirect）；已登录点击 → 明确提示「下单功能将在 F6 阶段开放」，**不伪造订单/支付**；未上架（DRAFT/OFF_SHELF）禁用购买并提示。
- 错误态：3001「课程不存在」、3002「课程未上架」，其余统一错误 + traceId + 重试/返回。

### 6.8 幂等工具（为 F6 预置）

`src/utils/idempotency.ts`：`createUuidV4()`（优先 `crypto.randomUUID`，降级同格式）、`IdempotencyKeyStore`（同一生命周期复用、`reset()` 后换新），已覆盖单测；F6 下单页接入即可，不改契约（`Idempotency-Key` 头）。

---

## 7. 环境适配与偏离（重要）

### 7.1 npm 安装脚本

本机 DSH 沙箱禁止带管道的子进程通信：`child_process.spawn(..., stdio: ['pipe','pipe',...])` 直接 `EPERM`。npm 生命周期脚本（esbuild/vue-demi 的 postinstall）因此失败。
处理：`frontend/.npmrc` 设置 `ignore-scripts=true`。本项目 Vite 8 依赖树**不含 esbuild**；平台原生二进制（Rolldown、lightningcss）由 optionalDependencies 安装，无 postinstall 需求。`npm ci` 已实测通过。该设置只影响安装脚本，不影响 `dev/build/test`。

### 7.2 Vitest 线程池

Vitest 默认 `forks` 池通过子进程 IPC（管道）运行 worker，同样会 `EPERM`。项目配置 `test.pool: 'threads'`（worker_threads，不依赖管道），全部测试通过；该配置在普通 CI 上同样有效。

### 7.3 浏览器/E2E

尝试用本机 Edge headless（`--dump-dom`）做运行时冒烟，Edge 在沙箱内启动失败：
`FATAL:mojo/public/cpp/platform/platform_channel.cc: Check failed: ... 拒绝访问 (0x5)`（Mojo 命名管道被沙箱拒绝）。
因此**本段没有浏览器截图/E2E**，运行时证据为：dev server HTTP 200（index、编译后的 main.ts、SFC 模块）+ 构建成功 + 组件/逻辑单测。Playwright 留待 F11 或具备浏览器权限的环境。

### 7.4 其他已知提示

- `npm ci` 一条 `whatwg-encoding` 弃用警告（jsdom 传递依赖），非错误。
- `vite build` 的 CSS chunk 命名由 Rolldown 生成（如 `css-*.css`），属正常产物。

---

## 8. 未完成项 / 阻塞

### 8.1 后端 API 未就绪（联调阻塞）

当前 `campuslearn-core` 仅有 `common`（`ApiResponse`/`ErrorCode`/异常/traceId 等）与配置骨架，**尚无认证、用户、课程、订单 Controller**。因此：

- 登录/注册、课程列表、课程详情均无法真实联调；页面只能呈现 loading → 错误态（网络异常/500），不得伪造成功数据；
- 上传字段细节无法实测：课程详情的 `teacher`、`chapters`、`documentSummary` 子字段契约未列明细，前端类型按 `docs/spec/M1-business.md` §4.2 数据模型推导并全部设为可选，待后端 VO 落地后校对；
- `category` 枚举来自后端「枚举配置」，契约未给值，暂用文本输入；
- CORS（T1.24）、`POST /orders/{orderId}/mock-pay`（仅 local profile）未实现，本段未调用。

### 8.2 本段不包含（后续任务卡）

| 任务 | 内容 | 状态 |
| --- | --- | --- |
| F6 | 下单页、`Idempotency-Key` 接入、local 模拟支付入口 | 未实现（幂等工具已就绪） |
| F7 | 我的订单/订单详情/取消 | 未实现（API typed 占位） |
| F8 | 管理端课程列表/新建/编辑/上下架 | 未实现（`/admin` 仅占位） |
| F9 | 管理端用户冻结/订单查询/审计 | 未实现（API typed 占位） |
| F10 | AI 答疑占位页 | 未实现 |
| F3 扩展 | 个人资料页（昵称/头像/专业/兴趣标签 + 乐观锁） | 未实现（`PUT /users/me` typed 已有） |
| F11/F12 | Playwright E2E、截图、交付说明/最终证据 | 未实现；`docs/evidence/FE-self.md` 为本段证据 |

### 8.3 验收对照

| 编号 | 结论 |
| --- | --- |
| AC-FE-01 构建 | ✅ `npm ci`/`type-check`/`build` exit 0 |
| AC-FE-02 单测 | ✅ 11 文件 / 92 用例全绿，0 skip |
| AC-FE-03 登录闭环 | ⚠️ 逻辑/规则/错误码文案已实现并有单测；无后端，未做真实登录跳转验证 |
| AC-FE-04 游客浏览 | ⚠️ 路由与页面骨架已实现；无后端课程数据，仅空/错误态 |
| AC-FE-05 课程列表 | ⚠️ 筛选/排序/分页/URL 同步逻辑已实现并单测；未联调真实分页数据 |
| AC-FE-06/07/08 | ❌ F6/F7 未开始 |
| AC-FE-09 权限路由 | ✅ 守卫逻辑单测 + `/admin` 占位页可验证；服务端 403 未联调 |
| AC-FE-10 管理端 | ❌ 未开始 |
| AC-FE-11 错误处理 | ⚠️ 401/403/429/500 映射与 401 清 token 跳登录已单测；未做端到端 |
| AC-FE-12 交付证据 | ⚠️ 本文件为第一段证据；独立部署说明见 §9，E2E 截图缺失 |

---

## 9. 启动与部署

```powershell
# 开发（前端 5173，/api 代理到 8080；后端 M1 未就绪时页面显示错误态）
cd frontend
$env:npm_config_cache='C:\Users\byp\Desktop\CAMPUS~1\.npm-cache'
npm ci
npm run dev

# 验证
npm run type-check
npm run test
npm run build

# 本地预览产物（无 /api 代理，接口会失败，属预期）
npm run preview
```

- 环境变量：`VITE_API_BASE_URL`（默认 `/api/v1`）、`VITE_APP_ENV`（`local` / `production`）；不含任何密钥（RED-06）。
- 生产部署：`frontend/dist` 静态托管；同域反向代理 `/api/v1` 到业务单体，或在 `VITE_API_BASE_URL` 配完整地址并由后端 `CORS_ALLOWED_ORIGINS` 白名单（D-FE-05）。
- history 路由需静态服务器回退到 `index.html`（如 nginx `try_files $uri $uri/ /index.html`）。

---

## 10. 检查项

- ✅ 只写 `frontend/**` 与本文件；未改后端/根 pom/契约文档；未 commit。
- ✅ 无硬编码密钥、管理员账号、内部签名密钥；`VITE_*` 仅路径与环境标识。
- ✅ 未引入第二套 UI/状态库；Element Plus 按需引入；无 `any`/`@ts-ignore`/`console.log`。
- ✅ 前端路由/菜单仅体验层；错误与 401/403 以服务端为准。
- ✅ 金额只做整数分转换；未伪造任何接口成功数据。
