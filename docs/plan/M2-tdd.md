# M2 AI 答疑可信 — TDD 计划（v0.2）

> 依据：`docs/spec/M2-ai-chat.md` v0.2（G1 已批准）、`Implements.md` §2/§6/§8/§11、`AGENTS.md` §6、`docs/01-process.md`。
> 原则：每个任务**先写失败测试再实现**；事务/并发/SQL/降级链路必须有集成测试；新增/修改 SQL 附 `EXPLAIN`。
> **G1 已批准（2026-12-02 用户："批准 M2 + 排期 A"）**；排期 A = 先收尾 M1.8 门禁（G4/G5/G7），通过后按本计划 T2.0 开始编码。

## 1. 写作用域（允许修改路径）

| 作用域 | 说明 |
| --- | --- |
| `ai-service/**` | 新建独立 Maven 工程（pom、mvnw、src、application*.yml、db/migration） |
| `campuslearn-core/src/main/java/com/campuslearn/ai/**` | 新建业务侧 AI 适配层（client/controller/service/fallback） |
| `campuslearn-core/src/main/java/com/campuslearn/common/ai/**` | 新建内部签名客户端基座（若放 common） |
| `campuslearn-core/src/main/resources/application*.yml` | `app.ai.*` 配置 |
| `frontend/src/views/ai/**`、`frontend/src/api/ai.ts`、`frontend/src/router/routes.ts` | 答疑页 + API |
| `docs/kb/**` | demo 语料（6–12 篇 Markdown） |
| `docs/spec/M2-ai-chat.md`、`docs/spec/M2-eval-set.md`、`docs/plan/M2-tdd.md` | 文档更新 |
| `Implements.md`、`docs/openapi/v1.yaml`、`README.md`、`docs/00-environment.md` | 契约 v1.4 回填（G8） |
| `docs/evidence/M2-*`、`docs/reviews/M2-review.md` | 验证/审查证据 |

**禁止**：修改 `order` 唯一索引/幂等（RED-04）；在 `ai-service` 连业务 MySQL（RED-03）；引入 Nacos/Gateway/Feign/Sentinel/Seata（RED-01）。

## 2. 任务卡

| 任务 | 内容 | 前置 | 验收（测试先行） |
| --- | --- | --- | --- |
| **T2.0** | 契约 v1.4：Implements §11.4–11.9 内部接口、§6/§8/§9 实现状态；OpenAPI v1.4.0 新增 §7.1 paths | G1 审批 | 文档评审通过；OpenApiConsistencyTest 在实现后转绿 |
| **T2.1** | ai-service 工程骨架：独立 pom（Boot 3.3.13 parent、Alibaba M6.1、Spring AI M6、pgvector store、Resilience4j 2.2.0、flyway、actuator）、wrapper、`/internal/v1/health`、**exclude Nacos 传递依赖 spike** | T2.0 | `mvnw clean verify`；health 200；jar 启动；Nacos 依赖排除/登记结论 |
| **T2.2** | PG 迁移 V1：rag_documents/rag_chunks/ingest_tasks/faq_entries/low_confidence_queries + HNSW 索引 | T2.1 | 迁移在 `campuslearn_ai_test` 成功；`EXPLAIN` 证据；回滚说明 |
| **T2.3** | 内部签名：ai-service 验签过滤器（HMAC/nonce Redis/时间窗）+ 业务侧 `InternalSignClient`（RestClient + X-Internal-*） | T2.1 | 单测：正确/错签/时间窗/nonce 重放 → 2010/2011/2012；集成：业务 client → ai-service 200 |
| **T2.4** | 入库管道：OSS 下载 → 解析（PDF/MD/TXT，DOCX/PPTX via Tika）→ 切分 800/100 → embedding 批处理 → 幂等/版本化写 PG → 任务状态 | T2.2/T2.3 | 单测：hash 幂等/版本递增/失败码；集成：真实 PG 入库 2 次断言同 version；hash 变→SUPERSEDED；失败任务 retryable |
| **T2.5** | 检索：embed query → pgvector topK/efSearch + course 过滤 + onShelf 过滤；返回 chunk+similarity | T2.2/T2.4 | 集成：跨课程不可见；topK 排序正确；下架/删除后不可检索（写课程状态用例） |
| **T2.6** | 答疑编排：prompt 组装（强制引用/禁止编造）→ DashScope chat → 解析 answer/citations/confidence/fallback；模型名配置化 | T2.5 | 单测：无检索不生成、无 citation 降级；集成（Fake DashScope）：正常带引用/超时降级 |
| **T2.7** | 低置信兜底：阈值判定、FAQ 查询（课程→全局）、"未找到"文案、Redis 低置信缓存（TTL 10min）、low_confidence_queries 落库 | T2.6 | 单测：阈值边界/缓存 key/TTL；集成：重复 query 命中缓存不重复调用模型；落库字段正确 |
| **T2.8** | ai-service 韧性：DashScope 超时 + Resilience4j 熔断/限流配置；`/internal/v1/health` 组件状态 | T2.6 | 集成：Fake DashScope 连续超时 → CB open → FAQ；健康检查 DOWN 组件明细 |
| **T2.9** | 业务侧：`/api/v1/ai/chat`（鉴权、参数校验、traceId、事务外调用、Resilience4j 降级 AI_BUSY/热门课程）、内部签名客户端配置 | T2.3/T2.8 | 契约测试：正常/参数/权限/降级；ai-service 关闭时 200+fallback；traceId 透传 |
| **T2.10** | 语料：`docs/kb/` 6–12 篇 Markdown（6 门种子课程）+ local profile 种子入库 + 人工抽检记录 | T2.4 | 入库成功 chunk>0；抽检记录入 evidence；可答集问题从语料生成 |
| **T2.11** | RAG 管理：业务 `/api/v1/admin/rag/*`（ingest/task/documents/delete/search）→ 内部转发；同步 SLO | T2.4/T2.9 | 契约测试；权限（教师本人/运营/管理员）；删除/下架 T+5/T+1min 集成断言 |
| **T2.12** | FAQ 最小版：ai-service FAQ 表 + internal FAQ 接口；业务 `/api/v1/admin/ai/faq` 转发；低置信兜底使用 | T2.7/T2.9 | 契约测试（新增/修改/删除/查询）；兜底返回 faqs[] |
| **T2.13** | 前端答疑页：提问/答案/引用/置信度/兜底提示/错误态；`/ai` 替换 ComingSoon | T2.9 | Vitest 单测 + `npm run type-check/test/build` |
| **T2.14** | 评测集 100 条 + 评测脚本 + 报告（引用命中率/兜底正确率/P95）+ 降级演练证据 | T2.10/T2.12 | 报告写入 `docs/evidence/M2-eval-report.md`；指标达标 |
| **T2.15**（P1） | SSE 流式：meta→token→citation→done、error/heartbeat、断连停止生成；前端流式展示 | T2.9 | 帧序/错误/心跳测试；契约 §6.3 |
| **T2.16**（P1） | 会话历史 / RAG-03 重排 / Ollama 兜底 / 质量台可视化 | T2.15 | 按剩余时间取舍，未完成显式登记 |
| **T2.17** | 门禁：G4 独立验证（干净 shell 全量重跑）+ G5 独立审查 + 证据归档 + G7 审批 | 全部 P0 | 五条命令 + ai-service verify 全绿；无 skip；审查报告 |

