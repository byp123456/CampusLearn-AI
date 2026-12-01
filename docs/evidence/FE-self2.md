# M1.5 前端第二段（F6–F9）自验证据

- 日期：2026-11-30
- 执行：前端编码 Agent（DSH 子 Agent）
- 范围：**F6 下单/模拟支付、F7 我的订单/详情/取消、F8 管理端课程（列表/新建/编辑/上下架）、F9 管理端用户/订单/审计骨架**，以及对应路由、菜单、单测
- 前置：`docs/spec/FE-mvp.md`（F6–F9 与 AC）、`docs/plan/FE-tdd.md`（任务卡）、`Implements.md`（§1.6/§5/§6.1/§10/§13/§14/§17）、`AGENTS.md`
- 写入范围：仅 `frontend/**` 与本文件；未修改后端、根 `pom.xml`、其它 `docs/`；未执行 `git commit`；未启动后端/Redis
- 状态：**F6–F9 页面与单测完成，`npm ci / type-check / test / build` 全部 exit 0**；后端未启动，联调为**契约静态核对**（逐文件比对后端 Controller/VO/DTO）；`GET /admin/audit-logs` 后端尚未注册，页面按「未就绪」降级。

---

## 1. 环境

| 项 | 值 |
| --- | --- |
| OS | Windows 11 |
| Node / npm | v20.19.6 / 10.8.2 |
| 依赖安装 | `npm ci`（**默认 npm cache，无 `.npmrc` 重定向**；与 FE-self.md 时期的 `.npmrc` 方案不同） |
| 前端端口 | 5173（`vite.config.ts` 代理 `/api` → `http://127.0.0.1:8080`，本段未启动后端） |
| 后端 | `campuslearn-core`（M1 已实现），本段**只读比对**源码，未运行 |

> 环境处置记录：首次 `npm ci` 报 `EPERM ... unlink @rolldown\binding-win32-x64-msvc`。定位为**上一段遗留的 `npm run dev`（PID 47736 → vite PID 20804，22:24 启动）仍占用原生绑定文件**。停止这两个进程（端口 5173 已释放）后 `npm ci` 一次通过。DSH 本体（19387）不受影响。

---

## 2. 验证命令与回显

均在 `C:\Users\byp\Desktop\CampusLearn AI\frontend` 下执行。

### 2.1 `npm ci`

```text
npm warn deprecated whatwg-encoding@3.1.1: Use @exodus/bytes instead for a more spec-conformant and faster implementation

added 258 packages in 14s

58 packages are looking for funding
  run `npm fund` for details
EXITCODE=0
```

> 唯一警告来自 jsdom 传递依赖 `whatwg-encoding`（弃用提示，非错误）；无 postinstall 失败。

### 2.2 `npm run type-check`

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

EXITCODE=0
```

### 2.3 `npm run test`

```text
> campuslearn-frontend@0.1.0 test
> vitest run

 RUN  v4.1.12 C:/Users/byp/Desktop/CampusLearn AI/frontend

 ✓ src/api/admin.spec.ts (5 tests)
 ✓ src/api/course.spec.ts (5 tests)
 ✓ src/api/http.spec.ts (12 tests)
 ✓ src/api/mockPay.spec.ts (1 test)
 ✓ src/api/order.spec.ts (5 tests)
 ✓ src/api/response.spec.ts (19 tests)
 ✓ src/config/env.spec.ts (2 tests)
 ✓ src/layouts/menu.spec.ts (8 tests)
 ✓ src/router/guard.spec.ts (9 tests)
 ✓ src/router/routes.spec.ts (6 tests)
 ✓ src/stores/auth.spec.ts (8 tests)
 ✓ src/utils/idempotency.spec.ts (4 tests)
 ✓ src/utils/money.spec.ts (8 tests)
 ✓ src/utils/pagination.spec.ts (6 tests)
 ✓ src/utils/token.spec.ts (7 tests)
 ✓ src/views/admin/adminPages.spec.ts (4 tests)
 ✓ src/views/admin/adminQuery.spec.ts (7 tests)
 ✓ src/views/admin/adminRules.spec.ts (8 tests)
 ✓ src/views/admin/course/courseFormRules.spec.ts (14 tests)
 ✓ src/views/auth/authRules.spec.ts (10 tests)
 ✓ src/views/course/components/CourseCard.spec.ts (2 tests)
 ✓ src/views/course/courseQuery.spec.ts (13 tests)
 ✓ src/views/order/checkout.spec.ts (8 tests)
 ✓ src/views/order/CheckoutView.spec.ts (1 test)
 ✓ src/views/order/OrderDetail.spec.ts (2 tests)
 ✓ src/views/order/orderQuery.spec.ts (5 tests)
 ✓ src/views/order/orderStatus.spec.ts (6 tests)

 Test Files  27 passed (27)
      Tests  185 passed (185)
   Duration  11.43s
