# docs/kb — M2 demo 知识库语料（T2.10）

> 用途：为 M2 答疑 RAG 提供**可检索、可评测、可抽检**的 demo 语料（D-M2-07 / M2 Spec §3.3）。
> 状态：**Agent 起草（2026-12-03），待人工抽检后入库**；本目录只放文档，不含代码/配置/密钥。
> 红线：语料只写技术知识，**不得虚构课程价格、退款、更新、就业、版权等产品承诺**；产品服务类口径放在 `faq-candidates.md` 并标注「待人工确认」。

## 1. 语料清单与 mapping

| courseId | 种子课程（`courseId` 1–6，ON_SHELF） | 文件 | 文档标题（入库 `title` / citations `document_title`） | 引用标题前缀 | 行数 | 预估 chunk | 覆盖种子章节 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 1 | Java 后端实战：Spring Boot 3 与微服务 | `course-1-java-spring.md` | `Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义` | Java 后端实战 | 122 | 约 10 | Spring Boot 3 快速上手 / 依赖注入与自动配置 / REST API 与统一响应 / MyBatis-Plus 数据访问 / 事务与并发控制（+ 微服务入门） |
| 2 | 数据结构与算法（校招强化） | `course-2-dsa.md` | `数据结构与算法（校招强化） · 知识库讲义` | 数据结构与算法 | 135 | 约 8 | 复杂度分析与数组 / 链表、栈与队列 / 二叉树与递归 / 图与最短路径 / 动态规划（+ 排序与校招题型） |
| 3 | MySQL 性能优化与索引设计 | `course-3-mysql-perf.md` | `MySQL 性能优化与索引设计 · 知识库讲义` | MySQL 性能优化 | 111 | 约 9 | B+ 树与索引原理 / 执行计划 EXPLAIN / 慢查询诊断 / 分库分表入门（+ 事务与锁） |
| 4 | Redis 缓存架构与实战 | `course-4-redis-cache.md` | `Redis 缓存架构与实战 · 知识库讲义` | Redis 缓存架构 | 130 | 约 8 | 数据类型与适用场景 / 缓存穿透、击穿、雪崩 / 分布式锁与 Lua / 缓存一致性策略（+ 持久化与高可用） |
| 5 | AI 应用开发：RAG 与向量检索 | `course-5-rag-vector.md` | `AI 应用开发：RAG 与向量检索 · 知识库讲义` | RAG 与向量检索 | 150 | 约 10 | RAG 架构总览 / 文档切分与 embedding / pgvector 相似度检索 / 引用与低置信兜底（+ 评估与优化） |
| 6 | Web 前端入门：Vue 3 + TypeScript | `course-6-vue-ts.md` | `Web 前端入门：Vue 3 + TypeScript · 知识库讲义` | Vue 3 + TypeScript | 103 | 约 9 | Vue 3 组合式 API / 组件与路由 / Pinia 状态管理 / 与后端接口联调（+ TypeScript 类型实践） |
| — | 合计（6 篇） | — | — | — | 751 | **实测 63**（11/10/10/10/12/10） | 6 门课程全覆盖 |

**mapping 使用约定**

- `document_title` 必须与入库 `title` **完全一致**（含空格与 `·`）；P 集评测按 `document_title` 全等匹配，改标题会导致引用命中率统计全部 miss。
- 文件命名采用 `course-<courseId>-<slug>.md` 以稳定映射 `courseId`；M2 Spec §3.3 中的 `java-spring.md` 等是示例名。**本 README 为文件名权威登记处**：若 T2.10 后续 seed 脚本或入库清单要改名，必须同步更新本表与 `eval-questions-draft.md`，不得静默改。
- 文件名与课程 ID 一一对应；`course_documents` 为空时 demo 语料依赖 local seed 入库（见 §2.2），语义上每篇对应"一门课程的一份知识库文档"。

**chunk 规模估算**

- 入库切分参数：`chunk.size=800`、`chunk.overlap=100`（字符，`ai-service/application.yml` 可配）；`MarkdownDocumentReader` 先按标题分段、`DocumentParser` 回填标题后，`TextChunker` 再按 800/100 滑动窗口切分（段落边界优先）。
- 估算公式：`chunk ≈ ceil((去 Markdown 标记后字符数 - overlap) / (size - overlap))`，再取整（受段落边界影响 ±1）。当前实测字符数约 5.5k–7.0k/篇，**每篇约 8–10 chunk，6 篇合计约 54 chunk**。
- 与 `docs/spec/M2-eval-set.md` §3.1 的"每篇 20–30 chunk"差异：那是设计期按 PDF 类文档体积的粗估；本语料按 80–150 行 Markdown 交付，实际 chunk 数偏少。54 chunk 支撑 74 条 P 集（平均约 1.4 题/chunk，每题期望引用 1–2 个 chunk）足够；若人工抽检要求达到 15–25 chunk/篇，可在 D-M2-07 允许的 6–12 篇范围内把每门课拆成 2 篇（如"基础篇/实战篇"）并补语料，**无需改代码**。
- 预估仅为估算，**实际以入库任务返回的 `chunkCount` 为准**；抽检时应把实际 `chunk_count` 回填到本表（备注列/变更记录）。

