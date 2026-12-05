# CampusLearn AI 前端 UI/UX 优化方法论

> 版本 v1.1 · 2026-12-05
> 适用对象：用 Codex（deepseek-v4-flash）对 `frontend/` 做界面与体验优化的 Agent，以及负责批任务、验收的人类。
> 配套文件：`02-CampusLearnAI-前端全局优化规则.md`（硬约束，必须遵守）、`03-CampusLearnAI-前端优化执行清单.md`（页面清单、任务卡、提示词模板）。
> 技能版本：ui-ux-pro-max、humanizer 4.0.0、web-design-reviewer（可选）、design-taste-frontend（tasteskill 2.5.1，落地页专用，见 §3.2 与 §5.4）。
> 与既有文档的关系：本文件补充前端的**视觉与体验作业方法**，不替代根 `AGENTS.md`、`docs/spec/FE-mvp.md`、`docs/01-process.md`。

---

## 1. 目标与验收判据

目标：在不改变功能语义、后端契约和路由行为的前提下，把前端从"功能可用"提升到"一致、清楚、可访问、可演示"。

三条结果判据，全部可以机械验证：

1. **视觉一致**：颜色、间距、圆角、阴影、字号只从 `frontend/src/styles/index.css` 的 token 取值；页面文件不再新增散落 hex。
2. **交互完整**：每个异步区域有 loading / empty / error 三态；键盘能完成主流程；焦点可见；危险操作有确认。
3. **工程门禁**：`type-check`、`test`、`build` 全绿；E2E 关键路径通过；构建体积在预算内；证据文件含命令原始回显。

不追求：换 UI 库、重写架构、SSR、暗色主题、国际化、追新视觉风格。这些都在 `docs/spec/FE-mvp.md` 的 Out of Scope 里。

---

## 2. 现状基线（2026-12-05 实测，优化后回填对比）

| 项 | 现状 | 依据 |
| --- | --- | --- |
| 技术栈 | Vue 3.5.13 + Vite 8.4.0 + Element Plus 2.9.5 + TypeScript strict | `frontend/package.json`、`tsconfig.json` |
| 样式方案 | 全局 CSS 变量 + 组件 scoped 样式；token 文件为 `frontend/src/styles/index.css` | 实测 |
| 页面规模 | 24 条路由记录、22 个可访问页面（含 9 个管理端页面）；views 下 26 个 `.vue`；最大页面 `LearningDetail.vue` 1216 行 | 实测 |
| token 现状 | `index.css` 内 32 处 hex 是 token 定义；另有 122 处 hex 散落在 25 个页面/组件文件 | 静态扫描 |
| 可访问性 | 43 处 `aria-*`；5 个 `<img>` 都带 alt；无 axe 类自动化测试；`--cl-muted` #64748b 在页面底色 #f5f7fb 上对比度 **4.44:1**（低于 AA 的 4.5） | 扫描 + 计算 |
| 布局 | 页面容器 `.page` 最大 1180px；断点 560/640/900/960；**窄于 960px 时顶部导航与侧栏同时隐藏，没有替代入口** | `layouts/MainLayout.vue` |
| 性能 | `dist` 约 1.04MB（未压缩）；路由懒加载已启用；Element Plus 按需引入 | 实测 |
| 测试 | Vitest 单测与逻辑文件同目录；Playwright E2E 6 个 spec，用系统 Edge（chromium 下载受限），依赖业务单体 18080 | `playwright.config.ts` |
| 环境 | Node 20.19.6（nvm 1.2.2 管理）/ npm 10.8.2 / Python 3.14.3 / 系统 Edge 可用；已装技能：ui-ux-pro-max、humanizer 4.0.0、web-design-reviewer、design-taste-frontend（tasteskill 2.5.1） | 实测 |
| 营销页/落地页 | 工程内没有官网或欢迎页；`design-taste-frontend` 可承担新增落地页，但要求 Node 22+，当前 20.19.6 不满足（`copy-lint` 在 20 实测可跑，`consistency` / `perf` 会报缺 WebSocket） | 实测 |

基线里最该先处理的三件事：

