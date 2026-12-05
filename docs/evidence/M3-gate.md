# M3 推荐与运营可信 — 门禁记录（G6）

> 基线：G5 r2 修复后代码 **HEAD `c8a9773`**（异步解释缓存 + 慢调用阈值校准；G4 r2/G5 r2 均基于 `32da501`，阈值校准为随后配置修复，测试/E2E 已在该修复上复跑）；日期 2026-12-04；记录人 Lead。
> 依据：`docs/01-process.md` §4 门禁清单、`AGENTS.md` §7/§8、`docs/spec/M3-recommend.md` v0.2（G1 已批准、v0.2 为 G5 修复回填，待 G7 追认）。
> **结论：G6 门禁通过，建议提交 G7 人类发布审批；M3 P0 已全部实现，P1（教师答疑/NDCG 报表）显式押后。**

## 1. 机械门禁清单

| # | 门禁项 | 判定 | 证据 |
| --- | --- | --- | --- |
| 1 | 业务 `clean compile` / `test` / `verify` / `clean package` | ✅ 全 BUILD SUCCESS；**558 tests，0 fail / 0 error / 0 skip**（89 类） | G4 r2 §2；`docs/evidence/M3-g4-verification-r2.md` |
| 2 | `cd ai-service && ./mvnw clean verify` | ✅ **319 tests，0/0/0**（54 类） | G4 r2 §3 |
| 3 | 前端 `type-check` / `test` / `build` | ✅ **63 files / 491 tests**；build OK，mock-pay 0 | G4 r2 §4 |
| 4 | M3 E2E | ✅ **8/8 PASS**（冷启动/行为/异步解释/埋点幂等/质量台/FAQ 闭环/AI 停机降级/权限）；端口 18080/18081，8080/8081 未触碰 | `docs/evidence/M3-e2e.md`（G5 r2 修复轮刷新） |
| 5 | 新增 public 方法单测；事务/并发/SQL/AI 降级集成测试 | ✅ 推荐打分/重排/事件/质量台/管理端均有真实 MySQL/Redis/PG 集成测试；无 skip | G4 r2 §5；G5 r2 §5 |
| 6 | 新增/修改 SQL 附 `EXPLAIN` | ✅ 候选查询（无 filesort）、事件唯一索引、质量低置信分页/统计、V12 迁移 | `self-M3-backend-recommend.md`、`self-M3-backend-quality.md` |
| 7 | 推荐/学习边界 | ✅ 推荐只经 `user/api`、`course/api`、`learning/api` 读；学习写链路不调用推荐/AI；无跨模块 Mapper/Entity | G5 r2 §2 |
| 8 | AI 降级可执行 | ✅ 主响应不等待 LLM（实测首次 83–123ms）；异步解释缓存二次命中 `explainAvailable=true`；CB OPEN 跳过 AI；AI 停机推荐仍返回规则结果 | G4 r2 §6；G5 r2 §3 |
| 9 | 契约回填 | ✅ `Implements.md` **v1.5.2**、`docs/openapi/v1.yaml` **v1.5.2**（推荐/事件/质量台 6 路径；内部 rerank 不进 OpenAPI）；`OpenApiConsistencyTest` 通过 | G4 r2 §7 |
| 10 | 红线 RED-01~07 | ✅ 未触碰；RED-04 order 源码/迁移无 diff；无 MQ/Nacos；无硬编码密钥；无 synchronized 远程调用 | G5 r2 §6 |
| 11 | `git diff` 已审查；无 `-DskipTests`/`@Disabled`/H2/空 catch/`BeanUtils.copyProperties`/`javax.*` | ✅ 扫描 0 命中 | G4 r2 §8 |
| 12 | 工作区/密钥卫生 | ✅ 跟踪文件无 `sk-*`/密码；8080/8081 用户实例未触碰 | G4 r2 §9 |
| 13 | 人工事项显式登记 | ✅ 首次无解释 UX、候选池召回、质量指标近似、埋点可丢、端口/环境、M2 G7 补签等列入 G7 | 本文件 §6；`M3-g7-checklist.md` |

## 2. 独立验证/审查历史

| 轮次 | 基线 | 角色 | 结论 | 产物 |
| --- | --- | --- | --- | --- |
| G4 r1 | `771973a` | 独立验证 | PASS WITH RISKS（542/316/491；E2E 8/8；无 blocking） | `M3-g4-verification.md` |
| G5 r1 | `771973a` | 独立审查 | APPROVE WITH FINDINGS（0 blocking / 2 major：重排解释不可用、CB 对慢成功无效） | `M3-review.md` |
| G5 修复 | `32da501` | 修复轮 | 异步解释缓存（D-M3-11）+ CB 慢调用；业务 558 / ai 319；E2E 8/8 | `self-M3-g5-fix.md` |
| **G4 r2** | `32da501` | 独立验证 | **PASS WITH RISKS**（无 blocking；G4-01 为 M1.8 测试库残留误报；异步 E2E-C 首次 83ms/二次 35ms 命中） | `M3-g4-verification-r2.md` |
| **G5 r2** | `32da501` | 独立审查 | **APPROVE WITH FINDINGS**（0 blocking；r1 2 major 闭环；2 new major：阈值校准、Spec/Plan 旧语义 → 均已处理） | `M3-review-r2.md` |
| 阈值校准 | `c8a9773` | 修复轮 | 业务 3000ms / ai 4000ms；业务 558 / ai 319；E2E 8/8（C 首次 123ms false，二次 33ms true） | `self-M3-g5-fix.md` §7；`M3-e2e.md` |

## 3. G5 r1/r2 major 闭环

