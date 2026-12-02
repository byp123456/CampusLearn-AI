# M1.5 前端（Web）— 阶段规格（Spec）

> 背景：2026-11-30 用户确认"完整项目必须有前端"；修订 PRD §15 第 2 项默认结论（原为"本期后端 API 为主"）。
> 定位：**独立前端工程**，前后端分离部署；依赖 M1 业务 API（认证/课程/订单/后台）。
> 状态：**已批准（D-FE-01～06）**；F1–F9 已随 M1 发布。
> **增量说明（2026-12-02）**：M1.6/M1.7/M1.8 在前端基线 F1–F9 之上追加了资料/上传、学习页、教师学习管理页，见 §3.1 第 14–17 行与 §14；实现证据见 `docs/evidence/FE-self2/FE-self3/FE-learning-self/FE-teacher-learning-self.md`。

---

## 1. 目标与出口标准

1. 学生端闭环可视可用：注册/登录 → 浏览课程（筛选/排序/分页）→ 课程详情 → 下单 → 模拟支付 → 我的订单/详情/取消 → 个人资料。
2. 管理端最小可用：课程管理（新建/编辑/上下架）、用户列表与冻结、订单查询、审计日志查询。
3. 前后端分离：前端 `frontend/` 独立构建，开发期 Vite 代理 `/api`，交付期静态产物 + 后端 CORS 白名单。
4. 质量门禁：`npm run type-check`、`npm run test`（Vitest）、`npm run build` 全绿；Playwright smoke（可选，若环境不允许则手工脚本 + 截图证据）。

## 2. 技术栈（版本在 F1 锁定并登记 D-FE-02）

| 类别 | 选型 | 说明 |
| --- | --- | --- |
| 框架 | Vue 3（Composition API）+ TypeScript | 校招主流、类型安全 |
| 构建 | Vite | 开发快、代理简单 |
| UI | Element Plus | 表格/表单/弹窗/Message 开箱 |
| 状态 | Pinia | auth/user 全局状态 |
| 路由 | Vue Router 4 | 角色路由守卫 |
| HTTP | Axios | 统一拦截器、traceId 透传 |
| 测试 | Vitest + @vue/test-utils；Playwright（可选） | 单测关键逻辑 + e2e 冒烟 |

Node 20（本机已装 v20.19.6）。**npm cache 需重定向工作区**（沙箱限制，见 `docs/00-environment.md`）。

## 3. 范围

### 3.1 In Scope

| # | 页面/能力 | 路由 | 角色 |
| --- | --- | --- | --- |
| 1 | 登录 / 注册 | `/login`、`/register` | 游客 |
| 2 | 课程列表（分类/专业/难度/价格/排序/关键词/分页） | `/courses` | 游客+ |
| 3 | 课程详情（章节、教师、价格、上下架状态） | `/courses/:id` | 游客+ |
| 4 | 确认下单（金额快照、幂等键、模拟支付入口） | `/checkout/:courseId` | 学生 |
| 5 | 我的订单（状态筛选/分页） | `/orders` | 学生 |
| 6 | 订单详情（状态机时间线、支付信息、取消） | `/orders/:id` | 学生/管理员 |
| 7 | 个人资料（昵称/头像/专业/兴趣标签） | `/me` | 登录用户 |
| 8 | 管理端-课程管理（列表/新建/编辑/上下架） | `/admin/courses`、`/admin/courses/:id` | 教师/运营/管理员 |
| 9 | 管理端-用户列表/冻结 | `/admin/users` | 管理员 |
| 10 | 管理端-订单查询 | `/admin/orders` | 管理员 |
| 11 | 管理端-审计日志 | `/admin/audit` | 管理员 |
| 12 | AI 答疑入口（M2 接入前为占位页） | `/ai` | 学生+ |
| 13 | 全局：请求拦截、统一错误提示、角色守卫、404 页 | — | — |
| 14 | 个人信息页扩展（用户名/邮箱/密码/头像/兴趣标签，M1.6） | `/me` | 登录用户 |
| 15 | 我的学习 / 学习详情（章节选择、进度上报、课程文档、视频/试看，M1.7） | `/learning`、`/learning/:courseId` | 登录用户 |
| 16 | 教师学习管理（章节面板/文档面板/试看与视频/学生学习进度/销量卡，M1.8） | `/admin/courses`、`/admin/courses/:id/edit`、`/admin/courses/:courseId/students` | TEACHER/OPERATOR/ADMIN |
| 17 | AI 答疑占位页（M2 接入真实接口） | `/ai` | 登录用户 |

