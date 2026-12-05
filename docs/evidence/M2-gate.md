# M2 AI 答疑可信 — 门禁记录（G6）

> 基线：代码 **HEAD `a3d6e7b`**（G5 修复轮后；G4 r2/G5 r2 均在此基线上完成）；日期 2026-12-03；记录人 Lead。
> 依据：`docs/01-process.md` §4 门禁清单、`AGENTS.md` §7/§8、`docs/spec/M2-ai-chat.md` v0.2（G1 已批准）。
> **结论：G6 门禁通过，建议提交 G7 人类发布审批；G7 前须完成人工抽检与风险书面接受（见 §6 / `M2-g7-checklist.md`）。**

## 1. 机械门禁清单

| # | 门禁项 | 判定 | 证据 |
| --- | --- | --- | --- |
| 1 | `./mvnw clean compile` | ✅ BUILD SUCCESS | G4 r2 §1 |
| 2 | `./mvnw test` | ✅ **459 tests，0 fail / 0 error / 0 skip**（73 类） | G4 r2 §2 |
| 3 | `./mvnw verify` | ✅ BUILD SUCCESS（与 test 同套，真实 MySQL/Redis） | G4 r2 §2 |
| 4 | `./mvnw clean package` | ✅ jar 60.31 MB | G4 r2 §2 |
| 5 | `cd ai-service && ./mvnw clean verify` | ✅ **256 tests，0/0/0**，BUILD SUCCESS，jar 95.57 MB | G4 r2 §3 |
| 6 | 前端 `type-check / test / build` | ✅ type-check 0 错误；**55 files / 404 tests**；build OK（gzip 350.35 kB，mock-pay 0） | G4 r2 §4 |
| 7 | 新增 public 方法单测；事务/并发/SQL/AI 降级集成测试 | ✅ 各任务均含真实中间件集成测试；无 mock 核心/无 skip | G4 r2 §7；G5 r2 §5 |
| 8 | 新增/修改 SQL 附 `EXPLAIN` | ✅ 检索 HNSW、students 分页（V9）、文档分页、FAQ、软删、V10/V11 迁移等均落盘 | `self-M2-T2.14-fix.md`、`self-M2-T2.11-T2.12.md`、G4 r2 |
| 9 | 红线 RED-01~07 | ✅ 未触碰；ai-service 不连业务 MySQL；无硬编码密钥；无 synchronized 远程调用 | G4 r2 §8；G5 r2 §6 |
| 10 | `git diff` 已审查；无 `-DskipTests`/`@Disabled`/H2/空 catch/`BeanUtils.copyProperties`/`javax.*` | ✅ 扫描 0 命中 | G4 r2 §8 |
| 11 | 契约回填（Implements/OpenAPI/PRD/FE/流程） | ✅ `Implements.md` v1.4、`docs/openapi/v1.yaml` **v1.4.0（45 路径/53 操作）**、`OpenApiConsistencyTest` 通过；契约文字与历史证据的少量漂移列入 G8 | G4 r2 §8；G5 r2 §6 |
| 12 | M2 质量门禁（T2.14） | ✅ **P 引用命中 100%（74/74）、P 无引用 0%、N 兜底 100%（26/26）**（Round 6 独立复跑） | G4 r2 §5；`M2-eval-report.md` |
| 13 | 降级/E2E 可执行 | ✅ E2E **5/5 PASS**（正常引用、低置信兜底、停 ai-service 后 AI_BUSY+热门课程、主站 200、恢复） | G4 r2 §6；`M2-e2e.md` |
| 14 | 工作区干净/无密钥 | ✅ `git status` 仅证据文件；跟踪文件无 `sk-*`/密码 | G4 r2 §8 |
| 15 | 人工事项显式登记（禁止静默放过） | ✅ 语料/P 集抽检、FAQ 口径、异步同步 SLO、V11 迁移等列入 G7（§6） | 本文件；`M2-g7-checklist.md` |

## 2. 独立验证/审查历史

| 轮次 | 基线 | 角色 | 结论 | 产物 |
| --- | --- | --- | --- | --- |
| G4 r1 | `0462fe2` | 独立验证 | PASS WITH RISKS（449/247/399；Round 4 100%/0%/100%；E2E 5/5） | `M2-g4-verification.md` |
| G5 r1 | `0462fe2` | 独立审查 | APPROVE WITH FINDINGS（0 blocking / 6 major） | `M2-review.md` |
| G5 修复轮 | `a3d6e7b` | 修复 Agent | MAJ-01/02/03/05/06 修复；MAJ-04 部分（人工抽检待做） | `self-M2-G5-fix.md`、`self-M2-G5-fix-business.md` |
| **G4 r2** | `a3d6e7b` | 独立验证 | **PASS WITH RISKS**（459/256/404；Round 6 100%/0%/100%；E2E 5/5；修复抽查全绿） | `M2-g4-verification-r2.md` |
| **G5 r2** | `a3d6e7b` | 独立复审 | **APPROVE WITH FINDINGS**（0 blocking / 0 新 major；5/6 major 代码侧闭环，MAJ-04 人工事项未完成；7 minor） | `M2-review-r2.md` |

