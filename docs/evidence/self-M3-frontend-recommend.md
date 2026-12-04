# M3 T3.9 前端推荐自验证据（推荐区块 / 相关课程 / 曝光点击上报）

- 日期：2026-12-04
- 执行：前端编码 Agent（DSH 子 Agent，M3 T3.9）
- 范围：**M3 推荐前端**——课程中心「为你推荐」（scene=HOME）、课程详情「相关课程」（scene=COURSE_DETAIL）、曝光/点击上报（REC-04 客户端侧）、API/类型/队列、Vitest 单测与构建
- 前置：`docs/spec/M3-recommend.md` v0.1 §9/§10、D-M3-07（G1 已批准）；`docs/plan/M3-tdd.md` T3.9；`Implements.md` v1.5 §7.1/§7.2；现有前端基线 **55 文件 / 404 用例**（`npm run test` 实测）
- 写入范围：仅 `frontend/**` + 本文件；**未修改后端/契约/其它文档；未执行 `git commit`；未启动后端/Redis；未新增依赖**（沿用现有 `node_modules`）
- 状态：**API + 组件 + 两处嵌入 + 单测完成；`npm run type-check` / `npm run test` / `npm run build` 均 exit 0；生产构建无 `mock-pay` 模块**。按任务约束全程用 mock（桩 axios adapter / `vi.mock`），不依赖后端已启动。

---

## 1. 契约静态核对（只读）

后端推荐模块由并行任务实现（`campuslearn-core/.../recommend/**`，本段**只读比对**，未修改、未运行）。字段级核对结论：

| 契约 | 前端实现 | 后端现状（只读） | 结论 |
| --- | --- | --- | --- |
| §7.1 `GET /api/v1/recommendations` | `getRecommendations()` → `GET /recommendations`，`params: {scene, courseId?, limit}` | `RecommendController` `@RequestMapping("/api/v1/recommendations")`，`scene`/`courseId`/`limit(default 5)` | 路径/参数名一致 |
| §7.1 scene 枚举 | `RECOMMEND_SCENES = HOME/COURSE_DETAIL/LEARNING` | `RecommendScene` 同名同序；非法值 1001 | 一致 |
| §7.1 reasonType 枚举 | `RULE_TAG/RULE_HOT/SIMILAR_COURSE/ITEM_CF/LLM_EXPLAIN` | `ReasonType` 同 5 值（M3 只用前 3） | 一致 |
| §7.1 item 字段 | `courseId/title/coverUrl/priceCent/reason/reasonType/score` | `RecommendItemVO` 7 字段同名（score=BigDecimal→JSON number） | 一致 |
| §7.1 data 字段 | `items[]/explainText?/explainAvailable/fallback` | `RecommendResponseVO` 4 字段同名 | 一致 |
| §7.1 limit | 前端 `normalizeRecommendLimit`：缺省 5、截断到 [1,10] | 后端 `<1 → 1001`、`>10 → 收敛为 10` | 语义一致（前端提前收敛，避免发出非法参数） |
| §7.2 `POST /api/v1/recommendations/events` | `postRecommendEvents(events)` → `POST /recommendations/events`，body `{events}` | `RecommendEventController` 同路径，`RecommendEventsRequest{events}` | 一致 |
| §7.2 event 枚举 | `EXPOSURE/CLICK/DETAIL_VIEW` | `RecommendEventType` 同 3 值 | 一致 |
| §7.2 单批 ≤100 | `RECOMMEND_EVENT_BATCH_MAX=100`，>100 抛 1001；队列自动切批 | `@Size(max=100)`，`@NotEmpty` | 一致 |
| §7.2 eventId | 客户端 UUID v4，`≤64` | `@NotBlank @Size(max=64)`，表 `uk(event_id)` 幂等 | 一致 |
| §7.2 clientTs | `Date#toISOString()`（ISO-8601 `Z`） | `OffsetDateTime`（可解析 `Z`，超 ±5min 仅日志不丢） | 一致 |
| §7.2 响应 | `{ack, accepted, duplicated}` | `RecommendEventAckVO` 同 3 字段 | 一致 |
| §7.3 召回排除 | 详情场景前端再次剔除 `courseId==当前课程`（双保险） | Service 将 `courseId` 加入 `excludeCourseIds` | 一致 |

