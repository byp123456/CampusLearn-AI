# M1（含 M1.5 前端 / M1.6 资料·角色·上传）— 独立审查记录（G5）

> **最终复审 · 轮次 3**｜审查人：独立审查 Agent（G5，与编码 Agent 无共享上下文）
> 复审时间：2026-12-01 19:10（Asia/Shanghai）
> 复审对象：**HEAD `5a66401`**（`[AI] fix: resolve g5 round2 narrow block`）；提交链 `9a918ba → 2320cc6 → 4bc549f → 5a66401`
> 工作区：`git status` 仅 `docs/reviews/M1-review.md` 为 modified（本文件）；**未修改任何源码/配置/测试/前端/迁移文件；未 commit**。
> 复审依据：`AGENTS.md`、`docs/01-process.md`、`Implements.md` v1.1、M1/M1.6/FE spec、`docs/decisions.md`、`docs/plan/M1-tdd.md`、`docs/evidence/*`（G4 报告/门禁记录/EXPLAIN）、`logs/r2-*`（G4 复跑日志，gitignored）。
> 复审方式：只读审查 `4bc549f..5a66401` 增量 diff（9 files, +107/−17）；**独立执行后端全量测试**（见 §5）；未启动长驻服务。
> **并发证据**：审查收尾时 **G4 轮次 3 复验报告正在落盘**（`docs/evidence/M1-verification.md` 工作区版已更新为“复验轮次 3 / 最终轮”，验证对象 `5a66401`，结论 **PASS WITH RISKS**：N-01 专项 8 项 E2E、N-03 >20MB→400/1001、202 tests、前端零改动；该文件**尚未提交**）。本审查以其工作区内容为参考，最终以提交入库版本为准。
> 历史记录：轮次 1 全文（329 行）见 git 提交 `2320cc6` 内 `docs/reviews/M1-review.md`；轮次 2 详细记录为工作区版本（未单独入库），其全部 finding 编号、证据与修复建议已并入本文件 §4；本文件为最终版。

---

## 0. 结论速览

**发布建议：APPROVE WITH FINDINGS。**

- 轮次 2 的窄口径 3 项阻断（**N-01** 写接口陈旧缓存、**N-03** 413 vs 400 契约冲突、**N-11** D-M1-21 措辞矛盾）**均已修复/对齐**，逐项核验见 §2，无新 blocking。
- 独立复跑后端全量测试：**202 tests / 0 fail / 0 error / 0 skip，BUILD SUCCESS**（见 §5）。
- G4 复验轮次 2 已落盘 PASS WITH RISKS（`4bc549f`）；**G4 轮次 3 已对 `5a66401` 完成增量复验**（工作区报告：N-01 专项 8 项 E2E 全部通过、N-03 >20MB→400/1001、202 tests，结论 PASS WITH RISKS，待提交）；G4 的 R-1/R-2/R-3①/R-4 已由 `4bc549f` 修复（§3）。
- **G7 前需人类书面接受/追认** 5 类残余 + 1 项入库/簿记动作（§8）；其中“契约矩阵抽样/OpenAPI 深度”“decisions 追认”“Testcontainers/Redis 7.x/浏览器 E2E 红色门禁”“开发库清理与密钥轮换”均已在 `docs/evidence/M1-gate.md` 列出，但门禁记录的 G7 勾选项未覆盖全部（N-19），需补齐。

> 若人类不接受 §8 中的 A-2（契约矩阵抽样/OpenAPI 深度）与 A-3（决策追认），或拒绝 §8-A-6 的证据入库/门禁记录更新，则本轮结论应降为 **BLOCK**。

---

## 1. 复审范围（本轮增量）

| 文件 | 变更 | 针对 finding |
| --- | --- | --- |
| `common/exception/GlobalExceptionHandler.java` | 上传超限由 413 改为 `ErrorCode.PARAM_INVALID.getHttpStatus()`（400） | N-03 |
| `course/service/CourseQueryService.java` | 抽出 `loadDetailFromDb`；新增 `detailFresh()` 绕过缓存；`detail()` 缓存逻辑等价重构 | N-01 |
| `course/service/CourseCommandService.java` | create/update/changeStatus 三处写响应改用 `detailFresh()`；缓存失效仍为 afterCommit | N-01 |
| `GlobalExceptionHandlerTest.java` | 断言 400/1001（原 413） | N-03 |
| `CourseQueryServiceTest.java` | 新增 `detailFreshShouldBypassCacheAndReturnDbValue` | N-01 |
| `CourseCommandServiceTest.java` | stub 由 `detail()` 改 `detailFresh()` | N-01 |
| `docs/decisions.md` | D-M1-21 措辞与 D-M1-08 对齐 | N-11 |
| `docs/openapi/v1.yaml` | 上传响应移除 `413`，并入 `400` 描述 | N-03 |
| `docs/evidence/M1-gate.md` | 更新 G4/G5 状态与 G7 裁定项清单 | 门禁记录 |

