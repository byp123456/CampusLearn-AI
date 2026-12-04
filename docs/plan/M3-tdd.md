# M3 推荐与运营可信 — TDD 计划（v0.1）

> 依据：`docs/spec/M3-recommend.md` v0.1（待 G1 审批）、`Implements.md` §7/§9/§11.2/§11.9、`AGENTS.md` §6.3、M1.7 画像、M2 质量数据。
> 状态：**G1 已批准（2026-12-04 用户）**，进入执行；每个任务先失败测试再实现；事务/并发/SQL/AI 降级必须有集成测试；新增/修改 SQL 附 `EXPLAIN`。

## 1. 写作用域（允许修改路径）

| 作用域 | 说明 |
| --- | --- |
| `campuslearn-core/src/main/java/com/campuslearn/recommend/**` | **新建推荐模块**（controller/service/mapper/entity/vo） |
| `campuslearn-core/src/main/java/com/campuslearn/user/api/UserProfileApi.java`（+Impl） | 新只读跨模块 API（major/interestTags） |
| `campuslearn-core/src/main/java/com/campuslearn/course/api/CourseRecommendApi.java`（+Impl） | 新只读候选查询（on-shelf/tags/category/major/studentCount，批量） |
| `campuslearn-core/src/main/java/com/campuslearn/admin/**` 或 ai admin 控制器 | 质量台/FAQ 公网接口（与 M2 AI admin 同包，按现有结构） |
| `campuslearn-core/src/main/java/com/campuslearn/ai/client/**`、`dto/**` | 内部客户端新增 `recommendRerank` + 质量查询 DTO |
| `campuslearn-core/src/main/resources/application.yml` + `db/migration/V12__recommend_events.sql` | 推荐事件表/配置 |
| `ai-service/src/main/java/com/campuslearn/ai/recommend/**` | 内部 rerank 实现（ChatModel/熔断/prompt/解析） |
| `ai-service/src/main/java/com/campuslearn/ai/quality/**` | §11.9 内部质量查询/指标 |
| `frontend/src/api/recommend*.ts`、`frontend/src/views/course/CourseList.vue`、`CourseDetail.vue`、`frontend/src/views/admin/ai/**`、`router/routes.ts`、`menu.ts` | 推荐区块/相关课程/管理端 AI 运营页 |
| `docs/**` | M3 Spec/Plan/证据/门禁/契约/README 回填 |
| `scripts/e2e-m3.ps1` | M3 E2E |

**禁止**：修改 `order` 唯一索引/幂等（RED-04）；学习写链路调用推荐/AI；ai-service 连业务 MySQL（RED-03）；新增 MQ/Nacos/Gateway/Feign/Sentinel/Seata（RED-01）；无行为数据上 CF/embedding 召回。

## 2. 任务卡

