# CampusLearn AI 前端全局优化规则

> 版本 v1.1 · 2026-12-05 · 生效范围 `frontend/**`，L 线落地页为 `landing/**`
> 定位：前端优化的执行合同。给 Codex（deepseek-v4-flash）和所有参与前端改动的 Agent 用。
> 配套文件：`01-CampusLearnAI-前端UI-UX优化方法论.md`（流程与命令）、`03-CampusLearnAI-前端优化执行清单.md`（页面清单、任务卡、提示词）。
> 技能：ui-ux-pro-max、humanizer、web-design-reviewer 服务全站；`design-taste-frontend`（tasteskill 2.5.1）只服务营销/落地页，规则见 §14。
> 用法：把本文件复制为 `frontend/AGENTS.md`，Codex 在 `frontend/` 下工作时会按目录加载；临时使用时，在任务提示词首行写"遵守 `02-CampusLearnAI-前端全局优化规则.md`"。
> 优先级：根 `AGENTS.md` 红线 > `docs/spec/FE-mvp.md` 与接口契约 > 项目品牌与 token > 本文件 > 技能建议。冲突时停手报告，不自行放宽。

规则用词：

- **MUST / 禁止**：硬约束。违反时停止当前改动，报告原因。例外必须登记 `docs/decisions.md` 并经人批准。
- **SHOULD**：默认遵守，偏离要在证据或 commit 里说明理由。
- **MAY**：可选。

规则编号：`FE-G` 边界、`FE-T` token、`FE-R` 响应式、`FE-A` 可访问性、`FE-I` 交互、`FE-F` 表单、`FE-C` 文案、`FE-Q` 代码、`FE-P` 性能、`FE-S` 安全、`FE-D` 依赖与提交、`RED-FE` 红线。

---

## 1. 目录与写作用域

```
frontend/
├── src/
│   ├── api/          请求层与契约（URL、Header、错误码映射）
│   ├── components/   跨页面通用组件
│   ├── config/       枚举与选项配置
│   ├── layouts/      布局壳
│   ├── router/       路由与守卫
│   ├── stores/       Pinia 全局状态
│   ├── styles/       全局样式与 token（index.css）
│   ├── utils/        纯函数工具
│   └── views/        页面；页面私有组件放 views/<area>/components/
├── e2e/              Playwright 用例与 fixture
├── index.html
└── vite.config.ts
```

- **FE-G-01（MUST）** 一次任务只改 `frontend/**`。需要新证据时写 `docs/evidence/FE-ux-*.md`；不改后端、根 `pom.xml`、`Implements.md`、`docs/openapi/v1.yaml`、根 `AGENTS.md`、`TECH_STACK.md`。
- **FE-G-02（MUST）** 单次任务 ≤ 1 个页面 + 它的组件 + 对应 spec。超了就拆任务卡。
- **FE-G-03（MUST）** 不改路由 `path` / `name` / `meta` 语义，不改 `router/guard.ts` 的判定逻辑。权限以前端守卫为体验层、后端 401/403 为准。
- **FE-G-04（MUST）** 不改 `api/**` 的 URL、请求头、错误码映射、字段类型。发现契约不一致时记录并上报，不自行修改。
- **FE-G-05（MUST）** 不改 `package.json` 依赖。依赖变更走 FE-D 流程。
- **FE-G-06（MUST）** 不做与任务无关的格式化、重排、批量重命名，避免 diff 噪声。
- **FE-G-07（MUST）** 不删除、跳过、禁用测试（RED-05 延伸）；不修改断言来掩盖实现错误。文案改动导致断言失败时，同步更新断言里的文案字符串，校验意图不变。
- **FE-G-08（MUST）** 写代码的上下文不自审。完成后交独立上下文审查。
- **FE-G-09（MUST）** 不改 `.env*` 文件；不把本机地址、端口、账号写进代码。
- **FE-G-10（SHOULD）** 通用组件放 `components/`，只服务单页的放 `views/<area>/components/`；纯逻辑抽到与页面同目录的 `<name>.ts`，便于单测。
- **FE-G-11（SHOULD）** 动布局壳 `layouts/MainLayout.vue` 前，先确认移动端导航方案（FE-R-08），改完在四个视口截图。
- **FE-G-12（MUST）** 落地页工程放在 `landing/`，不改 `frontend/` 的业务代码与路由。落地页要并入产品（成为 Vue 路由）时单独审批，只搬结构、文案与素材。

---

## 2. 红线（RED-FE）

