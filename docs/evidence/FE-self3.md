# M1.6 前端（个人资料 / 角色权限 / 文件上传 / 课程资料）自验证据

- 日期：2026-12-01
- 执行：前端编码 Agent（DSH 子 Agent）
- 范围：**M1.6 前端**——个人信息页 `/me`、管理端角色管理、通用文件上传组件（阿里云 OSS 契约）、课程封面上传、课程预览文档（管理端维护 + 学生端展示）、对应 API 层与单测
- 前置：`AGENTS.md`、`docs/spec/FE-mvp.md`、`docs/plan/FE-tdd.md`、`Implements.md`（§1.6 幂等、§3.5 资料、§14 错误码）、`docs/evidence/FE-self2.md`（F1–F9 基线）
- 写入范围：仅 `frontend/**` 与本文件；未修改后端、根 `pom.xml`、其它 `docs/`；未执行 `git commit`；未启动后端/Redis
- 状态：**页面/组件/API/单测全部完成；`npm run type-check`、`npm run test`、`npm run build` exit 0**。后端按任务说明已真实 E2E 验证；本证据中的接口对齐为**只读比对后端源码 + 组件测试**，未做真实 HTTP 往返。`/ai` 占位页语义未改动，原有 185 个用例无回归。

---

## 1. 环境与验证方式

| 项 | 值 |
| --- | --- |
| OS | Windows 11 |
| Node / npm | v20.19.6 / 10.8.2 |
| 依赖 | 沿用现有 `frontend/node_modules`（本次未新增依赖，未执行 `npm ci`，避免影响现有 dev 进程的原生绑定） |
| 前端端口 | 5173（`vite.config.ts` 代理 `/api` → `http://127.0.0.1:8080`；本段未启动后端） |
| 后端 | `campuslearn-core`（M1.6 已实现），本段**只读比对** Controller/VO/DTO/Service，未运行 |
| 测试基座 | Vitest + @vue/test-utils（组件测试真实挂载，仅桩 axios adapter / API 模块） |

后端契约静态核对文件（只读）：

- `common/file/controller/FileController.java`、`common/file/service/FileService.java`、`common/file/vo/FileVO.java`
- `user/controller/UserController.java`、`user/dto/UpdateProfileRequest.java`、`user/service/UserService.java`
- `user/controller/UserAdminController.java`、`user/dto/AdminUserRoleRequest.java`、`user/service/UserAdminService.java`
- `course/controller/CourseDocumentController.java`、`course/service/CourseDocumentService.java`、`course/vo/CourseDocumentVO.java`、`course/dto/AddCourseDocumentRequest.java`

---

## 2. 验证命令与回显

均在 `C:\Users\byp\Desktop\CampusLearn AI\frontend` 下执行。

### 2.1 `npm run type-check`

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