| 任务 | 内容 | 前置 | 验收（测试先行） |
| --- | --- | --- | --- |
| **T3.0** | 契约 v1.5：Implements §7/§9/§11.2/§11.9 实现状态与 M3 口径；OpenAPI v1.5.0 补 recommendations/events/quality 4 路径；D-M3 决策登记 | G1 | 文档评审；OpenApiConsistencyTest 实现后绿 |
| **T3.1** | 推荐模块骨架 + 跨模块 API：`UserProfileApi`（major/interestTags）、`CourseRecommendApi`（on-shelf 候选批量查询，排除 ids，limit 上限）、学习画像/权益复用 | T3.0 | 单测；模块边界/ArchUnit 绿；候选查询 EXPLAIN |
| **T3.2** | 冷启动打分器：tag/major/hot 归一化、排除/去重/稳定排序；`RULE_TAG`/`RULE_HOT` 理由 | T3.1 | 单测：空画像/有标签/专业/无候选；排除生效 |
| **T3.3** | 行为相似：recent/tagWeights/category 相似度；冷启动补位；`SIMILAR_COURSE`/`RULE_TAG` | T3.2 | 单测：有画像/画像空回退/已学排除 |
| **T3.4** | 推荐 API：`GET /api/v1/recommendations`（HOME/COURSE_DETAIL/LEARNING），鉴权/参数/limit；响应 §7.1；**规则即时返回 + Redis 解释缓存/异步重排** | T3.2/T3.3 | MockMvc 契约（正常/未登录/参数/无候选）；首次 explainAvailable=false、二次缓存命中；AC-M3-01~03 |
| **T3.5** | 埋点：`recommend_events` V12 迁移 + `POST /api/v1/recommendations/events`；eventId 唯一幂等、单批≤100、枚举/时间容忍 | T3.1 | 集成：并发重复 eventId 只落 1 条；超批 1001；EXPLAIN |
| **T3.6** | ai-service rerank：`/internal/v1/recommend/rerank`、prompt/JSON 解析/非法兜底、独立 CB（慢调用 4000ms）；业务异步（预算 3000ms）+ Redis 解释缓存 + `InternalAiClient` 新方法 | T3.4 | 单测：合法/非法/超时/Fake ChatModel；集成：AI 异常时主响应仍即时返回规则结果（AC-M3-04） |
| **T3.7** | 质量台内部：ai-service §11.9.1/11.9.2（低置信分页/筛选、指标近似口径）；业务公网 §9.1/9.2 转发 | T3.0 | ai-service 契约/集成（真实 PG 低置信数据）；业务 MockMvc 权限/字段 |
| **T3.8** | 业务 admin：质量台接口 + 「加入 FAQ」组合动作（预填 question 创建 FAQ） | T3.7、M2 FAQ API | 契约测试；创建后可被低置信兜底命中；权限 |
| **T3.9** | 前端推荐：课程中心「为你推荐」（HOME）、课程详情「相关课程」（COURSE_DETAIL）、曝光/点击上报、失败静默 | T3.4/T3.5 | Vitest + 构建；未登录不请求 |
| **T3.10** | 前端管理端 `/admin/ai/quality`、`/admin/ai/faq`：列表/筛选/指标卡/口径提示/加入 FAQ/FAQ CRUD/启用；路由+菜单 | T3.7/T3.8 | Vitest；权限路由；构建 |
| **T3.11** | E2E/证据：`scripts/e2e-m3.ps1`（冷启动/行为场景、AI 停机降级、events 幂等、质量台+加入 FAQ）；EXPLAIN 归档；`docs/evidence/M3-*` | T3.9/T3.10 | E2E 全 PASS；证据 |
| **T3.12** | G4 独立验证 + G5 审查 + G6/G7 | 全部 P0 | 五条命令/前端/ai verify/E2E 全绿；无 blocking |
| **T3.13**（P1） | 教师答疑/审核状态机（D-L-16） | M3.5 另行 G1 | 单独阶段，不阻塞 M3 P0 |
| **T3.14**（P1） | NDCG/CTR 离线评估脚本 + 报表 | 数据积累后 | 不阻塞 M3 出口 |

## 3. 依赖图

```text
G1 → T3.0 → T3.1 → T3.2 → T3.4 → T3.6 → T3.9 → T3.11 → T3.12(G4→G5→G6→G7)
                     ↘ T3.3 ↗        ↘ T3.5 ↗
        T3.7 → T3.8 → T3.10 ↗
```

## 4. 验证命令（每任务自测 → G4 全量）

```powershell
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
cd ai-service; .\mvnw.cmd clean verify
cd frontend; npm run type-check; npm run test; npm run build
.\scripts\e2e-m3.ps1
```

- 降级演练：停 ai-service → 推荐仍返回规则结果（`fallback=true/explainAvailable=false`，不 5xx）；Fake ChatModel 超时/非法 JSON 同断言。
- 新增 SQL：候选查询、事件唯一索引、低置信分页/统计 `EXPLAIN (ANALYZE, BUFFERS)` 入证据。
- E2E 数据：登录学生（无画像/有画像两套）；管理端 OPERATOR/ADMIN 账号。

## 5. 门禁映射

| 门禁 | 证据 |
| --- | --- |
| G1 | 本计划 + M3 Spec + D-M3-01~10（人类审批） |
| G2 | 本文件 |
| G3 | 每任务测试先行 + 自测回显 `docs/evidence/self-M3*.md` |
| G4 | 独立 Agent 干净 shell 全量 + E2E，`docs/evidence/M3-g4-verification.md` |
| G5 | 独立审查 `docs/reviews/M3-review.md`（事务→边界→N+1/索引→AI 降级→敏感信息→测试） |
| G6 | Lead 门禁清单 `docs/evidence/M3-gate.md` |
| G7 | 人类发布审批 `docs/evidence/M3-g7-checklist.md` |
| G8 | 契约 v1.5/OpenAPI/README/决策回填 |