| 编号 | 禁止 | 原因 | 替代做法 |
| --- | --- | --- | --- |
| RED-FE-01 | 删除或改写测试让门禁变绿 | 违反根 `AGENTS.md` RED-05 | 修实现，或登记问题 |
| RED-FE-02 | 在页面/组件里写死品牌色 hex、字号 | 破坏 token 单一来源 | 用 `var(--cl-*)`，缺 token 先扩 token |
| RED-FE-03 | 引入第二套 UI 库、图标库、网络字体 | 体积与风格分裂 | Element Plus + `@element-plus/icons-vue` |
| RED-FE-04 | 未经审批改 `package.json` 或升级主版本 | 版本锁定纪律 | 走 FE-D 申请 |
| RED-FE-05 | 为视觉效果改接口字段或错误码 | 破坏前后端契约 | 前端做展示兜底，契约变更走正式流程 |
| RED-FE-06 | `v-html` 渲染后端或用户可控文本 | XSS（当前 0 处实际使用） | 文本插值 + 换行用 `white-space: pre-wrap` |
| RED-FE-07 | `outline: none` 且没有替代焦点样式 | 键盘用户失去位置感 | `:focus-visible` + 2px 焦点环 |
| RED-FE-08 | hover 作为唯一交互入口 | 触屏没有 hover | 点击/聚焦也能触发 |
| RED-FE-09 | 用 `!important` 压 Element Plus 样式 | 后续无法维护 | `--el-*` 变量覆盖或调层级 |
| RED-FE-10 | emoji 当图标、占位图当正式素材 | 跨平台渲染不一致 | 图标组件 + 真实图片或首字兜底 |
| RED-FE-11 | 提交 token、密钥、内部地址到前端 | 违反根 `AGENTS.md` RED-06 | 配置走环境变量，前端只放公开值 |
| RED-FE-12 | 无限制渲染列表（无分页/无上限） | 卡顿、白屏 | 分页（现有做法）或虚拟滚动 |
| RED-FE-13 | 把前端隐藏按钮当成权限控制 | 绕过前端即可调用 | 权限以服务端 403 为准 |
| RED-FE-14 | 在提交里混入无关页面/格式化改动 | 无法审查与回滚 | 一页一提交 |
| RED-FE-15 | 修改 `design-taste-frontend` 技能包文件让检查通过 | 检查失效，且技能包会被更新覆盖 | 修页面；误报写 waiver |
| RED-FE-16 | 把落地页的 section 结构、滚动大场景、hero 动效套到业务内部页 | 后台与表单页的可读性、性能被破坏 | 业务页按 FE-R / FE-I 走 |
| RED-FE-17 | 伪造 `GATE: PASS`、隐藏 open FAIL、滥用 waiver | 验收证据失真 | 报告原样贴 GATE 行与 waiver |

---

## 3. Token 与主题

### 3.1 现有 token（`src/styles/index.css`）

| token | 值 | 用途 |
| --- | --- | --- |
| `--cl-primary` | `#2563eb` | 主色、链接、主按钮 |
| `--cl-primary-dark` | `#1d4ed8` | 主按钮 hover |
| `--cl-primary-soft` | `#eff6ff` | 选中背景、浅色块 |
| `--cl-accent` | `#7c3aed` | 渐变第二色 |
| `--cl-ink` | `#0f172a` | 标题、强调文本 |
| `--cl-text` | `#334155` | 正文 |
| `--cl-muted` | `#64748b` | 辅助文字（注意对比度，见 FE-A-02） |
| `--cl-border` | `#e2e8f0` | 分隔线、卡片边框 |
| `--cl-bg` | `#f5f7fb` | 页面底色 |
| `--cl-surface` | `#ffffff` | 卡片、面板 |
| `--cl-radius-lg` / `--cl-radius` | `18px` / `12px` | 圆角 |
| `--cl-shadow-sm` / `--cl-shadow-md` | 两组阴影 | 卡片、浮层 |
| `--el-color-primary*` | 与主色对齐 | Element Plus 主题 |

### 3.2 规则

- **FE-T-01（MUST）** `src/styles/index.css` 是颜色、字号、间距、圆角、阴影的唯一来源。页面和组件不得新增 hex 字面量。例外只有两处：token 定义本身；与 token 同色系的 `rgb()/rgba()` 阴影或渐变，且要在注释里写明对应 token。
- **FE-T-02（MUST）** 新 token 命名 `--cl-<语义>`（例：`--cl-success`、`--cl-danger`、`--cl-focus`），语义不明的名字（`--cl-color1`）禁止。新增 token 同步登记 `docs/design-system/campuslearn-ai/MASTER.md`。
- **FE-T-03（MUST）** 品牌色 `#2563eb` / `#7c3aed` 不改。确需调整品牌色时由人决定，不在页面任务里顺手改。
- **FE-T-04（MUST）** Element Plus 主题通过 `:root` 下的 `--el-*` 变量覆盖。`:deep()` 只用于必须改组件内部布局的地方（间距、对齐、溢出），并在同一条规则上方注释原因。同一文件 `:deep()` 数量不得比改动前多。
- **FE-T-05（SHOULD）** 间距刻度：4 / 8 / 12 / 16 / 20 / 24 / 28 / 32 / 48 / 64。字号刻度：12 / 13 / 14 / 16 / 19 / 22 / 26 / 32。圆角刻度：8 / 10 / 12 / 18 / 22 / 999。新值先扩刻度表再使用。
- **FE-T-06（SHOULD）** 动效时长 120–250ms，缓动统一 `ease` 或 `cubic-bezier(0.4, 0, 0.2, 1)`。只动 `transform` / `opacity`。`prefers-reduced-motion: reduce` 下关闭非必要动效（`page-fade` 已有先例，保持）。
- **FE-T-07（SHOULD）** z-index 分层固定：头部 20；Element Plus 浮层交给组件默认值；新页面不自造 999/9999。
- **FE-T-08（SHOULD）** 图标只用 `@element-plus/icons-vue`。不用 emoji、SVG 内联手绘、图片图标。
- **FE-T-09（MUST）** 本期不做暗色主题，也不在局部写暗色 hack；`color-scheme: light` 保持。
- **FE-T-10（SHOULD）** 补语义状态 token，建议值（用 §13.2 脚本复核对比度后落地）：