1. **窄屏没有导航入口**，登录用户在手机上只能进课程中心和个人资料，学习、答疑、订单都进不去。这是功能缺陷，优先修。
2. **颜色和字号散落在页面文件里**，换一次品牌色要动几十处，也是视觉不一致的根源。这是维护性问题，第二优先。
3. **辅助文字对比度 4.44:1**，贴着 AA 下限，正文说明在浅灰底色上发虚。这是可访问性问题，随批次清理。

---

## 3. 工具与分工

| 工具 | 负责 | 不负责 |
| --- | --- | --- |
| Codex（deepseek-v4-flash） | 按任务卡读代码、出诊断、改代码、跑命令、贴回显 | 自主决定设计方向、跳过测试、扩大范围 |
| `ui-ux-pro-max` 技能 | 设计系统候选、UX 规则检索、Vue 栈实现指南、配色与字体候选 | 代替项目品牌规范；照搬推荐值 |
| `humanizer` 技能 | 界面文案、文档文本的去 AI 腔改写 | 改代码、改变量名、改错误码、改字段语义 |
| `web-design-reviewer` 技能（可选） | 截图巡检、定位视觉问题、修复后复验 | 大规模重构、绕过本规则改样式 |
| `design-taste-frontend`（tasteskill 2.5.1） | 新建或整页重做营销/欢迎落地页：版式、摄影素材、动效、文案机检、浏览器 finish gate | 改业务内部页（列表/表单/后台）；替代 Element Plus 组件体系；修改技能包文件 |
| 人（负责人） | 定优先级、批范围、批依赖变更、最终验收 | 写实现代码 |

### 3.1 针对 deepseek-v4-flash 的用法约定

flash 模型便宜、响应快，擅长执行边界清楚的机械任务，不擅长自己推断模糊需求。用法上做四件事：

1. **一轮一页**：一张任务卡只覆盖一个页面或一个组件，附带它的 spec 文件。不要一次贴五个页面。
2. **先诊断后动手**：第一轮只读，输出问题清单；人确认优先级后，第二轮才改代码。
3. **把验收写进提示词**：命令、期望输出、禁止事项都写清楚，模型不需要猜"怎样算完成"。
4. **要求贴原始回显**：不接受"已修复"这类自述，回显进 `docs/evidence/`。

上下文预算：单轮 5 个文件以内（目标页面、其组件、对应 spec、`styles/index.css`、本套规则）。长页面（`LearningDetail`、`CourseDetail`、`AiChatView`）先读全文，再限定修改区域。技能的大份 references 不要整篇塞进上下文，按 SKILL.md 的指引按需读。

### 3.2 design-taste-frontend 的适用范围与前置条件

这是一个"反模板化"的营销站构建技能，带自己的组件库、浏览器检查器和 finish gate。它假设的页面结构是：`<html data-type>`、`main > section`、每屏一个 section、hero 单独占首屏。这套结构适合落地页，不适合业务内部页。

两种用法：

| 模式 | 场景 | 做什么 | 不做什么 |
| --- | --- | --- | --- |
| A 全量 | 新增欢迎页、官网、答辩演示页 | 按技能 §4 七步走，跑完 `GATE` 流程 | 不改业务路由与组件 |
| B 借用 | 优化现有业务页 | 只取它的 checklist 子集做视觉审查（边缘对齐、单一系统、hover 反馈、真实素材、文案与 a11y 检查），人工比对 | 不在业务页跑 gate，不复制它的 section 结构 |

前置条件（实测）：

- **Node 22+**。`consistency.mjs` 依赖全局 `WebSocket`，`perf.mjs` 依赖 `WebSocket` 与 `fetch`，Node 20 直接报错；`copy-lint.mjs` 例外，在 20.19.6 下实测可跑。
- 本机有 nvm（1.2.2）和系统 Edge，可以装 Node 22 用于落地页工作。注意 `C:\Program Files\nodejs\node.exe` 是旧的 Node v12，别让它排到 PATH 的 nvm 前面。
- 浏览器：Edge 已安装，检查器自己起无头 Chrome/Edge，前台一次一个，不要放后台窗口。
- 磁盘：技能包约 35MB（assets 约 33MB）。落地页工程复制 kit 后体积不小，`.taste-skill/`、`assets/`、`shots/` 不提交。
- 技能的 `hooks` front matter 是 Claude Code 的 Stop hook，Codex 里不生效，gate 要手动跑。也可以在项目 `.codex/hooks.json` 里配 `--hook codex`（可选，默认不配，避免干扰其它会话）。