## 6. 风险与回退

| 风险 | 触发 | 处置 |
| --- | --- | --- |
| 推荐理由过度承诺 | 冷启动规则表达 | 理由只陈述标签/热门/相似事实，不承诺学习效果；文案评审 |
| LLM 重排拖慢推荐 | DashScope 慢 | 主响应不等待（规则即时返回），后台异步 3000ms 预算 + 独立 CB；首次无解释为已知 UX；P95 主响应目标 <300ms |
| 质量台指标口径不实 | 数据源有限 | 前端 tooltip 标注口径；G7 书面接受"近似指标"；不伪造 BI |
| 教师答疑范围蔓延 | PRD 遗留 | D-M3-08 明确 P1 独立阶段；M3 P0 只做 FAQ 运营闭环 |
| 埋点丢失 | 写失败 | 失败日志；P0 接受少量丢失并登记；不做 MQ |
| 画像空/冷启动 | 新用户 | 规则/热门回退；测试覆盖空画像 |
| M2 G7 未签 | 发布顺序 | M3 可并行开发；M2/M3 发布审批分别签字 |

## 7. 执行状态（滚动更新）

| 任务 | 状态 | 证据 |
| --- | --- | --- |
| Spec/Plan | ✅ G1 已批准（2026-12-04 用户；教师答疑 P1 押后） | 本文件 + `M3-recommend.md` |
| T3.0–T3.6 推荐/事件/LLM 重排 | ✅ 完成（2026-12-04）：业务 523 / ai-service 276 / 前端 435 tests；OpenAPI v1.5.0 | `docs/evidence/self-M3-backend-recommend.md`、`self-M3-frontend-recommend.md` |
| T3.7–T3.8 质量台后端 | ✅ 完成（2026-12-04）：ai-service 316 / 业务 542 tests；OpenAPI v1.5.1 | `docs/evidence/self-M3-backend-quality.md` |
| T3.9 推荐前端 | ✅ 完成（2026-12-04）：59 文件/435 tests | `docs/evidence/self-M3-frontend-recommend.md` |
| T3.10 管理端 AI 运营前端 | ✅ 完成（2026-12-04）：63 文件/491 tests | `docs/evidence/self-M3-frontend-admin.md` |
| T3.11 E2E + 证据 | ✅ 完成（2026-12-04）：`scripts/e2e-m3.ps1` 真实链路 **8/8 PASS**（冷启动/行为/LLM 降级/埋点幂等/质量台/FAQ 闭环/AI 停机降级/权限）；业务构建 542、ai-service 316 tests | `docs/evidence/M3-e2e.md` |
| G4 独立验证 | ✅ **PASS WITH RISKS**（业务 542 / ai 316 / 前端 491；M3 E2E 8/8；无 blocking；G4-01 为 M1.8 测试库残留误报） | `docs/evidence/M3-g4-verification.md` |
| G5 独立审查 | ✅ **APPROVE WITH FINDINGS**（0 blocking / 2 major：rerank 预算解释不可用、熔断对慢成功无效） | `docs/reviews/M3-review.md` |
| G5 修复轮 | ✅ 完成：**LLM 解释改异步缓存（首次不阻塞，二次命中 explainAvailable=true）、CB 增加慢调用 1200ms/50%**；业务 **558** / ai-service **319** tests；M3 E2E 8/8 | `docs/evidence/self-M3-g5-fix.md` |
| G4 r2 独立验证 | ✅ **PASS WITH RISKS**：业务 558 / ai 319 / 前端 491；M3 E2E 8/8；异步解释首次 83ms/二次 35ms；无 blocking | `docs/evidence/M3-g4-verification-r2.md` |
| G5 r2 复审 | ✅ **APPROVE WITH FINDINGS**：r1 2 major 闭环；2 new major（阈值校准、Spec/Plan 旧语义）→ 阈值已调 3000/4000ms、Spec/Plan v0.2 已回填 | `docs/reviews/M3-review-r2.md` |
| G6 门禁 | ✅ **通过**：机械门禁 13/13；残余风险与 G7 人工事项已列明 | `docs/evidence/M3-gate.md` |
| G7 人类审批 | ⏳ **待用户**：推荐/质量台抽检、异步 UX/指标口径/环境遗留接受、D-M3-11 追认、M2 G7 补签 | `docs/evidence/M3-g7-checklist.md` |
