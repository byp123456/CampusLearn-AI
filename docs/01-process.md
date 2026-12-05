# 交付流程：人类审批 + 多 Agent 门禁

> 目的：让每一行 AI 产出的代码都有对应规格、测试与审查记录。流程本身可机械执行，不依赖"Agent 自觉"。

## 1. 角色

| 角色 | 由谁承担 | 职责 | 不做什么 |
| --- | --- | --- | --- |
| 人类（Owner） | 用户 | 立宪、审批 Spec、审批发布、验收证据 | 不写实现代码 |
| Lead | 当前会话 Agent | 拆 Spec、拆 TDD 计划、分派、汇总门禁、最终交付 | 不审查自己写的代码 |
| 编码 Agent | 独立上下文子 Agent | 按 TDD 先写失败测试再实现；自测留回显 | 不自行判断门禁通过、不改 Spec |
| 验证 Agent | 独立上下文子 Agent | **从干净 shell 独立重跑**全部验证命令，贴原始回显 | 不信编码 Agent 的回显；不改代码 |
| 审查 Agent | 独立上下文子 Agent | 只拿 Spec + diff + 证据，按顺序挑刺 | 不改代码；不替人类做发布决定 |

## 2. 产物位置（单一事实源，禁止口头结论）

| 产物 | 路径 | 门禁作用 |
| --- | --- | --- |
| 宪法 | `AGENTS.md` | 红线与纪律，最高优先级 |
| 选型 | `TECH_STACK.md` | 版本锁定 |
| 需求规格 | `CampusLearn_AI_PRD.md` | 功能/非功能验收口径 |
| 接口契约 | `Implements.md` + `docs/openapi/v1.yaml` | 字段级单一事实源（`Implements.md` v1.3.1 + OpenAPI v1.3.1；`OpenApiConsistencyTest` 双向校验 yaml ↔ 实际路由） |
| 契约变更流程 | `Implements.md` §18 CHANGELOG + `docs/openapi/v1.yaml` `info.version` | 实现先于契约时在阶段 G8 回填（v1.3 已回填 M1.6/M1.8）；**未实现模块不得先并入 OpenAPI**（避免一致性测试红测） |
| 环境事实 | `docs/00-environment.md` | 命令、端口、既有决策 |
| 阶段 Spec | `docs/spec/Mx-*.md` | 目标/边界/验收 |
| TDD 计划 | `docs/plan/Mx-*.md` | 任务、依赖、写作用域 |
| 验证记录 | `docs/evidence/Mx-verification.md` | 命令回显、测试名、EXPLAIN（如有 SQL） |
| 审查记录 | `docs/reviews/Mx-review.md` | 问题清单 + 结论 |
| 决策记录 | `docs/decisions.md` | 关键取舍与人工审批留痕 |

## 3. 流水线（每阶段）

```
G0 立宪确认（AGENTS.md 红线、版本锁定）
  │
G1 Spec（Lead 起草 → 人类审批）        ← 审批点 1
  │
G2 拆计划（TDD 任务 + 写作用域 + 依赖）
  │
G3 编码 Agent 执行（每个任务先失败测试，后实现）
  │     └─ 自测回显写入 docs/evidence/
G4 验证 Agent 干净 shell 重跑（独立，不共享编码 Agent 的结论）
  │
G5 审查 Agent 并行挑刺（Spec + diff + 证据；事务→边界→N+1/索引→AI 降级→敏感信息→测试）
  │     └─ 问题回编码修复，修复后 G4 全量重跑（禁止只跑改动部分）
  │
G6 门禁判定（Lead 按清单逐项打勾，贴证据链接）
  │
G7 人类发布审批                          ← 审批点 2（唯一发布门禁）
  │
G8 沉淀（Spec/决策/验证/审查归档，回填 knowledge base）
```

## 4. 门禁清单（每阶段必须逐项给出证据）

