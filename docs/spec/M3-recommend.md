# M3 推荐与运营可信 — 阶段规格（Spec）v0.1

> 依据：`CampusLearn_AI_PRD.md` §6.6 推荐（REC-01~04）/§6.7 管理与运营（ADMIN-02/03）/§13 里程碑、`Implements.md` v1.4 §7（推荐）/§9（FAQ 与质量台）/§11.2（内部重排）/§11.9（质量数据）、`AGENTS.md` §6.3、M1.7 学习画像（`LearningProfileApi`）、M2 质量数据（`low_confidence_queries`）。
> 状态：**G1 已批准（2026-12-04 用户："批准 M3：D-M3-01~10 按默认值，P0 范围同意；教师答疑 P1 押后"）**；前置：M1/M1.5/M1.6/M1.7 已发布；M1.8/M2 门禁已通过（M2 G7 发布审批仍待人类，见 `docs/evidence/M2-g7-checklist.md`）；画像数据侧已就绪。
> 定位：把"学习行为 → 可解释推荐"打通，并给 AI 答疑补上**最小质量运营闭环**（低置信 query → FAQ）；不让推荐侵入学习主链路，不让 LLM 阻塞主响应。**实现进度（2026-12-04）：T3.0–T3.11 完成（推荐/埋点/LLM 重排/质量台/管理端 AI 页 + E2E 8/8 PASS）；G4 PASS WITH RISKS；G5 r1 两项 major 已修复（LLM 解释改异步缓存、CB 慢调用 1200ms/50%）；业务 558 / ai-service 319 / 前端 491 tests；OpenAPI v1.5.2；待 G5 r2/G6/G7。**

- 阶段：M3 推荐与运营可信（M2 之后；不改 M4 硬化范围）
- 验证基线：业务五条命令 + `cd ai-service && ./mvnw clean verify` + 前端三命令 + M3 E2E；禁止 `-DskipTests`

---

## 1. 前置事实（已就绪）

| 项 | 现状 |
| --- | --- |
| 学习画像 | `user_learning_profiles`（recentCourseIds / tagWeights / totalStudySeconds / completedCourseCount / lastStudiedAt）+ `LearningProfileApi.profileOf(userId)` 只读；冷启动返回空画像 |
| 权益视图 | `LearningAccessApi.accessibleCourseIds(userId, limit)` 返回已开通/已购课程（推荐需排除已学课程） |
| 课程字段 | `category`、`major`、`tags[]`、`difficulty`、`status`、`studentCount`、封面/价格；可经 `course/api` 只读 |
| 用户标签 | `users.major`、`users.interest_tags`（需新增跨模块只读 `UserProfileApi`） |
| AI 质量数据 | ai-service PG `low_confidence_queries` 已由 M2 落库（trace/user/course/query_hash/preview/top_similarity/fallback_type）；内部 §11.9 查询接口仍是 P1 未实现 |
| AI 韧性/契约 | ai-service 独立部署、内部签名、`/internal/v1/recommend/rerank` 契约已冻结（§11.2，尚未实现）；DashScope ChatModel/Resilience4j 基建可复用 |
| 前端 | 课程中心/课程详情/学习页/管理端已有页面；管理端无 AI 质量台/FAQ 管理 UI；`/api/v1/recommendations` 前端未接 |
| M2 遗留 | 教师答疑/审核状态机（D-L-16）、AI 质量台可视化、SSE/多轮均未做（P1） |

## 2. 目标与出口标准

1. **冷启动可用**：无学习行为用户也能获得可解释推荐（标签/专业匹配 + 热门回退），**不引入 CF/embedding 召回**（AGENTS §6.3）。
2. **行为后相似推荐**：有画像后基于 `recentCourseIds`/`tagWeights`/最近课程分类推荐相似课程，理由可解释。
3. **LLM 不阻塞、不空推荐**：LLM 仅做 Top-5 重排与解释；**主响应只做规则召回并立即返回**（首次 `explainAvailable=false`），后台异步重排成功写 Redis 解释缓存（TTL 300s），后续同请求命中返回 `explainAvailable=true`；失败不阻塞、不 5xx、不空推荐（REC-03 / D-M3-11）。
4. **质量运营闭环**：运营可查看低置信 query/兜底统计，一键标记进 FAQ；FAQ 变更即时生效（ADMIN-02/03）。
5. **埋点可评估**：曝光/点击事件幂等上报，可支撑 CTR/NDCG@K 输入（REC-04）。
6. **边界**：推荐不侵入学习主链路（学习写操作不调用推荐/AI）；推荐只读画像与课程，不写学习/订单数据；不新增 MQ/ES/Nacos（RED-01）。
7. **机械出口**：M3 测试/构建/E2E 全绿；推荐冷启动/行为/降级/事件幂等/质量台均有测试与证据。

