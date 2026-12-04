# M3 T3.0–T3.6 自测证据：推荐模块 + 埋点 + LLM 重排（后端 + ai-service）

> 状态：**自测通过，待 G4 独立验证 / G5 审查**（2026-12-04；未 git commit）
> 依据：`docs/spec/M3-recommend.md` v0.1（G1 已批准）、`docs/plan/M3-tdd.md` T3.0–T3.6、`Implements.md` v1.5 §7/§11.2、D-M3-02~05。
> 说明：**T3.7/T3.8（质量台/FAQ 运营）与 T3.9/T3.10（前端）不在本证据范围**；前端推荐区块由并行任务负责，本报告只覆盖后端 + ai-service + 契约。

---

## 1. 交付范围与写作用域

| 作用域 | 实际写入 |
| --- | --- |
| 业务推荐模块 | 新建 `campuslearn-core/src/main/java/com/campuslearn/recommend/**`（controller/service/serviceimpl/scorer/mapper/entity/vo/dto/enums/config/package-info） |
| 跨模块只读 API | 新建 `user/api/UserProfileApi` + `user/service/UserProfileServiceImpl`；`course/api/CourseRecommendApi` + `course/service/CourseRecommendServiceImpl` |
| AI 适配层 | `ai/client/InternalAiClient(+Impl)` 新增 `recommendRerank`；新增 `ai/dto/RecommendRerankCommand|Result`、`ai/config/RecommendRerankProperties|RecommendRerankConfig`（独立 CB `aiServiceRecommend` + 虚拟线程执行器） |
| 迁移/配置 | `db/migration/V12__recommend_events.sql`；`campuslearn-core/src/main/resources/application.yml` 追加 `app.recommend.*`、`app.ai.recommend.*` |
| ai-service | 新建 `ai-service/src/main/java/com/campuslearn/ai/recommend/**`（api/dto、Controller、Service、PromptBuilder、Parser、Resilience、Properties/Config）；`application.yml` 追加 `app.ai.recommend.*` 与 `resilience4j...instances.dashscope-rerank` |
| 契约 | `Implements.md` → v1.5（§7 实现状态/口径、§7.1/§7.2 补充、§11.2 实现状态与请求响应字段、§16 测试要求、§18 CHANGELOG）；`docs/openapi/v1.yaml` → v1.5.0（新增 `GET /api/v1/recommendations`、`POST /api/v1/recommendations/events`） |
| 测试 | `campuslearn-core/src/test/java/com/campuslearn/recommend/**`、`ai/client/RecommendRerankClientTest`、`ai-service/src/test/java/com/campuslearn/ai/recommend/**` |

**未触碰**：`frontend/**`（并行任务）、质量台/FAQ（T3.7/T3.8）、order 唯一索引/幂等、学习写链路、M1/M2 既有文档、根 `pom.xml`、用户未提交文件（`CampusLearn_AI_PRD.md`、`docs/resume/...`）。**未 git commit**。

---

## 2. 功能实现要点

### 2.1 推荐读路径 `GET /api/v1/recommendations`（REC-01~03 / D-M3-02/03/04）

1. **鉴权/参数**：登录用户（匿名 401/2001）；`scene` ∈ HOME/COURSE_DETAIL/LEARNING（非法 1001）；COURSE_DETAIL 缺 `courseId` → 1001；`limit` 默认 5、**>10 收敛为 10**、<1 → 1001。
2. **候选组装（只读、单次批量）**：排除集合 = `LearningAccessApi.accessibleCourseIds`（已开通/已购）∪ 当前课程；`CourseRecommendApi.onShelfCandidates(excludeIds, limit*3)` 单条 SQL 取 `ON_SHELF` 候选（硬上限 100），返回 courseId/title/coverUrl/priceCent/category/major/tags/studentCount。
3. **冷启动**：`score = 0.55*tag + 0.25*major + 0.20*hot`；`tag=|兴趣∩课程tags|/|兴趣∪课程tags|`、`major` 专业相等、`hot` 同批 `studentCount` min-max（全相同=0）。理由：标签命中 `RULE_TAG`（文案列出命中标签）、同专业/热门 `RULE_HOT`。
4. **行为相似**：画像 `recentCourseIds`（批量 `courseSnapshots` 取 tags/category）+ `tagWeights`；`similarity = 0.5*tagOverlap + 0.3*categoryMatch + 0.2*tagWeightNorm`；相似项 `SIMILAR_COURSE`，不足 limit 用冷启动分数补位（补位项保持 RULE_TAG/RULE_HOT）。
5. **稳定排序**：score/similarity desc → studentCount desc → courseId asc（Comparator 实现，单测锁定）。
6. **LLM 重排**：规则候选 ≤10 交内部 §11.2；业务总预算 **600ms**（`CompletableFuture.get(剩余预算)` + 虚拟线程执行器，超时 `cancel(true)`）+ 独立 CB `aiServiceRecommend`（50%/20/open 30s，不重试）。成功且合法（ranking 非空、只含候选、无重复）→ 应用顺序 + `explainText`、`explainAvailable=true`、`fallback=false`；失败/超时/熔断/非法 → 保留规则顺序与 reason、`fallback=true`、`explainAvailable=false`、`explainText=null`。
7. **不空推荐**：有候选时 items 永不为空；确实无候选 → `items=[] + fallback=true`（HTTP 200，不 5xx）。
8. 日志：traceId/scene/itemCount/explainAvailable/fallback/latencyMs/兴趣标签数量（不落标签原文）。**无事务**，AI 调用在事务外；使用虚拟线程，无 `synchronized` 阻塞调用（RED-07）。

