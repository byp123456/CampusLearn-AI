# M1.7 前端（学习模块）自验证据

- 日期：2026-12-01
- 执行：前端编码 Agent（DSH 子 Agent，`fe-learning`）
- 范围：**M1.7 学习模块前端**——我的学习 `/learning`、学习详情 `/learning/:courseId`（章节目录 + 进度上报 + 学习记录 Tab）、课程详情页学习入口（enroll → 跳转）、管理端教师「学习概览」（P1）、API/类型/错误码、路由与菜单、Vitest 单测
- 前置：`docs/spec/M1.7-learning.md`、`docs/openapi/learning-v1.2-draft.yaml`、`Implements.md` §19、`AGENTS.md`、现有 `docs/evidence/FE-self3.md`（M1.6 基线 36 文件 / 233 用例）
- 写入范围：仅 `frontend/**` 与本文件；**未修改后端、根 `pom.xml`、其它 `docs/`；未执行 `git commit`；未启动后端/Redis；未新增依赖（复用现有 `node_modules`，未执行 `npm ci`）**
- 状态：**页面/组件/API/类型/单测全部完成；`npm run type-check`、`npm run test`、`npm run build` 均 exit 0（44 文件 / 299 用例，0 fail / 0 skip）**。按任务说明**不做真实联调**：接口对齐方式为「契约逐字段 + 后端源码只读比对」，页面用 Vitest 挂载 + 桩 axios adapter 验证。

---

## 1. 环境与验证方式

| 项 | 值 |
| --- | --- |
| OS | Windows 11 |
| Node / npm | v20.19.6 / 10.8.2 |
| 前端工程 | `frontend/`（Vue 3 + TS + Vite + Element Plus + Pinia + Router + Vitest） |
| 依赖 | 沿用现有 `frontend/node_modules`；**未新增任何依赖**，未执行 `npm ci`（避免影响已有 dev 进程的原生绑定） |
| 后端 | `campuslearn-core`（M1.7 已由 Lead 落地），本段**只读比对** Controller/DTO/VO，**未启动后端/Redis** |
| 测试基座 | Vitest + @vue/test-utils：页面**真实挂载**（Pinia + Router），仅桩 axios adapter / 直接单测纯函数 |
| 构建门禁 | 1.5 MB gzip（dist 全量实测 321.72 KB，占用 **20.95%**） |

### 1.1 契约静态核对（只读，未运行后端）

