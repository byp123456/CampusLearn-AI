# self-M2-T2.13 编码自证 — 前端 AI 答疑页（`/ai` 替换 ComingSoon）

> 任务：M2 **T2.13 前端答疑页**（`docs/plan/M2-tdd.md` §2 T2.13）：提问 / 答案 / 引用 / 置信度 / 兜底提示 / 错误态；`/ai` 替换 ComingSoon。
> 依据：`docs/spec/M2-ai-chat.md` v0.2 §8.2/§8.3/§10（AC-M2-14）、`Implements.md` v1.4 §6.1 / §14 错误码、`docs/spec/FE-mvp.md` §5/§7、`AGENTS.md`、`docs/plan/M2-tdd.md` §1 写作用域。
> 执行：前端编码 Agent（2026-12-03，Windows PowerShell 7 / Node v20.19.6 / npm 10.8.2，DSH danger-full-access）；**未 git commit / 未 git add**。
> 范围：仅 `frontend/**` + 本证据文件。未修改 `campuslearn-core/**`、`ai-service/**`、`Implements.md`、`docs/spec/**`、`docs/openapi/**`、`docs/plan/**`。

---

## 1. 交付结论（TL;DR）

- `/ai` 已从 ComingSoon 占位替换为 **真实 AI 答疑页** `AiChatView.vue`：标题/说明、课程选择（默认「不限课程」，课程选项来自 `GET /courses`，**加载失败不阻塞提问**）、问题输入（textarea，1–1000 字 + 字数提示）、提问按钮（loading/禁用、Ctrl/⌘+Enter 提交）。
- 结果区：answer **保留换行**、**引用列表**（title/similarity/snippet/docId/chunkId）、**置信度 + fallback 标识**；`fallbackType=FAQ` 展示 `faqs[]`（question/answer）；`AI_BUSY`/`HOT_COURSE` 展示友好提示 + **热门课程参考**（T2.9 业务侧降级 `hotCourses[]`，可点进课程详情）；`OLLAMA` 提示本地简化回答；`NONE+fallback` 提示未找到可靠内容。
- 错误态：`1001/3003/6001/7002/网络异常/401` 全部映射为**统一中文文案**，内联 Element Plus alert + traceId（不展示内部错误码/堆栈）；空答案、课程列表失败、接口异常、过期响应均不白屏。
- 无障碍/响应式基础：`label for` + `aria-label`、`aria-live="polite"` 结果区、`role="alert"` 错误/校验、键盘提交、移动端断点。
- 验证：`npm run type-check` exit 0；`npm run test` **55 files / 385 tests 全绿（0 fail / 0 skip）**；`npm run build` exit 0（dist 95 文件 / 1,039,163 B / gzip 341.43 KB；**mock-pay 0 命中**）。
- 测试基线：原 **52 files / 347 tests** 不回归 → 新增 **3 个 spec 文件 / 38 用例**（API 9 + 纯函数 16 + 页面 13）。
- 未决风险见 §8：T2.9 公网接口在**执行期间由并行任务写入工作树（未提交，非本任务）**，本页按其 VO/契约逐字段核对；真实 HTTP/LLM 联调需 T2.9 落地并启动后端后由 Lead E2E 覆盖。

---

## 2. 环境与验证方式

| 项 | 值 |
| --- | --- |
| OS / Shell | Windows 11 / PowerShell 7 |
| Node / npm | v20.19.6 / 10.8.2（`frontend/node_modules` 已就绪，**未新增依赖**） |
| 前端工程 | `frontend/`：Vue 3.5 + TS 5.9 + Vite 8 + Element Plus 2.9（按需引入）+ Pinia + Vue Router 4 + Vitest 4 |
| 测试方式 | Vitest + @vue/test-utils：`vimock` 掉 `@/api/ai` 与 `@/api/course`（**不发真实请求**），页面真实挂载（Pinia + Router）；纯函数直接单测 |
| 后端 | 本任务**只读**核对（未启动后端/Redis，未改后端）；执行期间工作树出现 T2.7/T2.8/T2.9 并行未提交产出（见 §8 R-1） |
| 构建门禁 | 1.5 MB gzip（FE-mvp §6）：dist 全量 gzip **341.43 KB**（≈22.27%），通过 |

### 2.1 契约静态核对（只读，T2.9 公网接口实现）

> 核对对象为执行期间工作树中并行任务写入的未提交文件（**非本任务写入**）：`campuslearn-core/src/main/java/com/campuslearn/ai/{controller/AiChatController,dto/AiChatRequest,vo/AiChatResponseVO,service/AiChatServiceImpl}.java`、`common/enums/FallbackType.java`。