> 后端启动/E2E 联调由 T3.11 统一执行；本段前端不依赖真实 HTTP（全部 mock）。

---

## 2. 改动文件

### 2.1 新增

| 文件 | 说明 |
| --- | --- |
| `frontend/src/api/recommend.ts` | §7.1/§7.2 类型与枚举、`getRecommendations`、`postRecommendEvents`、`normalizeRecommendLimit`、`chunkRecommendEvents`；复用 `apiRequest`（统一解包/`ApiError`/token 注入/401 处理） |
| `frontend/src/api/recommend.spec.ts` | API 参数/响应/错误/limit 收敛/空批/超批/切批（11 用例） |
| `frontend/src/utils/recommendEvents.ts` | `RecommendEventQueue`：曝光/点击入队、UUID eventId、clientTs、去重、≤100 切批、**同一时刻仅一个 batch 在途**、失败静默、dispose |
| `frontend/src/utils/recommendEvents.spec.ts` | 队列 7 用例（position/去重/串行/切批/失败静默/dispose） |
| `frontend/src/components/recommend/RecommendSection.vue` | 推荐区块：props `scene`/`courseId?`/`limit?`；未登录不请求不渲染；失败/空结果静默隐藏；渲染后上报 EXPOSURE；点击上报 CLICK 并跳详情；解释文案展示 |
| `frontend/src/components/recommend/RecommendSection.spec.ts` | 组件 9 用例（mock API） |
| `frontend/src/views/course/CourseList.spec.ts` | 课程中心嵌入 + 未登录不请求 + 失败降级（3 用例） |

### 2.2 修改

| 文件 | 改动 |
| --- | --- |
| `frontend/src/views/course/CourseList.vue` | 课程列表上方嵌入 `<RecommendSection scene="HOME" :limit="5" />`（+2 行 import/模板；未改既有逻辑/样式） |
| `frontend/src/views/course/CourseDetail.vue` | 详情页底部（`.detail-layout` 之后、全宽）嵌入 `<RecommendSection scene="COURSE_DETAIL" :course-id="course.courseId" :limit="5" />`；既有布局/交互不变 |
| `frontend/src/views/course/CourseDetail.spec.ts` | `stubApi` 增加 `/recommendations`、`/recommendations/events` 分支并记录请求；新增「登录用户底部相关课程（当前课程被剔除）」用例；`afterEach` 清理 localStorage（+95/−1 行） |

> 未改动 `CourseDetailLearning.spec.ts` / `CourseDetailPreview.spec.ts`：这两个用例已登录并会触发推荐请求、其 adapter 对未知 URL 返回 404，组件按约定**静默隐藏**，全量回归通过（无需新增 mock）。

---

## 3. 交互与降级规则