| 核对对象 | 结论 |
| --- | --- |
| `learning/controller/LearningController.java` | 6 个接口路径/方法与本段 `api/learning.ts` 一致：`POST /learning/courses/{courseId}/enroll`、`GET /learning/courses`、`GET /learning/courses/{courseId}`、`PUT /learning/courses/{courseId}/chapters/{chapterId}/progress`、`GET /learning/courses/{courseId}/records`、`GET /learning/continue`；query 参数名为 `status`/`recordType`/`page`/`pageSize`（前端一致） |
| `learning/controller/CourseLearningOverviewController.java` | `GET /api/v1/courses/{courseId}/learning/overview` + `@PreAuthorize(TEACHER/OPERATOR/ADMIN)`，前端路径一致 |
| `learning/dto/LearningProgressRequest.java` | `progressPercent @NotNull @Min(0) @Max(100)`、`positionSec @Min(0)`、`durationSec @Min(0) @Max(3600)`、`eventId @Size(max=64)`、`clientTs`；前端 `buildProgressPayload` 的前端侧收敛与之逐条一致 |
| `learning/vo/EnrollmentVO.java` | 8 字段（enrollmentId/courseId/courseTitle/entitlementSource/totalChapters/status/progressPercent/enrolledAt）↔ `LearningEnrollment` 一致 |
| `learning/vo/MyLearningItemVO.java` | 12 字段 ↔ `LearningCourseSummary` 一致（含 `lastChapterId/lastChapterTitle/lastStudiedAt/enrolledAt/completedAt`，可空字段按 `\| null` 处理） |
| `learning/vo/LearningCourseDetailVO.java` + `ChapterProgressVO.java` | 课程级 11 字段 + `chapters[]`（chapterId/title/sortOrder/progressPercent/status/lastPositionSec/lastStudiedAt/completedAt）↔ `LearningCourseDetail` / `LearningChapterProgress` 一致 |
| `learning/vo/ProgressReportVO.java` + `CourseProgressVO.java` | `{chapter: ChapterProgressVO, course: CourseProgressVO}` ↔ `LearningProgressResult` 一致（用响应快照刷新页面进度） |
| `learning/vo/LearningRecordVO.java` | 8 字段 ↔ `LearningRecord` 一致（chapterTitle 可空兜底 `章节 #id`） |
| `learning/vo/ContinueLearningVO.java` | 8 字段 ↔ `ContinueLearningItem`；无学习记录时 `ApiResponse.ok(null)` ↔ 前端 `Promise<ContinueLearningItem \| null>`（列表隐藏入口） |
| `learning/vo/LearningOverviewVO.java` | 6 字段 ↔ `CourseLearningOverview` 一致（P1） |
| `common/error/ErrorCode.java` | 已含 3003 未开通学习；前端 `ErrorCodes.LEARNING_NOT_ENTITLED = 3003`、文案「请先购买/开通该课程」对齐 |
| `LearningServiceImpl#parseClientTs` | 后端 `OffsetDateTime.parse(clientTs)` → Asia/Shanghai 本地时间、异常兜底 null；前端 `Date#toISOString()`（Z 结尾 ISO-8601）可被正确解析 |

> 结论：字段级无偏差，前端按冻结契约静态实现即可；真实 HTTP 往返由 Lead 侧后端任务验证，本段不重复执行（任务约束：禁止启动后端/Redis）。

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

 ✓ src/api/learning.spec.ts (9 tests)
 ✓ src/api/admin.spec.ts (6 tests)
 ✓ src/api/http.spec.ts (13 tests)
 ✓ src/utils/learningErrors.spec.ts (7 tests)
 ✓ src/api/order.spec.ts (5 tests)
 ✓ src/stores/auth.spec.ts (8 tests)
 ✓ src/views/admin/course/courseFormRules.spec.ts (14 tests)
 ✓ src/views/auth/authRules.spec.ts (10 tests)
 ✓ src/views/learning/learningProgress.spec.ts (17 tests)
 ✓ src/views/user/profileRules.spec.ts (8 tests)
 ✓ src/api/file.spec.ts (3 tests)
 ✓ src/api/user.spec.ts (2 tests)
 ✓ src/views/course/courseQuery.spec.ts (13 tests)
 ✓ src/views/order/orderQuery.spec.ts (5 tests)
 ✓ src/api/course.spec.ts (5 tests)
 ✓ src/api/response.spec.ts (19 tests)
 ✓ src/views/admin/adminRules.spec.ts (12 tests)
 ✓ src/api/mockPay.spec.ts (1 test)
 ✓ src/views/order/orderStatus.spec.ts (6 tests)
 ✓ src/api/courseDocuments.spec.ts (3 tests)
 ✓ src/views/admin/adminQuery.spec.ts (7 tests)
 ✓ src/utils/token.spec.ts (7 tests)
 ✓ src/router/guard.spec.ts (12 tests)
 ✓ src/utils/money.spec.ts (8 tests)
 ✓ src/config/env.spec.ts (2 tests)
 ✓ src/views/course/components/CourseCard.spec.ts (2 tests)
 ✓ src/components/FileUpload.spec.ts (6 tests)
 ✓ src/views/admin/course/CourseDocumentsPanel.spec.ts (1 test)
 ✓ src/views/course/CourseDetail.spec.ts (2 tests)
 ✓ src/views/order/OrderDetail.spec.ts (2 tests)
 ✓ src/views/order/CheckoutView.spec.ts (1 test)
 ✓ src/router/routes.spec.ts (8 tests)
 ✓ src/views/course/CourseDetailLearning.spec.ts (5 tests)
 ✓ src/utils/file.spec.ts (9 tests)
 ✓ src/layouts/menu.spec.ts (9 tests)
 ✓ src/views/admin/course/AdminCourseListOverview.spec.ts (2 tests)
 ✓ src/views/order/checkout.spec.ts (8 tests)
 ✓ src/views/user/ProfileView.spec.ts (6 tests)
 ✓ src/views/learning/LearningList.spec.ts (5 tests)
 ✓ src/views/learning/learningQuery.spec.ts (7 tests)
 ✓ src/utils/pagination.spec.ts (6 tests)
 ✓ src/utils/idempotency.spec.ts (4 tests)
 ✓ src/views/admin/adminPages.spec.ts (5 tests)
 ✓ src/views/learning/LearningDetail.spec.ts (9 tests)

 Test Files  44 passed (44)
      Tests  299 passed (299)
   Duration  16.86s