| 契约点 | 后端（T2.9） | 前端 | 结论 |
| --- | --- | --- | --- |
| 路径/方法/鉴权 | `POST /api/v1/ai/chat`，登录用户（AI 角色矩阵） | `postAiChat` → `/ai/chat`；路由 `meta.requiresAuth + AI_ROLES` | ✅ 一致 |
| 请求 | `question`(1–1000 必填)、`courseId`(可选, 正整数)、`sessionId`(可选,≤64)、`stream`(可选,true→1001) | `AiChatRequest{question, courseId?, sessionId?, stream?:false}`；`buildAiChatPayload` 去空白、恒 `stream=false`、仅正整数 courseId | ✅ 一致 |
| 响应 data | `answer/citations[citation]/confidence(BigDecimal)/fallback/fallbackType/faqs[]/hotCourses[]/circuitState/model/latencyMs/sessionId` | `AiChatResponse` 同名类型；`AiCitation/AiFaqItem/AiHotCourse` 与 VO 内部 record 字段逐一对应 | ✅ 一致（`hotCourses` 见下行） |
| `hotCourses`（T2.9 业务侧降级扩展） | `AI_BUSY` 时附 `hotCourses[{courseId,title,coverUrl}]`（≤5） | `hotCourses?: AiHotCourse[]` + 页面「热门课程参考」列表 → 课程详情 | ✅ 已支持（任务书未列，按实际 VO 补齐） |
| `fallbackType` 枚举 | `NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY` | `AI_FALLBACK_TYPES` 同序同值 | ✅ 一致 |
| traceId | 在统一响应**外层** `ApiResponse.traceId`（不在 data） | `apiRequestWithMeta` 解析后合并进返回对象；错误取 `ApiError.traceId`；页面展示供反馈 | ✅ 一致 |
| 错误码 | `1001`（参数/stream=true）、`3003`（未开通课程/无可访问课程）、`6001`（20 次/分钟限流，429 + Retry-After）、`7002`（兜底链路也失败） | `describeAiChatError` 映射统一文案；6001 展示 Retry-After 秒数 | ✅ 一致 |
| 降级语义 | ai-service 不可达/超时/7002/7003/熔断 → **HTTP 200 + fallback=true + AI_BUSY**（不抛 5xx，AC-M2-08） | `fallback=true` + `AI_BUSY`：友好提示 + 热门课程 + 保留重试入口 | ✅ 一致 |
| 正常回答引用强制 | 正常回答 citations 非空（无引用率 0，AC-M2-01） | 正常回答渲染引用列表；若为空展示「暂无引用来源」防御提示，不静默 | ✅ 一致 |

---

## 3. 交付文件清单（写作用域：`frontend/**` + 本文件）

`git status --porcelain=v1 -uall -- frontend`：**12 项 = 6 新增 + 5 修改 + 1 删除**。

### 3.1 新增（6）

| 文件 | 说明 |
| --- | --- |
| `frontend/src/api/ai.ts`（118 行） | `postAiChat`（复用 `http.ts` axios 实例/拦截器/`ApiError` + `apiRequestWithMeta`）、`AiChatRequest/AiChatResponse/AiCitation/AiFaqItem/AiHotCourse`、`AI_FALLBACK_TYPES/AiFallbackType` |
| `frontend/src/api/ai.spec.ts`（255 行） | 9 用例：请求形状/stream=false/课程可选、成功字段、FAQ 兜底 faqs、AI_BUSY+circuitState+hotCourses、1001、6001+Retry-After、7002（HTTP 200 非 0 code）、网络异常、traceId 头兜底 |
| `frontend/src/views/ai/aiChat.ts`（222 行） | 纯函数：问题校验（1–1000）、载荷构造、置信度/相似度格式化、兜底类型标签与提示、空答案防御、错误文案映射（不暴露错误码/堆栈，保留 traceId） |
| `frontend/src/views/ai/aiChat.spec.ts`（179 行） | 16 用例：校验边界、载荷构造、格式化、兜底矩阵（FAQ/AI_BUSY/HOT_COURSE/OLLAMA/NONE+fallback）、空结果、错误文案（1001/3003/6001/7002/网络/401） |
| `frontend/src/views/ai/AiChatView.vue`（638 行） | `/ai` 答疑页：提问表单 + 结果区（answer/citations/faqs/hotCourses/置信度/兜底/熔断）+ 错误态/loading/空态/无结果态 + 响应式样式 |
| `frontend/src/views/ai/AiChatView.spec.ts`（451 行） | 13 用例：渲染+课程选项加载/选择课程带 courseId、提交成功、FAQ 兜底、AI_BUSY+热门课程跳转、空答案、1001、3003+6001、网络异常、loading+防重复、空输入校验、Ctrl+Enter、课程列表失败降级 |

### 3.2 修改（5）

