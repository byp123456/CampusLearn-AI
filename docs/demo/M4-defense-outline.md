# M4 答辩提纲 — CampusLearn AI 硬化与交付

> 任务：M4 T4.11「答辩提纲」（M4 Spec §3.1；Plan T4.11；AC-M4-11）。
> 基线：HEAD `8f9e1a8`（M4 实现窗口 `ebbafa8..8f9e1a8`：6 commits / 49 files / +6431 / −72）；
> 测试基线：业务 **622**（92 类，连续 5 轮 0/0/0）/ ai-service **319**（54 类）/ 前端 **63 files · 491 tests** /
> Playwright Edge **5/5**；契约 **v1.5.2**；业务 Flyway **V1–V12**、ai-service **V1–V3**。
> 用途：M4 G7 发布评审答辩（15–20 分钟陈述 + 追问）。配套演示脚本：`docs/demo/M4-demo-script.md`。

---

## 1. 一句话定位

CampusLearn AI 是「**模块化单体（用户/课程/订单/学习） + 独立无状态 ai-service（RAG 答疑 + 推荐重排）**」的 AI 增强在线教育平台；
M0–M3 交付业务闭环与 AI 能力，**M4 把“能演示”升级为“可交付、可复现、可答辩”**：安全硬化、性能/故障证据、
Playwright E2E、交付包与文档收尾——**不新增业务功能**。

---

## 2. 架构与边界（先讲约束，再讲实现）

```text
浏览器 SPA (Vue3 + TS + Pinia + Element Plus)
        │  /api/v1  (JWT Bearer；CORS 白名单)
        ▼
┌──────────────────────────── campuslearn-core（业务单体，8080）────────────────────────────┐
│ user │ course │ order │ learning │ recommend(编排/规则召回/埋点/质量台聚合) │ common(安全/限流/幂等/脱敏) │
│  模块间仅经 Service 接口；controller → service → mapper；Entity 不出 Controller            │
└───────────────┬───────────────────────────────┬───────────────────────────────────────────┘
                │ 内部签名接口（HTTP，超时+熔断）│ 只读画像 API
                ▼                               ▼
      ai-service（独立无状态，8081）      learning_profile（业务库，推荐只读）
      chat/rag/recommend/fallback
                │
                ▼
   PostgreSQL + pgvector（独立 PG 实例）   DashScope(qwen-plus/qwen-max)   MySQL 8.0 + Redis
```

| 边界/红线 | 落地约束 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/Feign/Sentinel/Seata/MQ/ES | pom 无这些依赖；ai-service 仅 exclude Spring AI 传递的 nacos 包 | `NacosExclusionTest` 3/3 |
| RED-02 业务 MySQL 与 pgvector PG 不混用 | 两个独立实例：MySQL 3306 / PG 5432 | `docs/00-environment.md`、G4 §10.3 |
| RED-03 ai-service 不直连业务 MySQL | ai-service 无 mysql connector；业务数据经内部签名接口 | `ai-service/pom.xml`、G4 §10.3 |
| RED-04 订单唯一索引/幂等不经确认不改 | M4 窗口 `order/**` 零 diff | M4 review §4、G4 §10.3 |
| RED-05 不删/跳测试 | 无 `-DskipTests`/`@Disabled`；5 轮 622 全绿、Skipped=0 | G4 §3.2、原始日志 |
| RED-06 不硬编码密钥 | 密钥仅 env；交付包禁止项 0、密钥扫描 0 | `release-delivery.md` §6、G4 §9.2 |
| RED-07 synchronized 内不远程调用 | 新代码无 synchronized；Redis Lua/ReentrantLock 实现限流 | G4 §10.3 |
| 模块边界 | 学习只经 `course/api`、`order/api`；禁跨模块 JOIN/Mapper | AGENTS §3.1、M4 review §2.7 |

---

## 3. 里程碑范围与 M4 定位