## 3. 依赖关系

```text
T2.0 ─┬─ T2.1 ─┬─ T2.2 ─┬─ T2.4 ─┬─ T2.5 ─┬─ T2.6 ─┬─ T2.7 ─┬─ T2.12
      │        │        │        │        │        │        └─ T2.9 ─┬─ T2.10 ─ T2.14
      │        │        │        │        │        └─ T2.8 ─────────┘        │
      │        │        │        │        └─ T2.11 ────────────────────────┤
      │        │        │        └─ T2.3 ───────────────────────────────────┘
      │        │        └─ T2.13（前端，依赖 T2.9）
      └─ T2.15/T2.16（P1，最后）
                              T2.17（G4→G5→G6→G7）
```

## 4. 验证命令（每个任务自测 → G4 全量）

```powershell
# 业务单体
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package

# ai-service（独立工程）
cd ai-service
.\mvnw.cmd clean verify
```

- 降级演练必须展示：Fake DashScope 超时 → 熔断计数增加 → 返回 FAQ/AI_BUSY → traceId 串联。
- 真实 DashScope smoke（`text-embedding-v3`/`qwen-plus`）：显式运行一次，回显写入 `docs/evidence/M2-verification.md`；不放进默认单元测试（避免凭据/网络抖动导致假红）。
- 新增 SQL：`EXPLAIN (ANALYZE, BUFFERS)` 写入 evidence（PG 检索 + 业务新增查询）。

## 5. 门禁映射

| 门禁 | 本阶段证据 |
| --- | --- |
| G1 Spec | 本文档 + `docs/spec/M2-ai-chat.md` + `docs/spec/M2-eval-set.md` + `decisions.md` D-M2-01~09（人类审批） |
| G2 计划 | 本文件（任务卡/写作用域/依赖） |
| G3 编码 | 每任务测试先行 + 自测回显 `docs/evidence/self-M2.md` |
| G4 验证 | 独立 Agent 干净 shell 重跑五条命令 + ai-service verify，回显 `docs/evidence/M2-verification.md` |
| G5 审查 | `docs/reviews/M2-review.md`（事务→边界→N+1/索引→降级→敏感信息→测试） |
| G6 门禁 | Lead 逐项打勾 + 红线自查 |
| G7 发布 | 人类审批（含 M1.8 收尾） |
| G8 沉淀 | 契约 v1.4 回填、决策/证据归档、README 更新 |