- [ ] `./mvnw clean compile` 通过（回显入证）
- [ ] `./mvnw test` 通过（测试数、失败数 = 0；回显入证）
- [ ] `./mvnw verify` 通过（无 `-DskipTests`；回显入证）
- [ ] `./mvnw clean package` 产物存在
- [ ] `ai-service` 独立构建（自 M2 起）
- [ ] 每个新增 public 方法有对应测试
- [ ] 事务/并发/SQL/降级改动有集成测试（真实中间件）
- [ ] 新增/修改 SQL 附 `EXPLAIN`（数据量、索引命中、是否全表扫描）
- [ ] 红线自查 RED-01～07 逐条「未触碰」或「已人工审批」
- [ ] `git diff` 已审查；无 `-DskipTests`、无硬编码密钥、无空 catch、无 `BeanUtils.copyProperties`、无 `javax.*`
- [ ] 契约回填：`Implements.md` / `docs/openapi/v1.yaml` / PRD / FE Spec 与本次实现一致（G8 沉淀项）
- [ ] 未验证项 / 红色门禁项显式登记（禁止静默放过）

## 5. 证据格式（不接受自述）

```text
$ <命令原文>
<原始回显，保留错误行与总结行>
[exit code: N]
```

- 测试证据必须含：测试类/方法名、总数、通过/失败/跳过数。
- 证据文件由**验证 Agent** 写；编码 Agent 的自测单独放 `docs/evidence/self-<阶段>.md`，不得混用。

## 6. 失败处理

1. 验证失败 → 打回编码 Agent，修完 **G4 全量重跑**。
2. 审查发现问题 → 按严重度：阻断项必须修；建议项可转入下一阶段待办（需人类确认）。
3. 越过红线的改动 → **立即停止**，人工审批后才可继续。
4. 环境缺失导致的红色门禁（如无 Docker）→ 显式登记，不视为通过。

## 7. 已知例外

| 例外 | 影响 | 处置 |
| --- | --- | --- |
| 本机无 Docker | `./mvnw verify` 的 Testcontainers 链路不可执行 | D-01：集成测试先跑本地真实 MySQL 8；容器链路保留代码，最终补跑（红色门禁项，已登记） |
| Redis 7.x 未就绪 | 交付基线复核 | **已由 D-04 缓解**：开发/测试用本机 Redis 3.2.100；M4 前必须用 7.x 复跑 |
| Maven 本地仓库在工作区外 + Schannel TLS 受限 | M2 首次依赖下载受阻 | ✅ **已解决（2026-12-02）**：用户开放 `danger-full-access`；M2 依赖已预取缓存（见 `docs/00-environment.md` §6.1） |

## 8. 阶段状态