品牌冲突先写清楚：技能规则要求"页面自己的设计里不出现紫色/薰衣草色"，而项目品牌第二色 `#7c3aed` 正是紫色。处理方式：落地页优先用主色 `#2563eb` + 中性色，品牌紫只保留在既有 logo 渐变里；检查器报 violet 类 FAIL 时，在 `.taste-skill/waivers.json` 记录品牌理由（每页 ≤5 个 waiver）。业务内部页不受这条约束，按 `02` 规则用 token。

---

## 4. 优化流程

总览：**P0 基线 → P1 设计系统 → P2 页面批次 → P3 跨页打磨 → P4 文案 → P5 验收**。

### P0 基线与证据（约 0.5 天）

目的：留下"优化前"的可对比证据，避免凭感觉验收。

步骤：

1. 跑门禁，记录现状（命令见 §6.3）。
2. 启动前端，按 375 / 768 / 1280 / 1440 四个宽度截关键页面。
3. 跑静态扫描（§6.4），把结果写进基线表。
4. 计算 token 对比度（§6.5），标出不达标的颜色组合。
5. 产出 `docs/evidence/FE-ux-baseline.md`：环境、命令回显、截图清单、问题清单（P1/P2/P3 分级）。

退出标准：每个样本页有截图；问题清单覆盖 a11y、响应式、一致性、文案四类；基线数字（hex 数量、dist 体积、对比度）进表。

截图方式二选一：

- 后端能启动：业务单体跑在 18080，浏览器用系统 Edge。执行 `$env:E2E_BROWSER_CHANNEL='msedge'; npm run e2e`，把关键截图复制到 `docs/evidence/screenshots/ux-baseline/`。
- 后端不能启动：用 Playwright 的 `page.route` 把 `/api/v1/**` 换成固定假数据再截图（片段见 03 文件附录 A），或手工截图并在证据里登记"未自动化"。

### P1 设计系统固化（约 1 天）

目的：把"看起来还行"变成"有一份可查的视觉事实源"，后面的页面改动才有依据。

步骤：

1. 用 ui-ux-pro-max 检索产品方向（命令见 §6.2）。检索词用产品本身，例如 `education saas course platform`、`course catalog card grid`、`learning progress dashboard`。
2. 生成 MASTER.md 候选：

   ```powershell
   Push-Location $SKILL_UIUX
   python scripts/search.py "education saas course platform" --design-system -f markdown --persist -p "CampusLearn AI" --output-dir "$PROJ\docs"
   Pop-Location
   ```

   产物在 `docs/design-system/campuslearn-ai/MASTER.md`。加 `--page <name>` 可生成页面级 override，例如 `--page course-list`。已存在的文件默认跳过，覆盖需要 `--force` 且必须有人明确授权。

3. 人工合并，不照抄：
   - 品牌色沿用 `--cl-primary #2563eb` 和 `--cl-accent #7c3aed`。实测用 "education platform" 检索会推 Claymorphism 风格和青绿配色，这类建议只取布局、层级、密度，不取颜色。
   - 补语义 token：`success` / `warning` / `danger` / `info` / `focus` / `overlay` / `skeleton` / z-index 分层。
   - 把"采用值 + 被拒候选 + 理由"写进 MASTER.md。理由要具体，例如"青绿主色与现有蓝紫品牌冲突，且登录页已用蓝色渐变"。
4. 让 token 落地：`styles/index.css` 是唯一来源；页面里的颜色改成 `var(--cl-*)` 或 `var(--el-*)`。
5. Element Plus 对齐优先用 `--el-*` 变量覆盖，不用 `:deep()` 改组件内部结构。

退出标准：

- `MASTER.md` 存在，且与 `styles/index.css` 的 token 一一对应；
- 新增 token 至少在一个页面中被真实使用；
- 页面文件新增 hex 为 0（存量按批次清理）；
- 没有引入第二套 UI 库、图标库或网络字体。

### P2 页面批次（主体，5 天左右）

每页走同一个 8 步循环，不跳步：

