# M3 T3.10 前端管理端 AI 运营自验证据（质量台 / FAQ 管理）

- 日期：2026-12-04
- 执行：前端编码 Agent（DSH 子 Agent，M3 T3.10）
- 范围：**M3 管理端 AI 运营前端**——`/admin/ai/quality`（低置信质量台：指标卡 + 口径说明 + 低置信列表 + 「加入 FAQ」）、
  `/admin/ai/faq`（FAQ 列表/新增/编辑/启停/删除）、API 客户端与类型、路由 + 菜单（AI 运营折叠组）、Vitest 单测与生产构建
- 前置：G1 已批准 M3（`docs/spec/M3-recommend.md` §7.4/§8/§9，D-M3-06/D-M3-07）；`docs/plan/M3-tdd.md` T3.10；
  `Implements.md` §9.1–§9.4、§11.9.1（本段验证期间并行后端任务已把契约回填为 **v1.5.1**，§9.1/§9.2 路径/字段保持不变并补充口径与 `note`，前端已按 v1.5.1 字段核对）；基线 **59 文件 / 435 用例**（T3.9 证据实测）
- 写入范围：仅 `frontend/**` + 本文件；**未改后端/契约/其它文档；未执行 `git commit`；未新增依赖；未启动后端**
- 状态：**API + 两个页面 + 路由/菜单 + 单测全部完成；`npm run type-check` / `npm run test` / `npm run build` 均 exit 0；
  全量 63 文件 / 491 用例通过；生产构建无 mock-pay**。全程使用桩 axios adapter / mock，不依赖后端启动。

---

## 1. 契约静态核对（只读）

质量台后端（`AiQualityAdminController` / `AiQualityAdminServiceImpl` / `LowConfidenceQueryVO` / `QualityMetricsVO`、
ai-service `quality/**`）由并行后端任务实现，**本段只读比对**；FAQ 后端为 M2 已交付的 `FaqAdminController`。字段级核对结论：