## 7. 执行状态（滚动更新）

| 任务 | 状态 | 证据 |
| --- | --- | --- |
| T2.0 契约 v1.4 | ✅ 完成（2026-12-02）：`Implements.md` v1.4（§11.4–§11.9 内部接口、§6/§8/§9 实现状态、§11.3 健康组件、§18 CHANGELOG；无 breaking） | `Implements.md`；OpenAPI 仍 v1.3.1（T2.9 同步） |
| T2.1 ai-service 骨架 | ✅ 完成（2026-12-02）：独立 Maven 工程（自带 wrapper、端口 8081、Boot 3.3.13 + Alibaba M6.1 + Spring AI M6 + pgvector + Resilience4j）；**Nacos 传递依赖已 exclude 且 classpath 无 Nacos**（D-M2-09 闭环，无需回退登记）；内部签名过滤器 + `/internal/v1/health` | `ai-service/**`；`docs/evidence/self-M2-T2.1-T2.2.md` |
| T2.2 PG 迁移 | ✅ 完成（2026-12-02）：Flyway `V1__rag_schema.sql` 在 `campuslearn_ai_test` 成功；5 表 + `vector(1024)` + HNSW `vector_cosine_ops` + UNIQUE/FK/12 索引；`hnsw.ef_search` 可配 | `ai-service/src/main/resources/db/migration/V1__rag_schema.sql`；同上证据 |
| T2.3 内部签名（业务侧客户端） | ✅ 完成（2026-12-03）：`InternalSigner`（§2 逐字实现）+ `InternalAiClient`（RestClient 2s/5s 超时、traceId、错误映射）+ 配置；41 新增测试，业务全量 **363 tests** 全绿；与 ai-service 冻结黄金向量互验一致 | `campuslearn-core/src/main/java/com/campuslearn/ai/**`；`docs/evidence/self-M2-T2.3.md` |
| T2.4 RAG 入库管道 | ✅ 完成（2026-12-03）：`POST/GET /internal/v1/rag/ingest` 异步任务、幂等（部分唯一索引）、版本化（SUPERSEDED）、A→B→A 回退重新激活、FAILED 原地重跑、重启 PROCESSING 恢复、PDF/MD/TXT/DOCX/PPTX 解析、800/100 切分、批 embedding、`?::vector` 写 PG、V2 迁移；**90 tests** 全绿 | `ai-service/src/main/java/com/campuslearn/ai/rag/**`；`docs/evidence/self-M2-T2.4.md` |
| T2.5 RAG 检索（topK/efSearch/课程过滤） | ✅ 完成（2026-12-03）：`POST /internal/v1/rag/search`；ACTIVE 文档 + course 过滤 + `on_shelf` 过滤（LEFT JOIN/COALESCE 默认上架）、`set_config(hnsw.ef_search)`、similarity=1-余弦距离；V3 `rag_course_status`；检索 31 tests | `docs/evidence/self-M2-T2.5-T2.6.md` |
| T2.6 答疑编排（引用/置信度/兜底） | ✅ 完成（2026-12-03）：`POST /internal/v1/chat`；检索→阈值→prompt→ChatModel→引用强制校验→FAQ/未找到兜底；模型异常 200 兜底；39 tests；Fake Embedding/ChatModel 零外网 | 同上（ai-service **161 tests** 全绿） |
| T2.7 低置信 Redis 缓存 + 质量落库 | ✅ 完成（2026-12-03）：key `ai:lowconf:{courseId|global}:{sha256(normalized)}` TTL 600s；缓存命中在检索/模型前短路；首次低置信写 `low_confidence_queries`（trace/user/course/query_hash/preview/similarity/fallback_type）；Redis 故障不打断答疑 | ai-service **218 tests**（T2.7/T2.8 共 57 新增）；`docs/evidence/self-M2-T2.7-T2.8.md` |
| T2.8 韧性（超时/熔断/降级演练） | ✅ 完成（2026-12-03）：Resilience4j 双熔断 `dashscope-chat`/`dashscope-embedding`（50%/20/10 次/30s/半开 3/慢调用 5s）；OPEN 短路→200 兜底 + `circuitState=OPEN`；指标 `ai_chat_fallback_total`/`ai_chat_latency_seconds`；health 只加 `circuitState` | 同上 |
| T2.9 业务 `/api/v1/ai/chat` + 降级 | ✅ 完成（2026-12-03）：鉴权/限流 20 次/分（6001）/可访问课程（3003）/事务外调用/熔断 OPEN 或 ai-service 异常→200 AI_BUSY+热门课程；FAQ/NONE 透传；OpenAPI v1.4.0 已同步 | 业务 **406 tests**；`docs/evidence/self-M2-T2.9.md` |
| T2.13 前端 `/ai` 答疑页 | ✅ 完成（2026-12-03）：替换 ComingSoon；**对话流 UI（用户右/AI 左气泡、页内历史、新对话、Enter 发送）** + 课程选择/引用/置信度/FAQ/AI_BUSY 热门课/错误态；后端仍单轮独立问答（多轮持久化 P1）；type-check/test/build 全绿 | 前端 **55 files / 399 tests**；`docs/evidence/self-M2-T2.13.md` |
| T2.10 语料/seed | ✅ 完成（2026-12-03）：`docs/kb/` 6 篇 + `seed-manifest.json` + `scripts/seed-kb.ps1`；**真实 DashScope embedding 已 seed 开发库：6 文档/63 chunk（11/10/10/10/12/10）/version=1/幂等重放同 taskId**；语料仍**待人工抽检**（D-M2-07） | `docs/evidence/T2.10-seed.md` |
| T2.14 评测/降级演练 | ✅ 完成（2026-12-03）：`docs/eval/M2-eval-set.json` 100 条（26 N+74 P）+ `scripts/eval-m2.ps1` / `scripts/e2e-m2-chat.ps1`；真实评测 P 引用 **100%（74/74）**、无引用 **0%**、N 兜底 **100%（26/26）**、E2E **5/5 PASS**；修复 DashScope options/超时/熔断/咨询意图兜底 | `docs/evidence/M2-eval-report.md`、`M2-e2e.md`、`self-M2-T2.14-fix.md` |
| T2.11 RAG 管理接口 | ✅ 完成（2026-12-03）：ai-service 删除/上下架同步（T+1min/T+5min SLO）；业务 admin ingest/任务状态/文档列表/删除/检索（教师本人/运营/管理员）；V10 复用 `course_documents` 扩列 + 软删；AFTER_COMMIT 同步钩子（失败只 warn） | ai-service **241 tests**、业务 **447 tests**；`docs/evidence/self-M2-T2.11-T2.12.md` |
| T2.12 FAQ 最小版 | ✅ 完成（2026-12-03）：ai-service FAQ 查询/运营 CRUD（§11.8）；业务 `/api/v1/admin/ai/faq` CRUD/list（OPERATOR/ADMIN）；低置信兜底 enabled+课程优先，新增即生效、禁用/删除后 NONE | 同上；OpenAPI 已同步 7 路径/9 操作 |
| T2.14 评测/降级演练 | ⏳ 下一步（需先 T2.10 seed） | — |