## 3. 范围

### 3.1 In Scope（M3 必做）

| 域 | 内容 | 对应 |
| --- | --- | --- |
| 推荐模块 | 新建业务 `recommend` 模块（Service 接口 + Impl）；`GET /api/v1/recommendations`（HOME/COURSE_DETAIL/LEARNING）；结果含 reason/reasonType/score/explainAvailable/fallback | REC-01~03 |
| 冷启动规则 | 兴趣标签/专业匹配 + 同专业热门回退；排除已开通/已购/下架/当前课程；limit≤10；排序稳定 | REC-01 |
| 行为相似 | 画像 recent/tagWeights + 课程 tags/category 相似度；无画像自动回退冷启动；理由 RULE_TAG/SIMILAR_COURSE | REC-02 |
| LLM 重排解释 | ai-service `POST /internal/v1/recommend/rerank`：候选 → Top-5 重排 + 一句解释；业务主响应不等待，命中 Redis 解释缓存则应用；**后台异步（预算 3000ms）+ 独立熔断**，失败只丢解释 | REC-03、D-M3-11 |
| 埋点 | `recommend_events` 表（eventId 唯一）+ `POST /api/v1/recommendations/events`（EXPOSURE/CLICK/DETAIL_VIEW，幂等、单批≤100） | REC-04 |
| 质量台 | ai-service §11.9：低置信列表 + 指标（能拿到多少给多少并标注口径）；业务 `/api/v1/admin/ai/quality/*`；前端管理端低置信列表/指标卡/详情 | ADMIN-02 P0 最小 |
| FAQ 运营 | 复用 M2 FAQ API：前端 FAQ CRUD 页 + 低置信「加入 FAQ」动作（预填 question，answer 人工填写） | ADMIN-03 |
| 前端 | 课程中心"为你推荐"区块、课程详情"相关课程"；点击/曝光上报；管理端 AI 运营页（低置信 + FAQ） | 体验闭环 |
| 测试/证据 | 单测/真实中间件集成/契约测试/EXPLAIN/降级演练/E2E + `docs/evidence/M3-*` | — |

### 3.2 Out of Scope / P1（不阻塞 M3 出口）

- **教师答疑/审核状态机**（提问/回答/FAQ/转 AI，D-L-16）：P1 → 建议 M3.5 或 M4 前单独小阶段（本轮只保留 FAQ 运营闭环）。
- 复杂召回：Item-CF/embedding 相似召回（无行为数据前禁止，AGENTS §6.3）；实时特征/向量推荐。
- 推荐解释流式/对话式；推荐后台调参面板；A/B 实验平台。
- 完整 BI（CTR/NDCG 图表化看板）；M3 只保证埋点数据可算，离线评估另登记。
- M2 遗留 P1：SSE、多轮会话、Ollama 兜底、RAG-03 重排；教师答疑工作台。
- M4：压测、安全加固、Testcontainers、Playwright 等（不在 M3）。

### 3.3 推荐算法（P0 口径）

**冷启动（无画像或画像为空）**：
```
score = 0.55 * tagScore + 0.25 * majorScore + 0.20 * hotScore
tagScore   = |user.interestTags ∩ course.tags| / max(1, |user.interestTags ∪ course.tags|)
majorScore = (user.major == course.major) ? 1 : 0
hotScore   = normalize(course.studentCount)  // 同批候选内 min-max
```
- 排除：`status != ON_SHELF`、已开通学习（`LearningAccessApi`）、当前 courseId（详情场景）。
- 若候选不足：热门课程补齐（reasonType=RULE_HOT）；无标签用户直接热门（`reason="热门课程"`）。
- 稳定排序：score desc → studentCount desc → courseId asc。

**行为后（scene=LEARNING 或有画像）**：
```
similarity = 0.5 * tagOverlap(course.tags, recentCourse.tags ∪ tagWeights keys)
           + 0.3 * categoryMatch(recentCourse.category)
           + 0.2 * tagWeightNorm(course.tags, profile.tagWeights)
```
- 排除已学/已购/当前课程；`reasonType=SIMILAR_COURSE`/`RULE_TAG`。
- 冷启动分数作为兜底补位（不足 limit 时）。