EXITCODE=0
```

> 相对第一段（92）：**+93 用例**（新增 16 个 spec 文件），0 fail / 0 skip。

### 2.4 `npm run build`

```text
> campuslearn-frontend@0.1.0 build
> vue-tsc --noEmit && vite build

vite v8.4.0 building client environment for production...
transforming...
✓ 1619 modules transformed.
rendering chunks...
computing gzip size...
dist/index.html                             0.67 kB │ gzip:   0.46 kB
...（67 个文件，节选）
dist/assets/Checkout-CHkSaUyW.js           10.64 kB │ gzip:   4.74 kB
dist/assets/OrderDetail-uiX8cnk0.js        13.48 kB │ gzip:   5.14 kB
dist/assets/AdminCourseForm-ZDASEqnr.js    13.89 kB │ gzip:   5.71 kB
dist/assets/AdminOrderList-08fv-fe8.js     15.23 kB │ gzip:   6.24 kB
dist/assets/pagination-Bhtyhqs2.js         79.10 kB │ gzip:  26.39 kB
dist/assets/index-DIsO5SW2.js             317.53 kB │ gzip: 115.33 kB
✓ built in 993ms
EXITCODE=0
```

### 2.5 构建产物体积（gzip 全量实测）

| 指标 | 数值 |
| --- | --- |
| `dist/` 文件数 | **67**（40 × JS + 25 × CSS + `index.html` + favicon） |
| `dist/` 原始总大小 | **802,510 bytes / 783.70 KB** |
| `dist/` 全量 gzip | **273,845 bytes / 267.43 KB**（门禁 1.5 MB，占用约 17%） |
| 主 JS `index-*.js` | 317,535 bytes（gzip 115.33 KB） |
| 主 CSS `index-*.css` | 56,698 bytes（gzip 9.47 KB） |
| 最大懒加载页面 chunk | `AdminOrderList` 15.23 kB / gzip 6.24 kB |
| 共享 vendor chunk | `pagination-*.js` 79.10 kB / gzip 26.39 kB（Element Plus Table/Pagination 等） |

体积控制：路由懒加载（每个页面独立 chunk）+ Element Plus 按需引入（`components.d.ts` 33 个组件），未引入第二套 UI/状态库。

---

## 3. 交付内容（F6–F9）

### 3.1 页面与路由

| 任务 | 路由名 / 路径 | 角色守卫 | 文件 |
| --- | --- | --- | --- |
| F6 确认下单 | `checkout` `/checkout/:courseId` | STUDENT/ADMIN + 登录 | `views/order/Checkout.vue` |
| F7 我的订单 | `orders` `/orders` | STUDENT/ADMIN + 登录 | `views/order/OrderList.vue` |
| F7 订单详情 | `order-detail` `/orders/:id` | STUDENT/ADMIN + 登录 | `views/order/OrderDetail.vue` |
| F8 课程管理 | `admin-courses` `/admin/courses` | TEACHER/OPERATOR/ADMIN | `views/admin/course/AdminCourseList.vue` |
| F8 新建课程 | `admin-course-new` `/admin/courses/new` | TEACHER/OPERATOR/ADMIN | `views/admin/course/AdminCourseForm.vue` |
| F8 编辑课程 | `admin-course-edit` `/admin/courses/:id/edit` | TEACHER/OPERATOR/ADMIN | 同上 |
| F9 用户管理 | `admin-users` `/admin/users` | ADMIN | `views/admin/user/AdminUserList.vue` |
| F9 订单管理 | `admin-orders` `/admin/orders` | ADMIN | `views/admin/order/AdminOrderList.vue` |
| F9 审计日志 | `admin-audit` `/admin/audit` | ADMIN | `views/admin/audit/AdminAuditLog.vue` |
| 占位保留 | `ai` `/ai`（M2） | STUDENT/TEACHER/OPERATOR/ADMIN | `views/common/ComingSoonView.vue`（文案改为 AI 答疑 M2 说明） |
| 管理端落位 | `/admin` → 重定向 `/admin/courses` | — | `router/routes.ts` |

- **菜单**（`layouts/menu.ts`）：课程中心（全员）、我的订单（STUDENT/ADMIN）、AI 答疑（M2 标记）、课程管理（TEACHER+）、用户/订单/审计（ADMIN）；`activeMenuKey()` 最长前缀匹配高亮，编辑/新建页归属「课程管理」。
- **主布局**（`layouts/MainLayout.vue`）：Header 增加「我的订单」「管理端 → /admin/courses」，侧栏图标与阶段文案更新为 F6–F9。
- **课程详情入口**（`views/course/CourseDetail.vue`）：已登录且 STUDENT/ADMIN 点击「立即购买」→ `/checkout/:courseId`；未登录 → 登录页带 `redirect`；教师/运营提示不参与购买；未上架禁用并提示。

### 3.2 F6 下单与模拟支付

- **幂等键**：进入页面即 `new IdempotencyKeyStore()` 生成 UUID v4 并展示；提交失败**复用同一 Key** 重试；成功后 `reset()` 并立即生成新 Key；服务端返回 **4003（同 Key 不同请求体）时自动重置 Key** 后再允许重试（`views/order/checkout.ts` + `Checkout.vue`）。
- **金额**：仅展示后端 `priceCent`，`formatPrice` 分转元；页面标注「金额以服务端快照为准」。
- **登录前置**：`checkoutBlockReason()` 未登录/加载中/未上架分别阻断；未登录跳登录页并带 `redirect`。
- **错误文案**（AC-FE-06）：
  - `4001` → 「已有一笔未完成的同课程订单」+「查看我的订单」动作；
  - `4003` → 「幂等键与本次请求内容不一致，已自动重置」+ 原地重试；
  - `5001` → 「下单校验未通过：可能已购买或状态变化」+「查看我的订单」；
  - `3001/3002` → 刷新课程；`2001` → 重新登录；`2002` → 无权下单；均展示 traceId。
- **幂等重放**：`apiRequestWithMeta()` 解析响应头 `Idempotent-Replay: true`（§1.6），命中时提示「后端返回首次下单结果」，不重复建单。
- **模拟支付**（D-FE-04）：**构建期剔除**——`OrderDetail.vue` 用
  `import.meta.env.VITE_APP_ENV === 'local' ? async (id) => (await import('@/api/mockPay')).mockPayOrder(id) : null`，
  生产构建常量折叠为 `null`，Rollup 丢弃动态导入分支。实测生产 `dist` **grep 不到 `mock-pay`**（详见 §6.2）。

### 3.3 F7 订单页

- 列表：状态筛选（6 个契约状态）、分页（10/20/50/100，上限 100）、排序稳定（后端 `id desc`）、空态/错误态/骨架屏；**筛选与分页同步 URL**（`orderQuery.ts`），刷新可复现。
- 详情：状态标签 + 说明、订单金额、课程快照标题、创建/有效期/支付/取消时间与取消原因、支付信息（`paymentNo/amountCent/status/paidAt`）、`el-timeline` 状态机时间线（`fromStatus → toStatus` + reason + operatorId）。
- 取消：仅 `PENDING_PAYMENT` 显示「取消订单」，二次确认（ElMessageBox.prompt，原因选填 ≤200）→ `POST /orders/{id}/cancel`；`4002` 提示并自动刷新服务端最新状态。
- 模拟支付：仅 local + `PENDING_PAYMENT` 显示，二次确认后 `POST /orders/{id}/mock-pay`，成功刷新为 `PAID`。
- 越权/不存在：`2002` → 「无权查看该订单」；`3001` → 「订单不存在」，均带 traceId 与重试。

### 3.4 F8 管理端课程

- 列表：`GET /courses/manage`（教师仅本人、OPERATOR/ADMIN 全量；含 DRAFT/OFF_SHELF），关键字 + 状态筛选 + 分页。
- 表单：标题 2–128、分类必填 ≤32、难度枚举、价格（元输入→整数分，≤¥100,000.00）、简介 ≤2000、封面 ≤512 且 http(s)/站内路径、专业 ≤64、标签 ≤10 且每个 ≤16（去空白/大小写不敏感去重）；`el-form` 规则与纯函数校验**同源**，提交前双重校验。
- 乐观锁：更新携带 `version`；`5001` 显示「课程已被他人修改」+「重新加载」。
- 状态动作（`courseStatusActions`）：DRAFT/OFF_SHELF → 上架；ON_SHELF → 下架（TEACHER/OPERATOR 走 `PATCH /courses/{id}/status`，**ADMIN 走 `PATCH /admin/courses/{id}/status` 强制下架**）；均为二次确认 + 原因（≤200）并写审计；不提供状态机禁止的 DRAFT → OFF_SHELF。
- 新建成功 → `router.replace` 到编辑页（`/admin/courses/{id}/edit`），连续编辑不丢上下文。

### 3.5 F9 管理端用户/订单/审计

- 用户：`GET /admin/users`（关键字/角色/状态 + 分页）；冻结/解冻/注销按状态机给出动作（ACTIVE → 冻结/注销；FROZEN → 解冻/注销；CANCELLED 终态无动作），**二次确认 + 原因（≤200）+ `confirm: true`**；当前登录账号行显示「当前账号」且不提供自我操作。
- 订单：`GET /admin/orders`（userId/courseId/status + 分页）；「详情」跳订单详情；`PAID` 订单可退款，弹窗填写退款金额（元→分，1 ≤ 金额 ≤ 原额）与原因，`confirm: true` → `POST /admin/orders/{id}/refund`；成功后刷新并提示。
- 审计：按契约 Query 形状实现筛选（actorId/action/targetType/from/to + 分页）与表格骨架；接口返回 404/3001 时展示「接口尚未就绪」说明 + 重试，不伪造数据。**`from/to` 仅接受 ISO-8601 含偏移并做区间校验**。

---

## 4. 契约核对（对真实后端源码静态核对）

后端未启动，以下逐文件比对 `campuslearn-core` 源码，前端类型/字段/路径与之对齐（发现差异已在前端注释与本文件登记）：

| 后端实现 | 位置 | 前端对齐 |
| --- | --- | --- |
| `POST /orders` 201 + `Idempotency-Key` + `Idempotent-Replay` 头，返回 `OrderDetailVO` | `order/controller/OrderController.java` | `api/order.ts#createOrder` 返回 `{order, replayed}` |
| `GET /orders`（page/pageSize/status）、`GET /orders/{id}`、`POST /orders/{id}/cancel` | `OrderController` | `fetchOrders/fetchOrderDetail/cancelOrder` |
| `POST /orders/{orderId}/mock-pay` 仅 `@Profile("local")` | `LocalMockPayController` | `api/mockPay.ts`，local 动态导入 |
| 订单时间线为 `OrderTimelineVO(fromStatus,toStatus,reason,operatorId,createdAt)` | `order/vo/OrderTimelineVO.java` | `OrderTimelineItem` 已改为此形状（原占位的 `{status,at}` 已废弃） |
| 订单列表 `OrderSummaryVO` 无 `userId`/`expireAt` | `OrderSummaryVO` | 前端不再假设该两字段；管理端订单不展示买家 ID |
| `GET /courses/manage`（keyword/status/page/pageSize，含未上架；D-M1-12 扩展） | `CourseQueryController#manage` | `fetchManagedCourses` |
| `POST/PUT /courses`、`PATCH /courses/{id}/status`（`{status,reason,confirm}`，OFF_SHELF 需 confirm=true） | `CourseCommandController`、`CourseStatusRequest` | `createCourse/updateCourse/changeCourseStatus`，`confirm` 恒 true |
| `PATCH /admin/courses/{id}/status`（ADMIN） | `AdminCourseController` | `forceOffShelfCourse` |
| 课程状态机 DRAFT→ON_SHELF、ON_SHELF↔OFF_SHELF | `course/domain/CourseStateMachine.java` | `courseStatusActions` 只提供合法动作 |
| `GET /admin/users` → `UserVO`（脱敏，无 version） | `UserAdminController#list` | `AdminUserSummary`（含 email/phone/interestTags/updatedAt） |
| `PATCH /admin/users/{id}/status` → `UserVO`，`confirm` `@NotNull` | `AdminUserStatusRequest` | `updateUserStatus` 返回 user，`buildUserStatusRequest` 恒 `confirm:true` |
| `GET /admin/orders`（userId/courseId/status，**无 from/to**） | `AdminOrderController#list` | 前端不提供 from/to 筛选（避免无效参数） |
| `POST /admin/orders/{id}/refund`（`amountCent`,`reason`,`confirm`） | `AdminOrderController#refund`、`RefundRequest` | `refundOrder` + 退款弹窗校验 |
| **无审计查询 Controller**（全仓 grep `audit-logs` 无结果） | — | 审计页「未就绪」降级 + 重试 |
| 统一响应 `{code,message,data,traceId,errors}`、错误码表 | `common/api/ApiResponse`、`common/error/ErrorCode` | 沿用第一段 `unwrap/ApiError`，新增 4003 幂等键冲突动作映射 |