| 契约 | 前端实现 | 后端现状（只读） | 结论 |
| --- | --- | --- | --- |
| §9.1 `GET /api/v1/admin/ai/quality/low-confidence` | `listLowConfidence()` → GET 同路径 | `@RequestMapping("/api/v1/admin/ai/quality")` + `@GetMapping("/low-confidence")` | 路径一致 |
| §9.1/§11.9.1 Query | `page/pageSize/from/to/courseId/fallbackType`（`marked` 为契约 §9.1 预留字段，类型保留、**页面不发送**） | `@RequestParam page/pageSize/from/to/courseId/fallbackType`（无 marked） | 页面发送参数与后端实现完全一致 |
| §11.9.1 响应 records[] | `LowConfidenceRecord{id,traceId,userId?,courseId?,queryHash?,queryPreview,topSimilarity,fallbackType,createdAt}` | `LowConfidenceQueryVO` 同名字段（`topSimilarity` 为 BigDecimal，JSON number） | 一致；页面不展示 `userId/queryHash`（内部字段） |
| §1.5 分页响应 | `LowConfidencePage{records,page,pageSize,total,totalPages?}` | `PageResult<LowConfidenceQueryVO>` = records/page/pageSize/total/totalPages | 一致（`totalPages` 前端可选、渲染不依赖） |
| §9.1 fallbackType 枚举 | `FALLBACK_TYPES = NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY`（§6.1） | `FallbackType` 同 5 值；非法值 400/1001 | 一致 |
| §9.1 参数校验 | 前端 `qualityQueryIssues`：courseId 正整数、from/to ISO-8601 带偏移、from ≤ to | `PageGuard.validate`（分页 1002）、`parseIncomingTime`（ISO-8601）、`from>to → 1001`、`courseId<=0 → 1001` | 语义一致（前端提前拦截，服务端仍二次校验） |
| §9.2 `GET /api/v1/admin/ai/quality/metrics` | `getQualityMetrics()` → GET 同路径，`from/to/granularity` | `@GetMapping("/metrics")`，`from/to` 必填、`granularity` 缺省 day（P0 契约兼容：返回单一汇总，不按时间分桶） | 一致；页面默认近 7 天，始终发送 from/to，界面注明 granularity 为契约兼容字段 |
| §9.2 响应 | `QualityMetrics{chatTotal,fallbackCount,noCitationCount,dashscopeFailureCount,circuitOpenCount,p95LatencyMs,note?}` | `QualityMetricsVO` 6 个 long + `note`（口径说明） | 一致；`note` 可选，页面固定展示统一口径文案（不依赖 note） |
| §9.2 指标口径（Spec §8） | 六卡 + 统一 el-alert + 单卡 el-tooltip：近似/自启动累计/`noCitationCount` 恒 0/非严格区间 P95 | `QualityMetricsVO` javadoc 同口径 | 一致（不伪造准确 BI） |
| §9.3 `POST /api/v1/admin/ai/faq` | `createFaq()` → POST，201 解包 `{faqId}`；body `question/answer/courseId/enabled` | `FaqAdminController#create` → 201 `FaqCreatedVO{faqId}`；`FaqCreateRequest` 同字段（enabled 可选默认 true） | 一致 |
| §9.4 `GET /api/v1/admin/ai/faq` | `listFaq()` → GET，`courseId/page/pageSize` → `PageResult<FaqItem>` | `FaqAdminController#list` 同 Query，返回 `PageResult<FaqVO>` | 一致 |
| §9.4 `PUT /admin/ai/faq/{faqId}` | `updateFaq()` → PUT 全量字段 → `{faqId,updatedAt}` | `FaqUpdateRequest` 全量覆盖；`FaqUpdatedVO{faqId,updatedAt}` | 一致 |
| §9.4 `DELETE /admin/ai/faq/{faqId}` | `deleteFaq()` → DELETE → `{faqId,deleted}`；404/3001 归一 | `FaqDeletedVO{faqId,deleted}`；不存在 3001（状态幂等） | 一致 |
| §9.3/§9.4 字段上限 | `question ≤500`、`answer ≤2000`、`courseId` null=全局、`enabled` | `@Size(max=500)/@Size(max=2000)`、`Long courseId`、`Boolean enabled` | 一致 |
| §9 FAQ/质量台权限 | 路由 `roles: ['OPERATOR','ADMIN']`；菜单组仅 OPERATOR/ADMIN；守卫 STUDENT/TEACHER → /403 | `@PreAuthorize("hasAnyRole('OPERATOR','ADMIN')")`（两个 Controller） | 一致（前端体验层，服务端 403 最终裁决） |

> 质量台后端改动来自并行任务，本段只读未触碰；真实 HTTP 联调由 T3.11 E2E 统一执行。本段全部使用 mock。

---

## 2. 改动文件

### 2.1 新增