### 2.2 埋点 `POST /api/v1/recommendations/events`（REC-04 / D-M3-05）

- **V12** `recommend_events`：`uk_recommend_events_event_id(event_id)`、`idx_recommend_events_user_created(user_id, created_at)`、`idx_recommend_events_scene_course_created(scene, course_id, created_at)`；列含 `scene/event/position/client_ts/created_at`。
- **幂等**：单条多值 `INSERT IGNORE`（一次 SQL、≤100 行），重复 eventId（批内/并发/已存在）由唯一索引收敛；`accepted=实际插入行数`、`duplicated=提交数-accepted`。
- **校验**：单批 1–100、eventId 非空 ≤64、courseId>0、scene/event 冻结枚举（非法 1001）、position 可选正数。
- **时间容忍**：`clientTs` 可空；与服务端偏差 >±5 分钟仍记录并 warn（不拒绝）。
- **失败降级**：写失败只 warn 并返回 `ack=true, accepted=0, duplicated=0`（P0 允许丢失，不引入 MQ）。

### 2.3 ai-service 内部重排 `POST /internal/v1/recommend/rerank`（§11.2 / REC-03）

- 请求 `traceId/userId/scene/candidates[{courseId,title,score,ruleReason}]`（candidates 1–10）；参数非法 400/1001；内部签名强制（2010/2011/2012）。
- prompt（system）：只能重排候选、**禁止新增/编造课程信息**、只输出 JSON `{"ranking":[...],"explanation":"..."}`、解释不承诺学习效果；user 只含候选摘要。
- ChatModel 复用（模型名/温度/解释长度配置注入，禁止硬编码；`DashScopeChatOptions` 绕开 M6.1 属性拷贝缺陷）；调用经**独立熔断** `dashscope-rerank`（50%/20/open 30s，不重试）。
- JSON 解析容错（前后噪声/代码块/字符串 id），校验 ranking 非空、只含候选、无重复；超 Top-5 截断。
- 失败/模型异常/熔断/空输出/非法输出 → **HTTP 200 + 原候选顺序 + explanation=null + fallback=true**，不抛 5xx。

### 2.4 契约

- `Implements.md` **v1.5**：标题/版本信息/策略行升级；§7 新增 M3 实现状态与打分/降级口径；§7.1/§7.2 补充参数与埋点实现；§11.2 补实现状态、请求/响应字段（`ruleReason`/`ranking`/`explanation`/`fallback`）与 200 兜底；§16 补 M3 契约用例；§18 新增 v1.5 CHANGELOG。**只增不删、公网字段/枚举/错误码不变**。
- `docs/openapi/v1.yaml` **v1.5.0**：新增 2 条路径（tags 增 `recommend`），字段严格按 §7；`OpenApiConsistencyTest` 双向一致（见 §3）。
- 质量台/FAQ 运营 2 条路径（§9）**留待 T3.7/T3.8**，本版未写入 OpenAPI（避免声明不存在接口）。

---

## 3. 验证命令与结果（实际运行回显）

### 3.1 基线（改动前，2026-12-04）

```text
. .\scripts\mvn-env.ps1
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 459, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

### 3.2 业务单测/集成（改动后全量）

```text
.\mvnw.cmd -pl campuslearn-core test
[INFO] Tests run: 523, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

新增 64 个测试（459 → 523），按类：