---

## 2. 轮次 2 窄口径阻断复核

### 2.1 N-01 写接口陈旧缓存 — ✅ 已修复（无新一致性问题）

- **实现核验**：`CourseQueryService.java:111-118` `detailFresh()` 直接调用 `loadDetailFromDb()`（`:115-131`），**不读 `getDetail`、不写 `putDetail`**；`detail()`（`:96-110`）仅为 GET 路径保留 cache-aside，重构后缓存 put 条件由 `detail.status()`（字符串）判定，与原先枚举判定等价，无 NPE/行为变化。
- **调用点核验**：`CourseCommandService.java:69`（create）、`:95`（update）、`:120`（changeStatus）全部改用 `detailFresh`；缓存失效仍在事务提交后（`:94`, `:119` afterCommit）。
- **语义推演**：写响应在事务内由同一数据库连接读取（可见自身未提交变更）→ 返回新值；提交后 afterCommit 删除旧缓存 → 后续 GET 回源 DB 重建新缓存；**不存在“响应陈旧”路径**。`create` 不再预写缓存，新 id 无陈旧风险（仅少了 1 次预热，无一致性问题）。提交后→afterCommit 之间的并发 GET 仍可能读到旧缓存的极小窗口，与缓存失效通用语义一致，可接受（非新增缺陷）。
- **测试核验**：`CourseQueryServiceTest.java:120-131` 断言 `detailFresh` 返回 DB 值且 `courseCache` 从未 `getDetail/putDetail`；`CourseCommandServiceTest` 三处 stub 已改 `detailFresh`。**我在全量复跑中确认这两个用例实际执行且通过**（surefire 报告含 `detailFreshShouldBypassCacheAndReturnDbValue`）。
- **残余（原 N-21）**：仓库内回归覆盖仍为 mock 单测；但 **G4 轮次 3 已补做 8 项专项 E2E**（缓存预热 → `PUT/PATCH` 响应为 fresh、随后 `GET` 为新值、下架可见性未被缓存污染、0 unhandled/0 5xx），该验证层缺口已由 G4 关闭。

### 2.2 N-03 上传超限状态码 — ✅ 已修复（契约/AC/OpenAPI 三方一致）

- `GlobalExceptionHandler.java:241-249`：`MaxUploadSizeExceededException` → `ErrorCode.PARAM_INVALID.getHttpStatus()`（**400/1001**），与 `Implements.md:720`（1001↔400）及 `docs/spec/M1.6-profile-role-upload.md:39`（AC-F16：400/1001）一致。
- `docs/openapi/v1.yaml:81`：已移除 `413`，`400` 描述并入“超过限制”，与实现一致。
- `GlobalExceptionHandlerTest.java:102-107` 断言 `status().isBadRequest()` + code 1001（测试已随实现改名）；全量复跑通过。
- **残余（原 N-18，已由 G4 轮次 3 关闭）**：G4 轮次 3 已实测 >20MB → **400/1001** 并更新报告；但其验证对象 `5a66401` 的报告仍在工作区、**尚未提交入库**（见 A-6）。

### 2.3 N-11 D-M1-21 措辞矛盾 — ✅ 已修复（文档层；余 G7 追认）

- `docs/decisions.md:63`：D-M1-21 已改为“Redis 远程副作用（会话吊销/缓存失效）一律事务提交后执行（AfterCommitRunner）；审计写仍与业务写同事务（D-M1-08，两者不矛盾）”，与实现（`AfterCommitRunner` + `OrderTxService.refund` 内审计）一致。
- D-M1-11..22 的“自我登记”属性仍需人类追认 —— 已列入 `docs/evidence/M1-gate.md:44`，但 G7 勾选项未覆盖（N-19）。