1. **截图与读码**：截当前状态，读完整页面、组件、spec。
2. **UX 检索**：只查本页最痛的 1–2 个问题，用 `--domain ux`（§6.2）。例如"表单错误提示就近展示"、"列表卡片标题截断"、"空态引导"。
3. **出问题清单**：按 P1（功能/可访问性）→ P2（一致性/可读性）→ P3（细节）分级，写清文件与行号。
4. **人确认范围**：一张任务卡只做一个页面；超出页面的问题记到下批。
5. **先补测试**：纯函数进 `*.ts` 并写 spec；组件交互进 `*.spec.ts`。视觉改动一般不改断言；改文案时同步更新断言，但不改断言的校验意图。
6. **实现**：先 token 与布局，再状态与交互，最后动效。小步提交。
7. **验证**：门禁命令 + 四个宽度的截图对比。
8. **写证据**：`docs/evidence/FE-ux-<batch>.md`，含命令回显、截图、剩余问题。

批次排序见 03 文件 §5。原则：先 Shell 和设计系统，再学生主链路，最后管理端。

### P3 跨页一致性与体验打磨

单页都合格后做一轮全局检查：

- **导航**：修复窄屏入口（<960px 加抽屉或底部导航）；顶部当前页高亮与侧栏选中一致；返回行为可预测。
- **状态**：全站三态统一。loading 用骨架或按钮 loading，空态带下一步，错误带原因和重试。
- **表单**：label 可见、错误就近、提交中禁用、失败保留输入。
- **触控与键盘**：触控目标 ≥44×44；Tab 顺序合理；焦点环可见；对话框 Esc 可关，关闭后焦点回到触发元素。
- **动效**：150–250ms，只用 transform/opacity；`prefers-reduced-motion` 下关闭。
- **响应式**：375 宽无横向滚动；表格窄屏用横向滚动容器；长标题有截断规则。
- **颜色**：修 `--cl-muted` 在 `--cl-bg` 上的对比度，把说明文字改到 `--cl-text` 或调深 muted。

退出标准：跨页检查表（03 文件 §3 与 §7）全绿；截图对比无回退。

### P4 文案统一（humanizer）

顺序：页面结构与样式稳定后再改文案。先改文案再动布局，断言和截图都要重做。

做法：

1. 一次只处理一个文件，用 file 模式：读全文 → 标 AI 腔 → 重写 → 只回写字符串。
2. 术语以《全局规则》§8 为准（课程、章节、课时、学习记录、答疑、订单）。
3. 按钮用动词 + 对象；错误写"发生了什么 + 怎么办"；空态给下一步。
4. 中文 AI 腔清单见《全局规则》§8.3，改写示例见 03 文件 §6 的 T5。
5. 不动的部分：代码块、变量名、错误码、字段名、测试语义、路由 title。

退出标准：术语一致；页面文案可以朗读；没有"赋能 / 一站式 / 开启之旅"一类词；错误文案能告诉用户下一步。

### P5 验收与交付

- 全量门禁（§6.3），不接受只跑改动部分。
- 构建体积对比基线，单 chunk 变化写进证据。
- E2E 关键路径通过；截图归档。
- 独立审查：写代码的 Agent 不自审。审查顺序：契约一致性 → 交互完整性 → 可访问性 → 视觉一致性 → 性能 → 测试覆盖 → 敏感信息。
- 证据入库，更新 03 文件的进度表。
- 按页面提交 commit（规则见《全局规则》§12）。

### L 线（可选）：营销/落地页

独立于 B 批次，只有需要新增欢迎页、官网或答辩演示页才做，不计入 §7 的 7 天。