| 文件 | 行数 | 说明 |
| --- | --- | --- |
| `frontend/src/api/adminAi.ts` | 276 | §9.1/§9.2/§9.3/§9.4 类型与枚举、`listLowConfidence`、`getQualityMetrics`、`listFaq`、`createFaq`、`updateFaq`、`deleteFaq`；复用 `apiRequest`（统一解包/`ApiError`/token 注入/401 处理）与 `compactParams`（空值不进 URL） |
| `frontend/src/api/adminAi.spec.ts` | 13 用例 | 质量台 6（列表参数/空值省略/全筛选/枚举/指标字段+note/granularity 缺省/403-2002）+ FAQ 7（列表/筛选、201 创建/全局无 courseId、更新/删除、404-3001、422 字段明细） |
| `frontend/src/views/admin/ai/adminAiHelpers.ts` | 357 | 页面可机械测试逻辑：指标口径卡与统一文案、查询状态/校验/Query 组装、近 7 天 ISO 区间、兜底类型中文/颜色、FAQ 表单校验与请求体组装 |
| `frontend/src/views/admin/ai/adminAiHelpers.spec.ts` | 17 用例 | 指标卡（null→—、0 值如实、文案含近似/自启动/0 值原因）、列表查询/校验、指标区间/ISO、兜底枚举、FAQ 表单校验与请求体 |
| `frontend/src/views/admin/ai/AdminAiQualityView.vue` | 721 | 质量台页面：六指标卡 + 统一口径提示条 + 单卡 tooltip；低置信列表（筛选/分页/空态/错误态）；「加入 FAQ」弹窗（预填 question/courseId，answer 人工填写） |
| `frontend/src/views/admin/ai/AdminAiQualityView.spec.ts` | 10 用例 | 指标渲染/请求参数、指标失败降级、列表渲染、筛选参数、筛选校验、分页、列表错误态、加入 FAQ 全流程、answer 必填、创建失败 |
| `frontend/src/views/admin/ai/AdminAiFaqView.vue` | 531 | FAQ 管理页面：分页列表 + courseId 筛选；新增/编辑弹窗（question/answer/courseId/enabled 校验）；启用/禁用开关；删除二次确认 |
| `frontend/src/views/admin/ai/AdminAiFaqView.spec.ts` | 11 用例 | 列表渲染（课程/全局/开关状态）、筛选与重置、筛选校验、分页、列表错误态、新增、新增校验、编辑回填+PUT、禁用开关、删除确认、删除取消 |

### 2.2 修改

| 文件 | 改动 |
| --- | --- |
| `frontend/src/router/routes.ts` | 新增 `AI_ADMIN_ROLES: Role[] = ['OPERATOR','ADMIN']`；新增 `admin-ai-quality`（`admin/ai/quality`，标题「AI 质量台」）与 `admin-ai-faq`（`admin/ai/faq`，标题「FAQ 管理」）懒加载路由，均 `requiresAuth + roles` |
| `frontend/src/router/routes.spec.ts` | 9 → 11 用例：新路由路径/标题/角色/懒加载组件名；权限矩阵（OPERATOR/ADMIN 放行、STUDENT/TEACHER → /403、GUEST → /login?redirect） |
| `frontend/src/layouts/menu.ts` | `MenuItem` 增加 `children?`；新增「AI 运营」折叠组（子项「AI 质量台」「FAQ 管理」，仅 OPERATOR/ADMIN）；`menuItemsForRole` 过滤子项、空组隐藏；`activeMenuKey` 递归匹配子项最长前缀 |
| `frontend/src/layouts/menu.spec.ts` | 9 → 12 用例：TEACHER/OPERATOR 菜单拆分、ADMIN 含 AI 运营、AI 运营组仅 OPERATOR/ADMIN 可见且子项目标正确、折叠子路径高亮、占位项规则更新为允许折叠父项无 `to` |
| `frontend/src/layouts/MainLayout.vue` | 侧边菜单支持 `el-sub-menu` 折叠渲染（含子项图标/阶段标记）+ 子菜单样式；新增 MagicStick/DataAnalysis/ChatLineSquare 图标映射 |
| `frontend/components.d.ts` | 构建自动生成新增 `ElSubMenu`、`ElTooltip` 两行（unplugin-vue-components） |

> 未改动 `views/admin` 既有页面、`api/` 既有模块、后端 Java、契约/计划文档；工作区中并行后端任务改动（`campuslearn-core/ai/quality`、`ai-service/quality` 等）与用户既有未提交改动（`CampusLearn_AI_PRD.md`、`docs/resume/CampusLearnAI-resume.md`）均未触碰。

---

## 3. 页面能力与交互规则

### 3.1 `/admin/ai/quality`（AI 质量台）