TEST_EXIT=0
```

> 相对 M1.6 基线（36 文件 / 233 用例）：**+8 个 spec 文件、+61 个新用例**，另有 3 个既有 spec 因「新增菜单/路由/学习守卫」**有意扩充 +5 个用例**（见 §6），合计 **44 文件 / 299 用例**，0 fail / 0 skip；M1–M1.6 的 233 个基线用例全部保留并通过。

### 2.3 `npm run build`

```text
> campuslearn-frontend@0.1.0 build
> vue-tsc --noEmit && vite build

vite v8.4.0 building client environment for production...
transforming...
✓ 1658 modules transformed.
rendering chunks...
computing gzip size...
...（片段）
dist/assets/LearningList-*.css        1.65 kB │ gzip:   0.58 kB
dist/assets/LearningDetail-*.css     27.03 kB │ gzip:   4.35 kB
dist/assets/LearningList-*.js         7.10 kB │ gzip:   3.24 kB
dist/assets/LearningDetail-*.js      43.49 kB │ gzip:  15.47 kB
dist/assets/index-*.js              323.58 kB │ gzip: 117.22 kB
dist/assets/index-*.css              56.69 kB │ gzip:   9.47 kB
✓ built in 863ms
BUILD_EXIT=0
```

### 2.4 构建产物体积（`dist/` 全量实测）

| 指标 | M1.6 基线（FE-self3） | 本次 M1.7 | 变化 |
| --- | --- | --- | --- |
| `dist/` 文件数 | 74 | **85** | +11 |
| `dist/` 原始总大小 | 880,971 B / 860.32 KB | **976,315 B / 953.43 KB** | +93.11 KB |
| `dist/` 全量 gzip | 299,169 B / 292.16 KB | **329,440 B / 321.72 KB** | +29.56 KB |
| 门禁占用（1.5 MB gzip） | 19.0% | **20.95%** | +1.95pt |

新增 chunk（路由懒加载，学习模块按需加载）：`LearningList` JS 7.10 kB / gzip 3.24 kB + CSS 1.65 kB / 0.58 kB；`LearningDetail` JS 43.49 kB / gzip 15.47 kB + CSS 27.03 kB / 4.35 kB（含 Element Plus 进度条/滑块/Tabs 等按需样式）；`learningProgress` 1.64 kB、`learningQuery` 1.90 kB、`learningErrors` 1.98 kB。主 JS `index-*.js` 323.58 kB（gzip 117.22 kB）与 M1.6 基本持平；Element Plus 仍按需引入（`components.d.ts` 自动新增 `ElProgress/ElSlider/ElInputNumber/ElTabs/ElTabPane`），未引入第二套 UI/状态库。

---

## 3. 交付内容

### 3.1 路由、菜单与页面入口

| 项 | 落点 | 说明 |
| --- | --- | --- |
| `/learning` 路由 `learning` | `router/routes.ts` | `requiresAuth: true`，roles = STUDENT/TEACHER/OPERATOR/ADMIN；`LearningList.vue` 懒加载 |
| `/learning/:courseId` 路由 `learning-detail` | `router/routes.ts` | 同上；`LearningDetail.vue` 懒加载 |
| 菜单「我的学习」 | `layouts/menu.ts` | STUDENT/TEACHER/OPERATOR/ADMIN 本人均可见，GUEST 不可见；`icon` 用 `Collection` |
| 顶部导航「我的学习」 | `layouts/MainLayout.vue` | 登录后显示；侧边栏「当前阶段」文案更新为 M1.7，页脚同步 |
| 课程详情学习入口 | `views/course/CourseDetail.vue` | 已上架课程在右侧展示「学习入口」卡片（开始学习/继续学习/登录后学习） |
| 管理端学习概览（P1） | `views/admin/course/AdminCourseList.vue` | 行内「学习概览」→ `CourseLearningOverviewDialog.vue` |

### 3.2 页面与组件

| 文件 | 功能 |
| --- | --- |
| `views/learning/LearningList.vue` | 我的学习：分页列表、状态筛选（ALL/NOT_STARTED/IN_PROGRESS/COMPLETED，同步 URL）、进度条、完成章节数、最近学习时间、行内「开始学习/继续学习/回看课程」、继续学习入口卡片（`GET /learning/continue`，`data:null` 隐藏、P1 失败静默降级）、空态「去课程广场」、错误面板含 traceId |
| `views/learning/LearningDetail.vue` | 学习详情：课程级进度 + 状态 + 完成章节；章节目录（逐章状态/进度/最近学习/上次位置）；章节选择器（`el-select` + 目录点击）；底部「学习进度（模拟上报）」面板（0–100 滑块、模拟时长 0–3600s、上报按钮、重置按钮）；学习记录 Tab（类型筛选 + 分页 + 空态/错误态）；3003 详情空态与上报错误引导、429 限流提示、401 去登录 |
| `views/learning/components/CourseLearningOverviewDialog.vue` | 课程学习概览（P1）：学习人数/完成人数/近 7 天活跃 + 完成率/平均进度进度条；加载/失败「暂不可用（P1）」空态 + 重试，不阻塞课程管理 |
| `views/course/CourseDetail.vue`（增量） | 学习入口卡片 + 已开通探活（`GET /learning/courses/{id}`，3003 → 开始学习）；点击 `POST .../enroll`（幂等）成功后 `router.push` 学习详情；3003 → 提示并引导去确认下单页；接口未就绪优雅降级；未上架不展示入口 |

### 3.3 API / 类型 / 错误码

| 文件 | 内容 |
| --- | --- |
| `api/learning.ts`（新增） | `enrollCourse`、`fetchLearningCourses`、`fetchLearningCourseDetail`、`reportChapterProgress`、`fetchLearningRecords`、`fetchContinueLearning`、`fetchCourseLearningOverview`；复用统一 `apiRequest`/`compactParams`/`ApiError`（不新造请求层） |
| `api/types.ts`（增量） | 学习枚举（`LearningStatus`/`LearningStatusFilter`/`LearningRecordType`/`EntitlementSource`）+ 13 个类型：`LearningEnrollment`/`LearningChapterProgress`/`LearningCourseSummary`/`LearningCourseDetail`/`LearningCourseListParams`/`LearningRecord`/`LearningRecordListParams`/`LearningProgressRequest`/`LearningProgressChapterSnapshot`/`LearningProgressCourseSnapshot`/`LearningProgressResult`/`ContinueLearningItem`/`CourseLearningOverview` |
| `api/errors.ts`（增量） | 新增 `LEARNING_NOT_ENTITLED = 3003` 与文案「请先购买/开通该课程」、`ApiError.isLearningNotEntitled` |
| `config/learningOptions.ts`（新增） | 学习状态/记录类型展示元信息与枚举解析（未知值兜底，不在前端自造状态） |
| `views/learning/learningQuery.ts`（新增） | 列表/记录 Tab 的 URL ↔ 查询状态映射（默认可省略、非法值收敛、`ALL` 不落 URL/不传接口） |
| `views/learning/learningProgress.ts`（新增） | 上报纯逻辑：百分比/时长/位置收敛、UUID v4 `eventId`、`clientTs`、请求体构造、**同章节 30s 节流器**、默认章节选择、节流提示文案、时长格式化 |
| `utils/learningErrors.ts`（新增） | 学习错误语义映射：3003→引导购买、6001/429→稍后重试、2002→无权查看、2001→登录、3001→返回、1001/1002→参数、网络→可重试；统一 `action` 供页面引导 |

### 3.4 关键行为约定（与契约一致）

| 主题 | 前端实现 | 服务端为准的部分 |
| --- | --- | --- |
| 进度幂等 | 上报响应 `{chapter, course}` 直接回填页面；滑块回填服务端合并后的百分比 | 唯一索引 + 单调合并（只增不减）、状态单向前进 |
| 写放大 | 同一章节 30s 内重复上报：**不再打接口**，`notifyWarning` 提示「x 秒内已上报过」；切章节互不影响 | 30s 合并窗口 + 限流 120/min（429/6001 + Retry-After） |
| 记录去重 | 每次上报生成 **UUID v4** `eventId`（36 ≤ 64 字符） | `learning_records.event_id` 唯一去重 |
| 完成状态 | 只展示服务端返回的状态；前端不可直接写 `COMPLETED` | 章节 100% → COMPLETED；全部完成 → 课程 COMPLETED，不可逆 |
| 参数边界 | 百分比 0–100、时长 0–3600、位置 ≥0 前端先收敛 | 越界 → 1001；分页非法 → 1002 |
| 错误引导 | 3003 → 去购买/课程详情；6001/429 → 稍后再试文案（带 Retry-After 秒数）；2002 → 无权查看；2001 → 去登录 | 错误码/HTTP 状态由后端裁决 |

---

## 4. 新增/调整的单测（Vitest）

### 4.1 新增 spec（8 文件 / +61 用例）

| 文件 | 用例数 | 覆盖 |
| --- | --- | --- |
| `api/learning.spec.ts` | 9 | 7 个接口的 URL/method/query/body 形状；`enroll` 无 body；列表 `ALL` 不传 `status`；records `recordType` 可选；continue `data:null`；3003→ApiError(403)/文案/traceId；429→`Retry-After` |
| `views/learning/learningProgress.spec.ts` | 17 | 百分比/时长/位置收敛；UUID v4 `eventId`（≤64、每次不同）；`clientTs` ISO；请求体构造（必填/可选/截断）；30s 节流（窗口内、窗口后、跨章节、reset、自定义窗口）；默认章节选择；节流文案；时长格式化 |
| `views/learning/learningQuery.spec.ts` | 7 | 列表 URL↔状态（默认省略、非法回退、ALL 不传接口参数）；记录 Tab 类型/分页参数 |
| `utils/learningErrors.spec.ts` | 7 | 3003/6001（含 Retry-After）/2002/2001/3001/1001/1002/网络/未知异常文案与 action |
| `views/learning/LearningList.spec.ts` | 5 | 列表渲染+进度条+继续学习入口、空态去课程广场、URL 筛选→接口参数、continue 失败静默降级、行操作按状态跳转 |
| `views/learning/LearningDetail.spec.ts` | 9 | 章节/逐章进度渲染+默认章节+记录加载；上报成功（UUID eventId + 响应快照刷新 67%/完成 2/3 章）；同章节 30s 节流只打 1 次接口；切换章节按章节节流；上报 3003 引导购买；上报 429 文案带秒数；详情 3003 空态；记录类型筛选参数；记录空态 |
| `views/course/CourseDetailLearning.spec.ts` | 5 | 未登录→登录 redirect；已开通→继续学习→enroll→学习详情；未开通 3003→引导去下单页；学习接口未就绪→不跳转；未上架不展示入口 |
| `views/admin/course/AdminCourseListOverview.spec.ts` | 2 | 学习概览入口→成功展示 5 项聚合指标；P1 失败→弹窗空态+重试 |

### 4.2 既有 spec 的有意调整（行为变化，非回归）

| 文件 | 变化 | 原因 |
| --- | --- | --- |
| `layouts/menu.spec.ts` | 8→9：角色菜单期望数组加入 `learning`，新增「我的学习对 4 类角色可见」用例 | 菜单新增「我的学习」（任务要求） |
| `router/routes.spec.ts` | 7→8：新增学习路由 path/requiresAuth/roles 断言 | 新增 `/learning`、`/learning/:courseId` |
| `router/guard.spec.ts` | 9→12：新增学习模块路由守卫矩阵（游客→登录 redirect；STUDENT/TEACHER/OPERATOR/ADMIN 放行；INTERNAL→403） | 登录守卫矩阵覆盖新路由 |
| `components.d.ts` | 自动新增 `ElProgress/ElSlider/ElInputNumber/ElTabs/ElTabPane` | `unplugin-vue-components` 构建时按需生成 |

> 其余 33 个既有 spec 文件零改动、全部通过（M1–M1.6 的 233 个基线用例无回归）。`AdminCourseList` 行内新增「学习概览」按钮后，既有 `adminPages.spec.ts` 的「编辑/强制下架」断言仍通过。

---

## 5. 验收对照（任务交付范围）

| # | 交付要求 | 落点 | 证据 |
| --- | --- | --- | --- |
| 1 | 我的学习：分页/状态筛选/进度条/继续学习/空态去课程广场 | `LearningList.vue` | `LearningList.spec.ts` 5 用例 |
| 2 | 学习详情：课程进度、章节目录+逐章进度、章节选择器、模拟上报面板（滑块+时长+eventId UUID）、30s 节流、成功刷新、3003/429 引导 | `LearningDetail.vue`、`learningProgress.ts` | `LearningDetail.spec.ts` 9 用例 + `learningProgress.spec.ts` 17 用例 |
| 3 | 学习记录 Tab：分页 + 类型筛选 | `LearningDetail.vue`（records tab） | `LearningDetail.spec.ts`（记录渲染/筛选/空态） |
| 4 | 课程详情入口：开始学习/继续学习（enroll → 跳转；3003 引导购买；免费课直接开学） | `CourseDetail.vue` | `CourseDetailLearning.spec.ts` 5 用例 |
| 5 | 教师概览（P1）：管理端入口/弹窗 + 未就绪优雅空态 | `AdminCourseList.vue`、`CourseLearningOverviewDialog.vue` | `AdminCourseListOverview.spec.ts` 2 用例 |
| 6 | 路由与菜单：`/learning`、`/learning/:courseId` 登录守卫；菜单 4 角色可见 | `routes.ts`、`menu.ts`、`MainLayout.vue` | `routes.spec.ts`、`guard.spec.ts`、`menu.spec.ts` |
| 7 | API/类型：`api/learning.ts` + 学习类型 + 复用统一 http/错误处理 | `api/learning.ts`、`api/types.ts`、`api/errors.ts` | `api/learning.spec.ts` 9 用例 |
| 8 | 单测：API 形状、节流/eventId、3003/6001/429 文案、筛选参数、守卫矩阵、页面冒烟 | 8 个新 spec | 见 §4.1 |
| 9 | `type-check && test && build` 全绿 + 证据 | 本文件 §2 | 三条命令 exit 0；299 tests；gzip 321.72 KB |

---

## 6. 遗留与边界（显式登记）

1. **未做真实 HTTP 联调**（任务约束：后端可能仍在编译，禁止启动后端/Redis）。本段以「契约逐字段 + 后端源码只读比对 + 组件级桩 adapter」验证；真实往返由 Lead 侧后端 E2E 负责。若后端字段后续微调，需按新 VO 同步 `api/types.ts` 并重跑本段单测。
2. **P1 接口就绪差异**：`GET /learning/continue` 与 `GET /courses/{id}/learning/overview` 失败/未实现时——列表页「继续学习」入口静默隐藏，概览弹窗展示「学习概览暂不可用（P1）」空态 + 重试；不阻塞 M1.7 主闭环（D-L-10）。
3. **课程详情探活请求**：为区分「开始/继续学习」，已登录用户浏览已上架课程详情时会额外 `GET /learning/courses/{id}`；3003 视为未开通正常渲染，其它错误静默降级。若后续课程详情 VO 增加 `enrolled` 标记，可省去该探活请求（登记为体验优化项，不影响正确性）。
4. **模拟学习面板**：当前无真实播放器/心跳（spec §3.2 明确视频播放器不在本期）；M2+ 接入播放器时按服务端 30s 合并窗口发送心跳、复用 `buildProgressPayload`/节流器。
5. **学习记录只增不删**：前端不提供删除入口（D-L-07），与契约一致。
6. **AI 边界**：学习链路前端未调用任何 AI/推荐接口（AGENTS §5.6），模块间只走 `/learning` 与课程概览接口。
7. 本段**未新增依赖/未改 vite 配置**；构建门禁 1.5 MB gzip 占用 20.95%，仍有余量。
8. 未修改 `order` 模块、未触碰 RED-04；未执行 `git commit`。

---

## 7. 写入文件清单（`git status --short`）

```text
# 修改（frontend/**）
M frontend/components.d.ts                      # unplugin 自动生成（+5 组件）
M frontend/src/api/errors.ts                    # +3003 错误码/文案/isLearningNotEntitled
M frontend/src/api/types.ts                     # +学习枚举与 9 个类型
M frontend/src/layouts/MainLayout.vue           # 顶部「我的学习」/图标/阶段文案/页脚
M frontend/src/layouts/menu.ts                  # +「我的学习」菜单
M frontend/src/layouts/menu.spec.ts             # 角色菜单期望 + 新用例
M frontend/src/router/routes.ts                 # +/learning、/learning/:courseId
M frontend/src/router/routes.spec.ts            # +学习路由断言
M frontend/src/router/guard.spec.ts             # +学习守卫矩阵
M frontend/src/views/course/CourseDetail.vue    # +学习入口（探活/enroll/3003 引导）
M frontend/src/views/admin/course/AdminCourseList.vue  # +「学习概览」入口/弹窗

# 新增（frontend/**）
?? frontend/src/api/learning.ts
?? frontend/src/api/learning.spec.ts
?? frontend/src/config/learningOptions.ts
?? frontend/src/utils/learningErrors.ts
?? frontend/src/utils/learningErrors.spec.ts
?? frontend/src/views/course/CourseDetailLearning.spec.ts
?? frontend/src/views/admin/course/AdminCourseListOverview.spec.ts
?? frontend/src/views/learning/                      # LearningList/LearningDetail/learningQuery/
                                                     # learningProgress + components/CourseLearningOverviewDialog
                                                     # + 4 个 spec（learningQuery/learningProgress/LearningList/LearningDetail）
?? docs/evidence/FE-learning-self.md                 # 本文件（唯一 docs 写入）

# 未触碰：campuslearn-core/**、pom.xml、其它 docs/**、logs/**；未 git commit
```