| token | 建议值 | 对比白底 |
| --- | --- | --- |
| `--cl-success` | `#15803d` | 约 5.0:1 |
| `--cl-warning` | `#b45309` | 约 5.0:1 |
| `--cl-danger` | `#b91c1c` | 约 6.6:1 |
| `--cl-info` | `#0369a1` | 约 5.9:1 |
| `--cl-focus` | `#2563eb` | 5.17:1（用于焦点环，非文本） |

---

## 4. 布局与响应式

断点沿用现有：`560` / `640` / `900` / `960`。审查视口固定为 `375` / `768` / `1280` / `1440`。页面容器沿用 `.page`（`min(1180px, 100%)`）。

- **FE-R-01（MUST）** 新页面复用 `.page`、`.page-header`、`.page-title`、`.page-subtitle`、`.surface`，不自造一套页面骨架。
- **FE-R-02（MUST）** 375px 宽无横向滚动。验收时逐个页面检查。
- **FE-R-03（MUST）** 触控目标不小于 44×44px，相邻目标间距不小于 8px。Element Plus `size="small"` 按钮用于表格行内操作时，包一层足够大的点击区域。
- **FE-R-04（SHOULD）** 表格在窄屏放进横向滚动容器，并给 `min-width`；超出 5 列时优先考虑卡片化。
- **FE-R-05（SHOULD）** 长文本规则：卡片标题 2 行截断（`-webkit-line-clamp: 2`），描述 3 行；被截断内容在详情页完整展示。
- **FE-R-06（SHOULD）** sticky 头部与侧栏的 `top` 偏移联动。头部高度变化时同步改 `.app-aside { top }`。
- **FE-R-07（SHOULD）** 页面留白用 `clamp()` 或刻度值。新增固定像素容器宽度需要说明理由。
- **FE-R-08（MUST，当前缺口）** 窄于 960px 时必须有可用的主导航入口。现状是 `.header-nav` 与 `.app-aside` 同时 `display: none`，登录用户无法进入"我的学习 / AI 答疑 / 我的订单 / 管理端"。方案三选一，先与人确认：顶部抽屉、底部导航、更多菜单。改动只涉及展示层，不动路由。
- **FE-R-09（SHOULD）** 移动端表单单列；按钮组在窄屏可换行，不横向溢出。
- **FE-R-10（SHOULD）** 不依赖固定高度撑布局；内容变多时允许页面变长，不用 `overflow: hidden` 掩盖溢出。

---

## 5. 可访问性

- **FE-A-01（MUST）** 对比度：正文 4.5:1；大字（≥18.66px 粗体或 ≥24px）3:1；UI 组件边界与焦点指示 3:1。用 §13.2 的脚本复核，数字进证据。
- **FE-A-02（MUST，当前问题）** `--cl-muted #64748b` 在 `--cl-bg #f5f7fb` 上只有 **4.44:1**，低于 AA。12–14px 的说明文字不得用 muted 落在页面底色上；改用 `--cl-text #334155`（9.65:1），或把 muted 调深后重新计算。白卡片上的 muted（4.76:1）可用但已接近下限，重要信息不要用它。
- **FE-A-03（MUST）** `:focus-visible` 必须有可见样式（2px 实色焦点环 + 2px offset）。禁止只写 `outline: none`。
- **FE-A-04（MUST）** 语义结构：每页一个 `h1`（`.page-title` 用 `h1`）；表单控件有可见 label；图标按钮有 `aria-label`；装饰图形 `aria-hidden="true"`。
- **FE-A-05（MUST）** 链接做导航（`<router-link>` / `<a>`），动作做按钮（`<button>` / `el-button`）。不用 `div` 加点击事件冒充按钮。
- **FE-A-06（SHOULD）** 异步结果用 `aria-live="polite"` 播报，例如列表条数、加载完成、保存成功。整页 loading 不需要播报。
- **FE-A-07（SHOULD）** 表单错误要能被读屏感知：错误文案绑定到字段，或在提交失败时把焦点移到错误汇总。错误汇总用 `role="alert"`。
- **FE-A-08（MUST）** 图片必须有 `alt`。课程封面用课程标题；纯装饰用空 `alt` 或 `aria-hidden`。
- **FE-A-09（SHOULD）** 键盘可完成主流程。对话框 Esc 可关闭，关闭后焦点回到触发元素（Element Plus 默认行为，验证不要覆盖）。
- **FE-A-10（MUST）** `prefers-reduced-motion: reduce` 下关闭非必要动效。
- **FE-A-11（SHOULD）** 正文字号不低于 14px，辅助信息不低于 12px。小于 12px 只允许出现在时间戳、代码等次要位置，且要说明。
- **FE-A-12（SHOULD）** 中文标题不用负 `letter-spacing`；正文行高 1.5–1.65。
- **FE-A-13（MUST）** 不靠颜色单独表达状态。状态标签带文字（"已上架 / 已下架"），不只靠红绿圆点。
- **FE-A-14（SHOULD）** 表单错误能定位：错误就近展示，提交失败时滚动或聚焦到第一个错误字段。
- **FE-A-15（SHOULD）** 输入框边界对比度不足（`#e2e8f0` 在白底约 1.23:1，Element Plus 默认输入边框也低于 3:1）时，用可见 label + 明显 focus 环补偿；这是遗留项，改动到相关表单时一并登记，不要求全站一次性重做。

---

## 6. 交互与反馈

