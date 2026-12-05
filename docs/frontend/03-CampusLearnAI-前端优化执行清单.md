# CampusLearn AI 前端优化执行清单

> 版本 v1.1 · 2026-12-05
> 用法：先读 `01-CampusLearnAI-前端UI-UX优化方法论.md`（流程），再读 `02-CampusLearnAI-前端全局优化规则.md`（约束），然后从本清单取任务卡。落地页任务额外读 `02` 文件 §14。
> 技能：ui-ux-pro-max、humanizer、web-design-reviewer 用于全站；design-taste-frontend（tasteskill 2.5.1）只用于 L 线落地页，前置条件是 Node 22+。
> 状态标记：`☐` 未开始，`◐` 进行中，`☑` 完成（必须附证据链接）。
> 铁律：一次只开一张任务卡；一张卡只做一个页面或组件。

---

## 1. 怎么用

1. 先做 B0（技能自检 + 基线），把数字填进 §9 的基线行。
2. 从 §2 页面清单选一个批次，按 §5 的批次入口条件开工。
3. 每个页面复制 §4 的任务卡模板，填写后贴给 Codex。
4. 每轮结束对照 §7 验收表逐项打勾，把命令回显和截图写进 §8 证据模板。
5. 全批完成后跑全量门禁，更新 §9 进度表，再开下一批。
6. 需要营销/落地页时走 L 线（§2 末、§5 末），先按 `01` 文件 §6.7 切 Node 22，收工切回并重跑前端门禁。

推荐的前置提示词（每轮对话开头都贴）：

```text
先读这三个文件，再开始：
- C:\Users\byp\Desktop\CampusLearn AI\AGENTS.md
- C:\Users\byp\Desktop\CampusLearn AI\docs\frontend\02-CampusLearnAI-前端全局优化规则.md
- 目标页面的 spec 与组件文件

约束：只改本任务卡列出的文件；不新增依赖；不改接口契约；不删测试；
每轮结束贴命令原始回显，不接受"已完成"自述。

若是落地页任务：额外读 02 文件 §14，开工前先 arm gate，收口贴 GATE 行。
```

---

## 2. 页面清单

行数与 hex 数来自 2026-12-05 静态扫描，可作为优先级参考，不作为问题结论。`hex` 只统计 `.vue` / `.css` 字面量，不含 `index.css` 里的 token 定义。

### B1 Shell 与全局样式（先做）

| 状态 | 页面/文件 | 路由 | 关键检查点 |
| --- | --- | --- | --- |
| ☐ | `src/styles/index.css` | — | token 收敛、对比度修正、间距/字号刻度、reduced-motion |
| ☐ | `src/layouts/MainLayout.vue` | 全局壳 | **窄屏导航入口**、sticky 偏移、头像菜单键盘可达 |
| ☐ | `src/App.vue` | — | Element Plus locale 与全局配置 |
| ☐ | `index.html` | — | viewport、theme-color、description、favicon |
| ☐ | `views/error/NotFoundView.vue` | 任意未知路径 | 返回路径、对比度、按钮语义 |
| ☐ | `views/error/ForbiddenView.vue` | `/403` | 返回路径、权限说明文案 |

### B2 学生主链路（逐个做）

| 状态 | 页面 | 文件 | 路由 | 行数 | hex | 关键检查点 |
| --- | --- | --- | --- | --- | --- | --- |
| ☐ | 登录 | `views/auth/LoginView.vue` | `/login` | 130 | 0 | 表单 label、错误就近、提交 loading、品牌区对比度 |
| ☐ | 注册 | `views/auth/RegisterView.vue` | `/register` | 263 | 1 | 双列表单窄屏改单列、校验提示、密码规则文案 |
| ☐ | 课程列表 | `views/course/CourseList.vue` | `/courses` | 441 | 6 | 筛选表单可读性、结果条数 aria-live、空态、移动端筛选折叠 |
| ☐ | 课程卡片 | `views/course/components/CourseCard.vue` | — | 177 | 6 | hover hex、标题截断、焦点环、标签溢出 |
| ☐ | 课程详情 | `views/course/CourseDetail.vue` | `/courses/:id` | 1024 | 12 | 长页结构、章节与价格层级、下单 CTA、移动端 |
| ☐ | 确认下单 | `views/order/Checkout.vue` | `/checkout/:courseId` | 560 | 8 | 金额展示、幂等键提示、提交 loading、不可下单原因说明 |
| ☐ | 我的订单 | `views/order/OrderList.vue` | `/orders` | 296 | 1 | 状态标签语义、筛选 URL 同步、空态、分页 |
| ☐ | 订单详情 | `views/order/OrderDetail.vue` | `/orders/:id` | 466 | 2 | 状态时间线可读性、取消确认、金额与时间格式 |