| 里程碑 | 主题 | 关键交付 |
| --- | --- | --- |
| M0–M1 | 基础/用户/课程/订单/文件 | 统一响应、鉴权、订单幂等、OSS |
| M1.5–M1.7 | 前端底座、学习、画像 | 路由/状态、进度幂等、learning outbox |
| M1.8 | 教师学习管理/试看/文档权益 | 教师侧学习管理、权益校验 |
| M2 | AI 答疑（RAG） | 检索→引用→置信度→FAQ 兜底、评测集、内部签名 |
| M3 | 推荐 + 质量台 | 规则召回 + LLM 重排解释、埋点、FAQ/质量台 |
| **M4** | **硬化答辩（本次）** | **安全硬化、压测/演练、Playwright E2E、交付包、文档** |

> M4 的验收哲学：**“能演示” → “可交付、可复现、可答辩”**；出口标准 = 可完整演示「业务不依赖 AI 可用，
> 但 AI 增强体验」+ 交付包可解压启动 + 红色门禁全部关闭或人类书面接受并登记。

---

## 4. 关键设计（答辩重点，按被追问概率排序）

### 4.1 订单幂等与一致性（最容易被追问）

- **幂等键**：下单必须带 `Idempotency-Key`；语义 = 同 Key 同体返回首次结果、异体 4003、并发 4003（`Implements.md §1.6`）。
- **实现**：DB 权威记录 + Redis 快速预判（`IdempotencyService`）；`IdempotencyGuard` 防并发；失败释放、成功快照响应并缓存；
  `requestHash` 用规范化请求体哈希，保证「同键同体」判定。
- **唯一索引**：订单号/幂等键/`paymentNo` 唯一约束兜底并发写；**M4 未改 order 模块**（RED-04 零 diff）。
- **支付回调**：HMAC-SHA256 验签 → `paymentNo` 幂等 → 金额一致性校验（不一致 5001）→ 仅 `PENDING_PAYMENT → PAID` → 发布支付成功事件；
  重复回调幂等返回；对历史未开通学习做补偿（幂等）。
- **事务边界**：事务只包 DB 写（订单事务、outbox）；**跨服务/RPC 一律在提交后**，不在事务内调用 ai-service/Redis 远程动作。
- **模拟支付**：`local` profile 才注册 `POST /orders/{id}/mock-pay`，复用真实回调+验签链路；生产构建不含 mock-pay（AC-FE-07，`dist` 扫描 0 命中）。

### 4.2 学习进度幂等与画像 outbox

- `user_id + chapter_id` 唯一索引 + 服务端**单调合并**：百分比只增不减、状态单向前进、播放位置后写覆盖（LWW）；
  重复/乱序上报**不报错**，返回合并后的最新状态；客户端不得直接写 `COMPLETED`。
- 完成状态只由服务端推导（章节 100% → 完成；全部章节完成 → 课程完成，完成后不可回退）；软删除保留学习进度。
- 写放大：客户端心跳 + 服务端合并落库（默认 ≥30s 或进度/状态变化才写）+ 限流 120 次/分钟。
- 学习行为与学习写操作**同一事务**写 `learning_signals`（本地 outbox）；提交后**异步**聚合画像，失败可重放、不回滚主链路；
  **学习链路不同步调用 AI/推荐**（推荐只读 `LearningProfileApi` 画像召回）。

### 4.3 RAG 答疑：引用、置信、兜底、韧性（AI 核心）

链路必须完整：**检索 → 引用来源 → 置信度判断 → 低置信兜底**，禁止「裸调模型返回文本」。
- 检索：pgvector 独立 PG，top-k=5、相似度阈值 0.5（`ai-service application.yml`）；命中不足不得强行生成。
- 引用强制：每次答疑返回 `citations[]`（documentId/chunkId/courseId/title/similarity/snippet）；无引用视为不合格。
- 低置信兜底：`fallbackType=FAQ`（FAQ 列表）或「未找到可靠内容，建议联系教师」；同一低质量 query 短时 Redis 缓存兜底。
- 模型配置化：`AI_CHAT_MODEL`（默认 qwen-plus，可切 qwen-max）；**禁硬编码模型名**。
- 业务侧降级：ai-service 不可达/超时/7002/7003/签名失败/熔断打开 → **HTTP 200 + fallback=true + fallbackType=AI_BUSY +
  hotCourses[]**（≤5），不向前端抛 5xx；`FAQ/NONE` 原样透传。