| 阶段 | Spec | 计划 | 编码 | 验证 | 审查 | 人类审批 | 状态 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| M0 底座 | `docs/spec/M0-core.md` v0.3 | `docs/plan/M0-tdd.md` | ✅ 完成（12 commits，HEAD `3e445e7`，60 tests） | ✅ G4 R3 PASS（60 tests） | ✅ G5 R3 终审：接受 D-M0-10 残余后可进审批 | ✅ G7 已批准发布（2026-11-30，接受 D-M0-10 残余） | ✅ 已发布 |
| M1 业务闭环 | `docs/spec/M1-business.md` | `docs/plan/M1-tdd.md` | ✅ 完成（后端 202 tests） | ✅ G4 R3 PASS WITH RISKS（202 tests） | ✅ G5 R3 APPROVE WITH FINDINGS（无代码 blocking） | ✅ G7 已批准发布（2026-12-01，接受 A-1～A-6） | ✅ 已发布 |
| M1.5 前端（Web） | `docs/spec/FE-mvp.md` | `docs/plan/FE-tdd.md` | ✅ F1–F9 完成（185 tests，生产构建无 mock-pay） | ✅ 随 M1 G4 | ✅ 随 M1 G5 | ✅ 随 M1 G7（2026-12-01） | ✅ 已发布 |
| M1.6 资料/权限/文件 | `docs/spec/M1.6-profile-role-upload.md` | `docs/plan/M1.6-tdd.md` | ✅ 后端+前端完成（202 tests / 233 tests，OSS 真实上传） | ✅ 随 M1 G4 | ✅ 随 M1 G5 | ✅ 随 M1 G7 发布（2026-12-01，接受 A-1～A-6） | ✅ 已发布 |
| M1.7 学习模块 | `docs/spec/M1.7-learning.md` | `docs/plan/M1.7-tdd.md` | ✅ 后端 47 类/234 tests + 前端 44 文件/299 tests（E2E 20/20） | ✅ G4 R3 PASS WITH RISKS | ✅ G5 复审通过 | ✅ **G7 已发布**（2026-12-01，接受 A-L1～A-L12） | ✅ 已发布 |
| M1.8 教师学习管理 | `docs/spec/M1.8-teacher-learning.md` v0.2 | `docs/plan/M1.8-tdd.md` | ✅ 后端 58 类/322 tests + 前端 52 文件/347 tests（G4 r2 独立复跑 3 次一致；E2E smoke 51/51） | ✅ **G4 r2 PASS WITH RISKS**（`M1.8-g4-verification-r2.md`） | ✅ **G5 r2 APPROVE WITH FINDINGS**（BLK 5/5 闭环、MAJ 7/8、0 新增 blocking/major；`M1.8-review-r2.md`） | ✅ **G7 已批准（2026-12-05 补签）**：接受 A-1～A-10 与 D-L-18～22，跳过记录转追认 | ✅ **已发布**（交付包 `M1.8-20261205`） |
| M2 AI 答疑 | `docs/spec/M2-ai-chat.md` v0.2 · 评测 `docs/spec/M2-eval-set.md` | `docs/plan/M2-tdd.md` v0.2（T2.0–T2.17） | ✅ 编码完成（T2.0–T2.14）：ai-service **256 tests**、业务 **459 tests**、前端 **404 tests** 全绿；评测 Round 6 P 引用 100%/无引用 0%/N 兜底 100%；E2E 5/5 | ✅ **G4 r2 PASS WITH RISKS**（`M2-g4-verification-r2.md`） | ✅ **G5 r2 APPROVE WITH FINDINGS**（0 blocking/0 新 major；`M2-review-r2.md`） | ✅ **G7 已批准（2026-12-05）**：接受 M2-g7-checklist A–D 风险（语料/P 集抽检后续补做，FAQ 口径后续确认） | ✅ **已发布**（交付包 `M1.8-20261205`） |
| M3 推荐与运营 | `docs/spec/M3-recommend.md` v0.2（G1 已批准；v0.2 为 G5 修复回填） | `docs/plan/M3-tdd.md` v0.1（T3.0–T3.14） | ✅ **编码+E2E 完成**：T3.0–T3.11；业务 **622**（M4 当前）/ ai-service **319** / 前端 **491** tests；M3 E2E **8/8** | ✅ **G4 r2 PASS WITH RISKS**（`M3-g4-verification-r2.md`） | ✅ **G5 r2 APPROVE WITH FINDINGS**（r1 2 major 闭环、NEW-MAJ-01 已修、NEW-MAJ-02 已回填；`M3-review-r2.md`） | ✅ G1 已批准（2026-12-04）；✅ **G7 已批准（2026-12-05）**（接受 M3-g7-checklist A–E） | ✅ **已发布**（交付包 `M1.8-20261205`） |
| M4 硬化答辩 | `docs/spec/M4-hardening.md` v0.1（G1 已批准） | `docs/plan/M4-tdd.md` v0.1（T4.0–T4.14） | ✅ **实施完成**：T4.1/4/6/7/8/9/10/11（四个交付包/安全/压测/演练/Playwright 5/5/测试卫生/可观测/演示答辩）；业务 **622** / ai **319** / 前端 491；T4.2/3/5 环境红门禁接受 | ✅ **G4 PASS WITH RISKS**（`M4-g4-verification.md`） | ✅ **G5 r2 APPROVE WITH FINDINGS**（r1 5 major + r2 3 major 均闭环；`M4-review-r2.md`） | ✅ G1（2026-12-05）；M1.8/M2/M3 G7 已批准 | ✅ **G6 门禁通过**（`M4-gate.md`），⏳ **G7 人类发布审批**（`M4-g7-checklist.md`） |






