**LLM 重排（REC-03 / D-M3-11）**：业务拿到规则候选（≤10）后**不等待**重排；主响应查 Redis 解释缓存（key=userId/scene/courseId/itemIds 哈希，TTL 300s）：命中则应用 ranking+explanation（`explainAvailable=true`）；未命中立即返回规则结果（`explainAvailable=false`、`fallback=false`），并由有界线程池异步调用 ai-service rerank（预算 3000ms、SETNX 10s 防抖）；成功写缓存供后续请求命中。ai-service prompt 只允许返回 JSON `{ranking, explanation}`，只重排不新增候选；超时/解析失败/空结果/熔断 OPEN → 不写缓存、不阻塞主响应、不 5xx；`fallback` 仅表示无候选/空结果。

## 4. 架构与数据流

```text
前端(课程中心/详情)
  → 业务 recommend 模块（controller→service）
      ├─ UserProfileApi（user/api：major/interestTags）
      ├─ LearningProfileApi（learning/api：画像，只读）
      ├─ LearningAccessApi（learning/api：排除已开通）
      ├─ CourseRecommendApi（course/api：候选课程 + tags/category/major/studentCount）
      └─ InternalAiClient.recommendRerank（内部签名，异步任务 3000ms 预算，独立 CB；主响应不等待）
  → ai-service /internal/v1/recommend/rerank（DashScope ChatModel，失败返回规则兜底/空解释）
```

- **推荐不进入学习链路**：学习写操作仍只写 `learning_signals` + 异步画像；推荐仅在读路径被调用。
- **AI 边界**：ai-service 不读业务 MySQL；候选/画像由业务传入或经内部签名接口获取。
- **质量台数据流**：业务 admin → 内部签名 → ai-service §11.9（读 `low_confidence_queries` + 运行指标）→ 前端；「加入 FAQ」→ 业务 admin FAQ（M2 已有 FAQ 接口）。
- **缓存**：P0 不新增推荐缓存；如需，须先登记失效策略（D-L-09 精神）。事件写入与推荐读无事务耦合。

## 5. 数据模型

### 5.1 `recommend_events`（业务 MySQL，V12）

| 列 | 类型 | 说明 |
| --- | --- | --- |
| id | BIGINT PK | 自增 |
| event_id | VARCHAR(64) | 客户端生成，**UNIQUE**（幂等） |
| user_id | BIGINT | 登录用户 |
| course_id | BIGINT | 课程 |
| scene | VARCHAR(16) | HOME/COURSE_DETAIL/LEARNING |
| event | VARCHAR(16) | EXPOSURE/CLICK/DETAIL_VIEW |
| position | INT | 1-based 曝光位置（可空） |
| client_ts | DATETIME(3) | 客户端时间（±5min 容忍，超出仍记录） |
| created_at | DATETIME(3) | 服务端时间 |

索引：`uk(event_id)`、`idx(user_id, created_at)`、`idx(scene, course_id, created_at)`。

### 5.2 复用

- `user_learning_profiles`（M1.7）只读；
- `low_confidence_queries`（M2）只读，质量台列表/统计；
- FAQ 仍存 ai-service PG `faq_entries`（M2），不迁移。

## 6. 接口契约增量（v1.5，待 G1 后写入 `Implements.md`/OpenAPI）

### 6.1 公网（业务）

| 方法 | 路径 | 说明 | 状态 |
| --- | --- | --- | --- |
| GET | `/api/v1/recommendations` | §7.1 已定义；M3 实现 | 实现 |
| POST | `/api/v1/recommendations/events` | §7.2 已定义；M3 实现 | 实现 |
| GET | `/api/v1/admin/ai/quality/low-confidence` | §9.1；M3 实现（OPERATOR/ADMIN） | 实现 |
| GET | `/api/v1/admin/ai/quality/metrics` | §9.2；M3 实现（OPERATOR/ADMIN） | 实现 |
| POST/GET/PUT/DELETE | `/api/v1/admin/ai/faq` | M2 已实现 API；M3 前端 UI + 从低置信记录建 FAQ | UI 补齐 |

- OpenAPI v1.5.0：补 recommendations/events/quality 4 路径（FAQ 已存在），路径集合以 `OpenApiConsistencyTest` 为准。
- `recommendations` 响应字段严格按 §7.1（reasonType 枚举、score 0–1、explainText/explainAvailable/fallback）；事件响应按 §7.2。