### B3 学习、AI 与资料

| 状态 | 页面 | 文件 | 路由 | 行数 | hex | 关键检查点 |
| --- | --- | --- | --- | --- | --- | --- |
| ☐ | 我的学习 | `views/learning/LearningList.vue` | `/learning` | 436 | 5 | 进度可读性、继续学习入口、空态、移动端卡片 |
| ☐ | 学习详情 | `views/learning/LearningDetail.vue` | `/learning/:courseId` | 1216 | 7 | 最大页面：先读全文再限定区域；章节导航、进度上报反馈、文档/视频切换、键盘 |
| ☐ | 学习总览弹窗 | `views/learning/components/CourseLearningOverviewDialog.vue` | — | 221 | 1 | 弹窗焦点管理、Esc、表格窄屏 |
| ☐ | AI 答疑 | `views/ai/AiChatView.vue` | `/ai` | 1012 | 14 | 气泡可读性、引用折叠、长回答滚动、发送中状态、Enter 语义、移动端输入区 |
| ☐ | 个人资料 | `views/user/ProfileView.vue` | `/me` | 691 | 3 | 表单分组、头像上传、改密流程、label 与错误就近 |
| ☐ | 推荐区块 | `components/recommend/RecommendSection.vue` | — | — | 6 | 空态静默策略、卡片密度、与课程卡片视觉一致 |
| ☐ | 文件上传 | `components/FileUpload.vue` | — | — | 10 | 拖拽区键盘/点击、进度、错误与重试、类型大小提示 |

### B4 管理端

| 状态 | 页面 | 文件 | 路由 | 行数 | hex | 关键检查点 |
| --- | --- | --- | --- | --- | --- | --- |
| ☐ | 课程列表 | `views/admin/course/AdminCourseList.vue` | `/admin/courses` | 398 | 2 | 表格窄屏、状态筛选、行内操作触控尺寸 |
| ☐ | 课程表单 | `views/admin/course/AdminCourseForm.vue` | 新建/编辑 | 520 | 0 | 长表单分组、上下架状态机按钮可见性、保存 loading |
| ☐ | 章节面板 | `views/admin/course/CourseChaptersPanel.vue` | — | 589 | 3 | 增删改排序、删除二次确认文案、拖拽替代操作 |
| ☐ | 文档面板 | `views/admin/course/CourseDocumentsPanel.vue` | — | 463 | 4 | 上传、试看设置、删除确认、空态 |
| ☐ | 销量卡 | `views/admin/course/CourseSalesCard.vue` | — | 219 | 4 | 数字可读性、对比度、移动端堆叠 |
| ☐ | 学生进度 | `views/admin/course/AdminCourseStudents.vue` | `/admin/courses/:courseId/students` | 435 | 2 | 表格横向滚动、进度列、空态 |
| ☐ | 用户管理 | `views/admin/user/AdminUserList.vue` | `/admin/users` | 563 | 5 | 冻结确认、角色标签、筛选表单 |
| ☐ | 订单管理 | `views/admin/order/AdminOrderList.vue` | `/admin/orders` | 416 | 3 | 状态筛选、金额对齐、时间格式 |
| ☐ | 审计日志 | `views/admin/audit/AdminAuditLog.vue` | `/admin/audit` | 323 | 2 | 等宽字体使用、长字段折行、筛选 |
| ☐ | AI 质量台 | `views/admin/ai/AdminAiQualityView.vue` | `/admin/ai/quality` | 721 | 6 | 指标卡、低置信列表、加载失败重试 |
| ☐ | FAQ 管理 | `views/admin/ai/AdminAiFaqView.vue` | `/admin/ai/faq` | 531 | 6 | 编辑弹窗焦点、表单校验、空态 |

### B5 收尾

| 状态 | 事项 | 检查点 |
| --- | --- | --- |
| ☐ | 跨页一致性 | 导航高亮、三态样式、按钮尺寸、标题层级 |
| ☐ | 文案统一 | 按《全局规则》§8 做一遍全站术语与 AI 腔清查 |
| ☐ | 全量验收 | 门禁、E2E、构建体积、截图归档、独立审查 |