## 6. 风险与回退

| 风险 | 触发 | 处置 |
| --- | --- | --- |
| Alibaba starter 传递 Nacos 库触发 RED-01 误读 | T2.1 spike | 显式 exclude 并验证；不可行则书面登记"仅传递库、未启用治理"由人类确认 |
| DashScope embedding 维度/模型变化 | 配置/账号调整 | 维度写配置 + 迁移脚本重建列；评测回归 |
| HNSW 召回不足 | 评测引用命中率 <90% | 调 `ef_search`/topK/切分大小；必要时加 rerank（P1，RAG-03） |
| 无 KB 语料导致无法评测 | T2.10 未完成 | 先落 demo 语料再进 T2.14；不允许"只测单条样例"充当评测 |
| 沙箱/网络导致真实模型测试不稳定 | 会话环境 | 真实 smoke 单独执行留证；默认测试用 Fake（不降低断言强度） |
| M1.8 门禁与 M2 争抢审查资源 | 排期 | M1.8 G7 已按用户指示跳过（发布追认延后），M2 已先行开工 |

## 8. G4 r2 / G5 r2 / G6 状态（2026-12-03）

| 门禁 | 结果 | 证据 |
| --- | --- | --- |
| G4 r2 独立验证 | ✅ **PASS WITH RISKS**：业务 459 / ai-service 256 / 前端 404 tests；评测 Round 6 P 引用 100%、无引用 0、N 兜底 100%；E2E 5/5 | `docs/evidence/M2-g4-verification-r2.md` |
| G5 r2 独立复审 | ✅ **APPROVE WITH FINDINGS**：0 blocking / 0 新 major；MAJ-01/02/03/05/06 代码侧闭环，MAJ-04 人工抽检待做；7 minor 转后续 | `docs/reviews/M2-review-r2.md` |
| G6 门禁 | ✅ **通过**：机械门禁 15/15；残余风险与 G7 人工事项已列明 | `docs/evidence/M2-gate.md` |
| G7 人类审批 | ⏳ **待用户**：语料 6 篇 + P 集 30 条人工抽检、FAQ 9 条口径确认、风险书面接受 | `docs/evidence/M2-g7-checklist.md` |