---

## 3. G4 复验轮次 2 遗留 R-1…R-4 复核（Lead 修复声明第 4 项）

| G4 残留 | 状态 | 证据 |
| --- | --- | --- |
| R-1 AC-M1-04 规格未同步 | ✅ 已修（`4bc549f`） | `docs/spec/M1-business.md:183` 已改为“旧 token 401/2001 + 重新登录 403/2003（D-M1-22）” |
| R-2 EXPLAIN Q6 结论不符 | ✅ 已修（`4bc549f`） | `docs/evidence/M1-explain.md:124` 已改为实际计划（`uk_orders_user_course_active` 前缀 + Sort 演进项） |
| R-3① OpenAPI 版本 3.0.3 | ✅ 已修（`4bc549f`） | `docs/openapi/v1.yaml:1` = `3.1.0`；**但 R-3 的②③（字段/必填/枚举一致性、状态码、样例）仍未达 T1.23 判据**（N-04，G7 接受项） |
| R-4 决策编号顺序 | ✅ 已修（`4bc549f`） | `docs/decisions.md:63-64` D-M1-21 在 D-M1-22 之前 |

---

## 4. 全部 finding 最终状态（保留编号）

> ✅ 已修复/闭合｜🟡 部分修复或转 G7 接受/知悉｜❌ 仍存在（低风险，转 M4/知悉）

### 4.1 轮次 1 Blocking / Major

| ID | 问题摘要 | 最终状态 | 说明 |
| --- | --- | --- | --- |
| S-01 | @PreAuthorize 拒绝→500 | ✅ | `GlobalExceptionHandler.java:234-239` →403/2002；G4 r2 7/7 越权 PASS |
| S-04 | 上传超限→500 | ✅ | 先 413、本轮改 **400/1001**（N-03） |
| O-06 | 并发唯一键→500 | ✅ | `DuplicateKeyException`→409/4001；G4 r2 并发注册 PASS |
| G-02 | 无 G4 验证证据 | ✅ | G4 轮次 2 PASS WITH RISKS 已落盘（`4bc549f`） |
| T-01 | Redis 在 DB 事务内 | 🟡 | 会话吊销/缓存失效已 afterCommit；残余 N-08（AuthService 注册限流仍在事务内） |
| T-02 | 退款审计不同事务 | ✅ | 审计移入 `OrderTxService.refund` 同事务；G4 r2 R2-38 PASS |
| O-02 | 幂等键未绑定用户 | ✅ | `findReplay(key,hash,userId)`+owner 校验；G4 r2 跨用户 4003 PASS |
| O-03 | 幂等记录无清理 | ✅ | `IdempotencyPurgeJob`；残余 N-12（无测试/无批量上限） |
| O-04 | 回调缺一致性/告警 | 🟡 | orderNo 一致性已加；残余 N-07（重放金额、PAID 新 paymentNo、告警日志） |
| S-02 | XFF 可伪造 | ✅ | 默认不信任 + 配置开关；G4 r2 PASS |
| S-03 | 上传类型校验不足 | ✅ | 魔数 + 服务端推断 Content-Type；残余 N-09 |
| S-05 | 角色白名单缺失 | ✅ | 拒绝 GUEST/INTERNAL；G4 r2 PASS |
| D-01 | 文档列表无上限 | ✅ | `LIMIT 100`；G4 r2 PASS |
| D-02 | EXPLAIN 结论不符 | ✅ | `4bc549f` 修正 Q6 |
| R-01 | 事务/并发测试缺失 | 🟡 | `OrderTxServiceTest` 9 例（mock）；**仍无真实 MySQL 事务/并发集成测试**（建议 M4） |
| R-02 | Testcontainers 声明不符 | 🟡 | 文档纠偏为红色门禁项；实现仍缺（D-01 已批准例外，G7 知悉） |
| R-03 | 契约矩阵缺失 | 🟡 | `ContractApiTest` 10 例抽样；未达 T1.21 三例矩阵，G7 接受项（A-2） |
| R-04 | OpenAPI 缺失 | 🟡 | 文件已交付、3.1.0、路由一致性测试通过；字段/状态码深度未达 T1.23，G7 接受项（A-2） |
| G-01 | 决策台账缺失 | 🟡 | D-M1-11..22 已补、D-M1-21 措辞已修；自我登记需人类追认（A-3） |
| T-04 | 事务内缓存写（phantom） | ✅ | 写响应改 `detailFresh` 后课程写路径不再事务内写缓存 |
| F-03（G4） | 冻结旧 token 语义 | ✅ | D-M1-22 + `M1-business.md:183` 已同步（4bc549f） |