### L 线（可选）：营销/落地页

| 状态 | 事项 | 产物 | 关键检查点 |
| --- | --- | --- | --- |
| ☐ | L0 环境 | Node 22 可用、Edge 可用 | `node --version` 为 v22.x；`copy-lint` 能跑 |
| ☐ | L1 立项 | `landing/` 工程 | kind=software、主行动="免费注册"、素材清单 |
| ☐ | L2 文案 | copy 层文档 + 页面文案 | 事实表、声音卡、无 stock phrase、中文人工通读 |
| ☐ | L3 构建 | `landing/index.html` + assets | gate arm、四视口截图、动效层保留 |
| ☐ | L4 收口 | 证据 + 报告 | `GATE: PASS` 或 `GATE: OPEN` + open FAIL；Node 切回 20.19.6 并重跑前端门禁 |

---

## 3. 基线审计清单（B0 一次性做完）

### A. 构建与测试
- ☐ 三项门禁当前通过，回显入证
- ☐ `npm run build` 记录各 chunk 未压缩与 gzip 体积
- ☐ E2E 可跑或登记不可跑原因

### B. 颜色与 token
- ☐ hex 分布统计（按文件）
- ☐ `!important`、内联 `style=` 计数
- ☐ `--cl-muted` 对比度确认（页面底色、白卡片两处）
- ☐ 状态色是否齐全（success/warning/danger/info）

### C. 排版
- ☐ 字号分布：是否有 <12px 的正文
- ☐ 字重是否有 650 / 750 这类非刻度值
- ☐ 中文标题是否有负字距
- ☐ 字体栈与实际加载字体是否一致（Inter / JetBrains Mono 均未引入，实际走系统回退）

### D. 布局与响应式
- ☐ 375 / 768 / 1280 / 1440 四视口截图
- ☐ 是否存在横向滚动
- ☐ 窄屏导航入口（当前缺口）
- ☐ 表格窄屏策略

### E. 可访问性
- ☐ 图片 alt 覆盖
- ☐ 图标按钮 aria-label
- ☐ 焦点可见性（Tab 走一遍）
- ☐ 表单 label 与错误关联
- ☐ 对话框焦点与 Esc
- ☐ reduced-motion 覆盖
- ☐ 对比度问题清单

### F. 交互状态
- ☐ 列表页三态
- ☐ 详情页三态
- ☐ 提交类按钮 loading / 防重复
- ☐ 危险操作确认
- ☐ 空态是否有下一步

### G. 表单
- ☐ label 是否可见
- ☐ 校验时机
- ☐ 失败是否保留输入
- ☐ 金额/日期格式是否统一

### H. 文案
- ☐ 术语表比对
- ☐ AI 腔清单比对
- ☐ 错误文案是否有下一步
- ☐ 按钮是否动词 + 对象

### I. 性能
- ☐ 路由懒加载是否覆盖
- ☐ 图片是否声明尺寸
- ☐ 列表是否分页/有上限
- ☐ 单 chunk 体积

### J. 安全与契约
- ☐ `v-html` 使用（应为 0）
- ☐ `VITE_*` 是否只有公开配置
- ☐ 错误提示是否暴露内部信息
- ☐ 前端权限点与后端 403 行为一致

### K. 设计品味（仅 L 线落地页）

按技能 checklist 人工过一遍，不跑业务页：

- ☐ 首屏说清卖什么、给谁，带一个硬事实
- ☐ 一屏一个 section，hero 独占首屏
- ☐ 左右内容边缘对齐，无横向滚动
- ☐ 视觉下方没有说明文字或 caption
- ☐ 视觉在 1440 / 1024 / 768 / 390 都能渲染，不出现空画布
- ☐ 真实照片或明确的同类替身，无伪造客户/评价/数字
- ☐ 页面设计色无紫色（品牌例外有 waiver）
- ☐ hover 微动效保留；无滚动渐显、视差、滚动劫持
- ☐ `prefers-reduced-motion` 下静止
- ☐ 一个系统：一组按钮、一种卡片、一个圆角刻度、一套字号
- ☐ 键盘可达、焦点可见、图片 alt、标题层级
- ☐ 触控目标 ≥44px，窄屏无重叠
- ☐ 文案机检 `copy-lint` 无未解释的 FAIL；中文人工通读
- ☐ `perf.mjs` 无 FAIL；图片有尺寸、懒加载

---