- 安全：答疑限流 20 次/分钟/用户（429/6001 + `Retry-After`；M4 新增推荐/质量台读限流共 3 个判限方法 + 2 个拦截器）；
  日志只记 traceId/fallbackType/latencyMs/问题哈希与长度，不打问题明文（ListAppender 断言 + 全量日志扫描 0）。
- 内部调用：业务 → ai-service 内部签名接口（`INTERNAL_SIGN_SECRET`，可轮换），超时 25s read；ai-service → DashScope read 20s。

### 4.4 韧性（Resilience4j 双层 + 可执行降级）

| 链路 | 熔断/超时 | 降级行为 | 验证 |
| --- | --- | --- | --- |
| 业务 → ai-service 答疑 | failureRate 50% / 窗口 20 / open 30s；慢调用阈值 **15s**（必须大于真实 P95≈12s） | 200 + AI_BUSY + 热门课程 | 停机演练实测 3/3 AI_BUSY，重启约 9s 恢复 |
| ai-service → DashScope | 超时 20s；慢调用 15s / 50% | FAQ / 提示文案 | M2 评测与契约测试 |
| 业务 → ai-service 推荐解释 | 独立熔断（与答疑互不影响）慢调用 4s / 失败率 50% | `explainAvailable=false`，items 仍返回 | M3 证据 |
| 限流 Redis | 令牌桶 Lua；异常 fail-closed → 500/9999 | 与既有会话鉴权同源依赖，非新增单点 | M4 review MIN-01/MAJ-02 登记 |

> 降级路径**实际可执行**：不是空 fallback 方法，测试有「模拟 DashScope 超时 → 熔断 → FAQ」全链路；M4 演练真实停进程、真实 HTTP。

### 4.5 推荐：规则召回 + LLM 只重排解释（REC-03）

- 召回：标签匹配 + 同专业热门 + 相似课程 + 最近学习画像（只读 `LearningProfileApi`）；**冷启动不上 CF/embedding 模型**，无行为数据用热门回退。
- LLM 只做 Top-5 重排与理由生成（`reason`/`reasonType`），**不进召回主链路、不阻塞主响应**：异步预算 3000ms，
  首请求 `explainAvailable=false`（实测 83–123ms），后台约 2s 生成写入 Redis（TTL 300s），二次请求命中解释（约 33ms）。
- 埋点：`POST /recommendations/events`，客户端 `eventId` 唯一 + 服务端幂等去重（单批 ≤100）；写失败可丢少量（无 MQ，D-M3-05 已接受）。
- 限流：推荐列表与埋点独立令牌桶 120 次/分钟（M4 新增）；`scene` 三场景校验。

### 4.6 管理端质量台 / FAQ 运营闭环

- 质量台（OPERATOR/ADMIN）：低置信 query 分页/筛选（时间/课程/fallbackType）+ 降级/熔断指标（含口径 note，不造假）；
- FAQ CRUD（OPERATOR/ADMIN）：新增/列表/编辑/删除，业务侧校验后转发 ai-service 内部接口；
- 质量数据来自 ai-service 内部接口，内部不可用 → 503/7002/7003（不泄露内部细节）；
- 限流「读宽写严」：管理读 120 次/分钟、管理写沿用 30 次/分钟、FAQ 读 120 次/分钟。

### 4.7 安全硬化（M4 新增，AC-M4-04）

- **限流**：3 个新判限方法（推荐列表/埋点、质量台读）+ 2 个拦截器；userId 维度、key/TTL 可测；429/6001 + 4 响应头
  （Retry-After / X-RateLimit-Limit / -Remaining / -Reset）；匿名请求由安全链先 401 不落限流 key；被限流不触达 Service（mock 计数证明）。
- **安全头**：`X-Content-Type-Options: nosniff`、`X-Frame-Options: DENY`、`Referrer-Policy: no-referrer`、`Permissions-Policy` 最小集；
  **刻意不启 CSP**（避免破坏 Vite SPA，M4-SEC-R2 登记 P1），HSTS 本地 HTTP 不适用。
- **越权回归**：9 接口 × 5 身份 = 45 参数化用例，真实安全链；2xx 断言 Service 恰好调用 1 次、4xx/401 零调用；
  对象级越权由 M2/M3 契约测试承担（矩阵覆盖角色×接口，证据已声明边界）。