| 测试类 | 数量 | 覆盖 |
| --- | --- | --- |
| `recommend.scorer.RecommendScorerTest` | 14 | 冷启动公式/交并比/专业/热门归一/全相同=0/稳定排序/行为相似三因子/无信号 |
| `recommend.service.RecommendServiceImplTest` | 11 | 冷启动/行为+补位/排除已开通与当前/limit 收敛/参数 1001/无候选/权益·画像查询异常降级/重排成功 |
| `recommend.service.RecommendRerankerTest` | 11 | 成功重排/部分 ranking/请求体/越界/重复/空/ai 兜底/异常/**超时预算**/熔断打开/开关关闭/空候选 |
| `recommend.service.RecommendEventServiceImplTest` | 5 | accepted/duplicated 口径/写失败 ack/时区转换/参数校验 |
| `recommend.config.RecommendRerankConfigTest` | 3 | 600ms/候选 10/CB 50%·20·30s/越界收敛/独立实例 `aiServiceRecommend` |
| `ai.client.RecommendRerankClientTest` | 2 | 内部签名头/路径/body 字段/响应解析/ai 兜底响应 |
| `recommend.RecommendApiContractTest`（真实 MySQL+安全链） | 12 | 冷启动/标签优先/排除已开通/COURSE_DETAIL/行为相似/limit 收敛/鉴权与参数/LLM 成功/异常/超时降级/埋点幂等·参数·时间容忍 |
| `recommend.RecommendNoCandidateContractTest` | 1 | 无候选 → 200 + 空数组 + fallback=true |
| `recommend.RecommendEventConcurrencyTest`（真实 MySQL） | 2 | 并发同 eventId 只落 1 条、accepted/duplicated 合计正确；批内重复只落 1 条 |
| `recommend.RecommendCandidateExplainTest`（真实 MySQL） | 3 | V12 结构与索引、候选查询 EXPLAIN（见 §3.5） |

### 3.3 ai-service 全量构建

```text
cd ai-service
.\mvnw.cmd clean verify
[INFO] Tests run: 276, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

基线 256 → 276（新增 20）：`RecommendRerankParserTest`(5)、`RecommendPromptBuilderTest`(2)、`RecommendRerankServiceTest`(6)、`RecommendRerankApiContractTest`(7，真实签名过滤器+Redis nonce+Fake ChatModel)。

单独复核（改动前）：`.\mvnw.cmd test "-Dtest=Recommend*Test"` → `Tests run: 20, Failures: 0` BUILD SUCCESS。

### 3.4 契约/架构守门

```text
.\mvnw.cmd -pl campuslearn-core test "-Dtest=OpenApiConsistencyTest,ArchitectureTest,ApplicationContextTest,AiChatApiContractTest"
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

- `OpenApiConsistencyTest`：yaml v1.5.0 的 `/api/v1/recommendations`(GET)、`/api/v1/recommendations/events`(POST) 与 Controller 映射**双向一致**（未文档化=空、悬空声明=空）。
- `ArchitectureTest`(11)：`recommend` 通过 `user/api`+`course/api`+`learning/api` 只读访问，未依赖任何其它模块 Mapper/Entity；Controller 不依赖 Mapper/Entity。
- `ApplicationContextTest`：独立 CB `aiServiceRecommend` 与 `aiServiceChat` 两个 CircuitBreaker Bean 正常装配。

### 3.5 EXPLAIN（真实 MySQL `campuslearn_test`）

`RecommendCandidateExplainTest` 打印（Surefire XML `<system-out>`）：

```text
[EXPLAIN][recommend-candidates][force]
1 | SIMPLE | courses | null | ref | idx_courses_status_hot | idx_courses_status_hot | 66 | const | 3127 | 70.0 | Using where; Backward index scan

[EXPLAIN][recommend-candidates][plain]
1 | SIMPLE | courses | null | ref | PRIMARY,idx_courses_status_category_major,idx_courses_status_hot | idx_courses_status_hot | 66 | const | 3178 | 50.05 | Using where; Backward index scan
```

对应 SQL（`CourseRecommendApi.onShelfCandidates` 单次批量查询）：

```sql
SELECT id, title, cover_url, price_cent, category, major, tags, student_count
  FROM courses
 WHERE status = 'ON_SHELF' AND id NOT IN (?, ?, ...)
 ORDER BY student_count DESC, id DESC
 LIMIT 30;
```

结论：命中 `idx_courses_status_hot(status, student_count)`，**反向索引扫描、无 filesort**；`id DESC` 与 InnoDB 二级索引隐含 PK 同向，避免额外排序。V12 表/索引结构断言：`recommend_events` 存在 `uk_recommend_events_event_id`、`idx_recommend_events_user_created`、`idx_recommend_events_scene_course_created`。

### 3.6 降级演练（AC-M3-04）