### 3.2 Out of Scope（本阶段不做）

- 流式 SSE 前端（M2 接口就绪后按 P1 再做）。
- 推荐位（M3）。
- 真实支付页面/渠道（仅模拟支付按钮，仅 `local` profile 可用）。
- 富文本编辑器、图片上传组件（M2 知识库上传时再评估）。
- 国际化、暗色主题、移动端小程序。
- 服务端渲染（SSR）。

## 4. 与后端 API 映射（冻结自 `Implements.md`，M1 实现）

| 页面 | 调用 |
| --- | --- |
| 登录/注册 | `POST /api/v1/auth/register`、`POST /api/v1/auth/login`、`POST /api/v1/auth/logout` |
| 当前用户/资料 | `GET/PUT /api/v1/users/me` |
| 课程列表/详情 | `GET /api/v1/courses`、`GET /api/v1/courses/{id}` |
| 下单 | `POST /api/v1/orders`（Header `Idempotency-Key`） |
| 模拟支付 | `POST /api/v1/orders/{orderId}/mock-pay`（**仅 `local` profile，D-FE-04**） |
| 订单 | `GET /api/v1/orders`、`GET /api/v1/orders/{id}`、`POST /api/v1/orders/{id}/cancel` |
| 管理端课程 | `POST /api/v1/courses`、`PUT /api/v1/courses/{id}`、`PATCH /api/v1/courses/{id}/status`、`GET /api/v1/courses` |
| 管理端用户 | `GET /api/v1/admin/users`、`PATCH /api/v1/admin/users/{userId}/status` |
| 管理端订单 | `GET /api/v1/admin/orders` |
| 审计 | `GET /api/v1/admin/audit-logs` |

统一响应体 `{code,message,data,traceId,errors?}`；HTTP 非 2xx 时前端展示 `message`，参数错误展示 `errors[]`。

## 5. 关键交互规格

1. **鉴权**：登录返回 `token`（opaque），存 `localStorage`（D-FE-03，登记 XSS 风险）；Axios 拦截器加 `Authorization: Bearer`；401 → 清 token + 跳登录；403 → 提示无权限；429 → 提示 `Retry-After` 秒数。
2. **角色路由**：`meta.roles` 声明；无权限跳 `/403`；管理端页面需 TEACHER/OPERATOR/ADMIN。
3. **幂等键**：进入下单页生成 UUID v4，提交失败重试复用同一 Key；成功后重置。
4. **金额**：后端一律「分」，前端用工具函数格式化为 `¥99.00`，禁止浮点运算。
5. **分页**：page/pageSize 同步到 URL query，刷新保持；pageSize 上限 100。
6. **错误与加载**：请求 loading、空态、错误态三态齐全；不出现白屏。
7. **traceId**：每个响应头 `X-Trace-Id` 可在错误提示的"详情"中展示（便于排障/答辩演示）。
8. **表单校验**：前端规则镜像后端（用户名/邮箱/密码复杂度/标签数量），后端错误优先展示。
9. **模拟支付**：仅在 `VITE_APP_ENV=local` 暴露按钮；生产构建隐藏。
10. **CORS/代理**：开发 `vite.config.ts` 代理 `/api` → `http://127.0.0.1:8080`；交付静态部署时后端 `CORS_ALLOWED_ORIGINS` 白名单（D-FE-05）。

## 6. 非功能

- 浏览器：Chrome/Edge 近两个大版本。
- 首屏：原型规模下可接受（列表页 ≤2s，本地）。
- 路由懒加载；构建产物 gzip 后 ≤1.5MB（Element Plus 按需引入）。
- 不硬编码任何密钥/管理账号；不在前端做真正的权限判断（后端为准）。
- 样式统一：Element Plus + 局部变量，不引入第二套 UI 库。

## 7. 验收标准（机械可验证）