## 3. G5 r1 major 闭环

| 编号 | 状态 | 证据 |
| --- | --- | --- |
| MAJ-01 咨询意图过拟合 | ✅ 主体修复（评分规则；未见正例 28/28、技术负例 0/26、N 26/26、P 0/74）；**残余风险转 G7 接受** | `self-M2-G5-fix.md`；G5 r2 §3 |
| MAJ-02 删除后无法重入 | ✅ 修复：新建 documentId；V11 生成列唯一索引保留历史；迁移/回滚风险转 G7 | `self-M2-G5-fix-business.md`；G5 r2 |
| MAJ-03 同步钩子阻塞 | ✅ 修复：AFTER_COMMIT 异步派发 + 有界超时；尽力 SLO/无 outbox 转 G7 接受 | 同上 |
| MAJ-04 评测门禁前提 | ⏳ **部分**：strict/per-course 指标已补；**语料 6 篇 + P 集 30 条人工抽检仍待人类**（G7 阻塞项） | `M2-g7-checklist.md` |
| MAJ-05 前端超时 15s | ✅ 修复：AI 请求 timeout 30s + 超时文案（前端 404 tests） | `self-M2-T2.13.md` 追加 |
| MAJ-06 缓存跨课程 | ✅ 修复：scopeHash 缓存 key；测试覆盖不同可访问范围不共享 | `self-M2-G5-fix.md` |

## 4. 测试/质量汇总

| 项 | 结果 |
| --- | --- |
| 业务单体 | **459 tests**（73 类），0 fail/0 error/0 skip；jar 60.31 MB |
| ai-service | **256 tests**（43 类），0/0/0；jar 95.57 MB |
| 前端 | **55 files / 404 tests**；type-check/build 绿 |
| 真实评测（Round 6，独立） | P 引用 **100%（74/74）**、P 无引用 **0%**、N 兜底 **100%（26/26）**、strict **100%**；P95 **11.4s**（最长 14.7s） |
| E2E | **5/5 PASS**（默认配置，无环境变量覆盖；18080/8081 已释放，8080 未触碰） |
| 语料/seed | 6 文档 ACTIVE / 63 chunk（11/10/10/10/12/10）/ version=1；幂等重放同 taskId |
| OpenAPI | v1.4.0，45 路径/53 操作；`OpenApiConsistencyTest` 通过 |

## 5. 残余风险（转入 G7/G8/M4）

1. P95 ≈11.4s（最长 14.7s），未达原型 <3s；前端超时已调 30s；
2. FAQ 库为空 → N 集走 `NONE` 兜底（FAQ 9 条口径待确认）；
3. 咨询意图规则为评分/关键词（未见集自拟；灰区误判 6/30，其中 2 条明确技术误判；新表述需回归）；
4. 异步同步 SLO 为尽力语义，无 outbox/重试；V11 迁移在 MySQL 8 大表需变更窗口，回滚方案见 G5 r2；
5. G5 r2 新 minor：异步同 key 无保序（默认 2 线程）、重入丢 `freePreview/sortOrder`、同步丢弃无指标等，转后续；
6. 真实 OSS 视频/上传 E2E 未做（seed 用本地文件服务）、Docker/Testcontainers 红色门禁延续；
7. M1.8 G7 跳过后的发布追认（A-1～A-10、D-L-18～22）仍未完成。

## 6. G7 人类审批清单（详见 `M2-g7-checklist.md`）

| # | 事项 | 要求 |
| --- | --- | --- |
| A | 语料 6 篇抽检 | 逐篇确认无错误知识/虚构承诺；有修改则重 seed + 重跑评测 |
| B | P 集 30 条抽样抽检 | 确认问题/期望引用合理（清单已抽样 30 条） |
| C | FAQ 9 条运营口径 | 确认后 `enabled=true` 入库并复跑 N 集（可提升 FAQ 兜底体验） |
| D | 风险书面接受 | D1 咨询规则残余、D2 异步同步尽力 SLO、D3 V11 迁移/回滚、D4 慢回答体验、D5 P95/FAQ 空库/OSS/Testcontainers、D6 M1.8 与 D-M2-10/11/12 追认、D7 G5 r2 minors 转后续 |
| E | 新对话多轮/SSE | P1 不做（已登记 D-M2-08），G7 确认范围不变 |

## 7. G7 发布审批（唯一发布门禁）

- ☐ **批准 M2 AI 答疑发布**，并接受 §6 全部事项
- ☐ 不批准，要求先处理：______________________
- 审批人 / 日期：
- 意见：

> 本记录不替人类做发布决定；G4 r2/G5 r2 证据与残余风险已列全，G7 结论由人类填写。


---

## G7 审批记录（2026-12-05）

- 用户批准 M2 发布，接受 M2-g7-checklist A–D 全部风险项；语料 6 篇/P 集 30 条人工抽检与 FAQ 9 条口径作为后续运营事项继续跟进（不阻塞发布）。