- **L0 环境**：装 Node 22（`nvm install 22` → `nvm use 22`），确认 Edge 可用；读 `references/copy-voice.md`、`copy.md`、`system.md`、`layout-v4.md`、`sections.md`。
- **L1 立项**：确定 kind（本项目为 `software`）、卖什么、主行动（"免费注册"）、真实素材（logo、界面截图、课程照片）。新建独立目录 `landing/`，默认不入库，交付时再定。
- **L2 文案先行**：按 `copy-voice.md` 写事实表与声音卡，再写各 section。中文文案同时过 humanizer 与《全局规则》§8；技能自带的 copy-lint 以英文词表为主，中文只覆盖一部分，不能代替人工审读。
- **L3 按技能七步构建**：arm gate → 写文案 → 规划屏幕 → deal（palette / pairing / hero / moments）→ build → check & gate → report。命令见 §6.7。
- **L4 收口**：拿到 `GATE: PASS`，或 rounds 用尽后的 `GATE: OPEN` 加整改清单；截图（1440 / 1024 / 768 / 390）进 `docs/evidence/`；waiver 与 open FAIL 写进报告；Node 切回 20.19.6，重跑前端门禁，确认项目不受影响。

落地页后续若并入产品（变成 Vue 路由），单独审批：只搬结构、文案与素材，把 kit 的 class 映射到项目 token，`frontend/public` 只放用到的素材，不整包复制 33MB assets。

---

## 5. 技能使用契约

### 5.1 ui-ux-pro-max

- 一次查询一个主要意图，2–5 个词，带明确的 `--domain` 或 `--stack`。
- 新建或整体改版才用 `--design-system`；具体问题用 `--domain`；实现细节用 `--stack vue`。
- 检索结果是候选，不是命令。与品牌、现有 token、`AGENTS.md` 冲突时，以项目为准。
- 0 结果时重试一次改写；仍为空就明说"没有检索到匹配，以下为通用建议"，不要假装有数据。
- `--persist` 前先看 `MASTER.md` 是否已存在；`--force` 需要人明确授权。
- 不持久化未验证的输出。

### 5.2 humanizer

- 三种模式：粘贴文本（默认）、文件模式（本项目主要用）、嵌入模式（PR 描述、提交信息）。
- 文件模式必须读完整文件再改；只改文案字符串，不动代码、路径、变量、错误码。
- 改写后自查最容易回归的几类：对偶句（"不是 X 而是 Y"）、一句话收尾、三连排比、破折号连接、加粗装饰、夸张承诺。
- 中文不套用英文短语规则，但结构规则通用：删掉"为了…我们…"式铺垫，删掉不增加信息的收尾句，把口号改成事实。

### 5.3 web-design-reviewer（可选）

- 用途：截图巡检、修复、复验的循环，适合 P2 每页最后一遍和 P5 验收。
- 前提是本地能截图。没有浏览器自动化就跳过，不因缺工具阻塞流程。
- 同一个问题修 3 次还不对，停下来找人，不继续猜。

### 5.4 design-taste-frontend

- 只在 A 模式（落地页）跑完整流程；业务页走 B 模式，只用 checklist 子集。
- house rules 里这几条对落地页是硬约束：视觉下方不放说明文字；左右边缘对齐；一屏一个 section；真实照片（没有客户素材用同类替身并在报告列出）；hover 有微动效（卡片抬 2px、图片放大 1.02–1.03）；hero 只入场一次；不做滚动渐显与视差；页面自己的设计里不出现紫色（品牌例外写 waiver）。
- 不修改技能包里的 `assets/`、`scripts/` 让检查通过；检查器报 FAIL 先修，判断为误报才写 waiver（每页 ≤5 个）。
- 报告第一行是 `GATE:` 状态，后面跟 waiver 理由和 open FAIL；截图与报告进证据。
- 中文落地页的文案顺序：技能 copy 层（结构）→ humanizer（自然度）→ 项目术语表（一致性）。冲突时以 copy-lint 的 FAIL 与项目术语为准。

### 5.5 冲突优先级

1. 根 `AGENTS.md` 红线；
2. `docs/spec/FE-mvp.md`、`Implements.md` / OpenAPI 契约；
3. 项目品牌与 token（`frontend/src/styles/index.css`）；
4. 本方法论与《全局规则》；
5. 技能建议（ui-ux-pro-max、humanizer、web-design-reviewer、design-taste-frontend）。

冲突时停手报告，不自行放宽。

---

## 6. 命令手册

先设变量（PowerShell）：

```powershell
$PROJ       = "C:\Users\byp\Desktop\CampusLearn AI"
$SKILL_UIUX = "C:\Users\byp\.codex\skills\ui-ux-pro-max"
$SKILL_HUM  = "C:\Users\byp\.codex\skills\humanizer"
```