TYPECHECK_EXIT=0
```

### 2.2 `npm run test`

```text
> campuslearn-frontend@0.1.0 test
> vitest run

 RUN  v4.1.12 C:/Users/byp/Desktop/CampusLearn AI/frontend

 ✓ src/views/course/courseQuery.spec.ts (13 tests)
 ✓ src/views/user/profileRules.spec.ts (8 tests)
 ✓ src/views/admin/adminQuery.spec.ts (7 tests)
 ✓ src/views/admin/course/courseFormRules.spec.ts (14 tests)
 ✓ src/api/order.spec.ts (5 tests)
 ✓ src/api/http.spec.ts (13 tests)
 ✓ src/api/admin.spec.ts (6 tests)
 ✓ src/stores/auth.spec.ts (8 tests)
 ✓ src/api/response.spec.ts (19 tests)
 ✓ src/utils/pagination.spec.ts (6 tests)
 ✓ src/views/order/checkout.spec.ts (8 tests)
 ✓ src/layouts/menu.spec.ts (8 tests)
 ✓ src/api/course.spec.ts (5 tests)
 ✓ src/views/auth/authRules.spec.ts (10 tests)
 ✓ src/api/file.spec.ts (3 tests)
 ✓ src/router/guard.spec.ts (9 tests)
 ✓ src/views/admin/adminRules.spec.ts (12 tests)
 ✓ src/utils/money.spec.ts (8 tests)
 ✓ src/views/order/orderQuery.spec.ts (5 tests)
 ✓ src/api/courseDocuments.spec.ts (3 tests)
 ✓ src/views/order/orderStatus.spec.ts (6 tests)
 ✓ src/utils/idempotency.spec.ts (4 tests)
 ✓ src/utils/token.spec.ts (7 tests)
 ✓ src/api/user.spec.ts (2 tests)
 ✓ src/api/mockPay.spec.ts (1 test)
 ✓ src/config/env.spec.ts (2 tests)
 ✓ src/utils/file.spec.ts (9 tests)
 ✓ src/views/course/components/CourseCard.spec.ts (2 tests)
 ✓ src/components/FileUpload.spec.ts (6 tests)
 ✓ src/views/admin/course/CourseDocumentsPanel.spec.ts (1 test)
 ✓ src/views/course/CourseDetail.spec.ts (2 tests)
 ✓ src/views/order/OrderDetail.spec.ts (2 tests)
 ✓ src/views/order/CheckoutView.spec.ts (1 test)
 ✓ src/router/routes.spec.ts (7 tests)
 ✓ src/views/user/ProfileView.spec.ts (6 tests)
 ✓ src/views/admin/adminPages.spec.ts (5 tests)

 Test Files  36 passed (36)
      Tests  233 passed (233)
   Duration  13.32s
TEST_EXIT=0
```

> 相对 M1.5 基线（27 文件 / 185 用例）：**+9 个 spec 文件、+48 个用例**，0 fail / 0 skip；`/ai`、F6–F9 原用例全部保留并通过。

### 2.3 `npm run build`

```text
> campuslearn-frontend@0.1.0 build
> vue-tsc --noEmit && vite build