### 4.1 发现的契约缺口（需后端/计划确认）

1. **`CourseDetailVO` 未返回 `version`**，但 `CourseUpdateRequest.version` 为 `@NotNull` 且启用 `OptimisticLockerInnerInterceptor`。
   影响：前端编辑页无法获取真实版本，按 `version ?? 0` 兜底；首次更新成功后本地 `version += 1` 近似推进（与乐观锁语义一致），**若他人已修改则必然 5001**。
   建议：`CourseDetailVO` 增补 `version`（最稳）；否则提供 `GET /courses/{id}/version` 或允许服务端忽略 version。
2. **`GET /admin/audit-logs` 未注册**：审计页仅骨架 + 未就绪说明；接口上线即可直接使用（参数已按契约构造）。
3. **`AdminOrderController#list` 未实现 `from`/`to`**：前端不提供时间区间筛选，已在证据登记；契约 §10.2 需后端补齐。
4. **订单详情 `OrderDetailVO` 无 `remark` 字段**：下单备注后端已存但详情不返回，前端不展示「订单备注」以免误导演示；如需展示需 VO 增补。
5. **`OrderSummaryVO` 无 `userId`**：管理端订单列表无法显示/校对买家 ID，只能按 `userId` 筛选。

---

## 5. 新增/修改文件