## 4. 单页任务卡模板

```markdown
## 任务卡：<页面名>

- 批次：B?
- 页面路由：/xxx
- 写作用域（只改这些文件）：
  - frontend/src/views/<area>/<Page>.vue
  - frontend/src/views/<area>/<helper>.ts（如需）
  - frontend/src/views/<area>/<Page>.spec.ts（如需）
- 参考文件（只读）：
  - docs/frontend/02-CampusLearnAI-前端全局优化规则.md
  - frontend/src/styles/index.css
  - docs/spec/FE-mvp.md（相关段落）

### 目标
<一句话：这个页面优化后应该是什么样>

### 诊断（第一轮只读，先输出）
1. 现状截图：<路径>
2. 三态是否齐全、错误是否可重试
3. 键盘与焦点问题
4. 硬编码颜色/字号清单
5. 文案问题
6. 移动端问题
输出格式：问题清单表（编号 / 严重度 P1-P3 / 位置 文件:行 / 建议改法）

### 本次范围（人确认后）
- [ ] 问题 1
- [ ] 问题 2
- [ ] 问题 3
超出本页的问题不改，记到"移交"。

### 红测
- [ ] <新增/修改的 spec 用例>

### 实现约束
- 不改接口契约、不改路由、不新增依赖、不删测试
- 颜色走 token；动效 ≤250ms；触控 ≥44px

### 验证命令
cd frontend
npm run type-check
npm run test
npm run build

### 截图
375 / 768 / 1280 / 1440，before/after 各一组

### 证据
docs/evidence/FE-ux-<batch>.md 追加一节

### 移交（本页发现但不改）
- <问题 / 建议批次>
```

---

## 5. 批次执行步骤

### B0 准备（0.5 天）

入口：技能已安装，前端能启动或已知不能启动的原因。

动作：
1. 跑 §6 的 T1 前置自检（技能可见性、python、node）。
2. 跑门禁，记录基线。
3. 跑 §3 审计清单，产出 `docs/evidence/FE-ux-baseline.md`。
4. 截四个视口的 4 个样本页（登录、课程列表、课程详情、我的学习）。

退出：基线与截图齐；问题清单进入 B1/B2 任务卡。

### B1 Shell + 设计系统（1 天）

入口：B0 完成；移动导航方案已经人确认（抽屉 / 底栏 / 更多菜单）。

动作：
1. 生成 `docs/design-system/campuslearn-ai/MASTER.md`（T2 模板）。
2. 合并 token，补语义色与 focus 环。
3. 修移动导航缺口。
4. 统一页面骨架、头部/侧栏/页脚响应式。
5. 错误页收尾。

退出：MASTER.md 与 token 一致；四视口导航可用；门禁全绿。

### B2 学生主链路（1.5–2 天）

入口：B1 完成。

顺序：登录 → 注册 → 课程列表 + 卡片 → 课程详情 → 下单 → 订单列表 → 订单详情。

原因：前一个页面的样式与组件会成为后一个页面的参照，先做上游能减少返工。

退出：7 页 DoD 全绿；下单链路 E2E 通过或登记替代；截图归档。

### B3 学习、AI 与资料（1.5 天）

入口：B2 完成。

注意：
- `LearningDetail.vue` 1216 行，先整读，再分区域改（章节导航、进度反馈、文档/视频、移动端）。
- `AiChatView.vue` 1012 行，先确认引用折叠、长回答、发送中状态、输入区键盘行为。
- 这两页不建议一轮改完，拆成 2–3 张任务卡。

退出：6 项 DoD 全绿；移动端输入区可用。

### B4 管理端（1.5 天）

入口：B3 完成。

策略：管理端优先解决"表格窄屏 + 行内操作触控 + 危险确认 + 表单 loading"，视觉密度保持紧凑，不追花哨。

顺序：课程列表 → 课程表单 → 章节/文档/销量面板 → 学生进度 → 用户 → 订单 → 审计 → AI 质量台 → FAQ。

退出：11 项 DoD 全绿；表格在 375 宽不溢出；危险操作有确认。

### B5 收尾与验收（1 天）

入口：B1–B4 完成。

动作：
1. 跨页一致性检查（§7 验收表全量走一遍）。
2. 按《全局规则》§8 做全站文案清查（T5 模板）。
3. 全量门禁 + E2E + 构建体积对比。
4. 独立审查（T7 模板），问题清单修复后重跑。
5. 归档证据，更新进度表。