- **FE-I-01（MUST）** 每个异步区域三态齐全：loading（骨架、占位或按钮 loading）、empty（说明 + 下一步）、error（原因 + 重试 + traceId 详情）。
- **FE-I-02（MUST）** 提交类按钮在请求中 `loading` + `disabled`，防止重复提交。重复点击不得发出第二次请求。
- **FE-I-03（MUST）** 危险操作二次确认：取消订单、冻结用户、删除章节、删除文档、下架课程。确认文案写清影响范围，按钮文字用具体动作（"确认删除"），不用"确定"。
- **FE-I-04（SHOULD）** 空态给下一步入口。例如"还没有学习记录"配"去课程中心"。
- **FE-I-05（SHOULD）** 错误提示格式：发生了什么 + 怎么办。traceId 放在可展开的"详情"里，不占主提示。
- **FE-I-06（SHOULD）** 骨架屏只用于首屏结构块（列表、详情首屏）。局部刷新用按钮 loading 或轻提示，不整页闪骨架。
- **FE-I-07（MUST）** 交互入口不能只在 hover 上；键盘聚焦和触屏点击同样可用。
- **FE-I-08（SHOULD）** 路由切换回到页面顶部。`router/index.ts` 已有 `scrollBehavior: () => ({ top: 0 })`，保持。
- **FE-I-09（SHOULD）** 弹窗、删除、抽屉关闭后，焦点回到触发元素或页面主标题。
- **FE-I-10（MUST）** 默认不做乐观更新。确需做时，必须可回滚，并在 `docs/decisions.md` 登记。
- **FE-I-11（SHOULD）** 同一操作只给一条成功提示，不连续弹多条 message。
- **FE-I-12（SHOULD）** 禁用态说明原因（`title`、提示文案或旁边说明），不给一个点不动的按钮。
- **FE-I-13（SHOULD）** 分页、筛选状态同步 URL（现有 `courseQuery.ts` 模式），刷新可复现。
- **FE-I-14（SHOULD）** 请求超时或网络失败时给出可重试提示，不白屏、不无限 loading。

---

## 7. 表单与校验

- **FE-F-01（MUST）** label 可见，不用 placeholder 代替 label；必填项有标记。
- **FE-F-02（MUST）** 校验时机：失焦校验 + 提交校验；不要在输入第一个字符时就报错。
- **FE-F-03（MUST）** 错误就近展示在该字段下方，错误文案说明怎么改（"密码至少 8 位，需包含字母和数字"）。
- **FE-F-04（MUST）** 提交失败保留用户输入；密码类字段可以清空，其余回填原值。
- **FE-F-05（MUST）** 前端校验规则镜像后端，不增加前端独有的强规则。后端返回的字段错误优先展示。
- **FE-F-06（SHOULD）** 密码输入框有可见性切换，并设置正确的 `autocomplete`（`current-password` / `new-password`）。
- **FE-F-07（SHOULD）** 长表单分组（基础信息、销售信息、权限），用 collapse 或分步，不用一屏堆 20 个字段。
- **FE-F-08（MUST）** 金额一律整数分计算，展示走 `formatPrice`；不允许在组件里做浮点运算。
- **FE-F-09（SHOULD）** 提交按钮位置固定（表单底部），提交成功后明确下一步（跳转详情或留在本页并提示）。
- **FE-F-10（SHOULD）** 必填、长度、格式提示与后端错误码文案一致，不出现两套说法。

---

## 8. 文案与 humanizer

### 8.1 基本约定

- 语言简体中文。人称统一用"**你**"（现状 31 处"你"、0 处"您"，保持一致），不用"您"。
- 术语统一：

| 概念 | 用词 | 不用 |
| --- | --- | --- |
| 课程 | 课程 | 课堂、课目 |
| 章节 | 章节 | 小节、模块 |
| 课时（视频/文档） | 课时 | 小节、资源 |
| 观看进度 / 学习进度 | 学习进度 | 播放进度（对外） |
| AI 问答 | AI 答疑 | 智能助手、机器人 |
| 报名权益 | 学习权益 | 权限、资格 |
| 下单 | 提交订单 | 购买、支付（模拟支付单独说） |
| 订单状态 | 待支付 / 已支付 / 已取消 / 已过期 / 退款中 / 已退款（以 `config/orderOptions.ts` 为准） | 未付款、完成、关闭（自造词） |

- 数字用半角，单位与中文之间按可读性加空格（"8 位""3 门课程"）。金额用 `¥99.00`（现有 `formatPrice`）。
- 时间统一走 `utils/datetime.ts` 的格式，不各自拼接。
- 页面标题由路由 `afterEach` 生成，不在页面里手写 `document.title`。

### 8.2 句式规则

- **FE-C-01（MUST）** 按钮用"动词 + 对象"：保存资料、提交订单、开始学习、继续学习、取消订单、确认删除、重试。不用"确定 / 提交 / OK"这类无信息词。
- **FE-C-02（MUST）** 错误文案 = 发生了什么 + 下一步。示例："课程加载失败，点击重试"；"保存失败，请检查网络后重试"；"该课程已下架，返回课程中心看看其他课程"。
- **FE-C-03（MUST）** 空态 = 一句说明 + 一个行动入口。示例："还没有学习记录" + "去课程中心"。
- **FE-C-04（MUST）** 确认文案写影响，不写口号。删除章节时写"删除后学生学习记录保留，但章节内容不可恢复"，不写"此操作不可撤销，请谨慎操作"。
- **FE-C-05（SHOULD）** 不在界面里解释系统实现（"正在同步到服务器"），只说用户能感知的结果。
- **FE-C-06（SHOULD）** 不用感叹号堆叠，不用"哦 / 啦 / 呢"卖萌语气，不用全大写英文标签。
- **FE-C-07（SHOULD）** 提示信息不重复页面已经写明的信息。