- **日志脱敏**：手机号/邮箱/身份证/密钥/token/问题明文均脱敏；traceId 全链路（MDC）串联业务与 ai-service 日志。
- **依赖/密钥**：M4 无 pom 变更、无新增依赖（Playwright 为已批准 devDependency）；`sk-*`/AKIA/PEM 扫描 0；`.env.local` 未入仓。

### 4.8 前端与 E2E

- Vue3 + TS + Pinia + Element Plus；路由守卫仅体验层，权限以服务端 401/403 为准；生产构建不含模拟支付入口。
- Vitest：63 files / 491 tests；`type-check`、`build` 通过。
- Playwright：5 条关键路径（登录/课程/推荐/AI 答疑/管理端质量台+FAQ）**Edge 官方 channel `msedge` 5/5 PASS**（约 23s）；
  chromium 二进制下载 BLOCKED BY ENV 已登记（D-M4-06/G7-03）；失败截图/trace、单 worker、0 retry；
  已知缺口：Playwright 未覆盖 mock-pay→学习路径（由 M2/M3 HTTP E2E 覆盖，MIN-05），E2E 因端口 CORS 用 fixtures 透传（部署非白名单端口需配 `CORS_ALLOWED_ORIGINS`）。

---

## 5. 测试与门禁（用数字和证据说话）

### 5.1 验证命令与基线（G4 在 `8f9e1a8` 干净 shell 独立重跑）

| 命令 | 结果 |
| --- | --- |
| `.\mvnw.cmd clean compile` | BUILD SUCCESS，324 源文件 |
| `.\mvnw.cmd test` / `verify` / `clean package` | 三次均 **622 / 0 / 0 / 0**，BUILD SUCCESS |
| `cd ai-service; .\mvnw.cmd clean verify` | **319 / 0 / 0 / 0**，BUILD SUCCESS |
| `npm run type-check` / `npm test` / `npm run build` | PASS / **63 files · 491 tests** / PASS（dist 102 文件） |
| `npm run e2e`（Playwright，Edge） | **5 passed (23.0s)** |
| `scripts/perf-smoke.ps1`、`scripts/drill-ai-outage.ps1` | PASS（内建全量构建 622/319 全绿） |

证据：`docs/evidence/M4-g4-verification.md`（原始日志在 `%TEMP%`）、`M4-security.md`、`M4-perf.md`、`M4-drills.md`、`M4-e2e.md`、`M4-observability.md`。

### 5.2 门禁流程与产物

`G1 范围批准 → 实现 → G4 独立验证 → G5 独立审查 → G6 处置 → G7 人类书面发布审批`；
每个门禁必须落盘证据，**写码 Agent 不得审查自己的代码**（AGENTS §8）。
- G4：PASS WITH RISKS（0 blocking / 0 major；环境型接受项 + 3 项独立待办登记）；
- G5：APPROVE WITH FINDINGS（0 blocking / 5 major / 8 minor / 3 nit）——本提纲配套的 MAJ-04/05 交付/文档处置见
  `docs/evidence/release-delivery.md`（4 包 + 演示/答辩材料），其余 MAJ-01/02/03 由 G6 处置或 G7 接受；
- G6/G7：**尚未完成**（M4 交付包为 G7 前候选包）。

### 5.3 交付包（AC-M4-10）

| 里程碑 | 基线 | 状态 |
| --- | --- | --- |
| M1.8 / M2 / M3 | HEAD `ebbafa8`（同批 G7 发布） | 已冻结发布，SHA256/MANIFEST 已入发布证据；脚本**禁止重打包**，仅 `-VerifyOnly` 校验 |
| M4 | HEAD `8f9e1a8` 全量工作树（+ 交付物白名单） | G7 前候选包，已生成并记录 SHA256/大小/文件数 |

每包 `BUILD-INFO.md`（基线/HEAD/测试/契约/Flyway/门禁） + `MANIFEST.sha256`（逐文件 SHA256），
禁止项 = 0（`.env*`/target/node_modules/dist/logs/docs/resume/.git/delivery zip）、密钥扫描 = 0；
权威清单见 `delivery/README.md` §2 与 `docs/evidence/release-delivery.md`（包内 README 为打包时快照，清单表占位不作权威值）。