```text
frontend/src/
├── api/
│   ├── types.ts              # 按真实 VO 修正订单/管理端类型；新增 CourseStatusUpdateRequest/ManagedCourseListParams/RefundRequest
│   ├── http.ts               # + apiRequestWithMeta / ApiResponseMeta / isReplayHeader（Idempotent-Replay）
│   ├── course.ts             # + fetchManagedCourses / createCourse / updateCourse / changeCourseStatus / forceOffShelfCourse
│   ├── order.ts              # createOrder→{order,replayed}；mockPayOrder 拆出到 mockPay.ts
│   ├── admin.ts              # updateUserStatus→UserVO；+ refundOrder；去掉未实现的 from/to
│   ├── mockPay.ts (新)       # local 模拟支付（仅被 local 分支动态导入）
│   └── *.spec.ts (新 4 个)   # order/course/admin/mockPay 请求形状与错误映射
├── config/
│   ├── env.ts (新)           # VITE_APP_ENV 开关 + isMockPayEnabled
│   ├── orderOptions.ts (新)  # 订单/用户状态、角色展示配置
│   └── env.spec.ts (新)
├── utils/
│   ├── pagination.ts (新)    # clampPage/clampPageSize/maxPageFor/buildPageQuery/parsePageQuery
│   ├── confirm.ts (新)       # ElMessageBox 二次确认（可选原因输入，≤200）
│   ├── money.ts              # + centToYuanPlain（表单回填可直接被 yuanToCent 解析）
│   └── pagination.spec.ts (新)
├── router/
│   ├── routes.ts             # F6–F9 路由 + /admin 重定向 + /ai 占位
│   └── routes.spec.ts (新)   # 路由 meta 角色矩阵断言
├── layouts/
│   ├── menu.ts               # 真实菜单 + activeMenuKey()
│   ├── menu.spec.ts          # 更新为 F6–F9 菜单矩阵
│   └── MainLayout.vue        # 图标/导航/阶段文案
└── views/
    ├── order/
    │   ├── Checkout.vue / OrderList.vue / OrderDetail.vue
    │   ├── checkout.ts / orderQuery.ts / orderStatus.ts
    │   └── checkout.spec.ts / orderQuery.spec.ts / orderStatus.spec.ts / CheckoutView.spec.ts / OrderDetail.spec.ts
    ├── admin/
    │   ├── adminQuery.ts / adminRules.ts + adminQuery.spec.ts / adminRules.spec.ts
    │   ├── adminPages.spec.ts          # 4 个管理端页面挂载冒烟
    │   ├── course/AdminCourseList.vue / AdminCourseForm.vue / courseFormRules.ts(+spec)
    │   ├── user/AdminUserList.vue
    │   ├── order/AdminOrderList.vue
    │   └── audit/AdminAuditLog.vue
    └── common/ComingSoonView.vue   # 改为 AI 答疑 M2 占位
```