| 场景 | 行为 |
| --- | --- |
| 指标卡 | 渲染 `chatTotal / fallbackCount / noCitationCount / dashscopeFailureCount / circuitOpenCount / p95LatencyMs` 六卡；`p95LatencyMs` 带 `ms` 单位；未加载/失败时值为 `—`（不伪造 0）；`noCitationCount=0` 如实展示 |
| 统一口径说明 | 页面固定展示 `el-alert`：「近似口径、不伪造准确 BI」+ `chatTotal` 自进程启动累计、`fallbackCount` 仅低置信落库区间计数、`noCitationCount` 恒 0（M2 无引用即兜底）、失败/熔断/P95 为采样近似；每张指标卡 `el-tooltip` 再给出单项口径（Spec §8「前端必须展示口径 tooltip」） |
| 指标区间 | 默认近 7 天（`from=now-7d`、`to=now`，本地时区 ISO-8601 带偏移），`granularity` 可选 `day/hour`，刷新指标按当前区间重查；指标加载失败仅降级指标区（展示错误 + traceId + 重试），不影响低置信列表 |
| 低置信列表 | 分页（10/20/50/100、深翻页上限提示）；列：queryPreview / traceId / courseId / fallbackType（中文标签+颜色）/ topSimilarity（4 位小数）/ createdAt（本地化）；空态说明低置信落库来源；列表失败展示 `el-result` + traceId + 重试，不白屏 |
| 筛选 | `courseId`、`from`/`to`（ISO-8601 带偏移）、`fallbackType`（5 枚举下拉）；提交前校验（课程 ID 正整数、时间格式、起止顺序），非法只提示不发请求；查询回第 1 页；重置清空并重查 |
| 加入 FAQ | 行按钮打开 Dialog：`question = queryPreview`（可修改）、`courseId` 预填（可清空=全局）、`answer` 必须人工填写（≤2000）、question ≤500、courseId 正整数校验；提交调用 §9.3 `POST /admin/ai/faq` → 成功提示 faqId 并刷新低置信列表；失败弹窗内展示错误 + traceId 并 `ElMessage` 统一错误提示，不误刷新 |
| 权限 | 路由 `requiresAuth + roles OPERATOR/ADMIN`（STUDENT/TEACHER → /403）；菜单「AI 运营」组仅 OPERATOR/ADMIN 可见；服务端 `@PreAuthorize` 为最终裁决 |

### 3.2 `/admin/ai/faq`（FAQ 管理）

| 场景 | 行为 |
| --- | --- |
| 列表 | 分页（10/20/50/100）；列：question / answer / 课程（「课程 {id}」或「全局」标签）/ 启用开关 / updatedAt / 操作；总数展示；空态提示可从质量台一键加入 |
| 筛选 | courseId 正整数筛选，非法只提示不发请求；查询回第 1 页；重置清空 |
| 新增 | Dialog：question（textarea ≤500，show-word-limit）、answer（textarea ≤2000）、courseId（留空=全局）、enabled（默认 true）；提交校验 question/answer 必填+长度、courseId 正整数；成功后回第 1 页并刷新，提示「即时生效」 |
| 编辑 | 行「编辑」回填全部字段（courseId null→空）；提交 `PUT /admin/ai/faq/{faqId}` 全量覆盖（含 enabled），成功后刷新 |
| 启用/禁用 | 行内 `el-switch` 切换 → `PUT` 携带 `enabled`，成功后刷新并提示「启用后低置信兜底将命中 / 禁用后不参与兜底」；失败仅提示、开关保持原状态（列表不回显假状态） |
| 删除 | 二次确认（`confirmAction`：危险操作、文案含「物理删除、不可恢复」）；确认后 `DELETE`，成功刷新（末页最后一条时回退一页）；取消不发请求；失败统一错误提示 |
| 错误态 | 列表加载失败展示 `el-result` + message + traceId + 重试；保存失败在弹窗内展示错误 + traceId（不关闭弹窗） |

---

## 4. 测试覆盖与计数