退出：项目级 DoD 全绿；人类验收。

### L 线：营销/落地页（可选，1–2 天）

入口：确认需要欢迎页/官网/演示页；`frontend` 当前门禁全绿（作为回归基线）。

步骤：

1. **切 Node 22**：`nvm install 22` → `nvm use 22` → `node --version` 确认 v22.x；确认 Edge 可用。
2. **建独立工程**：`landing/`，复制 kit：`Copy-Item "$TASTE\assets" "$LAND\assets" -Recurse`（约 33MB，记得 gitignore）。
3. **arm gate**：在 `landing/` 下执行 `node "$TASTE\scripts\gate.mjs" --start index.html --kind software --category "在线课程与 AI 答疑平台" --primary "免费注册"`。
4. **写文案**：按 `references/copy-voice.md` 写事实表与声音卡，再写各 section；中文过 humanizer 与《全局规则》§8。
5. **规划屏幕与 deal**：按技能第 3–4 步，记录 palette / pairing / hero / moments 到 plan 第 2 行和页面顶部注释。
6. **构建**：按技能第 5 步，用 starter 与 kit 组件，不手写自己的动画脚本。
7. **检查与 gate**：copy-lint → consistency → layout check → shoot → perf → gate，修到 `GATE: PASS` 或 rounds 用尽。
8. **收口**：截图（1440/1024/768/390）进 `docs/evidence/`；写报告；`nvm use 20.19.6` 后重跑 `frontend` 三条门禁命令。

退出：`GATE: PASS` 或 `GATE: OPEN` + 清单；素材与 waiver 有记录；前端门禁回到全绿。

### 借用 checklist 审查业务页（B 线内可选）

入口：某页 B 线 DoD 已过，还想做一轮"品味"复查。

步骤：

1. 打开 02 文件 §14.3 的对照表，只挑与业务页相关的行（边缘、单一系统、hover、对比度、44px、文案、a11y）。
2. 四个视口截图，人工比对；不跑 gate，不引入技能的 section 结构。
3. 成立的问题按普通 B 线任务卡处理；不成立的不硬改。

退出：复查记录进证据；没有产生范围外改动。

---

## 6. Codex 提示词模板

### T1 技能与环境自检

```text
请检查优化环境，只输出结论，不改代码：
1. 运行 `python --version`、`node --version`、`npm --version`，贴原始回显；说明当前 Node 是 20 还是 22（落地页任务必须是 22）。
2. 确认这四个技能文件存在，读取各自的 name / description：
   - C:\Users\byp\.codex\skills\ui-ux-pro-max\SKILL.md
   - C:\Users\byp\.codex\skills\humanizer\SKILL.md
   - C:\Users\byp\.codex\skills\web-design-reviewer\SKILL.md（可选）
   - C:\Users\byp\.codex\skills\design-taste-frontend\SKILL.md（仅落地页任务）
3. 读 C:\Users\byp\Desktop\CampusLearn AI\docs\frontend\02-CampusLearnAI-前端全局优化规则.md，
   用一句话总结与我接下来任务相关的三条硬约束。
4. 落地页任务额外确认：技能包大小与位置、Edge 是否可用、`landing/` 是否已存在、是否已有 `.taste-skill/build.json`。
5. 说明当前会话是否支持截图或浏览器自动化；不支持就直说。
```

### T2 设计系统固化（B1）

```text
任务：为 CampusLearn AI 前端生成并合并设计系统。遵守 docs/frontend/02-CampusLearnAI-前端全局优化规则.md。

步骤：
1. 用 ui-ux-pro-max 技能检索产品方向，命令：
   Push-Location C:\Users\byp\.codex\skills\ui-ux-pro-max
   python scripts/search.py "education saas course platform" --design-system -f markdown --persist -p "CampusLearn AI" --output-dir "C:\Users\byp\Desktop\CampusLearn AI\docs"
   先检查 docs/design-system/campuslearn-ai/MASTER.md 是否已存在；存在就停下问我，不要加 --force。
2. 读 frontend/src/styles/index.css，列出已有 token 与检索结果的差异。
3. 产出合并方案（先不要改代码）：
   - 保留的品牌色
   - 要新增的语义 token（含建议值）
   - 被拒绝的候选与理由
4. 我确认后再改 index.css 与 MASTER.md。
5. 改完跑：npm run type-check、npm run test、npm run build，贴回显。

禁止：改品牌色、引入字体/依赖、动页面结构。
```