### 6.1 环境自检

```powershell
python --version                        # Python 3.14.3
node --version                          # v20.19.6
npm --version                           # 10.8.2
Test-Path "$SKILL_UIUX\SKILL.md"        # True
Test-Path "$SKILL_HUM\SKILL.md"         # True
```

### 6.2 ui-ux-pro-max 常用命令

```powershell
Push-Location $SKILL_UIUX

# 设计系统：落盘到 docs/design-system/campuslearn-ai/MASTER.md
python scripts/search.py "education saas course platform" --design-system -f markdown --persist -p "CampusLearn AI" --output-dir "$PROJ\docs"

# 只在终端看候选，不落盘
python scripts/search.py "course catalog card grid" --design-system

# 具体 UX 问题
python scripts/search.py "form error summary validation" --domain ux -n 5

# Vue 实现细节
python scripts/search.py "list page loading empty error" --stack vue -n 5

# 参考 CSS token（最终以项目 token 为准）
python scripts/search.py "education saas course platform" --design-system --tokens css

Pop-Location
```

### 6.3 门禁

```powershell
Set-Location "$PROJ\frontend"
npm run type-check
npm run test
npm run build        # 输出里带每个 chunk 的 gzip 体积，记录到证据
```

E2E（需要业务单体在 18080）：

```powershell
$env:E2E_BROWSER_CHANNEL = 'msedge'
Set-Location "$PROJ\frontend"
npm run e2e
```

### 6.4 静态扫描

```powershell
Set-Location $PROJ

# 页面/组件里的 hex 分布
Get-ChildItem frontend\src -Recurse -Include *.vue |
  Select-String -Pattern '#[0-9a-fA-F]{3,8}\b' |
  Group-Object Path | Sort-Object Count -Descending |
  Select-Object Count, Name

# :deep、!important、内联样式计数
(Get-ChildItem frontend\src -Recurse -Include *.vue | Select-String -Pattern ':deep\(' -AllMatches).Matches.Count
(Get-ChildItem frontend\src -Recurse -Include *.vue,*.css | Select-String -Pattern '!important' -AllMatches).Matches.Count
(Get-ChildItem frontend\src -Recurse -Include *.vue | Select-String -Pattern 'style="' -AllMatches).Matches.Count

# 小于 12px 的字号
Get-ChildItem frontend\src -Recurse -Include *.vue,*.css |
  Select-String -Pattern 'font-size:\s*(?:\d|1[01])px'

# 没有 alt 的 img
Get-ChildItem frontend\src -Recurse -Include *.vue |
  Select-String -Pattern '<img\b(?![^>]*\balt=)'
```

### 6.5 对比度计算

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

pairs = [
    ('primary/white',  '#2563eb', '#ffffff'),
    ('muted/bg',       '#64748b', '#f5f7fb'),
    ('muted/surface',  '#64748b', '#ffffff'),
    ('text/bg',        '#334155', '#f5f7fb'),
    ('price/white',    '#dc2626', '#ffffff'),
]
for name, a, b in pairs:
    print(f'{name}: {ratio(a, b):.2f}:1')
'@ | python -
```

### 6.6 截图画幅

- 视口：375×812、768×1024、1280×800、1440×900。
- 命名：`<页面>-<宽度>-<before|after>.png`。
- 存放：`docs/evidence/screenshots/ux-<批次>/`。

### 6.7 design-taste-frontend 命令（落地页）

```powershell
$TASTE = "C:\Users\byp\.codex\skills\design-taste-frontend"
$LAND  = "C:\Users\byp\Desktop\CampusLearn AI\landing"

# 0) Node 22 + 浏览器
nvm install 22
nvm use 22
node --version                      # v22.x

# 1) 新建落地页工程：复制 kit（约 33MB，记得 .gitignore）
New-Item -ItemType Directory $LAND -Force | Out-Null
Copy-Item "$TASTE\assets" "$LAND\assets" -Recurse

# 2) 在落地页目录 arm gate
Set-Location $LAND
node "$TASTE\scripts\gate.mjs" --start index.html --kind software --category "在线课程与 AI 答疑平台" --primary "免费注册"