### 4.1 新增/增补用例明细

| 测试文件 | 用例数 | 覆盖点 |
| --- | --- | --- |
| `src/api/adminAi.spec.ts` | 13 | 低置信列表 URL/方法/分页缺省/全筛选（含 fallbackType/marked=false 保留）；兜底枚举；指标参数/字段/note/granularity 缺省；403/2002 归一；FAQ 列表/筛选、201 创建（含 enabled/courseId）、全局 FAQ 不带 courseId、PUT 全量、DELETE 404-3001、422 字段明细 |
| `src/views/admin/ai/adminAiHelpers.spec.ts` | 17 | 指标卡 null→—、6 键顺序、p95 单位、0 值如实；口径文案覆盖近似/自启动/0 值/非严格分位；列表查询默认与全筛选、校验；ISO 生成/解析、近 7 天区间、指标参数与校验；兜底标签/颜色/未知枚举兼容；FAQ 默认表单、回填、校验、请求体 trim/全局/启用 |
| `src/views/admin/ai/AdminAiQualityView.spec.ts` | 10 | 六卡+口径+指标请求参数；指标失败降级；列表渲染；筛选参数；筛选校验不发请求；分页；列表错误态+traceId；加入 FAQ 预填→POST→刷新；answer 必填拦截；创建失败展示错误不刷新 |
| `src/views/admin/ai/AdminAiFaqView.spec.ts` | 11 | 列表/全局标签/开关状态+GET 参数；筛选与重置；筛选校验；分页；错误态+traceId；新增 POST；新增校验拦截；编辑回填+PUT；禁用开关 PUT；删除确认 DELETE；删除取消不发请求 |
| `src/router/routes.spec.ts`（增补） | +2 | AI 运营两路由元信息/懒加载组件名；权限矩阵（OPERATOR/ADMIN 放行、STUDENT/TEACHER → /403、GUEST → /login?redirect） |
| `src/layouts/menu.spec.ts`（增补） | +3 | AI 运营组仅 OPERATOR/ADMIN 可见、子项 key/to/label；折叠组过滤后不留空组；AI 子路径菜单高亮；菜单占位规则兼容折叠父项 |

### 4.2 全量计数

| 项 | 基线（T3.9） | 本段 | 变化 |
| --- | --- | --- | --- |
| 测试文件 | 59 | **63** | +4 |
| 测试用例 | 435 | **491** | +56（51 新增 spec + 2 routes + 3 menu） |
| 失败/跳过 | 0/0 | **0/0** | 无回归 |

> 稳定性说明：Element Plus 页面真实挂载在「全量并行」下较慢，两个页面 spec 显式 `vi.setConfig({ testTimeout: 20_000 })`
> 放宽单测超时，消除资源竞争导致的假超时；最终**连续 2 次**全量 `npm run test` 均 63/491 全绿。

---

## 5. 验证命令与回显

均在 `C:\Users\byp\Desktop\CampusLearn AI\frontend` 下执行（Node v20.19.6 / npm 10.8.2）。

### 5.1 `npm run type-check`

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

TYPECHECK_EXIT=0
```

### 5.2 `npm run test`

```text
 ✓ src/views/admin/ai/AdminAiFaqView.spec.ts (11 tests)
 ✓ src/router/routes.spec.ts (11 tests)
 ✓ src/views/admin/ai/AdminAiQualityView.spec.ts (10 tests)
 ✓ src/api/adminAi.spec.ts (13 tests)
 ✓ src/views/admin/ai/adminAiHelpers.spec.ts (17 tests)
 ✓ src/layouts/menu.spec.ts (12 tests)

 Test Files  63 passed (63)
      Tests  491 passed (491)
   Duration  81.30s (transform 339.56s, setup 0ms, import 786.76s, tests 139.48s, environment 197.84s)