### T3 单页诊断（只读）

```text
任务：诊断页面 <页面文件> 的 UI/UX 问题，只读不改。遵守 docs/frontend/02-CampusLearnAI-前端全局优化规则.md。

请依次：
1. 读完整页面、它的子组件、对应 spec、frontend/src/styles/index.css。
2. 用 ui-ux-pro-max 检索本页最痛的 1–2 个问题，例如：
   python scripts/search.py "<关键词>" --domain ux -n 5
3. 输出问题清单表：编号 / 严重度 P1-P3 / 文件:行 / 现象 / 改法 / 是否属于本页。
4. 标出三类必查项：三态是否齐全、键盘与焦点、移动端表现。
5. 不要写任何代码。

我会挑其中几条进入实现轮。
```

### T4 单页实现（TDD）

```text
任务：按任务卡实现 <页面名> 的优化。只改任务卡列出的文件。

先读：
- docs/frontend/02-CampusLearnAI-前端全局优化规则.md
- 任务卡（下面粘贴）
- 页面文件、子组件、spec、styles/index.css

要求：
1. 先补/改 spec（红），再实现（绿）。
2. 颜色只从 token 取；缺 token 先在 index.css 加并登记。
3. 三态、焦点、触控尺寸、文案按规则 §5–§8。
4. 不新增依赖，不改接口与路由，不删测试。
5. 跑门禁并贴原始回显：
   cd frontend
   npm run type-check
   npm run test
   npm run build
6. 输出改动清单（文件 + 行为变化 + 未做项），不要写"已完成"这类结论。

任务卡：
<粘贴 §4 模板填写后的内容>
```

### T5 文案 humanizer

```text
任务：用 humanizer 技能改写 <文件> 的界面文案。遵守规则 §8。

步骤：
1. 用文件模式读完整文件。
2. 标出 AI 腔：口号、对偶拔高、三连排比、破折号连接、无信息收尾、系统腔、过度承诺。
3. 按术语表统一用词；人称统一用"你"。
4. 只回写字符串，不改代码、变量、错误码、路由名、注释里的技术说明。
5. 改写后列一张 before → after 表（最多 20 行），说明每条的改动理由（一句话）。
6. 若改了测试断言里的文案，单独列出并说明校验意图未变。

禁止：编造事实或承诺；改动页面结构；批量改动其它文件。
```

### T6 验证与证据

```text
任务：干净 shell 重跑验证并写证据，不改代码。

1. 依次运行并贴原始回显（含退出码）：
   cd frontend
   npm run type-check
   npm run test
   npm run build
2. 统计 dist 体积与最大的 5 个 chunk，和基线对比。
3. 检查 git diff 是否只包含任务范围内的文件。
4. 按 docs/evidence/FE-ux-<batch>.md 模板追加一节，写入命令回显、截图路径、剩余问题。
5. 明确列出"未验证项"和原因。

不接受"应该没问题"这类判断，只贴事实。
```

### T7 独立审查

```text
任务：独立审查这次前端改动，不修改代码。

输入：git diff、任务卡、证据文件。

按顺序检查并输出问题清单（文件:行 / 严重度 / 依据规则编号）：
1. 契约一致性：接口调用、错误码、字段是否被改动
2. 交互完整性：三态、防重复、危险确认、焦点
3. 可访问性：对比度、焦点可见、语义、aria
4. 视觉一致性：hex、字号、间距、圆角是否走 token
5. 性能：chunk 体积、懒加载、列表渲染
6. 测试覆盖：新增逻辑是否有 spec，断言是否被放宽
7. 敏感信息：token、内部地址、日志

结论只写"通过 / 需修复（附清单）"。不要替作者解释。
```

### T8 落地页构建（design-taste-frontend）