---

## 6. 关键实现说明

### 6.1 幂等键生命周期（AC-FE-06）

| 阶段 | 行为 | 证据 |
| --- | --- | --- |
| 进入页面 | `IdempotencyKeyStore.current()` 生成 UUID v4 并展示 | `CheckoutView.spec.ts` 断言 UUID 正则 |
| 提交失败 | 不 reset，重试复用同一 Key | `idempotency.spec.ts`（复用/重置） |
| 4003 | 自动 reset 后再允许重试（同 Key 不同请求体复用必冲突） | `checkout.spec.ts` 4003 `resetKey=true` |
| 成功 | `reset()` 并立即生成新 Key | `idempotency.spec.ts`；`Checkout.vue#submit` |
| 重放响应 | `Idempotent-Replay: true` → 提示首次结果 | `http.spec.ts`（meta/isReplayHeader）、`order.spec.ts`（replayed） |

### 6.2 生产构建剔除模拟支付入口（AC-FE-07）

```ts
// OrderDetail.vue
const localMockPay = import.meta.env.VITE_APP_ENV === 'local'
  ? async (orderId) => (await import('@/api/mockPay')).mockPayOrder(orderId)
  : null
```

- `vite build` 时 `import.meta.env.VITE_APP_ENV` 被替换为 `"production"` → 三元折叠为 `null` → 动态导入分支被 Rollup 丢弃，`mockPay` chunk 不产出。
- 实测：