| 编号 | 验收项 | 判据 |
| --- | --- | --- |
| AC-FE-01 | 工程可构建 | `npm ci && npm run type-check && npm run build` exit 0 |
| AC-FE-02 | 单测通过 | `npm run test`：0 fail / 0 skip，关键工具函数与拦截器有测试 |
| AC-FE-03 | 登录闭环 | 错误密码提示 2001 文案；成功跳转并按角色落位 |
| AC-FE-04 | 游客浏览 | 未登录可看课程列表/详情；收藏/下单入口引导登录 |
| AC-FE-05 | 课程列表 | 筛选/排序/分页生效，URL 可刷新复现；空态正常 |
| AC-FE-06 | 下单 | 幂等键生成且重试复用；重复下单展示 4001 文案；金额为分转元 |
| AC-FE-07 | 模拟支付 | local 环境支付按钮可用，订单状态 PAID；生产构建不含模拟入口 |
| AC-FE-08 | 我的订单 | 列表/详情/取消；非法状态展示 4002 文案 |
| AC-FE-09 | 权限路由 | 学生访问 /admin → /403；管理员可进管理端 |
| AC-FE-10 | 管理端 | 课程新建/上下架、用户冻结、订单查询、审计日志可用 |
| AC-FE-11 | 错误处理 | 401/403/429/500 均有统一提示；401 清 token 跳登录 |
| AC-FE-12 | 交付 | `docs/evidence/FE-verification.md` 含命令回显；独立部署说明（启动方式/端口/CORS） |
| AC-FE-13 | 资料扩展（M1.6） | 改用户名/邮箱/密码需当前密码；改密后 401 跳登录；上传头像回填 URL |
| AC-FE-14 | 学习页（M1.7） | 我的学习列表/详情可用；进度上报幂等（重复操作不倒退）；3003 引导购买；429 提示稍后再试 |
| AC-FE-15 | 教师学习管理（M1.8） | 章节增删改排序/试看/视频可用；删除有学习者时二次确认 `force`；学生学习进度页与销量卡仅教师本人/运营/管理员可见 |
| AC-FE-16 | 回归 | M1.6/M1.7/M1.8 增量改动后 `npm run type-check && npm run test && npm run build` 全绿 |

## 8. 测试策略

- 单元（Vitest）：金额格式化、幂等键、Axios 拦截器错误映射、路由守卫、auth store。
- 组件（Vitest + @vue/test-utils）：登录表单校验、课程卡片/列表分页事件。
- E2E（Playwright，可选）：登录 → 列表 → 详情 → 下单 → 模拟支付 → 订单详情；截图存 `docs/evidence/screenshots/`。
- 若 Playwright 浏览器下载受网络限制：降级为手工脚本 `scripts/fe-smoke.md` + 手工截图，并在证据中显式登记"未自动化"。

## 9. 交付与启动

```bash
# 开发（两个进程）
cd frontend && npm install && npm run dev        # 5173，代理 /api → 8080
# 后端
.\mvnw.cmd -pl campuslearn-core spring-boot:run   # 8080

# 交付构建
cd frontend && npm ci && npm run build            # 产物 frontend/dist
# 静态托管（示例） npx serve dist -l 5173
# 或交给 nginx；后端配置 CORS_ALLOWED_ORIGINS=https://your-frontend-host
```

## 10. 红线

| 红线 | 要求 |
| --- | --- |
| RED-06 | 前端不得硬编码密钥/内部签名密钥；API Key 一律后端持有 |
| 权限 | 前端路由守卫仅体验层，权限以服务端为准；不得在前端绕过 |
| 依赖 | 不引入第二套 UI 库/状态库；新增依赖需在 `package.json` 锁定并登记 |
| 契约 | 字段名/错误码严格对齐 `Implements.md`，不自造 code |

## 11. 依赖与阻塞

| 编号 | 事项 | 处置 |
| --- | --- | --- |
| FE-D1 | M1 认证/课程/订单 API 未实现 | **已解决**：M1 已发布，API 可联调 |
| FE-D2 | 后端 CORS/模拟支付接口未实现 | **已解决**：D-FE-04/05 已实现（local profile mock-pay + CORS 白名单） |
| FE-D3 | ~~npm cache 默认目录在沙箱外不可写~~ | **已解决（2026-11-30）**：沙箱限制解除，使用 npm 默认缓存，无需项目内 `.npmrc` |
| FE-D4 | Playwright 浏览器下载可能受限 | 见 §8 降级策略 |

## 12. 审批

- ☑ 批准前端范围、技术栈、独立部署形态、D-FE-01～06（2026-11-30 用户批准）
- M1.6/M1.7/M1.8 增量页面随各阶段 Spec 审批（D-FE-01 范围延续，不新增技术栈）

## 13. 变更记录

| 版本 | 日期 | 变更 | 审批 |
| --- | --- | --- | --- |
| v0.1 | 2026-11-30 | 初稿（用户确认：Vue3+Vite+Element Plus、学生端+管理端、前后端分离） | 待审批 |
| v0.2 | 2026-12-02 | 回填增量页面（M1.6 资料/上传、M1.7 学习页、M1.8 教师学习管理）；AC-FE-13～16；依赖 FE-D1/D2 标记已解决 | 已批准（随各阶段） |