**结构与检索约定**

- 每篇为 `# 标题` + `## 章节`（对齐种子课程章节）+ `### 小节` + 要点/示例/对比表 + `## 常见误区` + `## 小结`；**每个标题下都有正文**（T2.4 证据 R-7：避免纯标题段被 Markdown 解析丢弃），`###` 小节即推荐 chunk 语义单元。
- 单篇可独立检索：每篇自带课程定位、范围与结论，不依赖其他文件上下文；`course-5` 重点覆盖 M2 设计（RAG 架构、切分/embedding、pgvector、引用与低置信兜底），与 `M2-ai-chat.md` §3/§6/§8 口径一致。

## 2. 入库方式
本节说明正式入库链路与 local 种子入库的区别，并给出 seed 清单与验收标准。

### 2.1 正式链路（生产/演示正式路径）

1. 教师/运营在课程管理上传 `COURSE_DOC` 文件 → 业务侧 `course_documents` 落库（**`documentId` 即 `course_documents.id`**），文件存 OSS。
2. 业务侧 `POST /api/v1/admin/rag/ingest`（校验教师本人/运营/管理员、课程存在、文件类型）→ 事务外经**内部签名**调用 ai-service `/internal/v1/rag/ingest`，返回 `taskId`。
3. ai-service 异步执行：下载源文件 → 解析（PDF/Markdown/TXT；DOCX/PPTX 走 Tika）→ 切分（默认 800/100）→ 批量 embedding（`text-embedding-v3`，1024 维，批 ≤10、失败重试）→ **单事务**写 `rag_documents(ACTIVE)` + `rag_chunks(vector)` + 旧版本 `SUPERSEDED` + 任务 `SUCCESS`。
4. 幂等/版本：`documentId + contentHash` 幂等；同 hash 回放原 taskId；内容变化 version+1 且旧版 SUPERSEDED；A→B→A 回退时重新激活历史版本；失败任务记录失败码与是否可重试。
5. 删除/下架：删除文档软删并删 chunk；课程下架通过 `/internal/v1/rag/course-status` 同步，检索过滤在 SLO（文档 T+1min、课程 T+5min）内生效。

> 本目录语料**不会自动进入正式链路**；正式链路需要真实上传与签名调用（见 `Implements.md` §8/§11、`docs/spec/M2-ai-chat.md` §8.1）。

### 2.2 local 种子（仅开发/演示，T2.10 后续脚本）

- 开关：`ai-service` local profile 的 `app.ai.kb-seed-enabled`（当前为 `false`，T2.10 后续脚本实现；`prod` 禁止打开）。
- 做法：脚本读取本目录 6 篇 Markdown，按 §1 mapping 组装入库请求，**绕过 OSS/上传与业务库**，直接调用 ai-service 入库管道（解析/切分/embedding 同一套逻辑）；`contentHash` 用文件内容哈希，重复执行应幂等（不新增版本）。
- 建议 seed 清单字段（实现细节以 T2.10 脚本为准，**不作为对外契约**）：

| courseId | 建议 seed documentId | 文件 | 入库 title（必须与 §1 一致） |
| --- | --- | --- | --- |
| 1 | 90001 | `course-1-java-spring.md` | `Java 后端实战：Spring Boot 3 与微服务 · 知识库讲义` |
| 2 | 90002 | `course-2-dsa.md` | `数据结构与算法（校招强化） · 知识库讲义` |
| 3 | 90003 | `course-3-mysql-perf.md` | `MySQL 性能优化与索引设计 · 知识库讲义` |
| 4 | 90004 | `course-4-redis-cache.md` | `Redis 缓存架构与实战 · 知识库讲义` |
| 5 | 90005 | `course-5-rag-vector.md` | `AI 应用开发：RAG 与向量检索 · 知识库讲义` |
| 6 | 90006 | `course-6-vue-ts.md` | `Web 前端入门：Vue 3 + TypeScript · 知识库讲义` |