| 场景 | 行为 |
| --- | --- |
| 未登录（无 token / token 过期） | `RecommendSection` 判断 `auth.isAuthenticated` 为 false → **不发请求、不渲染**（D-M3-07）；路由守卫之外也避免无效 401 |
| 请求失败（网络/401/5xx/业务码） | 捕获后清空列表 → **静默隐藏**，不弹错、不占位、不影响课程列表/详情主流程（AC-M3-08） |
| 空结果 / `fallback=true` 且 items 空 | 静默隐藏（不渲染空态） |
| 有数据 | 卡片展示封面（无封面用标题首字母兜底）、标题、理由标签（reasonType→中文短标签，未知值兜底）+ 理由原文、价格（分→元）；`explainAvailable=true` 时展示 `explainText` 脚注 |
| 曝光 EXPOSURE | 数据 `nextTick` 渲染到 DOM 后，按展示顺序上报，`position` 1-based；`eventId`=UUID v4；同一数据快照只上报一次（用 `scene:courseId:courseIds` 签名去重） |
| 点击 CLICK | 卡片为 `router-link`：`@click` 先 fire-and-forget 入队 CLICK（含 `position`），随后跳转 `course-detail`；不等待上报、不阻塞导航 |
| 批量/串行 | 队列单批 ≤100 自动切批；**前一批未完成时新事件进入内存队列，完成后续发**（同一时刻仅 1 个在途 batch） |
| 上报失败 | 队列内部 catch 丢弃当前批（D-M3-05：P0 接受少量丢失、不做 MQ），不提示用户、不阻断后续批次 |
| 详情场景排除当前课程 | 后端已排除；前端 `normalizeItems` 再做一次防御过滤（并去重非法/重复 courseId），位置按过滤后重新 1-based 编号 |
| 卸载 | `queue.dispose()`：停止接收新事件，已排队批次仍尽力发出（避免卸载瞬间丢已产生事件） |

**两处嵌入位置**：课程中心在 hero 之后、筛选表单之前（「课程列表上方」，推荐失败时该位置自然收起，无布局空洞）；课程详情在 `.detail-layout` 闭合之后（页面底部、全宽），不改变「主内容 + 右侧栏」既有栅格与交互。

---

## 4. 测试覆盖与计数

### 4.1 新增用例明细

| 测试文件 | 用例数 | 覆盖点 |
| --- | --- | --- |
| `src/api/recommend.spec.ts` | 11 | HOME 参数（limit 默认 5、无 courseId）；COURSE_DETAIL 带 courseId/limit；limit 越界收敛；`normalizeRecommendLimit`；业务码错误→ApiError(traceId)；401/2001；POST events 请求体/响应；空批不发请求；>100 抛 1001 且不发请求；429/6001 错误；切批 [100,100,50]/[2,2,1] |
| `src/utils/recommendEvents.spec.ts` | 7 | EXPOSURE 参数（scene/courseId/position 1-based/eventId UUID/clientTs）与唯一性；重复 courseId 去重；CLICK 含 position；**单批在途串行**（首批未完成时新事件排队、完成后第二次发送）；105 条切 100+5；失败静默且后续批次继续；dispose 后不再入队 |
| `src/components/recommend/RecommendSection.spec.ts` | 9 | 未登录不请求/不渲染；成功渲染标题/课程/理由/价格/解释 + EXPOSURE 参数断言（event/scene/courseId/position/eventId 非空且 UUID、clientTs 可解析）；点击 CLICK(含 position)+路由跳转；同一次渲染不重复曝光；失败静默；空结果静默；COURSE_DETAIL 传参/剔除当前课程/位置重排；COURSE_DETAIL 缺 courseId 不请求；`explainAvailable=false` 不展示解释但推荐仍渲染 |
| `src/views/course/CourseList.spec.ts` | 3 | 未登录不请求 `/recommendations`、不渲染、课程列表正常；登录渲染「为你推荐」+ GET 参数 + EXPOSURE(positions 1,2, scene=HOME)；推荐失败静默且课程列表不受影响 |
| `src/views/course/CourseDetail.spec.ts`（增补） | +1 | 登录用户底部「相关课程」渲染、GET 参数（scene/courseId/limit）、当前课程被剔除、events 上报、既有详情内容不变 |

### 4.2 全量计数

| 项 | 基线 | 本段 | 变化 |
| --- | --- | --- | --- |
| 测试文件 | 55 | **59** | +4 |
| 测试用例 | 404 | **435** | +31（11+7+9+3+1） |
| 失败/跳过 | 0/0 | **0/0** | 无回归 |

---

## 5. 验证命令与回显

均在 `C:\Users\byp\Desktop\CampusLearn AI\frontend` 下执行。

### 5.1 `npm run type-check`

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

TYPECHECK_EXIT=0
```

### 5.2 `npm run test`

```text
 Test Files  59 passed (59)
      Tests  435 passed (435)
   Duration  26.17s (transform 109.13s, setup 0ms, import 227.81s, tests 31.85s, environment 95.07s)