### 4.2 轮次 1 Minor / Nit（均 ❌ 仍存在，转 M4 或 G7 知悉）

B-01（course 跨模块注入 common.file Mapper）、B-02（common 承载 file 域）、D-03（orders.version 死字段）、D-07（详情缓存可见性竞态）、T-03（幂等 complete 失败→500）、T-05（过期关单长事务）、T-07/M-15（未用常量/重复代码）、O-05（Idempotency-Key 无长度/格式校验）、O-07（不可达容错分支）、O-08（迟到支付无对账）、O-09（active_flag 不含 REFUNDING）、O-11（回调验签字符串而非原始字节）、O-12（paidAt 解析静默回退）、S-07（无 dummy BCrypt）、S-08（资料/文档删除无审计）、S-09（审计 VO 缺 before/afterHash）、S-10（phone 二次脱敏）、S-11（/test/probe 生产白名单）、F-01（前端 401 文案耦合）、F-02（403/2003 不清会话）、F-06（前端过期注释）、F-07（UserVO 无 version）、R-05（TestSecurityConfig permitAll，已并入 N-05）、R-07（mock-maker-subclass）、R-09（前端无浏览器 E2E，G4 R-5c 覆盖）、M-13（OSS 异常丢 cause）、M-14（文档漂移，部分已修）、M-16（=S-11）。
以上均非本轮修复目标，不阻塞发布；建议 G8 集中登记并由 M4 处理。

### 4.3 轮次 2 新发现

| ID | 摘要 | 最终状态 | 说明 |
| --- | --- | --- | --- |
| **N-01** | 写接口返回陈旧缓存 | ✅ **已修复** | 见 §2.1；残余 N-21 |
| N-02 | 匿名 @PreAuthorize 拒绝 403 而非 401 | ❌ minor | 仍在（`GlobalExceptionHandler.java:234-239` 未区分匿名）；建议 M4 |
| **N-03** | 上传超限 413 vs 契约 400 | ✅ **已修复** | 见 §2.2 |
| N-04 | OpenAPI 深度（schema/状态码/字段/一致性测试） | 🟡 G7 接受（A-2） | 3.1.0 已修；深度仍缺（`v1.yaml` 无 schema、状态码不符、无 swagger-parser）；G4 R-3/门禁 R-8 |
| N-05 | 契约测试被 test-profile permitAll 掩盖 | 🟡 G7 接受（A-2） | 仍无真实安全链契约测试；建议 M4；并入 R-8 |
| N-06 | AfterCommitRunner 异常语义 | ❌ minor | 未变（`AfterCommitRunner.java:16-26`）；建议 M4 |
| N-07 | O-04 残余 | ❌ minor | 未变（`OrderTxService.java:98-116`） |
| N-08 | T-01 残余（AuthService 注册限流在事务内） | ❌ minor | 未变（`AuthService.java:52-54`） |
| N-09 | FileService 残余（originalName 长度/死 catch/UTF-16 文本） | ❌ minor | 未变（`FileService.java:84,92,172-181`） |
| N-10 | 回调一致性分支无自动化测试 | ❌ minor | G4 r2 R2-44 手工覆盖；建议补单测 |
| N-11 | decisions 自我登记/措辞 | ✅ 文档层已修 | D-M1-21 已对齐；追认 = A-3 |
| N-12 | 幂等清理任务测试/批量上限 | ❌ minor | 未变（`IdempotencyPurgeJob.java:23-28`） |
| N-13 | 文档漂移 | ❌ minor | 未变（`01-process.md:98,100` 等），另见 N-19 |
| N-14 | RequestInfo 静态配置 | ❌ nit | 未变 |
| N-15 | OpenAPI `errors.message` vs 契约 `reason` | ❌ nit | 未变，并入 N-04 |
| N-16 | 契约用例覆盖接口过少 | ❌ nit | 未变，并入 N-05 |
| N-17 | G4 报告残余与现状不同步 | 🟡 | 部分由 `4bc549f` 修复，但因 `5a66401` 行为变化新增 N-18 |