### 8.3 禁止出现的 AI 腔

| 类型 | 反例 | 改成 |
| --- | --- | --- |
| 口号式开启 | 让我们一起开启高效学习之旅！ | 课程中心 |
| 空泛铺陈 | 这里为你精心准备了丰富的课程资源 | 共 128 门课程 |
| 对偶拔高 | 这不是一个简单的学习平台，而是你的成长伙伴 | AI 答疑、学习进度、订单都在一个账号里 |
| 过度承诺 | 一站式解决你的所有学习需求 | 找课、学习、答疑 |
| 虚假紧迫 | 精彩课程不容错过 | 直接给课程列表 |
| 无信息收尾 | 祝你学习愉快！ | 删掉 |
| 系统腔 | 系统已成功处理你的请求 | 已保存 |
| 空洞loading | 正在努力加载中，请稍候片刻… | 加载中 |
| 免责式兜底 | 如遇问题请联系管理员 | 加载失败，重试；仍失败请联系管理员 |
| 装饰性提示 | 温馨提示：修改密码后需要重新登录 | 修改密码后需要重新登录 |
| 无主语的被动 | 该操作已被系统记录 | 已记录审计日志（确实需要时） |
| 滥用破折号 | 进度 — 一键上报 — 实时同步 | 进度上报和实时同步 |

### 8.4 humanizer 执行约束

- **FE-C-08（MUST）** 用文件模式：读完整文件再改，只回写文案字符串。不改代码、变量名、函数名、错误码、路由名、字段名、注释里的技术说明。
- **FE-C-09（MUST）** 不改测试里的校验意图。改文案后同步更新断言中的字符串；断言的逻辑条件不变。
- **FE-C-10（MUST）** 不为了"更有人味"编造事实、数字、承诺。没有依据的细节删掉，不要补。
- **FE-C-11（SHOULD）** 改写后自查六类高频回归：对偶句、一句话收尾、三连排比、破折号连接、加粗装饰、夸张承诺。
- **FE-C-12（SHOULD）** 专业术语、错误码、法务与权限说明保持原文，不做口语化改写。
- **FE-C-13（MUST）** 状态与枚举展示沿用 `config/courseOptions.ts`、`config/orderOptions.ts` 里的 META 文案，不在页面里另写一套状态名。

---

## 9. 代码规范

- **FE-Q-01（MUST）** TypeScript strict 下不出现 `any`。需要动态类型时用 `unknown` 再收窄。`@ts-ignore` / `@ts-expect-error` 需注释理由并登记。
- **FE-Q-02（MUST）** 单文件组件顺序：`<script setup lang="ts">` → `<template>` → `<style scoped>`，与现有文件一致。
- **FE-Q-03（MUST）** `defineProps` / `defineEmits` 用类型声明；事件名 kebab-case。
- **FE-Q-04（MUST）** 请求、状态合并、参数构造等逻辑抽到纯函数或 composable（参考 `views/course/courseQuery.ts`、`views/ai/aiChat.ts`），便于单测。
- **FE-Q-05（MUST）** 新增纯函数必须带 `.spec.ts`；组件行为变化补对应组件测试。测试与被测文件同目录。
- **FE-Q-06（SHOULD）** `<style scoped>`；`:deep()` 只改 Element Plus 内部布局，附一行原因注释。新增 `!important` 一律禁止（RED-FE-09）。
- **FE-Q-07（SHOULD）** 新交互元素加 `data-test="kebab-case"`，供 e2e 使用；已有 e2e 依赖的选择器不改名。
- **FE-Q-08（MUST）** 请求错误统一走 `utils/feedback.ts` / `api/errors.ts`，不自行 `alert`、不裸 `console.error`。
- **FE-Q-09（SHOULD）** 不在 template 里写复杂表达式（超过 2 个运算符或带函数副作用），移到 `computed` 或方法。
- **FE-Q-10（SHOULD）** 组件 props 用只读对象，不直接修改 props；派生数据用 `computed`。
- **FE-Q-11（MUST）** 不引入新的全局状态库或事件总线；跨页共享用 Pinia，页面内用组件状态。
- **FE-Q-12（SHOULD）** 注释写"为什么"，不写"做了什么"。已有中文注释风格保持。
- **FE-Q-13（SHOULD）** 单文件建议不超过 800 行。超过时把纯逻辑抽到 `.ts`，不拆业务 UI。
- **FE-Q-14（MUST）** 不提交调试代码：`console.log`、`debugger`、注释掉的整段实现。
- **FE-Q-15（SHOULD）** 日期、金额、分页、文件大小一律走 `utils/` 现有函数，不在页面里重写。

---

## 10. 性能预算

| 指标 | 预算 | 现状 |
| --- | --- | --- |
| 生产产物 gzip 总量 | ≤ 1.5MB（`FE-mvp` §6） | 待按构建日志回填 |
| 单个 JS chunk（未压缩） | ≤ 350KB | `index-*.js` 约 322KB，接近上限 |
| 新增依赖 | 单个 ≤ 50KB gzip，且需审批 | — |
| 首屏图片 | 课程封面用 WebP/AVIF，声明尺寸或 `aspect-ratio` | 现有 `loading="lazy"` |