| 文件 | 变更 |
| --- | --- |
| `frontend/src/router/routes.ts` | `/ai` 组件 `ComingSoonView.vue` → `AiChatView.vue`；保留 `name='ai'`、`meta.title='AI 答疑'`、`requiresAuth`、`AI_ROLES`；更新注释 |
| `frontend/src/router/routes.spec.ts` | `/ai` 用例改为：真实答疑页路径/标题/角色/懒加载组件名 `AiChatView`（新增断言，仍覆盖原角色契约） |
| `frontend/src/layouts/menu.ts` | AI 菜单去掉 `stage:'M2'` 占位标记（入口原本已可用，现为真实页面）；角色不变 |
| `frontend/src/layouts/menu.spec.ts` | 用例名「AI 占位」→「AI 答疑」（断言不变，仍全绿） |
| `frontend/src/layouts/MainLayout.vue` | 顶部导航新增登录用户「AI 答疑」入口（窄屏隐藏侧栏时仍可达）；侧栏说明/页脚更新为 M2 AI 答疑已接入 |

### 3.3 删除（1）

| 文件 | 说明 |
| --- | --- |
| `frontend/src/views/common/ComingSoonView.vue` | 原 `/ai` 占位页，仅被 `routes.ts` 引用；替换后全仓无引用（grep 确认），删除避免死代码。`views/common/` 已无文件。 |

未修改：`frontend/package.json`/`package-lock.json`、`frontend/components.d.ts`（构建自动生成，本次未新增 Element Plus 组件类型）、其它页面/工具。

---

## 4. 页面能力与降级矩阵（对照 T2.13/AC-M2-14）

| # | 任务要求 | 落地 | 测试 |
| --- | --- | --- | --- |
| 1 | 标题/说明 | 页头标题「AI 答疑」+ RAG 检索增强说明 + 页脚免责说明 | 页面 1 |
| 2 | 课程选择（可选，默认不限；来自课程列表 API；失败不阻塞） | `el-select` 可清空、默认「不限课程（全部课程）」；`fetchCourses({page:1,pageSize:100})`；失败显示 `ai-course-load-hint` 且仍可提问 | 页面 1/2/11 |
| 3 | 问题输入 1–1000 + 字数提示 | `el-input type=textarea` + `maxlength=1000` + 实时字数 `已输入 n / 1000 字`；校验不通过内联提示且不发请求 | 页面 10 + 纯函数 1–3 |
| 4 | 提问按钮 loading 禁用、回车提交 | `:loading/:disabled=submitting`；Ctrl/⌘+Enter 提交（textarea 保留换行） | 页面 9/12 |
| 5 | 结果：answer 保留换行、引用 title/similarity/snippet、confidence/fallback | `white-space:pre-wrap` 答案；引用列表含标题/相似度/片段/docId/chunkId；置信度百分比 tag + 兜底类型 tag + 熔断 tag | 页面 3 |
| 6 | FAQ 兜底展示 faqs question/answer | `fallbackType=FAQ` → 兜底 alert + `faqs[]` 列表；无 FAQ 时提示联系教师 | 页面 4 + API 3 |
| 7 | AI_BUSY/HOT_COURSE 友好提示 | 统一兜底 alert（不出现枚举原值/错误码）+ `hotCourses` 热门课程参考 + 浏览课程中心入口 | 页面 5 + API 4 + 纯函数 10–12 |
| 8 | 错误态 1001/3003/6001/网络 | 内联 `el-alert` + traceId + 重试/去课程中心按钮；3003 引导开通/换课程；6001 显示 Retry-After 秒数 | 页面 6/7/8 + 纯函数 13–17 |
| 9 | 空结果/异常不白屏 | 空 answer → `ai-empty-answer` 重试提示；过期响应按 requestSeq 丢弃；课程列表失败仅提示不阻塞 | 页面 9/13 + 纯函数 14 |
| 10 | 响应式/无障碍/中文 Element Plus 风格 | `label for` + `aria-label`；结果区 `aria-live=polite`；错误/校验 `role=alert`；按钮键盘可聚焦；640px 断点；沿用全局 `.page/.surface` 样式 | 渲染用例 |
| 11 | 不展示内部错误码/堆栈（保留 traceId） | 错误文案统一映射；AI_BUSY 用例断言页面不含 `AI_BUSY`/`7002`；1001 用例断言不含 `1001`；traceId 明文展示便于反馈 | 页面 5/6/7/8 |
| 12 | 路由/占位入口 | `/ai` 指向 `AiChatView`；侧栏 + 顶部导航入口可用；comingSoon 删除 | `routes.spec`、`menu.spec` |

---

## 5. 测试覆盖与计数

### 5.1 新增用例（38）

| spec | 用例数 | 覆盖 |
| --- | --- | --- |
| `frontend/src/api/ai.spec.ts` | 9 | 请求形状/成功字段/FAQ/AI_BUSY+hotCourses/1001/6001/7002/网络/traceId |
| `frontend/src/views/ai/aiChat.spec.ts` | 16 | 校验边界/载荷/格式化/兜底矩阵/空结果/错误文案 |
| `frontend/src/views/ai/AiChatView.spec.ts` | 13 | 渲染/课程选项/提交/各兜底/错误态/loading/校验/键盘/降级 |
| **合计** | **38** | 全部 mock API 模块，**不发真实网络请求** |