| 编号 | 状态 | 证据 |
| --- | --- | --- |
| MAJ-01 重排解释不可用 | ✅ 闭环：主响应不等待 LLM，Redis 解释缓存（300s TTL + SETNX 10s），后台 3000ms 异步；二次命中 `explainAvailable=true` | `self-M3-g5-fix.md`；G4 r2 §6 |
| MAJ-02 熔断对慢成功无效 | ✅ 闭环：业务 CB 慢调用 1200→**3000ms**、ai-service rerank 1200→**4000ms**；慢成功/超时开闸测试；CB OPEN 跳过 AI | `self-M3-g5-fix.md` §7 |
| NEW-MAJ-01 阈值低于真实延迟 | ✅ 闭环：同上（3000/4000ms > 实测 1.8–2.2s），E2E 真实 rerank 不再误判慢调用 | `self-M3-g5-fix.md` §7 |
| NEW-MAJ-02 Spec/Plan 旧语义 | ✅ 闭环：M3 Spec **v0.2** + Plan 已回填异步语义/AC-M3-04；D-M3-11 已登记 | `M3-recommend.md` v0.2；`M3-tdd.md` |

> G5 r2 剩余 minor 已登记（E2E 断言允许降级、EXPLAIN 为强制计划、recommend 缺 ArchUnit 规则、新接口未限流、事件可丢、质量指标近似、`marked` P1 等），转 M4/G8 或 G7 接受。

## 4. 测试/质量汇总

| 项 | 结果 |
| --- | --- |
| 业务单体 | **558 tests**（0 fail/0 skip）；jar 60.4 MB |
| ai-service | **319 tests**（0/0/0）；jar 95.6 MB |
| 前端 | **63 files / 491 tests**；type-check/build 绿 |
| M3 E2E | **8/8 PASS**；E2E-C 首次 ~123ms `explainAvailable=false`，后台 ~1.8s 写缓存，二次 ~33ms `explainAvailable=true` |
| 推荐质量 | 冷启动/行为场景均返回非空、reason/reasonType 合法、排除已开通/当前/下架；无候选空数组不 5xx |
| 质量台 | 低置信列表/分页/筛选真实数据；指标六字段 + note 口径；OPERATOR/ADMIN 权限、STUDENT 403 |
| FAQ 闭环 | 低置信 → 加入 FAQ → 兜底返回 FAQ → 列表可见 → 删除后消失 |
| 埋点 | 同 eventId 重复提交 accepted/duplicated 正确、MySQL 仅 1 行 |
| 契约 | Implements/OpenAPI v1.5.2；OpenApiConsistencyTest 通过 |

## 5. 残余风险（G7/G8/M4）

1. **首次请求无 AI 解释**（异步缓存固有，二次请求才有；G7 接受）；
2. **候选池 top-N 局限**：冷启动候选来自热门 Top-N，标签匹配课程可能不在池内（P0 接受，后续可扩候选池/分页扫描）；
3. **质量台指标为近似口径**（chatTotal 自启动累计、noCitationCount=0、p95 直方图近似、circuitOpenCount 采样），前端已提示，G7 接受；
4. **埋点写失败可丢少量事件**（无 MQ，D-M3-05 已登记）；
5. **在途 DashScope 调用不可取消**（仅移出主响应，靠有界队列/预算/read timeout/CB 收敛）；
6. **端口环境**：8080/8081 被用户 IntelliJ 实例占用，E2E 用 18080/18081；证据已注明；
7. **G4-01**：M1.8 `TeacherLearningApiContractTest` 真实 MySQL 残留用户导致偶发唯一键冲突（本轮 4 次全量未复现；非 M3，M4 测试库清理/UUID 化）；
8. **M2 G7 未签**、M1.8 G7 延后追认；M2/M1.8 交付包未生成；
9. **P1 未做**：教师答疑/审核状态机（D-M3-08）、NDCG/CTR 报表、推荐后台调参；
10. **演示数据**：冷启动测试用户 FROZEN、`low_confidence_queries` 只增、测试 FAQ/事件已清理；演示前可按需重置。

## 6. G7 人类审批清单（详见 `M3-g7-checklist.md`）

| # | 事项 | 要求 |
| --- | --- | --- |
| A | 推荐功能抽检 | 课程中心/详情/学习场景返回合理、理由可解释、无已购/下架；冷启动与行为场景各抽 3 条 |
| B | 异步解释 UX 接受 | 首次无解释（`explainAvailable=false`），二次请求命中（TTL 300s）；后台 ~2s；G7 接受该体验 |
| C | 管理端抽检 | 质量台指标/口径提示、低置信列表、加入 FAQ、FAQ CRUD 可用；权限正确 |
| D | 指标/埋点口径接受 | 质量指标近似、埋点可丢、事件 accepted/duplicated 语义 |
| E | 环境/遗留接受 | 端口占用、G4-01、测试数据残留、候选池 top-N、在途取消、P1 押后 |
| F | 决策追认 | D-M3-11（异步解释）、M3 Spec v0.2、D-M3-08（教师答疑 P1）；**M2 G7 补签**；M1.8 发布追认 |
| G | 发布范围 | M3 P0 发布；P1（教师答疑、NDCG 报表）不阻塞 |

## 7. G7 发布审批（唯一发布门禁）

- ☐ **批准 M3 推荐与运营发布**，并接受 §6 全部事项
- ☐ 不批准，要求先处理：______________________
- 审批人 / 日期：
- 意见：

> 本记录不替人类做发布决定；G4 r2/G5 r2/fix 证据与残余风险已列全，G7 结论由人类填写。


---

## G7 审批记录（2026-12-05）

- 用户批准 M3 发布，接受 M3-g7-checklist A–E 全部风险项（首次无解释异步 UX、候选池 top-N、质量指标近似、埋点可丢、环境红门禁、D-M3-11）。