- **FE-P-01（MUST）** 新页面必须路由懒加载（`() => import()`）。
- **FE-P-02（MUST）** Element Plus 保持按需引入（`unplugin-vue-components`），不整包 `import ElementPlus`。
- **FE-P-03（SHOULD）** 图片预留空间（`aspect-ratio` 或固定高宽），避免 CLS。
- **FE-P-04（SHOULD）** 搜索、筛选输入加 300ms 防抖。
- **FE-P-05（MUST）** 列表分页或有上限，不一次性渲染全量数据（RED-FE-12）。
- **FE-P-06（SHOULD）** 不在渲染函数里做重计算；大数组处理放 `computed` 并缓存。
- **FE-P-07（MUST）** 动效只动 `transform` / `opacity`，不动 `width` / `height` / `margin` 触发布局。
- **FE-P-08（SHOULD）** `npm run build` 的体积变化写进批次证据；单 chunk 超预算时拆分或说明。
- **FE-P-09（SHOULD）** 不引入大体积工具库（moment、lodash 整包、图表库整包）；需要时先申请。

---

## 11. 安全与权限

- **FE-S-01（MUST）** 前端权限只做体验层。按钮隐藏不能替代后端校验，相关页面必须能承受服务端 403。
- **FE-S-02（MUST）** token 存 `localStorage` 是既有决策（D-FE-03，已登记 XSS 风险）。不得把 token 写进 URL、日志、错误提示、埋点。
- **FE-S-03（MUST）** 禁用 `v-html`；需要保留 AI 回答换行时用 `white-space: pre-wrap`。
- **FE-S-04（MUST）** 外链用 `rel="noopener noreferrer"`，`target="_blank"` 需确认目标可信。
- **FE-S-05（MUST）** `VITE_*` 只放公开配置。密钥、内部签名、管理账号一律不进前端（RED-06）。
- **FE-S-06（SHOULD）** 错误提示不展示堆栈、内部路径、SQL、内部状态码含义；traceId 只做排障线索。
- **FE-S-07（SHOULD）** 不在前端日志/埋点里记录手机号、邮箱、身份证、密码。
- **FE-S-08（SHOULD）** 上传组件做类型、大小、数量的前端拦截，但把它当体验优化，不当安全边界。

---

## 12. 依赖、提交与审查

- **FE-D-01（MUST）** 依赖变更流程：写申请（名称、精确版本、用途、体积、替代方案）→ 人批准 → 写入 `package.json`（无 `^`/`~`）→ 更新 lockfile → 登记 `docs/decisions.md`。
- **FE-D-02（MUST）** 不升级现有依赖主版本。`package.json` 版本保持精确锁定。
- **FE-D-03（MUST）** commit 按页面或主题拆分，一个 commit 只含一个模块的改动；不混入后端或文档证据以外的文件。
- **FE-D-04（MUST）** commit 首行祈使句、≤50 字符；正文写 what 和 why；不加 `[AI]`、模型名等工具前缀（根 `AGENTS.md` §8；`docs/plan/FE-tdd.md` 的旧前缀规则作废）。
- **FE-D-05（MUST）** 提交前 `git diff` 自查：无调试代码、无硬编码色、无 `!important`、无无关格式化。
- **FE-D-06（MUST）** 写代码的 Agent 不自审。审查在独立上下文进行，审查顺序：契约一致性 → 交互完整性 → 可访问性 → 视觉一致性 → 性能 → 测试覆盖 → 敏感信息。
- **FE-D-07（SHOULD）** 审查发现的问题修完后，重跑全量门禁，不只跑改动部分。
- **FE-D-08（SHOULD）** 截图、trace 等大文件不进 git；需要留证的截图放 `docs/evidence/screenshots/` 并控制体积。
- **FE-D-09（MUST）** 不提交 `node_modules/`、`dist/`、`.tmp-skills/`、本地 env。

---

## 13. 门禁与 DoD

### 13.1 每次提交前（MUST）

```powershell
# 在 frontend 目录执行
npm run type-check
npm run test
npm run build
```

- 三条命令全部 exit 0，回显写进证据。
- 改了交互或路由，补跑 E2E（需要业务单体 18080，浏览器用系统 Edge）：

```powershell
$env:E2E_BROWSER_CHANNEL = 'msedge'
npm run e2e
```

- E2E 跑不了时，在证据里登记原因和替代验证（手工清单 + 截图），不静默跳过。

### 13.2 对比度脚本（复核颜色改动时用）

```powershell
@'
def lum(h):
    h = h.lstrip('#')
    r, g, b = [int(h[i:i+2], 16) / 255 for i in (0, 2, 4)]
    f = lambda c: c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = f(r), f(g), f(b)
    return 0.2126 * r + 0.7152 * g + 0.0722 * b

def ratio(a, b):
    hi, lo = sorted([lum(a), lum(b)], reverse=True)
    return (hi + 0.05) / (lo + 0.05)

for name, a, b in [
    ('primary/white', '#2563eb', '#ffffff'),
    ('primary/primary-soft', '#2563eb', '#eff6ff'),
    ('muted/bg', '#64748b', '#f5f7fb'),
    ('muted/surface', '#64748b', '#ffffff'),
    ('text/bg', '#334155', '#f5f7fb'),
    ('ink/bg', '#0f172a', '#f5f7fb'),
    ('price/white', '#dc2626', '#ffffff'),
]:
    print(f'{name}: {ratio(a, b):.2f}:1')
'@ | python -
```