### 4.4 轮次 3 新发现

| ID | Severity | 文件:行 | 问题 | 建议 |
| --- | --- | --- | --- | --- |
| **N-18** | **major → 已降级（门禁证据一致性；并发 G4 轮次 3 已关闭核心差距）** | `docs/evidence/M1-verification.md`（工作区轮次 3 版）；`logs/r3-*`（gitignored）；历史偏差见轮次 2 报告的 413/201 tests 记录 | 轮次 2 报告（验证对象 `2320cc6`）曾把上传超限记为 413/1001；**审查期间 G4 已完成轮次 3 复验（验证对象 `5a66401`）**：N-01 专项 8 项 E2E、N-03 >20MB→400/1001、202 tests、结论 PASS WITH RISKS，核心差距已关闭。**剩下的是入库动作**：该报告仍是未提交的工作区文件，且 G4 报告 R-10 明确提示“G5 审查文件未提交，发布时需纳入版本库”。 | ① G7 前由 Lead **提交** `docs/evidence/M1-verification.md`（轮次 3）与 `docs/reviews/M1-review.md`（轮次 3）；② 提交后本项关闭，G7 记录引用轮次 3 报告即可。 |
| **N-19** | minor（门禁记录） | `docs/evidence/M1-gate.md:4`（基线仍写 2320cc6）、`:12-13`（201 tests）、`:43-44`（R-8/N-11 要求 G7 接受）、`:51`（G7 勾选项） | 门禁记录未同步当前状态：① 代码基线应为 `5a66401`；② 测试数应为 **202**（新增 `detailFresh…` 用例；独立复跑实测 202）；③ R-8（契约矩阵抽样/OpenAPI 深度）与 N-11（决策追认）在 §3 要求“G7 需接受/追认”，但 §4 的 G7 批准勾选项只列 R-5/R-6/R-7/密钥轮换，**勾选时可能漏接受**。 | 更新基线/测试数，并把 R-8、N-11 等接受项写入 G7 勾选项文本（与 §8-A-6 一并处理）。 |
| **N-20** | nit | `GlobalExceptionHandler.java:16` | 413→400 改动后 `import org.springframework.http.HttpStatus;` 已成为未使用导入（`HttpStatus.PAYLOAD_TOO_LARGE` 已移除，文件其余处不再使用该类）。 | 删除该 import（无行为影响）。 |
| **N-21** | minor → 已由 G4 覆盖（仅仓库内测试层缺口） | `CourseQueryServiceTest.java:120-131`；`CourseCommandServiceTest.java`（stub `detailFresh`）；G4 轮次 3 专项 E2E（`logs/r3-e2e-results.log`） | N-01 的仓库内回归测试只验证 `detailFresh` 自身绕过缓存（mock）；**G4 轮次 3 已补做 HTTP 级专项 E2E（8 项）**，验证层缺口已关闭。仓库内仍无同等的 `@SpringBootTest + MockMvc` 用例。 | M4 可补仓库内 HTTP 用例，避免回归只能靠外部验证。 |

---

## 5. 独立验证证据（本轮）

| 项 | 结果 | 说明 |
| --- | --- | --- |
| 后端全量测试（本审查独立执行） | ✅ **202 tests / 0 fail / 0 error / 0 skip，BUILD SUCCESS（19:11:07，exit 0）** | `.\scripts\mvn-env.ps1` → `.\mvnw.cmd test`；含本轮新增/修改用例 |
| 新增用例实际执行核验 | ✅ | surefire 报告含 `detailFreshShouldBypassCacheAndReturnDbValue`（`CourseQueryServiceTest`）与 `uploadTooLargeShouldMapTo400And1001`（`GlobalExceptionHandlerTest`），均 pass |
| G4 轮次 2 正式报告 | ✅ PASS WITH RISKS（验证对象 `2320cc6`） | `docs/evidence/M1-verification.md`（`4bc549f` 落盘）；对应日志 `logs/r2-*` |
| **G4 轮次 3 增量复验（并发落盘，未提交）** | ✅ **PASS WITH RISKS（验证对象 `5a66401`）** | 工作区 `docs/evidence/M1-verification.md`：N-01 专项 8 项 E2E（缓存预热→PUT/PATCH 响应 fresh、GET 新值、可见性未污染、0 5xx）、N-03 >20MB→400/1001、202 tests/前端零改动；对应日志 `logs/r3-*`（gitignored）；**尚未提交入库**（G4 R-10 亦提示把 G5 审查文件纳入版本库） |
| 前端 | ✅ 无变化 | 本轮未改前端；G4 轮次 2/3 均复现 233 tests/build/无 mock-pay |
| 红线扫描（本轮 diff） | ✅ | 未新增依赖/迁移、无 `-DskipTests`/`@Disabled`、无密钥、无 `javax.*`/`BeanUtils`/`synchronized` 远程调用；`V3__orders.sql` 未被修改（RED-04 保持） |