TEST_EXIT=0
```

关键新增文件回显：`recommend.spec.ts (11) / recommendEvents.spec.ts (7) / RecommendSection.spec.ts (9) / CourseList.spec.ts (3) / CourseDetail.spec.ts (3)` 全 ✓。

### 5.3 `npm run build`

```text
dist/assets/CourseList-*.js / CourseDetail-*.js / RecommendSection-*.js / index-*.js ...
✓ built in 1.01s
BUILD_EXIT=0
```

- 产物中推荐模块独立 chunk：`dist/assets/RecommendSection-CVhPnVCw.js`（5.29 kB，gzip 2.59 kB；含 `/recommendations`、`/recommendations/events`、区块文案）+ `RecommendSection-CrU-hhX2.css`（2.49 kB，gzip 0.84 kB）；
- 全量 `dist` 体积 1,052,822 bytes；构建输出扫描无 `warning`/`error`。

### 5.4 生产构建 mock-pay 扫描（AC-FE-07）

```text
扫描 dist/**/*.js,*.css,*.html：mock-pay / mockPay
结果：OK: production dist has no mock-pay/mockPay
```

- `mockPay` 模块经 `VITE_APP_ENV` 常量折叠后未打包（订单详情 `mockPayEnabled=false` 被编译为常量 `false`）；
- 产物中仅存在既有页面的静态文案「模拟支付」提示（M1 起既有，与本次改动无关；入口逻辑为 false，不渲染），不属于 mock-pay 模块/接口。

### 5.5 生产构建推荐代码确认

```text
dist/assets/RecommendSection-CVhPnVCw.js  ← "/recommendations"、"/recommendations/events"、"为你推荐"
```

---

## 6. 约束遵守

- 只写了 `frontend/**` 与本证据文件；**未改后端/契约/其它文档**（工作区中后端 recommend、user/course api、V12 迁移等改动来自并行后端任务，本段只读未触碰）；
- 未 `git commit`；工作区中用户既有未提交改动（`CampusLearn_AI_PRD.md`、`docs/resume/CampusLearnAI-resume.md`）未触碰；
- 未新增依赖、未启动后端/Redis、未打印任何密钥；
- 埋点失败只静默记录（无用户可见错误），符合 D-M3-05 P0 口径。

---

## 7. 未决项 / 风险

| 项 | 说明 | 处置 |
| --- | --- | --- |
| 管理端 AI 运营页（T3.10） | 质量台 `/admin/ai/quality`、FAQ `/admin/ai/faq`、路由/菜单不在本任务范围 | T3.10 后续任务实现 |
| 真实联调/E2E | 本段全部 mock；后端 recommend 模块并行落地中（T3.4/T3.5）。前端字段已与后端 VO/DTO 只读比对一致 | T3.11 `scripts/e2e-m3.ps1` 联调验证冷启动/行为/降级/事件幂等 |
| `DETAIL_VIEW` 事件 | 契约枚举已定义、前端类型已保留；T3.9 验收只要求曝光/点击，未在详情页上报 DETAIL_VIEW（避免重复曝光语义与来源难判定） | 如需 CTR/NDCG 闭环可在 T3.11 评估后补充（含来源标识设计） |
| `LEARNING` 场景 | 组件支持 scene=LEARNING（API 类型/队列均支持），但 M3 Spec §9 只要求课程中心/详情两处；学习页暂未嵌入 | 后续需要时一行嵌入 `RecommendSection scene="LEARNING"` |
| 埋点丢失 | 网络失败/页面卸载时可能丢少量事件（P0 接受，D-M3-05 登记） | 若后续要提升可靠性再评估离线队列（M4，不在 M3） |
| 推荐失败不可见 | 失败静默隐藏属于产品约定（不阻塞主流程），排障需看 network/日志 | 已保留后端 traceId 链路，前端不额外提示 |