| 场景 | 证据 |
| --- | --- |
| 业务侧 Fake AI client 慢（sleep 3s） | `RecommendApiContractTest.rerankTimeoutDegradesWithinBudget`：600ms 预算内返回（断言 <1.5s 余量），`items` 非空、`fallback=true`、`explainAvailable=false` |
| 业务侧 Fake AI client 异常（7002） | `rerankExceptionDegrades`：200 + 规则顺序 + fallback=true + explainAvailable=false，无 5xx |
| 业务侧独立熔断打开 | `RecommendRerankerTest.rerank_circuitOpenFallsBack`：不调用 ai-service、快速降级、items 非空 |
| 业务侧重排预算 | `RecommendRerankerTest.rerank_timeoutFallsBackWithinBudget`：300ms 测试预算内降级（<预算+1s），items 非空 |
| ai-service 模型异常/非法 JSON/超时 | `RecommendRerankApiContractTest`：200 + 原候选顺序 + explanation=null + fallback=true |
| ai-service 独立熔断打开 | `RecommendRerankApiContractTest.circuitOpenFallsBackWithoutModelCall`：200 兜底且 `TestChatModel.callCount()=0` |

### 3.7 红线自查

| 红线/纪律 | 落点 |
| --- | --- |
| RED-01 | 未引入 Nacos/Gateway/Feign/Sentinel/Seata/MQ/ES；推荐本地调用 |
| RED-02/03 | ai-service 只接收业务传入候选，不连业务 MySQL；质量数据未涉及 |
| RED-04 | 未改 order 唯一索引/幂等 |
| RED-05 | 全量测试实跑（业务 523、ai 276），无 skip/H2 |
| RED-06 | 未新增密钥；内部签名沿用环境变量 |
| RED-07 | 重排用 `CompletableFuture` + 虚拟线程，无 `synchronized` 包裹阻塞调用 |
| AGENTS §5.2 | 候选单次批量 SQL；快照 `selectBatchIds`；无循环 selectById；查询有 LIMIT 上限 |
| 事务纪律 | 推荐读/埋点写均无 `@Transactional`；AI 调用在事务外 |

---

## 4. 未决项 / 风险登记（不阻塞 T3.7/T3.8）

1. **候选池口径（P0 限制，已登记）**：`onShelfCandidates` 取「学习人数 Top N」候选，兴趣标签课程若不在热门 Top N 内可能不进入召回；符合 Spec §4 的 `onShelfCandidates` 约定（无行为数据阶段不引入 embedding/CF，AGENTS §6.3），后续如有需要可在 T3.14 离线评估后扩展召回。
2. **`reasonType` 无「专业匹配」专用枚举**：专业命中归入 `RULE_HOT`（文案“同专业热门课程（专业）”），未新增枚举值（§17.3 冻结枚举不变）。
3. **附加只读方法**：`CourseRecommendApi.courseSnapshots` 为行为相似读取最近课程 tags/category 的批量只读方法（避免 N+1），属接口新增（只加不删），已登记本证据。
4. **无候选集成测试用 Mock**：测试库存在历史遗留数据（数千课程），无法稳定构造“全库无候选”；无候选语义由 `RecommendServiceImplTest`（真实打分器）+ `RecommendNoCandidateContractTest`（Mock 候选 API）双覆盖。
5. **ai-service 真实模型未在本轮验证**：ai-service 测试使用 Fake ChatModel（禁止外网）；真实 DashScope 冒烟与业务↔ai-service 全链路 E2E 留待 T3.11（骨架已具备：内部签名、CB、降级）。
6. **`clientTs` 越界只 warn 不拒绝**（D-M3-05 明确“超出仍记录”）；时间字段落库统一 Asia/Shanghai。
7. **重排开关关闭/预算耗尽**：按降级返回 `fallback=true`（推荐可用、无解释），未单独暴露 `explainAvailable=false` 之外的配置状态字段（§7.1 字段冻结）。
8. **质量台/FAQ 运营路径**（§9.1/§9.2/§9.3/§9.4）与前端推荐区块不在本任务：`docs/openapi/v1.yaml` 未声明未实现路径；由 T3.7/T3.8/T3.9/T3.10 补充后需再次跑 `OpenApiConsistencyTest`。

## 5. 结论

- T3.0–T3.6 后端 + ai-service 交付完成，业务 523 测试（原 459）+ ai-service 276 测试（原 256）全绿，契约 v1.5/OpenAPI v1.5.0 一致，EXPLAIN 命中索引且无 filesort，降级链路可执行。
- **可进入 T3.7/T3.8（质量台 + FAQ 运营）**；T3.9–T3.12（前端/E2E/门禁）按计划继续，发布前需 G4 独立验证与 G5 独立审查（写代码 Agent 不自审）。