---

## 6. 性能与演练口径（如实回答，不夸大）

| 项 | 结果 | 口径/限制 |
| --- | --- | --- |
| 普通读（6 阶段 n=30/40） | 6/6 P95 < 300ms，最差 **33ms**，错误率 0% | 单机 loopback、样本小、无 soak，不构成容量结论 |
| AI 答疑（真实 DashScope，n=5） | P50 **4.9s** / P95 **5.6s**，5/5 有引用 | 非流式端到端；**不可与 PRD「首 token<3s」直接比较**，SSE 为 P1 |
| AI 停机降级 | 5/5 `200 + AI_BUSY + citations=0`，P95 **20ms**；核心读 P95 9ms | 真实停进程、真实 HTTP；Redis/DB/DashScope 故障未实测（runbook + G7 接受） |
| 恢复 | ai-service 重启约 **9s** 恢复；traceId 跨服务可串联 | — |
| 演练证据代表性 | 原 `M4-perf/drills` 证据跑于 `-SkipBuild`（复用 `ebbafa8` jar，MAJ-01）；G4 已在 `8f9e1a8` 全量构建复跑 | 建议 G6/G7 接受 G4 复跑口径，避免误读 |

---

## 7. 已知限制与取舍（诚实是答辩的一部分）

**M4 自身残余（G5/G4 登记）**
- MAJ-01：perf/drill 原证据基于 `ebbafa8` 基线二进制（`-SkipBuild`），报告头「真实构建」表述已由 G5 指出；G4 已全量复跑，G6 需处置/接受；
- MAJ-02：Redis / DB / DashScope 故障注入未实测（共享环境破坏性注入避免），runbook 承接；DR-3A 预期需按代码修正（Redis 故障时安全链先失败）；
- MAJ-03：Testcontainers 依赖/`container` profile 代码未落地（Docker 未安装，环境红门禁书面接受）——需 G6/G7 决策（实现最小骨架或接受偏差）；
- MIN 级：RAG 管理读未新增限流、限流 Redis 异常无专项测试、E2E 未覆盖 mock-pay→学习、CORS 变通、原始证据只在 `%TEMP%`、rerank 阈值契约漂移（非 M4 引入）等，均已在 `docs/reviews/M4-review.md` 登记。

**环境/交付层（G7 需书面接受，详见 M4 review §5 的 12 项）**
Docker/Testcontainers 红门禁、Redis 3.2.100 偏离 7.x、Playwright 用 Edge 替代 chromium、OSS 公共读无签名 URL/防盗链、
token localStorage、CSP 未启用、Redis/DB/DashScope 未实测、AI 非流式延迟、M1.8/M2/M3 三包冻结于 `ebbafa8`、M4 包为 G7 前候选、
M2 运营事项（语料/P 集/FAQ 抽检）、测试清理在同库并行时的相互干扰（CI 需禁止同库并行，MIN-09）。

**本轮未覆盖（如实说明）**
根 `README.md` / `docs/01-process.md` 的 M4 计数与交付状态仍为旧口径（G6/G7 收尾提交更新；本轮只更新
`delivery/README.md`、`docs/evidence/release-delivery.md` 与演示/答辩材料）；契约 §17.5 OSS 防盗链说明未回填（MIN-04，G8/P1）。

---

## 8. P1 路线（不阻塞 M4，已登记）

1. **AI 体验**：SSE 流式（首 token <3s 目标）、多轮会话、Ollama 本地兜底、教师答疑/审核状态机；
2. **推荐运营**：NDCG/CTR 报表、后台调参、离线评估集扩充；
3. **安全**：httpOnly Cookie 改造、CSP/WAF、限流 Redis 异常专项测试、RAG 管理读限流、OSS 私有 Bucket + 签名 URL；
4. **测试/环境**：Docker + Testcontainers `container` profile、Redis 7.x 复跑、CI 串行化/超时治理、证据归档（MIN-08）；
5. **交付**：M4 G6/G7 收尾 + 根 README/process 全量对齐；契约 v1.5.3 回填 rerank 阈值与 OSS §17.5。

---

## 9. 常见追问与参考回答（Q&A 速查）