```text
任务：用 design-taste-frontend 技能在 landing/ 构建 CampusLearn AI 欢迎落地页。遵守 02 文件 §14。

前置（不满足就停下问人）：
1. `node --version` 是 v22.x；不是就先 `nvm install 22` 再 `nvm use 22`。
2. 技能路径 C:\Users\byp\.codex\skills\design-taste-frontend 存在，SKILL.md 可读。
3. landing/ 是独立目录，不改 frontend/ 的业务代码、路由与 token。

流程：
1. 先读技能 references 的 copy-voice.md、copy.md、system.md、layout-v4.md、sections.md。
2. 写 brief 与 plan：kind=software，卖什么、谁买、主行动（免费注册）、真实素材清单。
   plan 第 1 行写 kind，第 2 行写 deal（palette 与适配理由）。
3. 复制 kit 并在 landing/ 下 arm gate：
   node "$TASTE\scripts\gate.mjs" --start index.html --kind software --category "在线课程与 AI 答疑平台" --primary "免费注册"
4. 按技能第 2–5 步写文案、规划屏幕、deal、构建。文案顺序：copy 层 → humanizer → 项目术语。
5. 检查：copy-lint、consistency、layout check、shoot、perf；每次只跑一个，前台执行。
6. 修到 gate 收口：
   node "$TASTE\scripts\gate.mjs" index.html
7. 报告固定格式：GATE 行 → waiver 与 open FAIL → kind 与 deal → 文案 WARN → 检查器 / 布局 / perf → 素材清单。
8. 收工 `nvm use 20.19.6`，到 frontend 跑三条门禁命令并贴回显。

禁止：修改技能包 assets/、scripts/；伪造 GATE 或隐藏 open FAIL；自写动画脚本替代 motion 层；
落地页设计里出现紫色（品牌例外必须写 waiver）；改 frontend/ 的业务代码或路由。
```

### T9 业务页品味审查（借用 checklist，不跑 gate）

```text
任务：用 design-taste-frontend 的 checklist 子集检查 <页面>，只读，不跑 gate，不改结构。

先读 02 文件 §14.3 的对照表，然后检查：
1. 四个视口（375/768/1280/1440）截图，看左右边缘是否对齐、有没有横向滚动。
2. 单一系统：按钮样式、卡片样式、圆角、字号是否各自只有一套。
3. hover / focus / active 反馈是否可见；触控目标是否 ≥44px。
4. 对比度与焦点环（用 02 文件 §13.2 的脚本）。
5. 文案：标题是否说清内容，按钮是否动词 + 对象，有无 AI 腔。
6. 性能：图片尺寸、懒加载、列表是否分页。

输出：问题清单表（编号 / 严重度 / 位置 / 依据规则），只列与业务页相关的问题。
技能里只适用于营销页的规则（一屏一 section、dealt moments、shader 场景）不要报。
```

---

## 7. 验收表模板

| 页面 | 视觉一致 | 响应式 | 可访问性 | 交互状态 | 表单 | 文案 | 性能 | 门禁 | 截图 | 证据 | 审查 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 登录 | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ |
| 课程列表 | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ |
| 课程详情 | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ |
| 我的学习 | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ |
| AI 答疑 | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ |
| 待补充 |  |  |  |  |  |  |  |  |  |  |  |

落地页（L 线）单独一张表：

| 页面 | 首屏 | 一屏一 section | 边缘 | 素材 | 紫色 | 动效 | 键盘 | 文案 | perf | GATE | 截图 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `landing/index.html` | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ | ☐ |

---

## 8. 证据文件模板

```markdown
# FE UX <批次> 证据

- 日期：YYYY-MM-DD
- 执行：<Agent / 人>
- 范围：<页面清单>
- 写入范围：<文件清单>

## 1. 环境
Node v20.19.6 / npm 10.8.2 / Python 3.14.3 / 浏览器 Edge（Playwright channel msedge）

## 2. 门禁回显

$ npm run type-check
<原始回显>
[exit code: 0]

$ npm run test
<原始回显，含 Test Files / Tests 汇总>
[exit code: 0]

$ npm run build
<原始回显，含 chunk 体积与 gzip>
[exit code: 0]

## 3. 体积对比
| 指标 | 优化前 | 优化后 | 变化 |
| 全量未压缩 | ... | ... | ... |
| 最大 chunk | ... | ... | ... |

## 4. 截图
| 页面 | 375 | 768 | 1280 | 1440 |
（链接到 docs/evidence/screenshots/ux-<batch>/）

## 5. 前后对比
| 项 | before | after |
| 页面 hex 数 | | |
| !important | | |
| 对比度问题 | | |

## 6. 剩余问题
| 问题 | 原因 | 建议批次 |

## 7. 未验证项
- ...

## 8. 落地页 GATE（如有）

$ node "$TASTE\scripts\gate.mjs" index.html
<GATE 行与 open FAIL 原文>
[exit code: N]

waivers：<条数 / 每条 check + target + reason>
素材清单：<照片 / 同类替身 / 图标来源，逐张列>
Node：落地页用 v22.x，收工切回 v20.19.6，frontend 门禁回显见第 2 节
```