### 6.2 内部（ai-service）

| 方法 | 路径 | 说明 |
| --- | --- | --- |
| POST | `/internal/v1/recommend/rerank` | §11.2 已定义；M3 实现：candidates ≤10、返回 top5+explanation/fallback；超时/异常返回 200 空解释（业务不块） |
| GET | `/internal/v1/quality/low-confidence` | §11.9.1；查询参数 page/pageSize/from/to/courseId/fallbackType |
| GET | `/internal/v1/quality/metrics` | §11.9.2；字段对齐 §9.2；**数据源与近似口径在 Spec §8 注明** |

## 7. 关键机制

### 7.1 推荐读路径

1. Controller 校验 scene/courseId/limit；Service 取当前用户（登录）；未登录 → 401/2002。
2. 组装候选：`CourseRecommendApi.onShelfCandidates(excludeIds, limit*3)`（只读，on-shelf + 批量）；排除已开通（LearningAccessApi）与当前课程。
3. 打分/排序/截断；为每项生成规则 reason/reasonType/score。
4. LLM 解释（异步，不阻塞）：主响应先查 Redis 解释缓存（key=user/scene/courseId/itemIds，TTL 300s）；命中且合法 → 应用缓存 ranking + explanation（`explainAvailable=true`、`fallback=false`）；未命中 → 立即返回规则结果（`explainAvailable=false`、`fallback=false`），并向有界线程池提交异步 rerank（预算 3000ms、SETNX 10s 防抖、CB OPEN 时跳过）；成功校验后写缓存供后续请求命中；失败/超时/非法只日志/指标，不阻塞主响应。**任何情况下 items 不得为空**（若确实无候选，返回空数组 + fallback=true，前端展示热门/空态）。
5. 日志 traceId/latency/scene/itemCount/explainAvailable；不打印用户兴趣标签原文（可打印数量）。

### 7.2 埋点

- 事件校验：单批 ≤100、eventId 非空 ≤64、scene/event 枚举、courseId 存在（或允许已删除？记录原值，不阻塞）；
- `INSERT IGNORE/OnConflict` 幂等；返回 `{ack:true,accepted,duplicated}`；
- 写操作不阻塞主业务；失败仅日志（P0 可接受丢少量埋点，登记）。

### 7.3 AI 重排（ai-service）

- 请求：`{traceId,userId,scene,candidates:[{courseId,title,score,ruleReason}],interestTags?}`；
- 只允许重排候选、生成解释，**不新增候选**；prompt 禁止编造课程信息；
- 解析 JSON；非法输出 → `{ranking:原顺序,explanation:null,fallback:true}`；
- 独立 CB `dashscope-rerank`（failureRate 50%/窗口 20/open 30s、**慢调用阈值 4000ms/50%**，不复用答疑 15s）；业务异步预算 3000ms（慢调用阈值 3000ms/50%）；失败不写缓存、不抛 5xx；
- 返回 200，业务不因 AI 失败失败。

### 7.4 质量台（ai-service §11.9）

- 低置信列表：按 V1 表查询（page/pageSize/from/to/courseId/fallbackType），返回 records/total/page/pageSize；
- 指标（不虚构）：`fallbackCount` 来自 `low_confidence_queries` 区间计数；`chatTotal` 来自进程内 Micrometer 计数（自启动，**报告注明"自启动累计"**）；`noCitationCount` 当前为 0（M2 已强制无引用即兜底，不会记录未引用回答，注明）；`dashscopeFailureCount`/`circuitOpenCount`/`p95LatencyMs` 来自 Micrometer/Resilience4j 指标（区间能力有限时如实标注）；前端展示"口径说明"。
- FAQ 维护复用 M2 内部 §11.8 与业务 §9.3/§9.4；「加入 FAQ」由业务 admin 组合调用（预填 question + 人工 answer），不新增内部接口。

## 8. 质量台指标口径（P0 诚实口径）

| 字段 | 数据源 | 限制 |
| --- | --- | --- |
| fallbackCount | `low_confidence_queries` 区间计数 | 仅低置信/兜底落库的 query（非全部 fallback 场景） |
| chatTotal | Micrometer `ai_chat_*` 计数器 | 自进程启动累计，非历史区间 |
| noCitationCount | 恒 0 | M2 已强制无引用→兜底，不存在"未引用回答"被记录 |
| dashscopeFailureCount | Resilience4j/Micrometer（可近似） | 失败计数受采样/重启影响 |
| circuitOpenCount | 当前 CB 状态采样 | 非区间累计 |
| p95LatencyMs | Micrometer timer（自启动） | 非严格区间分位 |

