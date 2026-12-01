# M1.5 前端 — TDD 执行计划

> 前置：`docs/spec/FE-mvp.md` 获批。前端 `frontend/` 独立工程；每个任务先写失败测试（或先写类型/接口契约）再实现。
> 环境：Node 20（v20.19.6）/ npm 10.8.2；**npm cache 必须重定向**（沙箱）：
> Maven/npm 均使用全局默认缓存（`~/.m2`、`~/.npm`），无需重定向

## 0. 任务图

```
F1 脚手架/工具链 ─ F2 请求层+鉴权+路由底座 ─┬─ F3 登录/注册/资料 ─ F4 课程列表 ─ F5 课程详情 ─ F6 下单/模拟支付 ─ F7 订单页
                                            └─ F8 管理端课程 ─ F9 管理端用户/订单/审计
F10 AI 答疑占位页 ─ F11 测试与 E2E ─ F12 构建/交付/证据
```

- 依赖：F1→F2→其余；F4/F5 依赖 M1-B 课程 API；F6/F7 依赖 M1-C 订单 API；F8/F9 依赖 M1 后台 API；F10 仅占位（M2 接入）。
- 可并行：F3 与 F4/F5（不同页面/文件）。

## 1. 任务卡（红 → 绿 → 验证）

### F1 脚手架与工具链

- 写作用域：`frontend/package.json`、`vite.config.ts`、`tsconfig*.json`、`index.html`、`src/main.ts`、`src/App.vue`、`.env.development`、`.env.production`、`.gitignore`
- 红：`src/utils/money.spec.ts` 先写（文件不存在 → 失败），`npm run test` 红灯
- 实现：Vue 3 + TS + Vite + Element Plus（按需）+ Pinia + Router + Axios + Vitest + vue-tsc；代理 `/api` → `http://127.0.0.1:8080`
- 验证：`npm ci`、`npm run type-check`、`npm run test`、`npm run build`
- 判据：版本锁定写入 `package.json` + 决策台账；`node_modules/`、`dist/` 入 `.gitignore`

### F2 请求层 / 鉴权 / 路由底座

- 写作用域：`src/api/**`、`src/utils/**`、`src/stores/**`、`src/router/**`、`src/layouts/**`
- 红：`api/response.spec.ts`（统一响应解包、errors[] 提取、traceId 保留）、`auth-store.spec.ts`（登录/登出/过期）、`router-guard.spec.ts`（角色矩阵）
- 实现：Axios 实例（baseURL、超时、拦截器）、`unwrap<T>(ApiResponse)`、错误映射（2001/2002/2003/3001/4001/4002/4003/5001/6001）、token 存取、路由守卫、401 跳登录、429 倒计时
- 验证：`npm run test -- src/utils src/api src/stores src/router`
- 判据：AC-FE-02/11 用例覆盖；无 any 泛滥

### F3 登录 / 注册 / 个人资料

- 写作用域：`src/views/auth/**`、`src/views/user/**`
- 红：登录表单校验用例（账号/密码必填、错误提示）、注册规则镜像后端用例
- 实现：登录/注册页（Element Plus Form）、登录成功按角色跳转、资料页读写（乐观锁 version）
- 验证：`npm run test -- src/views/auth`；后端 `mvnw test` 联调
- 判据：AC-FE-03；文案与错误码对齐

### F4 课程列表

- 写作用域：`src/views/course/CourseList.vue`、`src/components/course/**`
- 红：筛选参数 → query 映射用例；分页 URL 同步用例
- 实现：筛选栏（分类/专业/难度/价格/排序/关键词）、课程卡片、分页（pageSize 上限 100）、空态/loading/错误态
- 验证：`npm run test`；与 M1 `GET /courses` 联调
- 判据：AC-FE-04/05；刷新保持筛选条件

### F5 课程详情

- 写作用域：`src/views/course/CourseDetail.vue`
- 红：上下架状态展示逻辑用例；价格分数转元用例
- 实现：基础信息/教师/章节/价格；未上架提示；下单入口
- 判据：AC-FE-04；与 M1 `GET /courses/{id}` 联调

### F6 下单与模拟支付