---

## 9. 进度追踪表

| 批次 | 页面数 | 状态 | 负责人 | 证据 | 审查结论 |
| --- | --- | --- | --- | --- | --- |
| B0 基线 | 4 | ☐ | | `docs/evidence/FE-ux-baseline.md` | |
| B1 Shell | 6 | ☐ | | | |
| B2 学生主链路 | 8 | ☐ | | | |
| B3 学习与 AI | 7 | ☐ | | | |
| B4 管理端 | 11 | ☐ | | | |
| B5 收尾 | — | ☐ | | | |
| L 线 落地页（可选） | 5 步 | ☐ | | | |

基线数字（B0 后填写，之后每批更新）：

| 指标 | 基线 2026-12-05 | 当前 |
| --- | --- | --- |
| 页面/组件 hex 数 | 122 | |
| `!important` 数 | 0 | |
| `:deep()` 数 | 32 | |
| 小于 12px 字号数 | 待测 | |
| dist 未压缩体积 | 约 1.04MB | |
| 最大 JS chunk | 约 322KB | |
| 对比度不达标组合 | muted/bg 4.44:1 | |

---

## 附录 A：无后端时截图基线脚本

后端不在 18080 时，可以用 Playwright 拦截接口返回固定数据，只截 UI。文件放在 `frontend/e2e/visual-baseline.spec.ts`，属于测试资产，不改产品代码。

```ts
import fs from 'node:fs'
import { test } from '@playwright/test'

const OUT = '../docs/evidence/screenshots/ux-baseline'

test('visual baseline', async ({ page }) => {
  fs.mkdirSync(OUT, { recursive: true })

  // 统一把业务接口替换为固定返回，避免依赖后端
  await page.route('**/api/v1/**', (route) =>
    route.fulfill({
      status: 200,
      contentType: 'application/json',
      body: JSON.stringify({
        code: 0,
        message: 'ok',
        data: { records: [], total: 0, page: 1, pageSize: 12 },
        traceId: 'visual-baseline'
      })
    })
  )

  for (const width of [375, 768, 1280, 1440]) {
    await page.setViewportSize({ width, height: 900 })
    await page.goto('/courses')
    await page.screenshot({ path: `${OUT}/courses-${width}-before.png`, fullPage: true })
  }
})
```

注意：

1. mock 返回空列表时页面呈现空态，适合检查骨架、空态、筛选区，不能替代真实数据的视觉评审。
2. 登录后才可见的页面需要 storageState；没有后端时先只截公开页面。
3. 跑法：`$env:E2E_BROWSER_CHANNEL='msedge'; npx playwright test e2e/visual-baseline.spec.ts`（在 `frontend/` 下）。
4. 截图路径相对 `frontend/` 的当前工作目录。

---

## 附录 B：常用文件索引

| 用途 | 文件 |
| --- | --- |
| 全局契约 | `AGENTS.md`、`TECH_STACK.md`、`Implements.md` |
| 前端规格 | `docs/spec/FE-mvp.md` |
| 前端 TDD 旧计划（仅参考） | `docs/plan/FE-tdd.md` |
| 交付流程 | `docs/01-process.md` |
| 环境事实 | `docs/00-environment.md` |
| token 与全局样式 | `frontend/src/styles/index.css` |
| 布局壳与导航 | `frontend/src/layouts/MainLayout.vue`、`layouts/menu.ts` |
| 反馈与错误 | `frontend/src/utils/feedback.ts`、`src/api/errors.ts` |
| 金额/日期/分页工具 | `frontend/src/utils/money.ts`、`datetime.ts`、`pagination.ts` |
| 路由 | `frontend/src/router/routes.ts`、`index.ts`、`guard.ts` |
| E2E | `frontend/e2e/**`、`frontend/playwright.config.ts` |
| 设计系统产物（B1 生成） | `docs/design-system/campuslearn-ai/MASTER.md` |
| 技能安装位置 | `C:\Users\byp\.codex\skills\` |
| 落地页技能包 | `C:\Users\byp\.codex\skills\design-taste-frontend\`（约 35MB，assets 约 33MB） |
| 落地页 gate 与参考 | `<skill>\scripts\gate.mjs`、`<skill>\references\gate.md`、`<skill>\references\perf.md` |
| 落地页工程（建议） | `landing/`（默认不入库；kit 复制到 `landing/assets/`） |