> 前端必须展示口径 tooltip；G7 接受"近似指标"而非伪造准确 BI。

## 9. 前端

- **课程中心**：登录用户顶部「为你推荐」卡片（scene=HOME，limit 5），失败静默隐藏（不影响课程列表）；点击/曝光上报；未登录不请求。
- **课程详情**：底部「相关课程」（scene=COURSE_DETAIL，courseId 当前），点击/曝光上报。
- **管理端新页面**：
  - `/admin/ai/quality`：低置信列表（分页/课程/时间/fallbackType 筛选）+ 指标卡 + 口径提示 + 「加入 FAQ」（弹窗预填 question）；
  - `/admin/ai/faq`：FAQ 列表/新增/编辑/删除/启用开关（对接 M2 admin FAQ API）；
  - 导航菜单增加「AI 运营」（OPERATOR/ADMIN）。
- 所有页面遵循现有 Element Plus + Vitest 体系；生产构建不包含 mock-pay。

## 10. 验收标准（AC-M3，机械可验证）

| 编号 | 验收项 | 判据 |
| --- | --- | --- |
| AC-M3-01 | 冷启动推荐 | 无画像用户 HOME 返回 ≤limit 条 on-shelf 课程；有 interestTags 时标签命中项优先；reason/reasonType 非空；不含已开通/已购 |
| AC-M3-02 | 行为相似 | 有画像时 LEARNING 场景返回相似课程；reasonType=SIMILAR_COURSE/RULE_TAG；引用的 recent/tagWeights 来自画像 |
| AC-M3-03 | 排除/边界 | 下架、已开通、当前课程被排除；limit>10 收敛；无候选返回空数组不 5xx |
| AC-M3-04 | LLM 不阻塞 | 首次请求不等待模型（实测主响应 <300ms）、`explainAvailable=false/fallback=false`；后台成功后二次同请求命中缓存 `explainAvailable=true/explainText` 非空；Fake ChatModel 超时/异常/非法 JSON → 主响应仍 <300ms、items 非空、无 5xx；CB OPEN 跳过 AI |
| AC-M3-05 | events 幂等 | 同 eventId 重复提交 accepted/duplicated 正确；单批>100 → 1001；event/scene 枚举校验 |
| AC-M3-06 | 质量台 | 低置信列表分页/筛选正确；metrics 字段非空且口径注记；OPERATOR/ADMIN 可查，STUDENT 403 |
| AC-M3-07 | FAQ 运营 | 从低置信记录"加入 FAQ"创建成功；FAQ 启用后低置信兜底返回 FAQ；禁用后不返回 |
| AC-M3-08 | 前端 | 推荐区块/相关课程渲染、点击/曝光上报；质量台/FAQ 页面筛选/CRUD；错误态不白屏 |
| AC-M3-09 | 测试 | 单测+真实 MySQL/Redis/PG 集成；无 skip/H2；新增 public 方法有单测 |
| AC-M3-10 | 构建 | 业务五条 + ai-service verify + 前端三命令全绿；OpenAPI 一致 |
| AC-M3-11 | 边界/红线 | 推荐不在学习事务内；ai-service 不连业务 MySQL；无新中间件；无硬编码密钥 |
| AC-M3-12 | E2E/证据 | M3 E2E：冷启动/行为场景、AI 重排降级、events、质量台列表、FAQ 加入；证据 `docs/evidence/M3-*` |

## 11. 测试策略

- 单测：打分/排序/排除/理由、事件校验幂等、rerank prompt/解析/失败兜底、质量台参数。
- 集成（真实 MySQL/Redis）：推荐候选批量查询/EXPLAIN；events 唯一索引并发；质量台低置信查询；FAQ 创建。
- 契约：MockMvc 公网推荐/事件/质量台 + 内部签名 rerank/quality；权限矩阵。
- 降级：Fake ChatModel 超时/异常；ai-service 停机时业务推荐仍返回规则结果（E2E）。
- 前端：推荐组件、管理页 Vitest；构建。
- E2E：登录用户课程中心/详情 → 推荐/相关；管理端质量台 → 加入 FAQ；ai-service 停止 → 推荐仍可用。
- 禁止：H2、mock 掉 PG/MySQL/Redis 核心、`-DskipTests`。

## 12. 红线自查