- 验收（T2.10 完成标准）：① 6 篇入库任务 `SUCCESS` 且 `chunkCount > 0`；② `rag_documents` 中 `course_id`/`title`/`status=ACTIVE` 正确；③ 检索接口能按 courseId 命中对应课程 chunk，跨课程不可见；④ 重复 seed 不新增版本；⑤ 抽检记录写入 `docs/evidence/`。
- 演示前检查：`course_documents` 为空是当前环境已知缺口（`docs/00-environment.md` B-12），local seed 只补 `ai-service` 向量库，不伪造业务课程文档数据；正式演示仍以 seed 后的检索/答疑为准。

### 2.3 环境与安全

- 入库依赖的环境变量（PG/Redis/DashScope/内部签名等）由现有 `.env.local`/环境变量提供，**本目录不得写入任何密钥、密码、Token 或 `.env.local` 内容**。
- 语料是**公开教学技术知识**，不含个人信息；如后续补充真实课程资料，需先脱敏并确认版权/授权。

## 3. 人工抽检清单（T2.10 → 后续人工事项）

**通用检查（每篇都做）**：① 开头课程映射与标题是否正确；② 随机抽 2 个技术事实（版本、结论、复杂度、参数）是否准确；③ 抽 1 个对比表/代码块/参数值是否自洽；④ `## 常见误区` 与 `## 小结` 是否与正文一致、无自相矛盾；⑤ **无虚构产品承诺**（价格/退款/更新/就业/版权）；⑥ 无密钥/个人信息；⑦ Markdown 结构合法（标题下有正文、代码块闭合、表格列一致）。

| 文件 | 建议抽检锚点（每篇至少 5 点） |
| --- | --- |
| `course-1-java-spring.md` | 自动配置条件（`@ConditionalOnMissingBean`/`AutoConfiguration.imports`）、`@SpringBootApplication` 组成、`@Transactional` 失效场景、事务内远程调用风险、微服务拆分边界与熔断/幂等 |
| `course-2-dsa.md` | 复杂度阶排序/均摊、二分边界写法、数组 vs 链表对比、Dijkstra 负权限制、0-1 背包逆序遍历、易错点清单 |
| `course-3-mysql-perf.md` | 聚簇/二级索引与回表、最左前缀与范围截断、`EXPLAIN` 的 type/Extra 含义、深分页方案、RR 下间隙锁/临键锁、分库分表触发条件 |
| `course-4-redis-cache.md` | 穿透/击穿/雪崩区别与解法、`SET NX PX` + Lua 释放、先更库后删缓存/延迟双删、RDB vs AOF、主从/哨兵/Cluster 差异 |
| `course-5-rag-vector.md`（**重点**，与 M2 设计一致性） | 离线入库/在线问答两条链路、800/100 切分与标题回填、pgvector `<=>`/HNSW/`ef_search`、引用必须来自本次检索、无引用降级、阈值 0.5 与 FAQ→未找到两级兜底、审计/缓存 TTL 10min |
| `course-6-vue-ts.md` | `ref` vs `reactive` 与解构陷阱、导航守卫、Pinia/`storeToRefs`、`defineProps`/`defineEmits` 类型、Axios 拦截器与 401 处理、Vite 代理跨域 |

**抽检方式与反馈**：建议每篇 ≥5 点、合计 ≥30 点；在 `docs/evidence/`（T2.10 抽检记录，建议 `self-M2-T2.10.md`）按「文件 + 小节 + 问题 + 修改建议」登记。抽检不通过的条目由语料 Agent 修订后重新抽检；**语料修订会改变 `contentHash`，T2.14 必须同步更新期望引用并重跑评测**。抽检通过前不得扩大 P 集抽检、不得作为"知识库已验收"证据。

## 4. 评测问题生成提示（供 T2.14）

- **从哪些小节生成**：优先从 `###` 小节（chunk 语义单元）中的定义段、流程/机制段、对比表、步骤列表、排错清单生成；`## 常见误区` 与 `## 小结` 适合出"边界/易错点"题；含代码块的小节适合出"代码阅读"题。
- **引用期望**：每题 1–2 条 citation，`document_title` 用 §1 表**全等**；`chunk_keywords` 取该 chunk 中**字面出现**的特有词 2–4 个（避免"课程""问题"等通用词）；`answer_keywords` 2–5 个可从语料结论推导。
- **数量与分布**：每门课 12–13 条，共 74 条；类型上概念/机制/对比/步骤/排错/代码阅读每课各 1–2 条；难度上对齐 `docs/spec/M2-eval-set.md` §3.2（单文档事实 50%、跨 chunk 综合 25%、边界/易错 25%）。本目录已有 `eval-questions-draft.md` 66 条（每课 11 条），按 §8 提示补 8 条即达 74。
- **禁止**：生成 N 集咨询类问题（购买/更新/就业等）；要求模型回答语料未写的内容（价格、更新时间、就业率、具体服务条款）；把参数默认值（如 0.5/5/40）写成唯一正确答案（配置可变，题目应考"机制/如何判断"而非背默认数字）。
- **维护**：任何语料变更 → `contentHash` 变化 → 更新对应题目的 expected citations → 重跑评测并在 `docs/evidence/M2-eval-report.md` 记录差异；题目的 `document_title` 与 §1 不一致视为题目缺陷。
- **chunk 偏少的兜底**：若评测发现单 chunk 被 3 题以上共享、引用区分度不足，优先拆篇/补语料（6–12 篇范围），其次调整 topK/切分参数（需重跑评测）。