---

## 6. 门禁与审查状态汇总

| 轮次 | 对象 | 结论 |
| --- | --- | --- |
| G4 轮次 1 | `9a918ba` | FAIL（F-01 @PreAuthorize→500 等） |
| G4 轮次 2 | `2320cc6` | **PASS WITH RISKS**（E2E 有效 94/94；201 tests；R-1..R-8 残余） |
| **G4 轮次 3（工作区，未提交）** | **`5a66401`** | **PASS WITH RISKS**（N-01 专项 8 项 E2E、N-03 400/1001、202 tests；R-3′/R-5..R-10 残余） |
| G5 轮次 1 | `9a918ba` | **BLOCK**（9 blocking + 10 major） |
| G5 轮次 2 | `2320cc6`/`4bc549f` | **BLOCK（窄口径）**（N-01 回归 + 契约裁定项） |
| **G5 轮次 3（本文件）** | **`5a66401`** | **APPROVE WITH FINDINGS**（无代码 blocking；G7 需接受 §8 清单；G4 轮次 3 复验已覆盖 N-01/N-03，待入库） |

---

## 7. 红线核对（轮次 3）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01～RED-03 | ✅ 未触碰 | 本轮未改依赖/中间件；无 PG/ai-service 变更 |
| **RED-04** | ✅ 未擅改 | `V3__orders.sql` 不在 `4bc549f..5a66401` diff；active_flag/唯一索引与 D-M1-03 一致 |
| RED-05 | ✅ 遵守 | 独立全量测试 202/0 fail/0 skip；本轮无 skip/禁用 |
| RED-06 | ✅ 遵守 | 本轮 diff 无密钥；`.env.local` 未跟踪 |
| RED-07 | ✅ 遵守 | 本轮 diff 无 `synchronized`；AfterCommitRunner 为提交后回调 |
| 其它 | ✅ | 无 `javax.*`/`BeanUtils.copyProperties`/空 catch；唯一 nit 为 N-20 未使用 import |

---

## 8. G7 人类需接受/确认清单（APPROVE WITH FINDINGS 的成立条件）

1. **A-1 红色门禁 R-5**：Testcontainers 未引入（D-01，无 Docker）、Redis 3.2.100 非交付基线 7.x（D-04）、浏览器真实 E2E/截图未执行 —— 接受延后补跑（M4 前）。
2. **A-2 契约/OpenAPI 深度（G5 N-04/N-05 = 门禁 R-8）**：契约矩阵为 10 例抽样、无 `M1-contract-matrix.md`、无真实安全链契约测试；OpenAPI 3.1.0 但缺 schema/状态码深度与 swagger-parser 校验 —— 接受并登记 M4 补齐。
3. **A-3 决策追认（G5 N-11 = 门禁 N-11）**：`docs/decisions.md` 中 D-M1-11..22 为编码/修复阶段自我登记（D-M1-21 措辞已与 D-M1-08 对齐），需人类在 G7 追认。
4. **A-4 未覆盖项 R-6**：过期关单定时、注册限流、强制下架、文档删除、5/20MB 逐档边界、DOCX/PPTX、并发竞争等 E2E 未执行（单测/契约测试部分覆盖）—— 接受。
5. **A-5 数据与发布检查 R-7**：开发库为共享数据（含 E2E 测试账号/课程/订单，G4 轮次 3 后 users=15/courses=10/orders=15），发布前需清理/重建干净库并重跑种子；泄露密钥轮换（DB 密码/支付密钥/开发账号口令）与交付包重生成由人类决定 —— 确认。
6. **A-6 证据入库与门禁记录更新（G4 R-10 / N-19）**：G4 轮次 3 报告与 G5 轮次 3 审查文件当前均为**未提交的工作区文件**；`docs/evidence/M1-gate.md` 仍写基线 `2320cc6`/201 tests，且 G7 勾选项未显式覆盖 A-2/A-3。G7 前须：① **提交** `docs/evidence/M1-verification.md`（轮次 3 PASS WITH RISKS）与 `docs/reviews/M1-review.md`（轮次 3）；② 门禁记录更新基线为 `5a66401`、测试数 **202**，并把 A-1～A-5 的对应接受项（R-5/R-3′/N-11/R-6/R-7/密钥轮换）写入 G7 勾选项文本。