# 3) 构建期间的单步检查（一次一个，前台跑）
node "$TASTE\scripts\copy-lint.mjs" index.html --kind software
node "$TASTE\scripts\consistency.mjs" index.html --widths 1440,1024,820,768,390 --rhythm-widths 1440,820,768,390 --profile .taste-skill/chrome-check --page software --category "在线课程与 AI 答疑平台" --primary "免费注册"
node "$TASTE\assets\layout\check.mjs" --url index.html --profile .taste-skill/chrome-check --sizes 1440x900,1024x768,820x1180,768x1024,390x844 --shots shots/layout
node "$TASTE\scripts\shoot.mjs" --url index.html --w 1440 --out shots/1440.png --profile .taste-skill/chrome-check
node "$TASTE\scripts\perf.mjs" index.html --profile .taste-skill/chrome-check

# 4) finish gate
node "$TASTE\scripts\gate.mjs" index.html

# 5) 收工切回项目 Node，重跑前端门禁
nvm use 20.19.6
Set-Location "C:\Users\byp\Desktop\CampusLearn AI\frontend"
npm run type-check
npm run test
npm run build
```

注意：

- 每个检查器都是前台单实例无头浏览器，一次跑一个，超时 10 分钟。不要并行，不要改成后台窗口。
- `GATE: PASS` 或 `GATE: OPEN` 才是收口状态。`GATE: SETUP` 表示还没 arm 或页面不是本地可打开；`GATE: ERROR` 原样写进报告后结束，不反复重跑。
- waiver 文件是 `.taste-skill/waivers.json`，每条要有 `check`、`target`、`reason`（≥12 字符）；超过 5 条本身算 FAIL。
- `--done "<用户原话>"` 只在用户明确说停止或按现状交付时用，不能自己用来提前收工。

---

## 7. 分批与排期（按 flash 的节奏）

| 批次 | 内容 | 页面数 | 建议轮次 | 时间 |
| --- | --- | --- | --- | --- |
| B0 | 基线 | 4 个样本页 | 3–4 | 0.5 天 |
| B1 | Shell + 设计系统 + 移动导航（`MainLayout`、`index.css`、`App.vue`、`index.html`、错误页） | 6 | 4–6 | 1 天 |
| B2 | 学生主链路：登录、注册、课程列表、课程详情、下单、订单列表、订单详情 + 课程卡片 | 8 | 8–10 | 1.5–2 天 |
| B3 | 学习与 AI：我的学习、学习详情、AI 答疑、个人资料、推荐区块、文件上传 | 7 | 8–10 | 1.5 天 |
| B4 | 管理端：课程列表/表单、章节/文档/销量面板、学生进度、用户、订单、审计、AI 质量台、FAQ | 11 | 10–12 | 1.5 天 |
| B5 | 收尾：跨页一致性、文案统一、全量验收 | — | 4–6 | 1 天 |

合计约 7–7.5 天（按每天 6–8 张任务卡）。一个批次结束跑一次全量门禁、归档一次截图，再开下一批。

L 线（落地页）单独排 1–2 天，含素材准备与 gate 迭代，不计入上表。

---

## 8. 边界与风险

禁止：

- 改后端、`Implements.md`、OpenAPI、根 `AGENTS.md`、`TECH_STACK.md`；
- 改 `api/**` 的 URL、Header、错误码映射；
- 删除或放宽测试（RED-05 延伸）；
- 未经审批新增依赖或升级主版本；
- 引入第二套 UI 库、图标库、网络字体；
- 用 `v-html` 渲染后端或用户可控内容（现状 0 处实际使用，保持）；
- 大面积格式化造成的 diff 噪声；
- 修改 `design-taste-frontend` 技能包里的 `assets/`、`scripts/`、`references/`；
- 把落地页的 section 结构、滚动大场景、hero 动效套到业务内部页；
- 把 kit 的 33MB assets 整包复制进 `frontend/public`，只放用到的素材；
- 把 copy-lint 的 PASS 当作中文文案合格证明。

风险与对策：

| 风险 | 对策 |
| --- | --- |
| flash 一次改太多，留下半成品 | 一页一卡，改完立刻跑门禁 |
| 视觉改动破坏既有 e2e 选择器 | 先跑 e2e 基线，改后复跑；新元素加 `data-test` |
| 设计系统与现有 token 打架 | 品牌色不动，只扩展语义 token |
| 移动导航改动影响路由守卫 | 只动 `MainLayout` 展示层，不改 routes/meta/guard |
| 文案改动让测试断言失败 | 断言同步改，校验意图不变 |
| 截图环境不一致 | 固定视口、字体回退、模拟 reduced-motion |
| 跑落地页时切到 Node 22，忘切回 | 收工固定执行 `nvm use 20.19.6` 并重跑前端门禁 |
| waiver 变成掩盖问题的工具 | 每页 ≤5 条，报告必须列出全部 waiver 与 open FAIL |
| 落地页素材与品牌不一致 | 先用品牌 token 定色，violet 例外走 waiver |

回滚：

- 一页一个 commit，出问题 `git revert` 单页；
- 视觉改动不带业务逻辑改动；
- token 改名保留旧变量一版，下一批再删。

---

## 9. 与项目流程的衔接

- 遵循 `docs/01-process.md`：编码 Agent 自测、验证 Agent 干净 shell 重跑、审查 Agent 独立审查、人类发布审批。
- 证据格式沿用："命令原文 + 原始回显 + `[exit code: N]`"。
- 提交规则以根 `AGENTS.md` §8 为准：按模块提交、首行 ≤50 字符、不加工具或模型前缀。`docs/plan/FE-tdd.md` 里的 `[AI]` 前缀是旧规则，已被 `AGENTS.md` 覆盖。
- 设计取舍登记到 `docs/decisions.md`（token 扩展、导航方案、字体策略等）。

### 9.1 把本套文件装进项目（建议）

当前三个文件在桌面，Codex 不会自动读取。建议：

1. 把 `02-...全局优化规则.md` 复制为 `frontend/AGENTS.md`。Codex 在 `frontend/` 目录下会按目录加载，之后每轮自动生效。
2. 把 `01` 和 `03` 复制到 `docs/frontend/`，作为团队文档。
3. 四个技能已装在 `%USERPROFILE%\.codex\skills`（ui-ux-pro-max、humanizer、web-design-reviewer、design-taste-frontend）。新开 Codex 会话生效；装完让 Codex 列一次可用技能做自检。
4. 落地页工作前按 §6.7 切 Node 22。要在 Codex 里自动跑 finish gate，可在 `landing/` 工程里加 `.codex/hooks.json`（`node <skill>/scripts/gate.mjs --hook codex`）；默认不配，手动跑更稳，也不干扰其它会话。
5. 项目根的 `.tmp-skills/` 是未入库的暂存目录，不要提交；正式安装位置是 `%USERPROFILE%\.codex\skills`。

---

## 10. 完成定义（DoD）

页面级（每页都要满足）：

- [ ] 375 / 768 / 1280 / 1440 截图无横向滚动、无遮挡
- [ ] loading / empty / error 三态齐全，错误带重试
- [ ] 键盘可完成主操作，焦点可见
- [ ] 颜色、间距、圆角、字号全部来自 token
- [ ] 文案无 AI 腔，术语与全站一致
- [ ] 对应 spec 通过；`type-check` / `test` / `build` 全绿
- [ ] 证据与截图归档
- [ ] 至少一名独立审查者看过 diff

批次级：

- [ ] 全量门禁（不是只跑改动）
- [ ] 构建体积对比记录
- [ ] E2E 关键路径通过，或登记未跑原因
- [ ] 剩余问题清单移交下一批

项目级：

- [ ] 所有页面 DoD 完成
- [ ] 移动端可用：导航、表单、列表
- [ ] `MASTER.md` 与 token 文件一致
- [ ] 对比度检查通过
- [ ] 人类验收通过

落地页（可选，L 线）：

- [ ] `GATE: PASS`，或 `GATE: OPEN` 加 open FAIL 清单与原因
- [ ] 1440 / 1024 / 768 / 390 截图齐全
- [ ] 页面设计里无紫色，或 waiver 写明了品牌理由
- [ ] 素材清单与替身标注完整，没有伪造客户、评价、数字
- [ ] `.taste-skill/`、`assets/`、`shots/` 未入库
- [ ] 收工后 Node 切回 20.19.6，前端门禁全绿