## 5. 质量自检记录（Agent，2026-12-03）

| 检查项 | 方法/证据 | 结果 |
| --- | --- | --- |
| 每篇 80–150 行 | `Get-Content` 统计物理行数 | ✅ 122 / 135 / 111 / 130 / 150 / 103 |
| 标题下有正文（R-7） | 脚本扫描所有标题行，下一非空行不得为标题 | ✅ 0 violation（H2 章节均有引导句，`###` 小节均有正文） |
| Markdown 合法 | 代码块成对、表格列数一致、标题层级 | ✅ 代码块全部闭合；表格列数 0 mismatch |
| 无虚构产品承诺 | grep 价格/退款/就业/永久免费等承诺词 | ✅ 无正面承诺；仅 FAQ 中"不承诺/待确认"表述与禁用提示 |
| 无密钥/个人信息 | grep `sk-`/`AKIA`/长 hex/邮箱/手机号/`.env.local` 内容 | ✅ 0 hit（仅技术文档中泛指 `.env`/环境变量，不含值） |
| 可独立检索 | 每篇自含课程映射、章节、结论；无跨文件依赖 | ✅ |
| FAQ 与 N 集对齐 | `faq-candidates.md` 覆盖 N-01～N-26 | ✅ 26/26 覆盖；32 条候选（24 全局 + 8 课程级），9 条待人工确认 |
| 评测草案关键词可核验 | 66 条 P 集草案的 `chunk_keywords` 逐条在对应文档字面命中 | ✅ 全部命中（脚本核验） |
| 与 M2 设计一致（course-5） | 对照 `M2-ai-chat.md` §3/§6/§8 | ✅ 覆盖 RAG 架构/切分与 embedding/pgvector/引用与低置信兜底 |
| 写作用域 | `git status` | ✅ 仅新增 `docs/kb/`（未改其他文档/代码/配置，未 commit） |

## 6. 待办与交接

| 事项 | 负责 | 说明 |
| --- | --- | --- |
| local seed 脚本 + 入库验收 chunk>0 | T2.10 后续 | 按 §2.2 清单实现；完成后回填实际 `chunk_count` 到 §1 |
| 人工抽检 6 篇 | 用户/Lead | 按 §3 清单，记录到 `docs/evidence/`；不通过则修订重抽 |
| P 集 66→74 + 抽检 30 条 | T2.14 | 按 `eval-questions-draft.md` §8 补 8 条；抽检不通过重生成 |
| FAQ 运营口径确认 | 运营/用户 | 9 条必须确认项（N-04/06/07/10/15/19/21/24/25）确认后才可 `enabled=true` 入 T2.12 |
| 语料扩充（可选） | 后续 | 若需 15–25 chunk/篇，按 D-M2-07 拆篇并重新入库/评测 |

## 7. 变更记录

| 版本 | 日期 | 变更 | 作者 |
| --- | --- | --- | --- |
| v0.1 | 2026-12-03 | 初稿：6 篇 demo 语料 + mapping/入库说明/抽检清单/评测提示 + FAQ 候选 32 条 + P 集草案 66 条 | Agent（待人工抽检） |

## 6. T2.10 seed 执行结果（2026-12-03）

- 已用 `scripts/seed-kb.ps1` + 真实 DashScope `text-embedding-v3` seed 开发库 `campuslearn_ai`：**6 文档 ACTIVE / 63 chunk / version=1 / ingest_tasks=6 SUCCESS / rag_course_status 全部 on_shelf=true**；实际 chunk 数 11/10/10/10/12/10。
- 幂等复验：同一 contentHash 重复 ingest 返回原 taskId，不新增 version/chunk；整脚本二次执行计数不变。
- 状态：**语料仍待人工抽检（D-M2-07）**；抽检后如修订语料，重跑脚本将自动 version+1 并需同步评测期望引用。
- 证据：`docs/evidence/T2.10-seed.md`。