TEST_EXIT=0
```

### 5.3 `npm run build`

```text
dist/assets/AdminAiFaqView-BP6uokSA.css        1.41 kB │ gzip: 0.52 kB
dist/assets/AdminAiQualityView-BpJUR2sT.css    2.88 kB │ gzip: 0.91 kB
dist/assets/adminAiHelpers-NPfqm2ko.js         5.68 kB │ gzip: 2.37 kB
dist/assets/AdminAiFaqView-BEMHufbc.js         9.91 kB │ gzip: 4.05 kB
dist/assets/AdminAiQualityView-kWnRdgix.js    12.31 kB │ gzip: 4.97 kB
✓ built in 1.39s
BUILD_EXIT=0
```

- 新增页面独立懒加载 chunk：质量台 `AdminAiQualityView-*.js` + `*.css`；FAQ `AdminAiFaqView-*.js` + `*.css`；
  共享逻辑 `adminAiHelpers-*.js`；
- `dist` 全量 102 个文件 / 1,089,002 bytes；构建输出无 warning/error。

### 5.4 生产构建 mock-pay 扫描（AC-FE-07）

```text
扫描 dist/**/*.js,*.css,*.html：mock-pay / mockPay
结果：OK: production dist has no mock-pay/mockPay
```

---

## 6. 约束遵守

- 只写 `frontend/**` 与本证据文件；未改后端 Java、`Implements.md`、M3 Spec/Plan 或其它文档；
- 未 `git commit`；未触碰用户既有未提交改动（`CampusLearn_AI_PRD.md`、`docs/resume/CampusLearnAI-resume.md`）；
- 并行后端质量台/FAQ 相关改动只读比对，未修改、未运行；
- 未新增 npm 依赖、未启动后端/Redis；未打印任何密钥；
- 所有测试使用桩 axios adapter 与 `vi.mock`，不依赖真实网络。

---

## 7. 未决项 / 风险

| 项 | 说明 | 处置 |
| --- | --- | --- |
| 真实联调/E2E | 本段全部 mock；质量台后端为并行任务刚落地，前端已按 §9.1/§9.2 与只读 VO 字段逐项比对一致 | T3.11 `scripts/e2e-m3.ps1` 联调质量台列表 + 加入 FAQ + FAQ 启停生效 |
| `marked` 筛选 | 契约 §9.1 有 `marked` 字段，但后端 T3.8 实现未包含该参数（P1 人工标记未落库）；前端 API 类型保留 `marked?` 但**页面不提供筛选、不发送**，避免无效参数 | 后端补 marked 后前端仅需在筛选表单增加一项（helper 已支持） |
| 指标自定义区间 | 页面为「近 7 天 + day/hour」固定窗口；§9.2 API 支持任意 `from/to` | P0 只要求指标卡+口径；如需自定义区间可在指标区加日期输入（`metricsRangeIssues` 已就绪） |
| 「加入 FAQ」后续闭环 | 创建成功后仅提示 + 刷新低置信列表，不自动跳转 FAQ 页 | 交付要求为「成功后提示并刷新」；跳转非必需，避免打断运营批量处理 |
| 启用/禁用为全量 PUT | 后端无局部更新接口，切换开关时用列表行数据回填 question/answer 全量提交 | 列表 VO 包含全量字段，当前实现安全；若后端未来支持 PATCH 可改为局部 |
| 前端权限为体验层 | 路由守卫/菜单只做展示与拦截，真正 403 由服务端 `@PreAuthorize` 裁决 | 已由 routes.spec 覆盖权限矩阵；服务端权限测试见后端 T3.7/T3.8 契约测试 |
| 后端并行改动 | 质量台后端/契约 v1.5.1/OpenAPI 由并行任务在本段验证期间落地（工作区未提交）；本段只读比对，未修改、未运行 | 前端字段已与 v1.5.1 + 当前实现只读对齐；契约再变时需同步 `api/adminAi.ts` 并跑本段测试 |