```text
=== grep mock-pay in dist（production build）===
（无匹配）
=== dist 文件数 ===
67
```

- 对照：拆分前（静态 import）`dist/assets/order-*.js` 中可 grep 到 `mock-pay`，拆分后消失。
- 测试环境（`VITE_APP_ENV` 未定义）同样隐藏按钮：`OrderDetail.spec.ts` 断言按钮列表不含「模拟支付」。

### 6.3 金额与分页纪律

- 金额：接口一律整数分；展示 `formatPrice`（千分位 + 两位小数）；表单元→分 `yuanToCent`（正则、禁止浮点）；回填 `centToYuanPlain`（无千分位、可被 `yuanToCent` 回读）。
- 分页：`clampPage/clampPageSize`（pageSize ≤100）、`maxPageFor`（`page*pageSize ≤10000`）在请求前拦截并提示；订单列表 URL 同步（`?status=PAID&page=2&pageSize=20`）。

### 6.4 二次确认与审计

- 用户冻结/注销、课程下架/强制下架、退款统一走 `utils/confirm.ts`（ElMessageBox，原因 ≤200）→ 请求体 `confirm: true`（后端 `@NotNull`，冻结/注销/退款还会写审计）。
- 退款与状态变更成功后刷新列表/详情，失败保留弹窗并提示后端 message + traceId。