> 以上 6 项均为**人类决策/簿记动作**，不涉及代码修改。完成（或书面接受）后，本阶段可进入 G7；无代码 blocking 项。

---

## 9. 建议的非阻塞修复（M4/后续里程碑，不阻塞发布）

- **R-01 集成测试**：为支付回调幂等、退款审计原子性、过期关单、并发下单/回调补真实 MySQL（本地，D-01）集成测试。
- **N-05** 真实安全链契约测试（独立上下文，不用 `TestSecurityConfig` permitAll；修正匿名 401/2003 期望）。
- **N-06/N-07/N-08**：AfterCommitRunner 异常兜底、O-04 残余（重放金额/PAID 新 paymentNo 告警/logger）、AuthService 注册限流移出事务。
- **N-02** 匿名方法级拒绝 → 401/2001。
- **N-09/N-10/N-12**：FileService 边界、回调一致性分支测试、幂等清理任务批量/测试。
- **N-13/N-19** 文档与门禁记录同步（基线、测试数、G7 勾选项）。
- **N-20** 删除未使用 import；**N-21（可选）** 在仓库内补 `@SpringBootTest + MockMvc` 的 HTTP 级 N-01 用例（G4 轮次 3 已用外部 E2E 覆盖验证层）。
- 轮次 1 minor 清单（§4.2）统一登记到 G8/M4 待办。

---

## 10. 风险与残留（更新）

1. **契约/OpenAPI 深度**（N-04/N-05/G4 R-3）：字段级单一事实源仍未成立；已列入 G7 接受项（A-2）。
2. **证据与门禁记录入库**（G4 轮次 3 已 PASS WITH RISKS，N-18 核心差距关闭）：G4 轮次 3 报告与 G5 轮次 3 审查文件仍未提交；`M1-gate.md` 基线/测试数与 G7 勾选项待更新（A-6/N-19）。
3. **红色门禁**：Testcontainers（D-01）、Redis 7.x（D-04）、浏览器 E2E —— 均已显式登记，M4 前补跑（A-1）。
4. **未 E2E 覆盖项**（R-6）与**共享开发库数据**（R-7）：见 A-4/A-5。
5. **迟到支付/重复支付对账**（N-07）在真实支付接入前必须补齐。
6. **已登记架构/安全残余**：公共读 Bucket（D-M1-18 已批准）、单实例 @Scheduled（D-M1-16）、orders.version 死字段（D-03）、token localStorage（D-FE-03）等不变。

---

## 11. 修订记录

| 轮次 | 日期 | 对象（HEAD） | 结论 | 说明 |
| --- | --- | --- | --- | --- |
| 1 | 2026-12-01 18:44 | `9a918ba` | **BLOCK** | 9 blocking + 10 major + 30 minor/nit（全文见 git `2320cc6` 内原 `docs/reviews/M1-review.md`） |
| 2 | 2026-12-01 19:00 | `2320cc6` → `4bc549f` | **BLOCK（窄口径）** | 上轮 9 blocking 实质推进；新增 N-01 回归 + N-02..N-17；余 1 代码必修 + 3 裁定/知悉项 |
| **3（本文件）** | **2026-12-01 19:10** | **`5a66401`** | **APPROVE WITH FINDINGS** | N-01/N-03/N-11 全部修复/对齐；独立后端全量 **202 tests/0 fail**；无代码 blocking；G7 需接受 A-1…A-6（§8）；G4 轮次 3 已复验 N-01/N-03（待提交入库） |
| （参考）G4 轮次 3 | 2026-12-01 19:09–19:22 | `5a66401` | PASS WITH RISKS | G4 独立复验：N-01 专项 8 项 E2E、N-03 >20MB→400/1001、202 tests；残余 R-3′/R-5..R-10；报告为工作区未提交 |