### 13.3 页面 DoD

- [ ] 375 / 768 / 1280 / 1440 截图通过：无横向滚动、无重叠、无截断错乱
- [ ] 三态齐全；错误带重试；traceId 可查
- [ ] 键盘可完成主操作；焦点环可见；弹窗焦点可回
- [ ] 颜色、间距、圆角、字号来自 token；无新增 hex
- [ ] 新增交互元素有 `data-test`（如需 e2e）
- [ ] 文案符合 §8；无 AI 腔；术语一致
- [ ] 对应 spec 通过；门禁三条命令全绿
- [ ] 证据与截图归档；独立审查完成

### 13.4 批次 DoD

- [ ] 全量门禁通过（不是只跑改动）
- [ ] 构建体积对比记录
- [ ] E2E 关键路径通过或登记替代方案
- [ ] 剩余问题清单移交下一批
- [ ] 无红线触碰；有例外已登记 `docs/decisions.md`

---

## 14. 营销/落地页专项规则（design-taste-frontend）

### 14.1 适用与前置

| 项 | 要求 |
| --- | --- |
| 适用 | 新建欢迎页、官网、答辩演示页；独立目录 `landing/` |
| 不适用 | 业务内部页（列表、表单、后台）。这些页只借用 checklist 做人工审查，不跑 gate |
| kind | `software`（CampusLearn AI 是软件/平台，不是 place/product） |
| Node | 22+。项目默认 20.19.6，用 nvm 切换；`copy-lint` 在 20 可跑，`consistency` / `perf` 会因缺全局 WebSocket 失败 |
| 浏览器 | 系统 Edge 可用；检查器自己起无头浏览器，前台一次一个，超时 10 分钟 |
| 体积 | 技能包约 35MB（assets 约 33MB）；kit 复制到 `landing/assets`，不入库 |
| 版本 | tasteskill 2.5.1，路径 `C:\Users\byp\.codex\skills\design-taste-frontend`；命令见 `01` 文件 §6.7 |

### 14.2 规则（FE-L）

- **FE-L-01（MUST）** 落地页只在 `landing/` 里构建，不动 `frontend/` 的业务代码、路由、token 文件。并入产品走单独审批（FE-G-12）。
- **FE-L-02（MUST）** 开工前先 arm gate，收口必须贴 `GATE:` 行。没跑过 gate 的落地页不算完成。
- **FE-L-03（MUST）** 页面结构按技能 house rules：一屏一个 section、hero 单独占首屏、左右内容边缘对齐、视觉下方不放说明文字。
- **FE-L-04（MUST）** 素材用真实照片与真实产品界面。没有客户素材时用同类替身，并在报告里逐张列出；禁止伪造客户、评价、引语、数字。
- **FE-L-05（MUST）** 落地页配色用主色 `#2563eb` + 中性色。品牌紫 `#7c3aed` 只保留在既有 logo 渐变里，不作为落地页设计色。检查器报 violet 类 FAIL 时写 waiver（每页 ≤5 条，理由写"项目品牌色"）。
- **FE-L-06（MUST）** 保留技能的 hover 微动效层（卡片抬 2px、图片放大 1.02–1.03），不覆盖。禁止滚动渐显、视差、滚动劫持；`prefers-reduced-motion` 下全部静止。
- **FE-L-07（MUST）** 文案顺序：技能 copy 层（事实、声音、结构）→ humanizer（自然度）→ 项目术语表（一致性）。按钮动词 + 对象，标题说清卖什么；中文文案必须人工通读，copy-lint 的 PASS 不能当合格证明。
- **FE-L-08（MUST）** 不修改技能包的 `assets/`、`scripts/`、`references/`；不伪造 `GATE: PASS`，不隐藏 open FAIL；waiver 每条都要有具体理由。
- **FE-L-09（MUST）** 跑落地页时切 Node 22，收工切回 `20.19.6` 并重跑 `frontend` 三条门禁命令，确认项目不受影响。
- **FE-L-10（MUST）** `landing/assets/`、`landing/.taste-skill/`、`landing/shots/`、生成的 `*.png` 不入库；需要留证时只把关键截图放 `docs/evidence/screenshots/`。
- **FE-L-11（MUST）** 报告格式固定：`GATE:` 行 → waiver 与 open FAIL → kind 与 deal → 文案 WARN → 检查器 / 布局 / perf 结果 → 素材清单与替身标注。
- **FE-L-12（MUST）** 落地页里的表单、地址、电话用技能要求的占位格式（`.example`），不写真实联系方式。
- **FE-L-13（MUST）** 借用 checklist 审查业务页时，只作人工比对（边缘、单一系统、hover 反馈、文案、a11y），不把 gate 结果当业务页结论。
- **FE-L-14（SHOULD）** 落地页素材优先用 WebP/AVIF 并声明尺寸；单图、总量、字体、请求数按技能 `perf.md` 的预算走。

### 14.3 与全站规则的对照

技能 checklist 里与现有规则重合的部分，按现有规则执行即可；下表用于审查时对齐：