| # | 追问 | 回答要点 |
| --- | --- | --- |
| 1 | 为什么不是微服务？ | 当前规模与团队边界下模块化单体+独立 AI 服务已满足弹性/隔离需求；引入 Nacos/Gateway/Sentinel 属过度设计（RED-01）。学习链路与 AI 解耦，AI 故障不阻塞主站（已演练）。 |
| 2 | AI 回答错了怎么办？ | 引用强制（可追溯文档/chunk/相似度）+ 低置信阈值兜底（FAQ/未找到）+ 人工质量台把低置信 query 转 FAQ；LLM 不裸答。 |
| 3 | 订单并发/重复支付？ | 幂等键（同键同体重放、异体 4003）+ 唯一索引 + `paymentNo` 回调幂等 + 金额校验 + 事务；重复回调幂等不重复开通。 |
| 4 | 进度会不会被客户端改回退？ | 服务端单调合并（百分比只增不减、状态单向前进），完成状态服务端推导；客户端不写 COMPLETED。 |
| 5 | AI 挂了能用吗？ | 能：业务降级 200+AI_BUSY+热门课程；推荐规则召回仍返回（explainAvailable=false）；课程/订单/学习不受影响（停机演练实证）。 |
| 6 | 性能达标吗？ | 普通读 6/6 P95<300ms（最差 33ms）；AI 非流式 P95≈5.6s 未达首 token<3s，SSE 为 P1 并如实记录口径；无容量结论（样本小/单机）。 |
| 7 | 测试可信吗？ | 622 连续 5 轮 0/0/0、319×3；无 `-DskipTests`/`@Disabled`；G4 独立重跑、原始日志可查；G4-01 测试卫生（UUID 化+前缀清理）。 |
| 8 | 安全做了什么？ | 限流（读写分级/429+4 头）、4 安全头、45 越权矩阵、日志脱敏、密钥/依赖扫描 0、内部签名；残余 CSP/httpOnly 为 P1 并登记。 |
| 9 | 交付包怎么验？ | `-VerifyOnly` 校验 4 包：禁止项 0/MANIFEST 全量一致/密钥 0；冻结包逐项比对发布 SHA256；每包 `BUILD-INFO.md`+`MANIFEST.sha256`。 |
| 10 | 还有什么没做？ | G6/G7 未完成 + G5 12 项 G7 书面接受；MAJ-01/02/03 待处置；Docker/Redis7/边缘环境；SSE/httpOnly 等 P1。**不把未做说成已做。** |

---

## 10. 附录：证据索引与复现

| 主题 | 证据/文档 |
| --- | --- |
| 测试基线/G4 | `docs/evidence/M4-g4-verification.md` |
| 安全硬化 | `docs/evidence/self-M4-security.md`、`M4SecurityHeadersTest`、`M4AuthorizationMatrixTest`、`M4RateLimitApiTest` |
| 压测 | `docs/evidence/M4-perf.md`、`scripts/perf-smoke.ps1` |
| 故障演练 | `docs/evidence/M4-drills.md`、`scripts/drill-ai-outage.ps1` |
| Playwright E2E | `docs/evidence/M4-e2e.md`、`frontend/e2e/`、`frontend/playwright.config.ts` |
| 可观测 | `docs/evidence/M4-observability.md` |
| 交付包 | `delivery/README.md`、`docs/evidence/release-delivery.md`、`scripts/package-delivery.ps1` |
| 独立审查 | `docs/reviews/M4-review.md`（G5）、`docs/evidence/M4-g4-verification.md`（G4） |
| 规格/计划/决策 | `docs/spec/M4-hardening.md`、`docs/plan/M4-tdd.md`、`docs/decisions.md` §3.5 |
| 演示 | `docs/demo/M4-demo-script.md` |

```powershell
# 复现（每次新 shell）
. .\scripts\mvn-env.ps1
.\mvnw.cmd clean package
cd ai-service; .\mvnw.cmd clean verify; cd ..
cd frontend; npm run type-check; npm test; npm run build; cd ..
# 交付包只读校验
pwsh -NoProfile -File .\scripts\package-delivery.ps1 -VerifyOnly -Milestones M1.8,M2,M3,M4 -Date 20261205
```