- 写作用域：`src/views/order/Checkout.vue`、`src/utils/idempotency.ts`
- 红：`idempotency.spec.ts`（UUID 生成/重试复用/成功重置）；下单错误映射用例（4001/4003/5001）
- 实现：确认页（课程快照/金额/备注）、`Idempotency-Key` 头、local 环境模拟支付按钮（`VITE_APP_ENV=local`）
- 验证：`npm run test`；与 M1 下单/回调联调
- 判据：AC-FE-06/07；生产构建无模拟入口

### F7 我的订单 / 订单详情 / 取消

- 写作用域：`src/views/order/OrderList.vue`、`OrderDetail.vue`
- 红：状态筛选映射用例、非法流转错误（4002）展示用例
- 实现：列表（状态筛选/分页）、详情（timeline/payment）、取消按钮（二次确认）
- 判据：AC-FE-08

### F8 管理端-课程管理

- 写作用域：`src/views/admin/course/**`
- 红：表单校验规则用例、状态机按钮可见性用例（DRAFT/ON_SHELF/OFF_SHELF）
- 实现：列表（含下架课程）、新建/编辑（乐观锁 version）、上下架（confirm）
- 判据：AC-FE-09/10；权限守卫生效

### F9 管理端-用户/订单/审计

- 写作用域：`src/views/admin/user/**`、`order/**`、`audit/**`
- 红：冻结二次确认用例、审计筛选参数映射用例
- 实现：用户列表/冻结（confirm=true）、订单查询、审计日志分页
- 判据：AC-FE-10

### F10 AI 答疑占位页

- 写作用域：`src/views/ai/ChatPlaceholder.vue`
- 内容：页面骨架 + "M2 接入"提示；不调用未实现接口
- 判据：路由可访问；M2 替换真实对话

### F11 测试与 E2E 冒烟

- 写作用域：`src/**/*.spec.ts`、`e2e/**`、`playwright.config.ts`（可选）
- 内容：补齐关键单测；Playwright smoke：登录→列表→详情→下单→模拟支付→订单详情（截图存 `docs/evidence/screenshots/`）
- 降级：浏览器下载失败 → `scripts/fe-smoke.md` 手工脚本 + 截图，证据中登记"未自动化"
- 判据：`npm run test` 全绿；E2E 或降级脚本执行记录

### F12 构建 / 交付 / 证据

- 写作用域：`docs/evidence/FE-verification.md`、`README.md`、`docs/01-process.md`
- 内容：`npm ci && npm run type-check && npm run test && npm run build` 回显入证；构建产物体积；独立部署说明；与后端联调截图
- 判据：AC-FE-01/02/12；证据可复核

## 2. 后端配套任务（并入 M1 计划）

| 编号 | 任务 | 说明 |
| --- | --- | --- |
| T1.24 | CORS 白名单 + local 模拟支付接口 | `CORS_ALLOWED_ORIGINS`（默认 `http://localhost:5173`）；`POST /api/v1/orders/{orderId}/mock-pay` 仅 `local` profile 注册，复用回调服务（D-FE-04/05） |
| T1.25 | 前端联调契约测试 | 对 M1 已实现接口跑 Postman/curl 清单，确认字段与前端 TS 类型一致 |

## 3. 编码纪律

1. 前端路由守卫只做体验，权限判断必须以后端 403 为准；不得用前端隐藏代替后端校验。
2. 不硬编码密钥/管理账号；`VITE_*` 变量不得含内部签名密钥（RED-06）。
3. 金额一律整数分运算与展示；新增工具函数必须先有测试。
4. 依赖新增需在 `package.json` 锁定精确版本并登记决策台账。
5. 提交信息 `[AI]` 前缀；前端独立提交，不混入后端 commit。

## 4. 验证命令

```powershell
cd frontend
npm ci
npm run type-check
npm run test
npm run build
# 可选 E2E
npm run e2e
```

## 5. 门禁（M1.5 出口）

- [ ] AC-FE-01～12 逐条证据
- [ ] 单测全绿、构建通过、无 TypeScript 错误
- [ ] 与 M1 后端真实联调截图（登录/列表/详情/下单/支付/订单/管理端）
- [ ] 生产构建不含模拟支付入口、无密钥
- [ ] 审查 Agent 独立审查（前端代码同样不得自审）
- [ ] 人类发布审批