### 5.2 基线回归

- 基线（M1.8 门禁 G4 r2）：**52 files / 347 tests**；
- 本次：**52 + 3 = 55 files**，**347 + 38 = 385 tests**；0 fail / 0 skip，基线无回归（含 `routes.spec`/`menu.spec` 既有断言更新后仍全绿）。

---

## 6. 验证命令与回显

均在 `C:\Users\byp\Desktop\CampusLearn AI\frontend` 下执行。

### 6.1 `npm run type-check`

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

TYPECHECK_EXIT=0
```

### 6.2 `npm run test`

```text
 Test Files  55 passed (55)
      Tests  385 passed (385)
   Start at  18:59:14
   Duration  23.75s

TEST_EXIT=0
```

- 新增 3 文件 38 用例全过；原 52 文件 347 用例无回归。
- 过程记录：首轮新增用例 **1 例失败**（限流 Retry-After 预期 12 秒，实现按契约向上取整为 13 秒）→ 修正断言为「12.4 → 13 秒」后全绿；非实现缺陷。

### 6.3 `npm run build`

```text
✓ built in 928ms
BUILD_EXIT=0
dist_files=95 raw_total_bytes=1039163 gzip_total_bytes=349625 gzip_total_kb=341.43
gzip_js_kb=295.27 gzip_css_kb=45.39
MOCKPAY_HITS=0
AICHAT_CHUNK=AiChatView-ClD8QanE.js size_bytes=12515 gzip_bytes=5176
```

- 构建门禁 1.5 MB gzip：全量 **341.43 KB ≈ 22.27%**，通过；`AiChatView` 懒加载分包 gzip **5.06 KB**。
- **生产构建 dist 无 `mock-pay` 字符串（0 命中）**：模拟支付入口仍由 `VITE_APP_ENV` 常量折叠 + 动态导入拆分保证，未因本页改动回归。

---

## 7. 实现要点（可复核）

1. **API 层薄封装**：`postAiChat` 复用 `apiRequestWithMeta`（token 注入/15s 超时/401 清会话/统一 `ApiError`），恒以 `stream:false` 提交并把外层 `traceId` 合并进返回值；不新增 axios 实例、不自造错误码。
2. **展示口径抽纯函数**（`aiChat.ts`）：校验/载荷/百分比/兜底提示/错误文案集中一处，页面模板仅渲染，便于单测与后续复用；错误文案对已知码统一改写，**不向用户暴露内部 code/堆栈**，仅保留 traceId。
3. **状态机**：`idle → loading → result/error` 单状态展示；提交时清空旧结果避免串味；`requestSeq` 丢弃过期响应；`submitting` 同时禁用按钮 + 组件内 guard，防重复提交。
4. **课程选择降级**：`fetchCourses({page:1,pageSize:100})` 失败仅置空 + 提示，不阻塞提问；提交时仅正整数 courseId 进请求（清空/0/非法值均视为不限课程）。
5. **兜底渲染**：`resolveFallbackNotice` 覆盖 FAQ/AI_BUSY/HOT_COURSE/OLLAMA/NONE+fallback；`hotCourses` 来自 T2.9 业务侧 AI_BUSY 降级，点击走 `course-detail` 路由；兜底标签用中文（如「FAQ 兜底」）而非枚举值。
6. **元素标准化**：只使用既有 Element Plus 组件（`ElAlert/ElButton/ElEmpty/ElInput/ElOption/ElSelect/ElSkeleton/ElTag`），无新增依赖、无 `components.d.ts` 手改。

---

## 8. 未决风险与限制

| # | 项 | 说明/影响 | 建议/责任 |
| --- | --- | --- | --- |
| R-1 | **T2.9 公网接口尚未提交** | 本任务开始时工作树干净且无 `AiChatController`；执行期间出现并行任务的 T2.7/T2.8/T2.9 未提交文件（非本任务写入）。本页按其实际 VO/服务实现逐字段核对（§2.1），但**未做真实 HTTP 联调**（本任务约束：测试 mock API、不发真实请求） | T2.9 完成后由 Lead 启动后端 + 前端 dev 做 E2E（正常回答/FAQ/AI_BUSY/3003/429），并核对 traceId 串联；G4 前确认工作树归属 |
| R-2 | 课程列表仅首 100 门 | `GET /courses` 分页上限 100；课程量 >100 时下拉不全 | MVP 可接受；如需全量可后续改远程搜索（不引入新依赖） |
| R-3 | 课程选项含未开通课程 | 课程列表返回全部上架课程；选中未开通课程 → 后端 3003，前端展示「先开通学习/换课程」统一文案；若用户无任何已开通课程也会 3003 | 与后端 T2.9 语义一致；如后续提供「我的可答疑课程」接口可优化选项 |
| R-4 | 未验证真实模型输出质量 | 本任务只做前端展示与错误/降级；RAG 引用命中率、兜底正确率属 T2.10/T2.14 评测范围 | T2.14 评测报告 |
| R-5 | P1 能力不在本页 | SSE 流式（AI-07）、会话历史、多轮上下文未实现（D-M2-08）；页面无流式 UI，`stream` 恒 false | T2.15/T2.16（P1） |
| R-6 | 空答案兜底为防御性展示 | 契约要求正常回答 citations 非空、兜底 answer 非空；空 answer 属异常，页面展示重试提示而非白屏 | 若 T2.9 出现空 answer 输出，属后端缺陷，前端已兜底 |

---

## 9. 写入范围与 git 状态

- 本任务写作用域：**`frontend/**`（12 项）+ 本证据文件**；未改后端/根 `pom.xml`/`Implements.md`/`docs/spec`/`docs/openapi`/`docs/plan`/其它 evidence；未启动后端/Redis；未新增依赖；未执行 `git add/commit`。
- 执行期间工作树另有并行任务产出（`campuslearn-core/src/main/java/com/campuslearn/ai/**`、`ai-service/**` 测试等未提交改动），**非本任务写入**，本任务仅只读用于 §2.1 契约核对。
- 本任务未触碰 `.env.local` / 任何密钥；生产构建产物未包含模拟支付入口。

---

## 10. 下一步建议（回答任务问题）

- **T2.13 可进入 Lead 验证（G4）**：前端三命令全绿、基线无回归、契约字段级核对完成；E2E 联调依赖 R-1（T2.9 落地）。
- **不建议立即并行 T2.11/T2.12**：`docs/plan/M2-tdd.md` 依赖为 T2.11 ← T2.4/T2.9、T2.12 ← T2.7/T2.9；当前 T2.7/T2.8/T2.9 尚在工作树推进。建议顺序：**T2.9 完成并合并 → 前端 `/ai` E2E 验收（AC-M2-14）→ 再开 T2.11/T2.12**；若资源允许，T2.11（RAG 管理）可与 T2.7/T2.8 并行推进，但其公网接口仍以 T2.9 的鉴权/错误映射为基座。

---

## 改版：对话流 UI（2026-12-03，用户确认方案①）

> 背景：用户确认**方案①**——把 `/ai` 从「表单式单问」改造成**气泡消息 + 页内历史**的对话流 UI。**后端契约不变**：每次发送仍只提交当前 `question` + 当前 `courseId`（可选）到 `POST /api/v1/ai/chat` 做单轮独立问答；历史仅存页面内存、刷新清空、**不随请求发送**、不持久化；未改 OpenAPI / M2 spec / plan。
> 执行：前端编码 Agent（2026-12-03，Windows PowerShell 7 / Node v20.19.6 / npm 10.8.2）；**未 git commit / 未 git add**。
> 范围：仅 `frontend/**`（4 个既有文件）+ 本证据文件**追加本节**；未改其它文档。

### 11.1 改动文件（4 改 + 本文件追加）

| 文件 | 行数变化 | 变更 |
| --- | --- | --- |
| `frontend/src/views/ai/aiChat.ts` | 222 → 348 | **追加**对话流消息模型 `AiChatMessage`（`id/role/content/response?/loading?/traceId?`）与工厂 `createUserMessage/createAssistantMessage/createAssistantLoadingMessage/createSystemMessage`；气泡展示派生 `shouldShowFaqBlock/shouldShowHotCourseBlock/shouldShowCourseFallbackAction/shouldShowCitationEmptyHint/hasAssistantMeta` 与 `assistantCitations/assistantFaqs/assistantHotCourses`；空态/页内历史常量。既有校验/载荷/格式化/错误文案函数**保持不动** |
| `frontend/src/views/ai/AiChatView.vue` | 638 → 1012 | **重写**为对话流页面：页头 + 工具条（课程选择 / 页内历史标注 / 新对话）+ 消息滚动区（自动滚底、`role="log"`/`aria-live`）+ 底部输入区；气泡 = 用户右 / AI 左 / 系统中性；AI 气泡内渲染 answer（`pre-wrap` 保留换行，**不用 v-html**）、置信度/兜底/熔断标签、引用（`<details>` 折叠 snippet）、FAQ、热门课程 `router-link`、无引用/空答案防御、model/latencyMs/traceId 小字 |
| `frontend/src/views/ai/aiChat.spec.ts` | 179 → 323 | 原 16 用例**全部保留**；新增 9 用例（消息工厂 5 + 气泡展示派生 4） |
| `frontend/src/views/ai/AiChatView.spec.ts` | 451 → 667 | **重写**为 18 个对话流用例（原 13 个表单式断言改为对话流断言/扩展） |
| `docs/evidence/self-M2-T2.13.md` | 原 §1–§10 全文保留 | 仅文末追加本节 |

未改动：`frontend/src/api/ai.ts`（契约类型/`postAiChat` 不变）、`frontend/src/api/ai.spec.ts`（9 用例原样全绿）、`frontend/src/router/routes.ts`、`frontend/src/layouts/**`、`frontend/package.json`、后端/OpenAPI/spec/plan。

### 11.2 交互与消息流

1. **单轮契约（零改动）**：点「发送」→ 仅 `postAiChat(buildAiChatPayload(当前问题, 当前课程))`、`stream=false`；页内历史**不随请求发送**（测试断言每轮请求体只有当前 `question[+courseId]`，无 `messages/history/sessionId`）。
2. **消息模型与替换**：`{id, role:'user'|'assistant'|'system', content, response?, loading?, traceId?}`；提交后**同步**插入用户气泡 + AI loading 气泡（「正在检索课程知识库并生成回答…」），成功按 id 替换为回答气泡、失败替换为 system 错误气泡；`requestSeq` 丢弃过期响应。
3. **输入区**：textarea 1–1000 字 + 实时字数；**Enter 发送、Shift+Enter 换行、Ctrl/⌘+Enter 也发送**、输入法组合中的 Enter 不发送；空/纯空白/超长不发送并内联提示；发送中按钮 loading+禁用+handler guard，防重复提交。
4. **AI 回答渲染**：answer 保留换行（`white-space: pre-wrap`，无 v-html）；置信度百分比 + fallback 中文标签 + 熔断标签；引用列表 title/similarity/可折叠 snippet（原生 `<details>`）+ docId/chunkId/courseId；`fallbackType=FAQ` 渲染 faqs question/answer；`AI_BUSY`/`HOT_COURSE` 渲染友好提示 + `hotCourses` 以 **router-link** 跳课程详情 + 课程中心入口；`OLLAMA`/`NONE+fallback` 通用提示；model/latencyMs/traceId 小字；**无引用且非兜底**显示「未返回引用来源」；空 answer 显示重试提示（不白屏）。
5. **错误**：1001/3003/6001/7002/网络/401 → system 中性气泡，统一中文文案（标题：正文）+ traceId（**不显示内部错误码/堆栈**）；错误后历史保留、可继续提问（不自动重试，避免重复命中限流/计费）。
6. **新对话**：清空消息（含 loading）与草稿、递增 `requestSeq` 丢弃迟到响应；**保留课程选择**；回到欢迎空态「从一个课程问题开始 / 例如：这门课适合零基础吗？」；发送中禁用「新对话」。
7. **页内历史标注**：工具条常驻「页内历史，刷新清空；多轮会话持久化为 P1」；**无 localStorage/sessionStorage**，刷新即清空。
8. **无障碍/样式**：`label for` + `aria-label`、消息区 `role="log" aria-live="polite"`、错误 `role="alert"`、键盘提交；Element Plus + scoped CSS，沿用 `.page/.surface` 设计变量；桌面按视口高度自适应 + 640px 断点（工具条竖排、气泡 92%、发送按钮整行），输入区随容器底部布局、不浮层遮挡。

### 11.3 测试计数（只增不减）

| spec | 改版前 | 改版后 | 说明 |
| --- | --- | --- | --- |
| `AiChatView.spec.ts` | 13 | **18** | 骨架/课程选项/发送气泡/loading+防重复/多轮历史不传后端/FAQ/AI_BUSY router-link/无引用/空答案/OLLAMA+NONE/1001/3003+6001/网络+401/空输入/超长/键盘/新对话/课程失败降级 |
| `aiChat.spec.ts` | 16 | **25** | 原 16 保留 + 消息工厂 5 + 气泡展示派生 4 |
| `api/ai.spec.ts` | 9 | 9 | 未改，原样全绿 |
| **本页合计** | **38** | **52** | **+14** |
| **全量** | **55 files / 385 tests** | **55 files / 399 tests** | **+14，0 fail / 0 skip，基线无回归** |

### 11.4 验证命令与回显（均在 `frontend/` 执行）

`npm run type-check`：

```text
> campuslearn-frontend@0.1.0 type-check
> vue-tsc --noEmit

TYPECHECK_EXIT=0
```

`npm run test`：

```text
 Test Files  55 passed (55)
      Tests  399 passed (399)
   Start at  20:07:31
   Duration  22.71s

TEST_EXIT=0
```

`npm run build`（`vue-tsc --noEmit && vite build`）：

```text
✓ built in 925ms
BUILD_EXIT=0
dist_files=93 raw_total_bytes=1044358 gzip_total_bytes=350982 gzip_total_kb=342.76
gzip_js_kb=295.75 gzip_css_kb=46.23
MOCKPAY_HITS=0
AICHAT_CHUNK_JS=AiChatView-C8cU9CzQ.js size_bytes=14406 gzip_bytes=5906
AICHAT_CHUNK_CSS=AiChatView-Dghl3yvV.css size_bytes=7365 gzip_bytes=1848
```

- 构建门禁 1.5 MB gzip：全量 **342.76 KB ≈ 22.85%**，通过；`AiChatView` 懒加载 JS+CSS 分包 gzip 合计 ≈ **7.58 KB**。
- **生产构建 dist 无 `mock-pay` 字符串（0 命中）**：模拟支付入口仍由 `VITE_APP_ENV` 常量折叠 + 动态导入拆分保证，未因本页改动回归。

### 11.5 未做项（P1 / 范围外）

- **多轮会话持久化**（`sessionId` 历史、跨刷新恢复）、**SSE 流式回答**（spec §6.3）→ **P1**，页面已标注「多轮会话持久化为 P1」；
- 真实后端/LLM E2E 联调（本任务测试 mock `@/api/ai`，不发真实请求）；
- 引用 snippet 展开态、移动端真实视口滚动位置由人工/浏览器验收（jsdom 无布局系统）。

### 11.6 未决风险（本轮新增）

| # | 项 | 说明/影响 | 建议 |
| --- | --- | --- | --- |
| R-7 | 页内历史不持久化 | 刷新/离开页面即清空（符合本期确认范围，UI 已明示） | P1 会话持久化时补 |
| R-8 | 仍为单轮独立问答 | 历史不发送后端，追问无跨轮上下文（后端模型不感知上文） | 符合本期契约；P1 多轮需契约变更 |
| R-9 | 错误后需重新输入问题 | 失败不自动重试、不恢复草稿（避免限流/重复计费）；错误气泡保留 traceId 供反馈 | 如需「一键重试」可 P1 加（非本期范围） |
| R-10 | jsdom 无布局 | 自动滚动/视口高度/移动端不遮挡仅由 CSS 保证，单测只断言 DOM 与 aria | Lead/E2E 浏览器验收（桌面 + 375px 视口） |
| R-11 | 引用折叠为原生 `<details>` | 无 JS 状态、跨浏览器基本一致；展开态交互未自动化测试 | 浏览器人工验收 |

### 11.7 写入范围与 git 状态（本轮）

- `git status --porcelain=v1 -uall`：**仅 4 项修改** —— `frontend/src/views/ai/{AiChatView.vue,AiChatView.spec.ts,aiChat.ts,aiChat.spec.ts}`，外加本证据文件追加；**未 git add / 未 git commit**。
- 未改后端 / `ai-service` / OpenAPI / `docs/spec` / `docs/plan` / 其它 evidence；未新增前端依赖；未触碰 `.env.local`；构建产物 `frontend/dist/` 为验证生成物（已在 `.gitignore`）；临时构建日志未落盘。

---

## 12. G5 MAJ-05 修复：AI 请求 timeout 30s（2026-12-03 22:31）

> 触发：M2 G5 独立审查 `docs/reviews/M2-review.md` **M2-MAJ-05**（major）——前端 axios 全局 15s **<** 实测单条最长正常 AI 答疑 **16.235s**，慢正常回答会先被浏览器判超时失败（用户看到失败而非答案）。
> 本轮写作用域：仅 `frontend/**` + 本证据文件；**未 git add / 未 git commit**；未改后端 / `ai-service` / 契约 / OpenAPI / 其它文档。

### 12.1 根因与修复口径

- **根因**：`frontend/src/api/http.ts` 全局 `REQUEST_TIMEOUT_MS = 15_000`，`postAiChat` 未覆写 `timeout` → 请求 15s 即被 axios abort。
- **实测参照**（`docs/evidence/M2-eval-report.md`、`self-M2-T2.14-fix.md`）：真实答疑 P95≈11.98s、单条最长 **16.235s**；业务单体 → ai-service read **25s**、ai-service → DashScope read **20s** → 三层超时倒挂（前端 15s 最短）。
- **修复**：仅 `POST /ai/chat` **单请求覆写 30s**（= 业务侧 25s + 网络/序列化余量 5s）；**全局实例默认 15s 保持不变**，其它普通 JSON 接口行为不变（文件上传 60s 单请求覆写模式同源）。
- **超时体验**：Axios timeout（无 HTTP 响应；浏览器 xhr 适配器 `ECONNABORTED`、Node http 适配器 / `clarifyTimeoutError` 为 `ETIMEDOUT`）在统一错误层（`toApiError`）细分为「请求超时，请稍后重试」；AI 答疑页错误气泡显示「请求超时：回答耗时较长，请稍后重试」，**不暴露** `timeout of xxxms exceeded` / `ECONNABORTED` 等技术细节。错误码仍沿用前端本地合成 `NETWORK_ERROR_CODE`（**不新增/不篡改契约错误码**），仅以 `ApiError.isTimeout` 细分语义。

### 12.2 改动文件（7 个，全部 `frontend/**`）

| 文件 | 改动 |
| --- | --- |
| `frontend/src/api/ai.ts` | 新增常量 `AI_CHAT_TIMEOUT_MS = 30_000`（JSDoc 写明三层超时对齐与实测数据）；`postAiChat` 的 `apiRequestWithMeta` 传入 `timeout: AI_CHAT_TIMEOUT_MS`（单请求覆写，不改全局实例默认值） |
| `frontend/src/api/errors.ts` | 新增 `TIMEOUT_ERROR_MESSAGE = '请求超时，请稍后重试'`；`ApiErrorOptions`/`ApiError` 增加只读 `timeout` 标记与 `isTimeout` getter（沿用 `NETWORK_ERROR_CODE`，不新增契约码） |
| `frontend/src/api/http.ts` | 新增 `isAxiosTimeout()`（无 HTTP 响应 + `ECONNABORTED`/`ETIMEDOUT`）；`toApiError` 超时分支返回友好文案 + `timeout: true`，技术细节只保留在 `cause`；`REQUEST_TIMEOUT_MS` 注释更新为「全局默认 15s，长耗时接口单请求覆写（上传 60s / AI 30s）」 |
| `frontend/src/views/ai/aiChat.ts` | `describeAiChatError` 的 `NETWORK_ERROR_CODE` 分支按 `isTimeout` 细分：超时 →「请求超时：回答耗时较长，请稍后重试」；真正网络不可达仍为「网络异常：请检查网络连接后重试」 |
| `frontend/src/api/ai.spec.ts` | **+2 用例**：① `postAiChat` 调用携带 `timeout=30000`，且 `REQUEST_TIMEOUT_MS=15000`、`http.defaults.timeout` 未变、30s > 业务 25s；② Axios `ECONNABORTED` 超时 → `ApiError.isTimeout=true` + 友好文案（无 `timeout`/`ECONNABORTED` 字样） |
| `frontend/src/api/http.spec.ts` | **+2 用例**：`ECONNABORTED` / `ETIMEDOUT` 且无响应均细分为「请求超时，请稍后重试」，错误码仍为 `NETWORK_ERROR_CODE` |
| `frontend/src/views/ai/aiChat.spec.ts` | **+1 用例**：超时系统气泡文案为「请求超时」且不含技术细节；非超时的网络错误仍展示「网络异常」（语义不被吞并） |

### 12.3 验证命令与结果（本机实测）

环境：Windows / PowerShell 7、Node v20.19.6 / npm 10.8.2；**修复前基线实测 55 files / 399 tests 全绿**。

`npm run type-check`（`vue-tsc --noEmit`）：

```text
TYPECHECK_EXIT=0
```

`npm run test`（`vitest run`）：

```text
 Test Files  55 passed (55)
      Tests  404 passed (404)
   Duration  25.60s
TEST_EXIT=0
```

- **55 files 不回归；399 → 404 tests（+5 新用例）全绿，0 fail / 0 skip**。

`npm run build`（`vue-tsc --noEmit && vite build`）：

```text
✓ built in 943ms
BUILD_EXIT=0
dist_files=93 raw_total_bytes=1044715
gzip_total_bytes=350742 gzip_total_kb=342.52
MOCKPAY_HITS=0
AICHAT_CHUNK_JS=AiChatView-Bva78ewa.js size_bytes=14519
```

- 构建门禁 1.5 MB gzip：全量 **342.52 KB ≈ 22.30%**，通过；**`dist/` 无 `mock-pay` 字符串（0 命中）**。
- 说明：jsdom + mock adapter 下单测断言的是 axios `config.timeout` 与超时错误归一（浏览器 15s/30s abort 行为由 axios 适配器自身保证）；「真实 16–20s 慢正常回答仍成功展示」需 Lead 在后端联调 / E2E 中验收（与本文件 §11.6 R-10 同口径）。

### 12.4 MAJ-05 关闭结论

- 审查要求两项均已落地：① `/ai/chat` 单请求 `timeout = 30000ms`（覆盖业务 25s + 网络余量，全局默认 15s 不变）；② 超时提示为友好中文文案、不露技术细节，并有单测守护（ai/http/aiChat spec 共 **+5 用例**）。
- `git status --porcelain=v1 -uall`：**本任务写入 = 仅 7 个 `frontend/**` 文件修改 + 本证据文件追加**（另：执行期间工作树存在其它 G5 修复任务的并行未提交后端改动，非本任务写入）；未 git add / 未 git commit；未改后端 / `ai-service` / OpenAPI / `docs/spec` / `docs/plan` / 其它 evidence；未新增前端依赖。
- 判定：**MAJ-05 已修复，关闭（待 G6/G7 复核）**。

