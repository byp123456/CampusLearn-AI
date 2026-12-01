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
| 接口契约 | `Implements.md` + `docs/openapi/v1.yaml` | 字段级单一事实源（OpenAPI 随 M1 落地） |
| 接口契约草案（未编码模块） | `docs/openapi/*-draft.yaml`（当前：`learning-v1.2-draft.yaml`） | **不得并入 `v1.yaml`**：`OpenApiConsistencyTest` 对 yaml 与实际路由双向校验，未编码时并入会红测；实现落地时合并并删除草案 |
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
| 本机无 Docker | `./mvnw verify` 的 Testcontainers 链路不可执行 | D-01：集成测试先跑本地真实 MySQL 8；容器链路保留代码，最终补跑 |
| Redis 7.x 未就绪 | M1 会话/缓存相关验证阻塞 | M0 不依赖；M1 前必须提供 7.x 实例 |
| PostgreSQL + pgvector 未安装 | M2 AI 检索验证阻塞 | M2 前必须提供独立 PG 实例（RED-02） |

## 8. 阶段状态

| 阶段 | Spec | 计划 | 编码 | 验证 | 审查 | 人类审批 | 状态 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| M0 底座 | `docs/spec/M0-core.md` v0.3 | `docs/plan/M0-tdd.md` | ✅ 完成（12 commits，HEAD `3e445e7`，60 tests） | ✅ G4 R3 PASS（60 tests，HEAD `3e445e7`） | ✅ G5 R3 终审：接受 D-M0-10 残余后可进审批 | ✅ 人类 G7 已批准发布（2026-11-30，接受 D-M0-10 残余） | **已发布，进入 M1** |
| M1 业务闭环 | `docs/spec/M1-business.md` | `docs/plan/M1-tdd.md` | 🚧 M1 后端（160 tests）与前端 F1–F9（185 tests）功能完成；限流/EXPLAIN/审计查询已补；剩余契约测试矩阵、OpenAPI、M1 独立验证与审查门禁 | - | - | ✅ 已批准（RED-04 D-M1-03 专项已批） | 进行中 |
| M1.5 前端（Web） | `docs/spec/FE-mvp.md` | `docs/plan/FE-tdd.md` | ✅ F1–F9 完成（185 tests，生产构建无 mock-pay） | - | - | ✅ 已批准 | 功能完成，待门禁 |
| M1.6 资料/权限/文件 | `docs/spec/M1.6-profile-role-upload.md` | `docs/plan/M1.6-tdd.md` | ✅ 后端+前端完成（202 tests / 233 tests，OSS 真实上传） | - | - | ✅ 用户已批准（2026-12-01） | ✅ **G7 已发布**（2026-12-01 用户批准，接受 A-1～A-6） |
| M1.7 学习模块 | `docs/spec/M1.7-learning.md` v0.1 | -（待 G1 审批后拆 TDD） | ⏸ **先不动代码**（用户 2026-12-01 要求：先文档与契约） | - | - | ⏳ 待人类审批（D-L-01～10 + 契约 §19） | 文档/契约草案阶段：`Implements.md` §19 + OpenAPI 草案 + PRD/AGENTS/TECH_STACK 已修订 |
| M2 AI 答疑 | - | - | - | - | - | - | 未开始 |
| M3 推荐与运营 | - | - | - | - | - | - | 未开始 |
| M4 硬化 | - | - | - | - | - | - | 未开始 |
