---

## 7. 单测清单（27 文件 / 185 用例，0 skip）

| 文件 | 用例 | 覆盖点 |
| --- | --- | --- |
| `api/order.spec.ts` | 5 | 201 下单 + `Idempotency-Key` 头、`Idempotent-Replay` 识别、4001 → ApiError、列表 query 收敛、详情/取消/缺少请求体 |
| `api/course.spec.ts` | 5 | `GET /courses/manage`、创建（DRAFT）、更新携带 version、上下架 `confirm`、管理员强制下架路径 |
| `api/admin.spec.ts` | 5 | 用户列表 query、状态变更 `confirm:true` + 返回 UserVO、订单列表不含 from/to、退款请求体、审计 404→3001 |
| `api/mockPay.spec.ts` | 1 | `POST /orders/{id}/mock-pay` 路径与返回 |
| `api/http.spec.ts` | 12 | 原 9 项 + `isReplayHeader`/`apiRequestWithMeta`（status/traceId/replay） |
| `config/env.spec.ts` | 2 | 仅 `local` 展示模拟支付（production/空 为 false） |
| `utils/pagination.spec.ts` | 6 | 页码/页大小收敛、深翻页上限、URL 解析/构造、数组参数 |
| `utils/money.spec.ts` | 8 | 原 7 项 + `centToYuanPlain` 往返 |
| `utils/idempotency.spec.ts` | 4 | （沿用）UUID v4、失败复用、成功重置、不重复 |
| `views/order/checkout.spec.ts` | 8 | 4001/4003/5001/3002/2001 文案与动作、未知异常、前置校验、备注 ≤200 |
| `views/order/orderStatus.spec.ts` | 6 | 取消/模拟支付/退款可见性、时间线标题、订单标题、状态标签 |
| `views/order/orderQuery.spec.ts` | 5 | 状态解析、非法回退、URL 省略默认、API 参数 |
| `views/order/CheckoutView.spec.ts` | 1 | 组件冒烟：课程快照/¥99.00/幂等键 UUID |
| `views/order/OrderDetail.spec.ts` | 2 | 待支付渲染 + 取消入口 + 生产隐藏模拟支付；已支付无取消 |
| `views/admin/course/courseFormRules.spec.ts` | 14 | 表单规则（标题/分类/价格/封面/标签）、载荷、回填、version 兜底、状态动作与确认文案 |
| `views/admin/adminRules.spec.ts` | 8 | 用户状态动作/自我操作禁止/确认文案/confirm:true、退款金额与原因 |
| `views/admin/adminQuery.spec.ts` | 7 | 用户/订单/审计查询映射、正整数 ID、ISO-8601 校验与区间倒置 |
| `views/admin/adminPages.spec.ts` | 4 | 管理端页面冒烟：课程列表（强制下架动作）、用户列表（冻结/注销）、订单列表（退款）、审计 404 → 未就绪降级 |
| `router/routes.spec.ts` | 6 | 路由 meta 角色矩阵（下单/订单、管理课程、ADMIN 专属、/admin 重定向、/ai 占位、公开课程） |
| `layouts/menu.spec.ts` | 8 | 角色菜单矩阵 + 最长前缀高亮 |
| 其余（沿用） | 68 | response 19、authRules 10、courseQuery 13、token 7、authStore 8、guard 9、CourseCard 2 |