vite v8.4.0 building client environment for production...
transforming...
✓ 1636 modules transformed.
rendering chunks...
computing gzip size...
dist/index.html                             0.67 kB │ gzip:   0.46 kB
（其余 chunk 省略，见 2.4）
✓ built in 992ms
BUILD_EXIT=0
```

### 2.4 构建产物体积（`dist/` 全量实测）

| 指标 | 数值 |
| --- | --- |
| `dist/` 文件数 | **74**（44 × JS + 28 × CSS + `index.html` + `favicon.svg`） |
| `dist/` 原始总大小 | **880,971 bytes / 860.32 KB** |
| `dist/` 全量 gzip | **299,169 bytes / 292.16 KB**（门禁 1.5 MB，占用约 19%） |
| 主 JS `index-*.js` | 320,790 bytes（gzip 116.32 KB） |
| 主 CSS `index-*.css` | 56,698 bytes（gzip 约 9.48 KB） |
| 本次新增页面/组件 chunk | `ProfileView` 14.98 KB · `AdminCourseForm` 19.83 KB（含文档面板）· `FileUpload` 22.72 KB · `CourseDetail` 8.90 KB · `AdminUserList` 10.59 KB |

体积控制延续 F1–F9 方案：路由懒加载 + Element Plus 按需引入（`components.d.ts` 新增 `ElUpload`，构建时由 `unplugin-vue-components` 自动生成），未引入第二套 UI/状态库。

### 2.5 改动范围

`git status --short` 显示改动全部位于 `frontend/**`（16 个修改文件 + 新增文件），本文件为唯一 `docs/` 写入；未触碰 `campuslearn-core/`、`pom.xml`、其它 `docs/`，未提交 commit。

---

## 3. 交付内容

### 3.1 页面、路由与入口

| 页面 | 路由名 / 路径 | 权限 | 文件 |
| --- | --- | --- | --- |
| 个人资料 | `profile` `/me` | 登录用户（不限制角色） | `views/user/ProfileView.vue` |
| 管理端用户（角色管理） | `admin-users` `/admin/users` | ADMIN | `views/admin/user/AdminUserList.vue` |
| 管理端课程新建/编辑（封面上传） | `admin-course-new` / `admin-course-edit` | TEACHER/OPERATOR/ADMIN | `views/admin/course/AdminCourseForm.vue` |
| 课程预览文档面板 | 嵌入课程编辑页 | 同上（后端再校验本人课程） | `views/admin/course/CourseDocumentsPanel.vue` |
| 学生课程详情（文档列表） | `course-detail` `/courses/:id` | GUEST+ | `views/course/CourseDetail.vue` |

- **用户菜单入口**：`layouts/MainLayout.vue` 的登录用户下拉菜单新增「个人资料」（command=`profile`），保留退出登录；侧边菜单 `MENU_ITEMS` 未改，`menu.spec.ts` 原有 8 个用例仍通过。
- **路由守卫**：`/me` 仅 `requiresAuth: true`，不限制角色；`routes.spec.ts` 新增断言。
- `/ai` 占位页未改动。

### 3.2 个人信息页 `/me`

- **基础资料**：头像（`AVATAR`）、昵称、用户名、邮箱、专业、兴趣标签；表单规则镜像后端（用户名 `^[a-zA-Z0-9_]{4,32}$`、邮箱格式、昵称 ≤32、专业 ≤64、标签 ≤10 个且每个 ≤16）。
- **头像**：复用通用 `FileUpload`，上传成功回填 `avatarUrl`，点击「保存资料」后随 `PUT /users/me` 提交。
- **当前密码**：仅当用户名发生变化或填写新邮箱时出现输入框；未填写时前端拦截（不发请求）。邮箱响应为脱敏值（`al***@example.com`），**不回填、不可编辑脱敏串**，输入框留空表示不修改。
- **资料保存**：仅提交变化字段；成功用返回的 VO 重置表单并 `auth.applyProfile(updated)` 刷新 auth store（昵称/角色即时生效，不额外发 `GET /users/me`）。
- **密码修改独立卡片**：当前密码 / 新密码 / 确认新密码；校验 8–64 位且含大小写字母与数字、两次一致、不得与当前密码相同。
- **密码修改成功**：服务端已吊销全部会话，前端**不调用 `/auth/logout`**（旧 token 已失效），直接 `auth.clear()` 清本地会话并 `router.replace({ name: 'login' })`；提示「密码已修改，请使用新密码重新登录」。
- **错误文案**：
  - `2001` → 「当前密码错误，请重新输入」；
  - `4001` → 「用户名或邮箱已被占用，请更换后重试」；
  - `1001` → 服务端 message + `errors[]` 字段明细；
  - `5001` → 「资料已被修改，请刷新页面后重试」；
  - `traceId` 在资料卡片/密码卡片的错误块中展示。

### 3.3 管理端角色管理

- `/admin/users` 角色列改为标签展示（ADMIN 红色、其余中性色）。
- 操作列新增「改角色」：
  - **当前登录账号**：按钮 `disabled`，`title` 提示「不能修改当前登录账号的角色（后端 403/2002）」，并保留「当前账号」标签与页面说明；
  - 其他用户：打开 `el-dialog`，含目标角色下拉（仅 `STUDENT/TEACHER/OPERATOR/ADMIN`，不含 `GUEST/INTERNAL`）、原因 textarea（≤200，写入审计）、**显式勾选确认**（未勾选不可提交）。
- 提交调用 `PATCH /api/v1/admin/users/{userId}/role`，body `{ role, reason?, confirm: true }`；成功后提示并 `load()` 刷新列表；`2002`（不能改自己）单独展示文案；其他错误展示后端 message + traceId。
- 同角色不下发请求（提示「目标角色与当前角色相同，无需修改」）；后端仍具幂等能力。

### 3.4 通用上传组件 `components/FileUpload.vue`

- 基于 Element Plus `el-upload`，**自定义 `http-request`** 调 `POST /api/v1/files`（multipart：`file` + `bizType`），复用统一 axios 封装（自动带 token、统一错误映射、60s 上传超时）。
- Props：`bizType`（必填）、`modelValue`（URL，v-model）、`fileId`（v-model:file-id）、`accept`、`maxSizeMB`、`variant`（avatar/image/document）、`hint`；事件：`update:modelValue`、`update:fileId`、`uploaded`、`cleared`。
- 本地校验顺序与后端 `FileService` 一致：**空文件 → 扩展名 → 大小**：
  - `AVATAR`/`COURSE_COVER`：jpg/jpeg/png/webp/gif，≤5MB；
  - `COURSE_DOC`：pdf/md/markdown/docx/pptx/txt，≤20MB；
  - 失败给出明确文案，不发起请求。
- 状态：上传中（百分比进度条）、成功（图片预览 / 文件名 + 打开链接）、失败（错误文案 + 「重试」，重试时重新走本地校验，不会绕过大小/类型限制）、移除（清空 URL/fileId）。
- 使用位置：`/me` 头像、`AdminCourseForm` 课程封面、`CourseDocumentsPanel` 课程文档。

### 3.5 课程封面与预览文档

- **封面**：`AdminCourseForm` 的「课程封面」使用 `FileUpload`（`COURSE_COVER`，image 预览），上传成功自动写入 `form.coverUrl`；保留 URL 输入框便于手动修正；保存课程时按原有 `POST/PUT /courses` 的 `coverUrl` 提交。
- **管理端文档面板**（课程编辑页）：
  1. `FileUpload`（`COURSE_DOC`）先上传文件；
  2. 自动以原文件名（去扩展名）填标题、按现有最大 `sortOrder + 1` 填排序；
  3. 点击「添加文档」调用 `POST /courses/{courseId}/documents`，body `{fileId,title,sortOrder}`；
  4. 列表调用公开 `GET /courses/{courseId}/documents`，按 sortOrder 展示；删除前二次确认，调用 `DELETE /courses/{courseId}/documents/{documentId}`，成功后刷新列表；
  5. 列表展示文档类型（PDF/文本/Word/PPT）、大小、`documentId`、打开链接与预览能力标签。
- **学生课程详情**：课程详情加载后异步拉取文档；有数据时展示「课程资料」区块（PDF/文本标记「浏览器可预览」→「打开预览」，Word/PPT 标记「下载后查看」→「下载资料」）；全部链接 `target="_blank" rel="noopener noreferrer"`；文档为空或接口失败时不渲染/不阻塞课程详情。
- 课程文档列表接口对未上架课程返回 `3002`，前端按空列表降级（课程详情本身也会先展示 3002 错误态）。

### 3.6 API 与类型

| 文件 | 内容 |
| --- | --- |
| `api/file.ts`（新增） | `uploadFile(file,bizType,{onProgress})`：FormData `file`+`bizType`，`POST /files`，60s 超时，上传进度；`FILE_UPLOAD_TIMEOUT_MS` |
| `api/courseDocuments.ts`（新增） | `fetchCourseDocuments` / `addCourseDocument` / `deleteCourseDocument` |
| `api/admin.ts`（扩展） | `updateUserRole(userId,{role,reason?,confirm:true})` → `PATCH /admin/users/{id}/role` |
| `api/user.ts` | 复用现有 `fetchCurrentUser` / `updateCurrentUser`（类型扩展后即支持用户名/邮箱/密码修改） |
| `api/types.ts`（扩展） | `FileBizType`、`FileVO`、`CourseDocumentVO`、`CreateCourseDocumentRequest`、`AssignableRole`/`ASSIGNABLE_ROLES`、`AdminUserRoleRequest`；`UpdateProfileRequest` 增加 `username/email/currentPassword/newPassword` |
| `utils/file.ts`（新增） | 扩展名/文件大小/种类/预览能力/上传校验/上传错误文案等纯函数 |
| `views/user/profileRules.ts`（新增） | 资料/密码表单规则、差异载荷、2001/4001/1001 错误文案映射 |
| `views/admin/adminRules.ts`（扩展） | 可授予角色选项、自我角色限制、同角色校验、角色请求构造 |

统一错误处理完全复用 `api/http.ts`（`ApiError` + `toApiError`）；未新增错误码。

### 3.7 401「当前密码错误」的特殊处理（M1.6 关键点）

后端 `UserService.applyCredentials` 对当前密码错误返回 **HTTP 401 + code 2001 + message「当前密码错误」**，与 token 失效共用同一状态码。原拦截器会把任何非登录接口的 401 都清 session + 跳登录，导致用户看不到「当前密码错误」文案。

本段在 `api/http.ts` 增加：

```ts
export const CURRENT_PASSWORD_ERROR_MESSAGE = '当前密码错误'
export function isCurrentPasswordVerificationError(error: ApiError): boolean {
  return error.code === ErrorCodes.UNAUTHORIZED &&
    error.message.trim() === CURRENT_PASSWORD_ERROR_MESSAGE
}
```

拦截器仅在「非登录/注册接口、且不是当前密码校验失败」时清 session + 跳登录；`http.spec.ts` 新增用例验证 `PUT /users/me` 的该错误**不清 token、不触发跳转**。该方案依赖后端固定文案，已登记为遗留项（见 §7）。

---

## 4. 契约核对（前端调用 ↔ 后端源码）

| 能力 | 前端调用 | 后端实现（只读核对） | 结果 |
| --- | --- | --- | --- |
| 文件上传 | `POST /files`，multipart `file` + `bizType`（AVATAR/COURSE_COVER/COURSE_DOC），60s 超时 | `FileController#upload`、`FileService#upload`；`FileVO(fileId,fileKey,url,originalName,contentType,sizeBytes,bizType)` | ✅ 字段/限制/权限错误 1001/2002 对齐 |
| 当前用户 | `GET /users/me` | `UserController#me` → `UserVO`（email/phone 脱敏） | ✅ 沿用 |
| 更新资料 | `PUT /users/me`，`username/email/currentPassword/newPassword` 可选 | `UpdateProfileRequest`（用户名正则、邮箱、密码正则、currentPassword）；`UserService` 在改用户名/邮箱/密码时校验当前密码（2001）、唯一性（4001）、改密后 `revokeAll` | ✅ 对齐；前端不提交脱敏 email |
| 修改角色 | `PATCH /admin/users/{userId}/role`，`{role,reason?,confirm:true}` | `UserAdminController#changeRole`；`AdminUserRoleRequest`；`UserAdminService#changeRole`（不能改自己 2002、同角色幂等、改后 revokeAll + 审计） | ✅ 对齐；ADMIN 专属 |
| 文档列表 | `GET /courses/{courseId}/documents` | `CourseDocumentController#list` → `CourseDocumentVO[]`；复用课程可见性（未上架 3002） | ✅ |
| 新增文档 | `POST /courses/{courseId}/documents`，`{fileId,title,sortOrder}` | `AddCourseDocumentRequest`（fileId @NotNull、title 1–128、sortOrder ≥0）；教师本人课程/运营/管理员 | ✅ |
| 删除文档 | `DELETE /courses/{courseId}/documents/{documentId}` | `CourseDocumentController#delete`；教师本人/运营/管理员 | ✅ |
| 课程封面 | 先传 `COURSE_COVER` 得 URL，再随 `POST/PUT /courses` 提交 `coverUrl` | `CourseCreateRequest.coverUrl` ≤512 | ✅ |

---

## 5. 新增/修改的单测

| 文件 | 用例数 | 覆盖点 |
| --- | --- | --- |
| `api/file.spec.ts`（新） | 3 | `POST /files` multipart 字段 `file`/`bizType`、AVATAR/COURSE_DOC 形状、60s 超时、进度百分比 |
| `api/courseDocuments.spec.ts`（新） | 3 | 文档列表 GET、新增 POST body、删除 DELETE 路径 |
| `api/user.spec.ts`（新） | 2 | `GET /users/me`、`PUT /users/me` 完整提交用户名/邮箱/密码字段 |
| `api/admin.spec.ts`（+1） | 6 | 角色变更 `PATCH /admin/users/{id}/role`，`confirm=true`、返回角色 |
| `api/http.spec.ts`（+1） | 13 | 401「当前密码错误」不清 token、不跳转 |
| `utils/file.spec.ts`（新） | 9 | 扩展名/大小格式化/种类/预览能力、图片 5MB/文档 20MB 校验、403/401/1001 上传文案 |
| `components/FileUpload.spec.ts`（新） | 6 | bizType 透传、上传成功 emit url/fileId、超 5MB 与错误类型不发请求、COURSE_DOC 允许 pdf、失败重试、已有 URL 渲染链接 |
| `views/user/profileRules.spec.ts`（新） | 8 | 脱敏邮箱不回填、资料/密码规则、差异载荷、当前密码触发条件、2001/4001/1001 文案 |
| `views/user/ProfileView.spec.ts`（新） | 6 | 资料渲染、保存刷新 auth store、用户名修改需当前密码、2001 文案与 traceId、密码修改后清会话跳登录、密码不一致不发请求 |
| `views/course/CourseDetail.spec.ts`（新） | 2 | 学生端课程资料列表渲染（PDF 预览 / Word 下载、链接 href/target）、无文档不渲染区块 |
| `views/admin/course/CourseDocumentsPanel.spec.ts`（新） | 1 | 管理端文档列表渲染、类型/预览标签、打开链接 |
| `views/admin/adminRules.spec.ts`（+4） | 12 | 可授予角色白名单、不能改自己、同角色无需修改、`confirm=true`/原因截断 |
| `views/admin/adminPages.spec.ts`（+1） | 5 | 用户列表角色列/改角色按钮、**当前账号改角色按钮 disabled** |
| `router/routes.spec.ts`（+1） | 7 | `/me` 需要登录且不限角色 |

> 合计新增 48 个用例（185 → 233），36 个测试文件全部通过。

---

## 6. 验收对照（本段）

| 交付项 | 结果 |
| --- | --- |
| 个人信息页 `/me`（头像/昵称/用户名/邮箱/专业/兴趣标签、当前密码、密码卡片、强制登出、2001/4001/1001、auth store 刷新、用户菜单入口） | ✅ 页面 + 6 个组件用例 + 8 个规则用例 |
| 管理端角色管理（角色列、弹窗下拉/原因/confirm、不能改自己禁用、成功刷新） | ✅ 页面 + 6 个 API/规则/页面用例 |
| 通用 `FileUpload`（自定义 `http-request`、bizType、accept、maxSizeMB、url/fileId、上传中/失败/重试） | ✅ 组件 + 9 个工具/6 个组件用例 |
| 管理端课程封面（上传预览 + 保存 coverUrl） | ✅ `AdminCourseForm` 已接入（无独立组件测试，复用 FileUpload/表单规则测试） |
| 管理端课程文档（先传文件再 POST、列表、删除） | ✅ `CourseDocumentsPanel` + 3 个 API/1 个列表用例 |
| 学生课程详情文档（新窗口、PDF/文本预览提示） | ✅ `CourseDetail` + 2 个组件用例 |
| API 层（file/courseDocuments/types/admin role） | ✅ 4 个 API spec |
| `npm run type-check && npm run test && npm run build` | ✅ 全部 exit 0，233 tests / 36 files |
| `docs/evidence/FE-self3.md` | ✅ 本文件 |
| 原 185 用例不回归、`/ai` 语义不变 | ✅ 233 全绿，`/ai` 路由/meta/占位页未改 |

---

## 7. 未联调项 / 遗留风险

1. **未启动后端/Redis，未做真实 HTTP 联调**（任务约束）：上传、资料、角色、课程文档均以**后端源码静态核对 + 组件测试（桩 API）**验证；后端已由后端任务真实 E2E 验证。待后端启动后建议补一轮真实 smoke：
   - `AVATAR` 上传成功、学员上传 `COURSE_COVER`/`COURSE_DOC` 返回 403（2002）；
   - 头像 5MB/文档 20MB 边界、非法扩展名 1001；
   - `PUT /users/me` 错误当前密码 2001、用户名/邮箱重复 4001、资料保存成功后 `GET /users/me` 一致；
   - 改密成功后旧 token 请求返回 401，前端已登出；
   - 角色变更成功后目标用户旧 token 失效；修改自己被 403（2002）；
   - 课程文档 `POST/GET/DELETE` 与未上架 3002。
2. **401/2001 依赖后端固定文案「当前密码错误」**：当前拦截器按 message 区分「当前密码校验失败」与「token 失效」。若后端修改该文案，需同步调整 `CURRENT_PASSWORD_ERROR_MESSAGE`；更稳妥的长期方案是后端为「当前密码错误」使用独立业务码，或前端提供请求级 `skipAuthRedirect` 配置。
3. **OSS 公共读/HTTPS URL**：前端仅原样展示/打开后端返回 URL，未校验 Bucket 策略、HTTPS 证书或防盗链；若 Bucket 非公共读，图片/文档会打不开（需运维确认）。
4. **`UserVO` 无 `version`**：资料更新未携带乐观锁版本（与 FE-self2 的 `CourseDetailVO.version` 同类问题）；并发修改由服务端/后续字段补齐，当前 `5001` 文案已兜底。
5. **docx/pptx 无页内预览**：按契约使用公开直链，浏览器通常下载后查看；未集成 Office/PDF 预览器（本期 out of scope）。
6. **未执行浏览器 E2E/截图**：本机未启动浏览器自动化；以真实挂载 + HTTP 桩的组件测试替代，截图留待有浏览器权限的环境（与 FE-self2 一致）。
7. **`npm ci` 未执行**：本次未新增/变更依赖，沿用现有 `node_modules`；`components.d.ts` 的 `ElUpload` 已由构建重新生成。若在干净环境复核，需先 `npm ci`（本机若有遗留 `npm run dev` 占用 rolldown 原生绑定，先停止再安装）。
8. **管理端列表未做 URL 同步**：沿用 F9 的页面内筛选（操作型页面），刷新回默认筛选，属既定偏离。

---

## 8. 本次写入文件清单

**新增（frontend）**

- `frontend/src/api/file.ts` / `file.spec.ts`
- `frontend/src/api/courseDocuments.ts` / `courseDocuments.spec.ts`
- `frontend/src/api/user.spec.ts`
- `frontend/src/components/FileUpload.vue` / `FileUpload.spec.ts`
- `frontend/src/utils/file.ts` / `file.spec.ts`
- `frontend/src/views/user/ProfileView.vue` / `ProfileView.spec.ts` / `profileRules.ts` / `profileRules.spec.ts`
- `frontend/src/views/admin/course/CourseDocumentsPanel.vue` / `CourseDocumentsPanel.spec.ts`
- `frontend/src/views/course/CourseDetail.spec.ts`

**修改（frontend）**

- `frontend/components.d.ts`（`ElUpload` 按需声明，构建自动生成）
- `frontend/src/api/types.ts`、`api/admin.ts`、`api/admin.spec.ts`、`api/http.ts`、`api/http.spec.ts`
- `frontend/src/stores/auth.ts`（`applyProfile`）
- `frontend/src/router/routes.ts`、`routes.spec.ts`
- `frontend/src/layouts/MainLayout.vue`（用户菜单「个人资料」）
- `frontend/src/views/admin/adminRules.ts`、`adminRules.spec.ts`、`adminPages.spec.ts`
- `frontend/src/views/admin/user/AdminUserList.vue`（角色列/角色弹窗）
- `frontend/src/views/admin/course/AdminCourseForm.vue`（封面上传 + 文档面板）
- `frontend/src/views/course/CourseDetail.vue`（课程资料列表）

**证据**

- `docs/evidence/FE-self3.md`（本文件）

---

## 9. 结论

M1.6 前端四项能力（个人信息、角色管理、通用上传、课程图片/预览文档）已完成；API 形状与已实现后端源码一致，`/me` 的 401/2001 特例已处理并有回归用例。`type-check`、`233` 个单测、生产构建全部 exit 0，构建产物 gzip 约 **292 KB**（门禁 1.5 MB）。未联调项已在 §7 明确登记，待后端/浏览器环境补齐真实 HTTP 与截图证据。