| 技能检查项 | 本项目对应规则 |
| --- | --- |
| equal edges、无横向滚动 | FE-R-02、FE-R-05 |
| 44px 触控、相邻目标 ≥8px | FE-R-03 |
| 焦点环、skip link、Tab 顺序 | FE-A-03、FE-A-09 |
| 对比度 | FE-A-01、FE-A-02 |
| 标题说清卖什么、按钮动词 + 对象 | FE-C-01、FE-C-02 |
| 无 AI 腔、无 stock phrase | FE-C-06、FE-C-13 与《方法论》§5.2 |
| 一个系统（一组按钮、一种卡片、一个圆角刻度） | FE-T-05、FE-T-06 |
| 图片有尺寸、懒加载、CLS | FE-P-03、FE-P-07 |
| reduced motion 下静止 | FE-T-06、FE-A-10 |
| 语言、title、description、分享标签 | FE-A-04、`router` 的 title 生成 |

技能的英文营销页规则（一屏一个 section、摄影素材优先、dealt moments、shader 场景）只用于 `landing/`，不要写进业务页规则。

### 14.4 交付与证据

- 证据文件里单独一节写：`GATE:` 行、waiver 清单、open FAIL、四视口截图、素材清单、Node 版本前后对比。
- commit 单独一条，信息写清"新增落地页"或"落地页第 N 轮"，不混入 `frontend/` 改动。
- 人类确认落地页是否入库；不入库时保留 `landing/.taste-skill/build.done.json` 作为已验收记录（该文件本身也不入库，复制一份到证据文档）。

---

## 附录 A：反例 → 正例（代码）

### A.1 硬编码颜色

```vue
<!-- 反例 -->
.course-card:hover { border-color: #c7d7fb; }
.cover-fallback { color: #fff; text-shadow: 0 2px 12px rgb(37 99 235 / 40%); }

<!-- 正例：用 token；确需 rgb 时与 token 同色系并注释 -->
.course-card:hover { border-color: var(--el-color-primary-light-7); }
.cover-fallback { color: var(--cl-surface); } /* 阴影属于装饰，保留 rgba 时注释对应 --cl-primary */
```

### A.2 图标按钮没有可读名称

```vue
<!-- 反例 -->
<el-button :icon="Delete" @click="remove" />

<!-- 正例 -->
<el-button :icon="Delete" aria-label="删除该章节" @click="remove" />
```

### A.3 提交按钮没有防重复

```vue
<!-- 反例 -->
<el-button type="primary" @click="submit">保存</el-button>

<!-- 正例 -->
<el-button type="primary" :loading="saving" :disabled="saving" @click="submit">保存</el-button>
```

### A.4 空态只有一句话

```vue
<!-- 反例 -->
<el-empty description="暂无数据" />

<!-- 正例 -->
<el-empty description="还没有学习记录">
  <el-button type="primary" @click="router.push({ name: 'courses' })">去课程中心</el-button>
</el-empty>
```

### A.5 hover 是唯一入口

```css
/* 反例 */
.card-action { opacity: 0; }
.card:hover .card-action { opacity: 1; }

/* 正例 */
.card-action { opacity: 0; }
.card:hover .card-action,
.card:focus-within .card-action { opacity: 1; }
```

### A.6 `:deep()` 加 `!important` 压组件

```css
/* 反例 */
:deep(.el-button) { border-radius: 999px !important; }

/* 正例：在 :root 覆盖变量，或在必要的布局处用 :deep() 不带 !important */
:root { --el-border-radius-base: 10px; }
.side-menu :deep(.el-menu-item) { border-radius: 9px; } /* 仅为列表项间距与圆角，组件变量不覆盖此项 */
```

### A.7 表格窄屏溢出

```vue
<!-- 反例 -->
<el-table :data="rows" />

<!-- 正例 -->
<div class="table-scroll">
  <el-table :data="rows" style="min-width: 720px" />
</div>
```

```css
.table-scroll { width: 100%; overflow-x: auto; }
```

### A.8 窄屏导航缺口（概念示例，方案需人确认）

```vue
<!-- 现状：<960px 时 header-nav 和 aside 都隐藏 -->
<!-- 正例方向：保留一个可见入口，点击打开抽屉，抽屉内复用 menuItemsForRole() -->
<el-button class="mobile-nav-trigger" aria-label="打开导航" :icon="Menu" @click="drawerOpen = true" />
```

---

## 附录 B：文案速查

### B.1 按钮

| 场景 | 文案 |
| --- | --- |
| 保存表单 | 保存资料 / 保存课程 |
| 提交订单 | 提交订单 |
| 学习入口 | 开始学习 / 继续学习 |
| 重试 | 重试 |
| 返回 | 返回课程中心 / 返回订单列表 |
| 危险确认 | 确认删除 / 确认下架 / 确认取消订单 |

### B.2 错误模板

- 数据加载失败：`{对象}加载失败，点击重试`
- 保存失败：`保存失败，请检查网络后重试`
- 权限不足：`没有权限访问该页面，返回课程中心`
- 状态冲突：`订单状态已变化，刷新后重试`
- 权益缺失：`尚未获得该课程的学习权益，先去课程详情页查看`

### B.3 空态模板

- 列表：`还没有{X}` + `去{Y}`
- 搜索：`没有找到匹配的课程` + `清除筛选`
- 管理端：`暂无记录` + 筛选条件说明

### B.4 提示模板

- 成功：`已保存` / `已提交订单` / `已取消订单`
- 加载：`加载中`
- 引导：`选择课程后开始提问`（AI 答疑）

### B.5 禁用词（出现即改）

赋能、一站式、闭环、抓手、生态、极致、全新升级、开启之旅、不容错过、匠心、重磅、诚邀、敬请期待、温馨提示、恭喜、祝学习愉快。