---

## 8. 未联调项 / 阻塞

1. **后端未启动**（本段约束：不启动后端/Redis）：所有接口调用未做真实 HTTP 往返；契约以**源码逐文件比对**为准（§4），前端不伪造成功数据。
2. **审计日志接口缺失**：`GET /api/v1/admin/audit-logs` 无 Controller（计划本周提供）。
   - 现状：页面骨架 + 筛选 + 分页 + 空态说明 +「重试查询」；接口 404/3001 时显示「未就绪」，不写入假数据。
   - 待办：后端上线后跑一次真实查询即可（前端无需改动）。
3. **课程编辑乐观锁**：`CourseDetailVO` 缺 `version`（§4.1-1）。当前 `version = detail.version ?? 0`，成功后本地 +1；**跨设备/他人修改后首次保存会 5001**（页面已提示刷新）。需后端补字段。
4. **管理端订单时间区间筛选**：后端未实现 `from/to`，前端不提供。
5. **订单备注不回显**：`OrderDetailVO` 无 `remark`，前端不在详情展示备注。
6. **E2E/截图未执行**：本机沙箱浏览器（Edge/Playwright）启动受限（第一段已登记）；本段以组件冒烟（真实挂载 + 路由 + Pinia + HTTP 桩）替代，截图留待 F11/有浏览器权限环境。
7. **管理端列表未做 URL 同步**：仅订单列表（F7）按 FE-mvp §5.5 同步 URL；管理端为操作型页面，刷新后回到默认筛选（避免带着旧分页误操作），已在此登记为有意偏离。

---

## 9. 遗留与建议（按优先级）

| # | 事项 | 建议 |
| --- | --- | --- |
| 1 | `CourseDetailVO.version` | 后端增补 `version`（或返回 `ETag`），彻底修复编辑乐观锁 |
| 2 | 审计接口 | 后端提供 `GET /admin/audit-logs`；前端已就绪 |
| 3 | 管理订单 `from/to` | 后端补齐，前端再加日期范围筛选 |
| 4 | 订单详情 `remark` | 若产品需要展示备注，VO 增补 |
| 5 | `OrderSummaryVO.userId` | 管理端订单展示买家 ID 时必需 |
| 6 | Playwright E2E | F11 在有浏览器权限的环境补：登录→列表→详情→下单→模拟支付→订单→管理端 |
| 7 | 幂等键持久化 | 当前 Key 生命周期限于页面实例（刷新后换新）；如产品要求「刷新后仍复用」可存 sessionStorage（需与服务端 24h TTL 对齐） |

---

## 10. 验收对照（本段相关）

| AC | 判据 | 结果 |
| --- | --- | --- |
| AC-FE-01 | `npm ci && type-check && build` exit 0 | ✅（§2.1/2.2/2.4） |
| AC-FE-02 | `npm run test` 0 fail / 0 skip | ✅ 27 文件 / 185 用例 |
| AC-FE-06 | 幂等键重试复用、4001 文案、分转元 | ✅ 单测 + 组件冒烟 |
| AC-FE-07 | local 支付入口可用、生产构建不含入口 | ✅ 构建期剔除 + 生产 grep 无匹配 + 测试断言隐藏 |
| AC-FE-08 | 列表/详情/取消、4002 文案 | ✅ 页面 + 单测（4002 由 `ApiError` 文案 + 刷新） |
| AC-FE-09 | 学生访问 /admin → /403；管理员可进 | ✅ `routes.spec.ts` + `guard.spec.ts` |
| AC-FE-10 | 课程新建/上下架、用户冻结、订单查询、审计 | ✅ 前四项可用；审计接口未就绪（页面骨架 + 说明） |
| AC-FE-11 | 401/403/429/500 统一提示 | ✅ 沿用第一段拦截器；新增 4003 动作映射 |