| 红线 | 落点 |
| --- | --- |
| RED-01 | 不引入 Nacos/Gateway/Feign/Sentinel/Seata/MQ/ES；推荐模块本地调用 |
| RED-02/03 | ai-service 不连业务 MySQL；推荐数据在业务 MySQL；质量数据在 ai PG |
| RED-04 | 不触碰订单唯一索引/幂等 |
| RED-05 | 全量测试实跑、无 skip |
| RED-06 | 密钥仅环境变量 |
| RED-07 | 推荐/AI 调用不在 synchronized；用虚拟线程/CompletableFuture |

## 13. 依赖、排期与人工事项

| 项 | 内容 |
| --- | --- |
| M2 收尾 | M2 G7 审批待人类（`M2-g7-checklist.md`）；M2 P1（SSE/多轮/教师答疑）不阻塞 M3 |
| 前置数据 | 画像/权益/课程字段已就绪；AI 质量数据已落库 |
| 排期建议 | G1 0.5d → T3.1 骨架+跨模块 API 0.5d → T3.2/T3.3 打分 1d → T3.4/T3.6 推荐+LLM 1d → T3.5 埋点 0.5d → T3.7/T3.8 质量台 1d → T3.9/T3.10 前端 1d → T3.11 验证/评测 0.5d → G4/G5/G6 1d |
| 人工事项 | ① G1 审批本 Spec/决策；② M2 G7 补签；③ 演示数据（推荐/质量台）抽检；④ M3 G7 发布审批 |

## 14. 待审批决策（同步 `docs/decisions.md` §3.4）

| 编号 | 决策 | 默认值 |
| --- | --- | --- |
| D-M3-01 | 模块落位 | 业务新建 `recommend` 模块；跨模块只经 `user/api`（新 `UserProfileApi`）、`course/api`（新 `CourseRecommendApi`）、`learning/api`（`LearningProfileApi`/`LearningAccessApi`） |
| D-M3-02 | 冷启动公式 | `0.55 tag + 0.25 major + 0.20 hot`；排除已开通/下架/当前；无标签直接热门；稳定排序 |
| D-M3-03 | 行为相似口径 | recentCourse + tagWeights + category；冷启动补位；不引入 CF/embedding 召回 |
| D-M3-04 | LLM 重排预算 | 原：业务侧 600ms 同步预算；**G5 修复后由 D-M3-11 取代为异步解释缓存** |
| D-M3-05 | 埋点 | `recommend_events` + eventId 唯一；单批≤100；±5min 容忍；丢事件可接受（日志） |
| D-M3-06 | 质量台口径 | P0 列表 + 近似指标（注释口径，不伪造 BI）；FAQ 复用 M2 API；「加入 FAQ」为业务组合动作 |
| D-M3-07 | 前端范围 | 课程中心推荐区块 + 详情相关课程 + 管理端 AI 运营（质量台/FAQ）；未登录不请求推荐 |
| D-M3-08 | 教师答疑 | P1（D-L-16 的 M2 演进）→ M3.5 或 M4 前单独阶段；不阻塞 M3 |
| D-M3-09 | 契约版本 | Implements/OpenAPI v1.5.0：补 recommendations/events/quality 路径与 M3 实现状态；FAQ/推荐既有字段不变 |
| D-M3-10 | M3 出口 | P0（推荐+LLM+埋点+质量台+FAQ UI）通过 G4/G5/G6/G7；P1 显式登记，不阻塞 |
| D-M3-11 | **异步解释（G5 修复，已批准）**：主响应规则召回立即返回；Redis 解释缓存 TTL 300s + SETNX 10s；后台异步 rerank 3000ms 预算；CB 慢调用业务 3000ms/ai 4000ms；`fallback` 仅无候选；首次 `explainAvailable=false` | 中（行为变更） | ✅ 已实现（G5 r2 关闭 NEW-MAJ-01，待 G7 追认） |

## 15. 变更记录

| 版本 | 日期 | 变更 | 审批 |
| --- | --- | --- | --- |
| v0.1 | 2026-12-04 | 初稿：M3 范围/推荐算法/LLM 重排/埋点/质量台/AC/决策 | ✅ G1 已批准（2026-12-04 用户） |
| v0.2 | 2026-12-04 | G5 r2 修复：LLM 解释异步缓存（D-M3-11）、CB 慢调用阈值校准（业务 3000ms/ai 4000ms）、AC-M3-04 更新；Spec 与 Implements v1.5.2 对齐 | 待 G7 追认 |
