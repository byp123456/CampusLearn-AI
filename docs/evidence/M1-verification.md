# M1 / M1.5 / M1.6 独立验证报告（G4 — 复验轮次 3 / 最终轮）

> 验证 Agent：`m1-verifier`（独立上下文；不共享编码 Agent / G5 审查的结论，不信任其回显）
> 验证原则：只验证、不修复。**未修改任何源码 / 配置 / 迁移 / 测试 / 前端代码**；仅写入本文件与 `logs/`（已 gitignore）临时证据。
> 验证对象：`HEAD = 5a6640142b043047c7da724e163cfc478ce9c20a`（`5a66401 [AI] fix: resolve g5 round2 narrow block`），代码树干净（`src/pom/frontend` 无未提交改动；文档树存在 G5 并发写入，见 §2.3）。
> 本轮触发：G5 Round2 窄口径 BLOCK 的唯一代码回归 **N-01**（写接口返回陈旧缓存）+ 契约裁定 **N-03**（上传超限 413→400）修复后，按 Lead 要求做**增量 + 回归**复验。
> **本轮结论（详见 §8）：PASS WITH RISKS** —— N-01 / N-03 修复独立复现通过；原有修复项与核心链路抽检无回归；无新增阻塞缺陷；残余风险见 §7（均为契约覆盖深度 / 环境红色门禁 / 未验证项 / 数据环境）。

---

## 0. 复验摘要与轮次沿革

### 0.1 三轮数字总览

| 维度 | 轮次 1（`9a918ba`） | 轮次 2（`2320cc6`） | 轮次 3（`5a66401`，本轮） |
| --- | --- | --- | --- |
| 后端测试 | 40 类 / 175 tests / 0 fail | 43 类 / 201 tests / 0 fail | **43 类 / 202 tests / 0 fail / 0 error / 0 skip** |
| 后端命令 | compile/test/package/verify 全绿 | 全绿（jar 62,789,502 B） | **clean test / clean package / verify 全绿（jar 62,789,511 B）** |
| 前端 | 36 文件 / 233 tests；dist 74 / gzip 299,169 B / 无 mock-pay | 同左 | **同左（逐项复现一致；本轮前端零改动）** |
| E2E（真实 HTTP） | 87 项：78 PASS / 9 FAIL | 94 项：原始 88 PASS，6 项复检/澄清后有效 94/94 | **本轮 43 项（主 34 + 补充 9）：有效 43/43**（主脚本 7 项 FAIL 全部为共享 IP 注册限流环境项，补充复验覆盖后通过） |
| 静态/红线 | 通过 | 通过 | **通过（含 N-03 OpenAPI 同步、EXPLAIN Q6 修正、AC-M1-04 更新、D-M1-21 对齐）** |
| 最终结论 | **FAIL**（F-01） | **PASS WITH RISKS** | **PASS WITH RISKS** |

### 0.2 本轮增量（`2320cc6..5a66401`，12 files / +373 / −411）

| 编号 | 改动 | 独立复验结果 |
| --- | --- | --- |
| **N-01**（G5 Round2 唯一代码回归） | `CourseQueryService#detailFresh()` 绕缓存读 DB；`CourseCommandService` 的 **create/update/changeStatus 响应**改用 `detailFresh`；缓存失效仍走 `AfterCommitRunner`（提交后） | **PASS**：8 项专项 E2E（含缓存预热→PUT/PATCH 响应 fresh、可见性未被污染、后续 GET 新值、无 500）；单测 `CourseQueryServiceTest#detailFreshShouldBypassCacheAndReturnDbValue` 通过 |
| **N-03** | `MaxUploadSizeExceededException` → **400/1001**（原 413/1001，对齐契约 §14 `1001↔400`）；OpenAPI 移除 413 | **PASS**：>20MB 上传实测 **400/1001**；OpenAPI `3.1.0` 且无 `"413"` |
| 文档项（Lead 修正） | AC-M1-04 口径（D-M1-22）、EXPLAIN Q6 措辞、OpenAPI 3.1.0、D-M1-21 与 D-M1-08 对齐、`docs/evidence/M1-gate.md`（G6） | 静态核验 **全部落实**（R3-30～34） |

### 0.3 历史轮次结论沿革（可追溯）

| 轮次 | 提交 | 结论 | 关键内容 |
| --- | --- | --- | --- |
| Round 1 | `9a918ba` | **FAIL** | F-01：`@PreAuthorize` 拒绝 → 500/7001（7 处）、F-02 建课 200、F-03 冻结旧 token 语义、F-04 OpenAPI/契约矩阵缺失 |
| Round 2 | `2320cc6` | **PASS WITH RISKS** | F-01/F-02/F-04 全部修复并独立复现；201 tests；94 项 E2E 有效全过；残余 R-1～R-8 |
| G5 Round2 | — | **BLOCK（窄口径）** | 唯一代码回归 N-01（写接口陈旧缓存）+ N-03 契约裁定 + 文档项 |
| **Round 3（本轮）** | `5a66401` | **PASS WITH RISKS** | N-01/N-03 修复复验通过；无回归；残余风险降级（R-1/R-2/R-4 关闭，R-3 收窄，R-6 部分关闭） |

---

## 1. 环境与时钟

| 项 | 值 |
| --- | --- |
| 复验时间窗 | 2026-12-01 19:09:24 – ≈19:22（Asia/Shanghai，+08:00） |
| OS | Microsoft Windows 11 家庭中文版 build 22631 |
| JDK | `java version "21.0.12.1" 2026-08-18 LTS`（`. .\scripts\mvn-env.ps1` 注入） |
| Maven | `.\mvnw.cmd`（wrapper）；全部命令**无** `-DskipTests` |
| MySQL | 8.0.46（E2E 用库 `campuslearn`；单测 `campuslearn_test`；凭据仅来自 `.env.local`） |
| Redis | 3.2.100（`127.0.0.1:6379`，沿用当前实例；D-04 已批准偏离 7.x） |
| Node / npm | v20.19.6 / 10.8.2（默认缓存） |
| OSS | `oss-cn-beijing.aliyuncs.com` / Bucket `java-ai-byp-2026-10-2`（公共读、HTTPS）；AK 由**用户环境变量**注入运行进程，全程未回显 |
| 后端 E2E 实例 | `java -jar campuslearn-core-0.1.0-SNAPSHOT.jar --spring.profiles.active=local --server.port=18090`（本轮 PID 21600；就绪 `db=UP redis=UP(3.2.100)`；验证结束已停止） |

**安全声明**：本报告与全部回显**不含**任何密码 / AccessKey / Token / 回调密钥值；仅使用环境变量名。E2E 临时账号密码不在此记录（dev 库一次性账号，见附录 C）。

---

## 2. 验证对象与工作区状态

### 2.1 起点（实测）

```text
$ git rev-parse HEAD
5a6640142b043047c7da724e163cfc478ce9c20a
$ git log --oneline -4
5a66401 [AI] fix: resolve g5 round2 narrow block
4bc549f [AI] docs: record g4 round2 pass and fix residual nits
2320cc6 [AI] fix: resolve g4 g5 gate findings
9a918ba [AI] test: cover profile credentials and role change
$ git status --porcelain
 M docs/reviews/M1-review.md        （并发 G5 Round3 写入，见 §2.3；代码树干净）
```

### 2.2 本轮代码改动核验（源码只读）

- `CourseQueryService`：抽出 `loadDetailFromDb(...)`；`detail()` 保持缓存读取/回填逻辑；新增 **`detailFresh()`** 只读 DB、不读写缓存（注释明确“写操作响应必须使用（N-01）”）。
- `CourseCommandService`：`create` / `update` / `changeStatus` 的返回值全部改为 `courseQueryService.detailFresh(...)`；`AfterCommitRunner.run(() -> courseCache.evictDetail(...))` 保持不变（提交后失效，T-01 不回归）。
- `GlobalExceptionHandler#handleUploadTooLarge`：状态码由 `PAYLOAD_TOO_LARGE(413)` 改为 `ErrorCode.PARAM_INVALID.getHttpStatus()`（**400**），code 仍 1001，文案不变。
- 测试：`GlobalExceptionHandlerTest#uploadTooLargeShouldMapTo400And1001`（改名+断言 400）、`CourseCommandServiceTest` mock 改为 `detailFresh`、`CourseQueryServiceTest` 新增 `detailFreshShouldBypassCacheAndReturnDbValue`（verify 不读写缓存）。
- 文档：`docs/openapi/v1.yaml`（3.1.0、移除 413）、`docs/spec/M1-business.md`（AC-M1-04）、`docs/decisions.md`（D-M1-21/22）、`docs/evidence/M1-explain.md`（Q6 结论）、`docs/evidence/M1-gate.md`（G6 记录）。
- **无新增数据库迁移**；前端零改动（`git diff 2320cc6..5a66401 -- frontend` = 0）。

### 2.3 工作区/并发说明

- 代码树（`campuslearn-core`、`pom.xml`、`frontend`）无未提交改动（实测非文档变更 = 0），验证对象为 `HEAD 5a66401` 的干净代码。
- `git status` 唯一未提交项为 `docs/reviews/M1-review.md`（mtime 19:09 前后），系 **G5 Round3 审查 Agent 并发写入**，与 G4 无关；本报告不依赖、不修改该文件。提交/发布时需把 G5 审查产物一并纳入版本库。
- 其它 Agent 的 JVM（`:8080`）与共享 dev 库存在；本轮 E2E 仅通过自建 `:18090` 实例发请求，证据独立（附录 C）。

---

## 3. 命令回显（真实执行，未使用 `-DskipTests`）

### 3.1 后端

```text
$ . .\scripts\mvn-env.ps1 ; .\mvnw.cmd clean test
[INFO] Tests run: 202, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  36.979 s

$ .\mvnw.cmd clean package
[INFO] Tests run: 202, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  30.257 s
campuslearn-core-0.1.0-SNAPSHOT.jar  62,789,511 bytes

$ .\mvnw.cmd verify
[INFO] Tests run: 202, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  20.967 s
[exit code: 0 × 3]
```

测试计数核对：**43 个测试类，surefire 逐类求和 = 202**（与总结行一致；Skipped=0；`@Disabled`/`@Ignore`=0）。相对轮次 2（201）：`CourseQueryServiceTest 6 → 7`（新增 `detailFreshShouldBypassCacheAndReturnDbValue`）；`GlobalExceptionHandlerTest` 8 例（`uploadTooLargeShouldMapTo400And1001`）；其余无回归。

### 3.2 前端（未改动，重跑复现）

```text
$ npm run type-check  → exit 0
$ npm run test        → Test Files 36 passed (36) / Tests 233 passed (233) / 17.78s
$ npm run build       → ✓ 1636 modules transformed / built in 1.24s / exit 0
dist：74 文件 / 880,971 B / 全量 gzip 299,169 B（≈292.2 KB，门禁 1.5 MB）/ mock-pay 0 命中
```

### 3.3 静态 / 红线 / 文档一致性

| 检查 | 命令（摘要） | 结果 |
| --- | --- | --- |
| 代码树 git 状态 | `git status --porcelain`（排除并发 `M docs/reviews/M1-review.md`） | **CLEAN**（非文档变更 = 0） |
| `-DskipTests`/`maven.test.skip` | pom、scripts、.mvn、mvnw* | **0 处**；Skipped=0 |
| `@Disabled`/`@Ignore` | 测试源全量 | **0 处** |
| 迁移 | `db/migration` + `flyway_schema_history` | V1–V6 齐全、6 条 `success=1`、无新增迁移 |
| RED-04 | `SHOW CREATE TABLE orders` | `active_flag` 生成列 + `uk_orders_user_course_active` 保持不变（D-M1-03） |
| 禁止依赖（RED-01/02） | nacos/gateway/feign/sentinel/seata/postgresql/h2 | **0 处**（本轮未新增依赖） |
| 硬编码密钥 | `LTAI`/`AKIA`/PRIVATE KEY/`access-key-secret=`；`.env.local` 是否跟踪 | **0 处真实密钥**；`.env.local` 未跟踪 |
| `javax.servlet`/`javax.validation` | 源码全量 | **0**；`javax.crypto`（JDK 标准）允许 |
| `BeanUtils.copyProperties` | 源码 | **0 处调用**（仅注释） |
| **N-03 契约** | `docs/openapi/v1.yaml` | `openapi: 3.1.0`；已移除 `"413"`；上传响应仅 200/400/403（R3-30 PASS） |
| **R-2 EXPLAIN** | `docs/evidence/M1-explain.md` Q6 结论 | 已改为“实际执行计划用 `uk_orders_user_course_active(user_id)` + Sort(id DESC)，数据量增长后评估 `(user_id,id)` 索引”（R3-31 PASS） |
| **R-1 AC 口径** | `docs/spec/M1-business.md` AC-M1-04 | 已更新为“旧 token → 401/2001（D-M1-22）；冻结用户重新登录 → 403/2003”（R3-32 PASS） |
| **N-11 决策措辞** | `docs/decisions.md` D-M1-21 | 已与 D-M1-08 对齐（Redis 副作用提交后 / 审计同事务）；**R-4 排序已修正**（D-M1-21 在 D-M1-22 之前）（R3-33 PASS） |
| **G6 记录** | `docs/evidence/M1-gate.md` | 存在（Lead 门禁清单，R3-34 PASS；G4 不代替人类 G7 审批） |

---

## 4. 端到端冒烟（真实 HTTP，`http://127.0.0.1:18090`）

启动：`java -jar … --spring.profiles.active=local --server.port=18090`；readiness 实测 `db=UP redis=UP(version 3.2.100)`。
全程真实 MySQL 8.0.46 + Redis 3.2.100 + 阿里云 OSS（真实上传/公网 GET）。
原始逐项回显：`logs/r3-e2e-results.log`（主 34 项）、`logs/r3-e2e-followup.log`（补充 9 项）。

### 4.1 结果总览

| 分段 | 项数 | PASS | FAIL | 说明 |
| --- | --- | --- | --- | --- |
| 健康/基线 | 5（R3-01～05） | 5 | 0 | health/readiness/课程 6 门/traceId/详情 version |
| 登录 | 2（R3-06～07） | 2 | 0 | admin/teacher |
| **N-01 陈旧缓存回归** | **9（R3-08～16）** | **9** | 0 | 缓存预热→PUT/PATCH 响应 fresh→GET 新值→还原；0 个 500 |
| **N-03 上传超限** | 1（R3-17） | 1 | 0 | 21MB → **400/1001** |
| 原有修复抽检 | 7（R3-18～23、R3-27） | 1 | 6 | 全部因**共享 IP 注册限流 10/h 已达上限**导致学生 token 缺失的级联（非产品缺陷），补充复验覆盖 |
| 魔数/OSS | 3（R3-24～26） | 3 | 0 | 伪造 PNG 400/1001；真实 PNG 推断 image/png；公网 200 |
| 限流/登出 | 2（R3-28～29） | 1 | 1 | 限流 PASS；登出因 token 缺失级联 |
| 文档/证据静态 | 5（R3-30～34） | 5 | 0 | N-03 OpenAPI / EXPLAIN Q6 / AC-M1-04 / D-M1-21 / M1-gate |
| **主脚本合计** | **34** | **27** | **7** | 7 项 FAIL 均为环境/级联 |
| 补充复验（既有学生账号） | 9（R3F-01～09） | **9** | 0 | 覆盖全部 7 个级联项 + 注册限流正式取证 |
| **有效合计** | **43** | **43** | **0** | — |

补充说明：注册限流（`rate:register:{ip}` 10/h）因本轮前多轮 E2E 在共享 IP 上累计注册而触发——这**恰好端到端验证了 AC-M1-05 注册限流**（429/6001 + `Retry-After=60`、`X-RateLimit-Limit=10`，R3F-01），属环境状态而非产品缺陷；随后改用轮次 2 创建的既有学生账号完成全部抽检（R3F-02～09）。

### 4.2 N-01 专项证据（核心，全部 PASS）

| 检查 | 场景 | 实测 |
| --- | --- | --- |
| R3-08 | 预热缓存：`GET /courses/1` | 200；Redis `course:detail:1` **存在**；旧标题、version=5 |
| R3-09 | 缓存已预热后 `PUT /courses/1`（改 title，version 正确） | 200；**响应 title=新标题、version=6**（不再返回缓存旧值） |
| R3-10 | PUT 后 `GET /courses/1` | 200；title=新标题（提交后失效 + 回源/重建缓存） |
| R3-11 | `PATCH /courses/1/status` 下架 | 200；**响应 status=OFF_SHELF**（fresh） |
| R3-12 | 下架后可见性 | 游客 **404/3002**、教师 200/OFF_SHELF（缓存未污染可见性判断） |
| R3-13 | `PATCH` 上架 | 200；**响应 status=ON_SHELF**（fresh） |
| R3-14 | 上架后 GET | 200/ON_SHELF |
| R3-15 | 还原标题 PUT | 200；响应 title=原值；version 递增（6→7/8→9，状态变更亦递增版本，符合预期） |
| R3-16 | 还原后 GET + Redis 缓存 | 200；title=原值；`course:detail:1` 可重建 → **缓存预热不导致 500** |
| — | 应用日志 | `unhandled exception=0`、`Completed 500=0`；PUT/PATCH 请求日志显示 DB 更新参数为新值 |

### 4.3 N-03 专项证据

- R3-17：教师上传 **21MB PDF** → **HTTP 400 + code 1001「上传文件超过大小限制」**（轮次 2 为 413，本轮按契约 §14 对齐为 400）；应用日志 `upload too large` 1 条，正常映射。
- R3-30：`docs/openapi/v1.yaml` = `openapi: 3.1.0`，上传接口 responses 已无 `"413"`（仅 200/400/403）。

### 4.4 原有修复项 / 核心链路抽检（补充复验，全部 PASS）

| 检查 | 场景 | 实测 |
| --- | --- | --- |
| R3F-01 | 注册限流（共享 IP 已超 10/h） | 429/6001 + `Retry-After=60` + `X-RateLimit-Limit=10`（AC-M1-05 注册限流 E2E 取证） |
| R3F-02 | 既有学生账号登录 | 200（id=13/14，STUDENT） |
| R3F-03 | [F-01] 学生越权 `GET /admin/users`、`PATCH /admin/users/{id}/role`、`POST /courses`（合法体） | **3/3 → 403/2002** |
| R3F-04 | 幂等：首单 201、同体重放 `Idempotent-Replay:true`+同 orderId、跨用户 4003 | 全部符合 |
| R3F-05 | 模拟支付 → PAID、管理员退款 → REFUNDED | 200/PAID；200/REFUNDED |
| R3F-06 | 退款审计 `ORDER_REFUND` 可查且含本单 | 200，命中 1 |
| R3F-07 | 学生上传课程封面 | 403/2002 |
| R3F-08 | 登出 200、旧 token 401/2001 | 符合 |
| R3F-09 | 课程 1 标题已还原、公开列表 6 门 | title=原值、ON_SHELF、version=9；列表 total=6 |
| R3-20 | [F-02] 教师建课 | **201/DRAFT**，响应 title=新建值（fresh） |
| R3-24～26 | 魔数/OSS | 伪造 PNG 400/1001；真实 PNG 200 + 服务端推断 `image/png` + URL `yy/MM/dd/<32hex>.png`；公网 200 `image/png` |
| R3-28 | 登录限流 | 第 6 次 429/6001 + `X-RateLimit-Limit=5` |

应用日志汇总（本轮）：`unhandled exception=0`、`Completed 500=0`、`access denied=3`（均映射 403/2002）、`upload too large=1`（映射 400/1001）。

---

## 5. 验收矩阵（复验轮次 3）

### 5.1 M1 后端（`docs/spec/M1-business.md` §8）

| AC | 结果 | 证据 |
| --- | --- | --- |
| AC-M1-01 注册/登录/退出 | **PASS** | R3-06/07、R3F-02/08；注册限流 R3F-01 |
| AC-M1-02 参数校验 | **PASS** | R3-17（1001）、R3-24（1001）；轮次 2 证据（1001+errors）复用 |
| AC-M1-03 权限矩阵 | **PASS** | R3F-03 三接口 403/2002；轮次 2 7 处 403/2002 证据复用 |
| AC-M1-04 冻结即时生效 | **PASS** | 轮次 2 R2-77～82（冻结/冻结登录 2003/解冻/审计）；**R-1 已关闭**：AC 原文已按 D-M1-22 更新（R3-32） |
| AC-M1-05 限流 | **PASS（登录+注册均 E2E）** | R3-28（登录 429）；**R3F-01（注册 429/6001，R-6 部分关闭）** |
| AC-M1-06 课程列表/分页 | **PASS** | R3-03；轮次 2 R2-07/08/10/11 复用 |
| AC-M1-07 课程可见性 | **PASS** | R3-12（下架游客 3002/教师可见，缓存不污染） |
| AC-M1-08 课程写 | **PASS（N-01 修复）** | R3-09/11/13/15（写响应 fresh）；乐观锁/状态机轮次 2 证据复用 |
| AC-M1-09 重复下单 | **PASS** | R3F-04；轮次 2 R2-33 复用 |
| AC-M1-10 幂等键 | **PASS** | R3F-04（含跨用户 4003） |
| AC-M1-11 支付回调 | **PASS** | 轮次 2 R2-40～44 复用；本轮 R3F-05 支付/退款链路 |
| AC-M1-12 状态机 | **PASS** | 轮次 2 证据复用 + `OrderTxServiceTest 9` |
| AC-M1-13 过期关单 | **未验证（E2E）**；单测覆盖 | `OrderTxServiceTest#expireOrdersShouldOnlyClosePendingOrders`（R-6） |
| AC-M1-14 我的订单/详情 | **PASS** | 轮次 2 证据复用 |
| AC-M1-15 审计 | **PASS（部分）** | R3F-06（ORDER_REFUND）；冻结/角色审计轮次 2 证据复用；强制下架未 E2E（R-6） |
| AC-M1-16 缓存 | **PASS（N-01 强化）** | R3-08～16：读缓存命中、写响应绕缓存、提交后失效、可见性不受污染、无 500 |
| AC-M1-17 EXPLAIN | **PASS** | 轮次 2 独立重跑；**R-2 已关闭**（Q6 措辞修正 R3-31） |
| AC-M1-18 验证命令 | **PASS** | §3.1（202/0/0/0；clean test/package/verify 全绿） |

### 5.2 M1.6

| AC | 结果 | 证据 |
| --- | --- | --- |
| AC-F14 资料 | **PASS** | 轮次 2 R2-59～64 复用 |
| AC-F15 角色 | **PASS** | R3F-03（越权 403/2002）+ 轮次 2 R2-65～76 复用 |
| AC-F16 上传 | **PASS（N-03 对齐）** | R3-17（超限 **400/1001**）；R3-24～27（魔数/OSS/权限）；OpenAPI 3.1.0 |
| AC-F17 课程文档 | **PASS（部分）** | 轮次 2 R2-56～58 复用；删除/未上架 3002 未 E2E（R-6） |
| V6 迁移 | **PASS** | flyway 6 success；表结构与索引不变 |

### 5.3 前端（零改动）

| 项 | 结果 | 证据 |
| --- | --- | --- |
| type-check / test / build | **PASS** | 36 文件 / 233 tests / exit 0 |
| 产物 | **PASS** | 74 文件 / 880,971 B / gzip 299,169 B / mock-pay 0 命中 |
| 浏览器 E2E | **未验证** | 本机无浏览器自动化（R-5c） |

### 5.4 门禁与红线

| 项 | 结果 |
| --- | --- |
| clean test / clean package / verify | **PASS**（43 类 / 202 tests / 0 fail / 0 skip；jar 62,789,511 B） |
| 新增 public 方法有测试 | **PASS（本轮新增 `detailFresh` 有专测）** |
| EXPLAIN 附证据 | **PASS**（R-2 关闭） |
| RED-01 / RED-02 / RED-03 | 未触碰 / 未触碰 / 不适用 |
| RED-04 | **PASS**（D-M1-03；生成列+唯一索引 DB 实测；重复下单 4001） |
| RED-05 | **PASS**（无 skipTests；Skipped=0） |
| RED-06 | **PASS**（0 真实密钥；`.env.local` 未跟踪；AK 未回显） |
| RED-07 | **PASS**（`synchronized` 仅 OSS client 懒初始化） |
| `git status` | 代码树 CLEAN；文档树有并发 G5 写入（§2.3） |
| 未验证项显式登记 | **PASS**（§7） |
| OpenAPI 3.1 入仓 | **PASS（本轮修复）**：`openapi: 3.1.0`；路由一致性测试通过；**深度 schema/枚举校验仍缺**（R-3′） |
| 每接口三例契约矩阵 | **部分**：`ContractApiTest` 10 例抽样（23 paths）→ R-3′ |

---

## 6. 与 G5 审查 / 修复记录 / 上一轮证据的差异

| 项 | G5 Round2 / 修复记录声明 | 独立验证结果 | 差异 |
| --- | --- | --- | --- |
| N-01 | 写接口陈旧缓存（G5 发现）；修复=detailFresh | **8+1 项专项 E2E 全过**：写响应 fresh、GET 新值、可见性不污染、无 500；单测专测通过 | 一致（且验证了“缓存预热不导致 500”） |
| N-03 | 413 → 400/1001 + OpenAPI 同步 | 实测 >20MB → **400/1001**；OpenAPI 3.1.0、无 413 | 一致 |
| 测试数 | 期望 ≥202 | **202 / 43 类 / 0 fail / 0 skip** | 一致 |
| R-1 AC-M1-04 | 已修（Lead 文档） | spec 原文已更新（R3-32） | 一致，**R-1 关闭** |
| R-2 EXPLAIN Q6 | 已修（Lead 文档） | Q6 结论已按实际计划改写（R3-31） | 一致，**R-2 关闭** |
| R-3 OpenAPI/契约 | N-03 同步 OpenAPI；版本 3.1 | 3.1.0 与 413 移除已核实；**一致性测试仍仅路由级、契约矩阵仍抽样** | 部分修复 → 剩余 R-3′ |
| R-4 decisions 顺序 | G4 曾提 nit | D-M1-21 已排在 D-M1-22 前 | 一致，**R-4 关闭** |
| 工作区“干净” | Lead 称 HEAD 干净 | 代码树干净；`docs/reviews/M1-review.md` 有并发 G5 写入 | 流程说明（§2.3），不影响 G4 结论 |
| G6 门禁记录 | Lead 编制 `M1-gate.md` | 存在（R3-34）；G4 仅核验存在性，不代替人类 G7 审批 | 一致 |

---

## 7. 残余风险清单（无阻塞项）

| 编号 | 级别 | 内容 | 状态/建议 |
| --- | --- | --- | --- |
| **R-1** | — | AC-M1-04 与 D-M1-22 口径不一致 | **已关闭**（spec 已更新，R3-32） |
| **R-2** | — | EXPLAIN Q6 结论措辞与计划不一致 | **已关闭**（R3-31） |
| **R-4** | — | decisions 编号顺序 | **已关闭** |
| **R-3′** | low（契约覆盖深度） | OpenAPI 已升 3.1.0 且路由一致性由 `OpenApiConsistencyTest` 机械校验；残余：① 一致性测试仅路由级，未校验字段/必填/枚举/状态码 schema；② `ContractApiTest` 仍为 10 例跨接口抽样，未覆盖全部 23 paths 的“正常/参数/权限”三例矩阵 | 可由 G6/G7 明确接受并登记 M4 补齐 |
| **R-5** | 环境红色门禁（已批准例外） | a) Testcontainers 未引入/未执行（无 Docker，D-01；`docs/00-environment.md` 已纠偏并列发布前红色门禁）；b) Redis 3.2.100（D-04，交付基线 7.x）；c) 浏览器真实 E2E/截图未执行 | Docker/Redis 7.x/浏览器环境就绪后补跑并回填 |
| **R-6** | 未验证项（部分关闭） | **注册限流本轮已 E2E 取证（R3F-01，关闭）**；仍余：过期关单 30min 调度、管理员强制下架、课程文档删除、上传 5MB/20MB 逐档边界、DOCX/PPTX 预览、并发下单/回调竞争 | G7 前按风险取舍补验或人类书面接受 |
| **R-7** | 数据状态 | E2E 写入共享开发库 `campuslearn`（附录 C：users=15/courses=10/orders=15/audit=27/files=11/idempotency=15），含历史与各轮测试数据 | 发布前清理/重建干净库并重跑种子+E2E |
| **R-8** | 范围外 | 依赖/JAR 未做 CVE 扫描、未做性能压测 | 后续里程碑 |
| **R-9** | 环境/流程提示 | 共享 IP 的注册限流（10/h）在本轮已饱和，导致主脚本无法新建学生账号（已改用既有账号补偿）；后续若需注册类 E2E，可清理 Redis `rate:register:*` 或等待窗口 | 交付/复跑提示，非缺陷 |
| **R-10** | 流程提示 | 验证时 `docs/reviews/M1-review.md` 处于未提交修改（G5 Round3 并发写入）；代码树干净 | 提交/发布时把 G5 审查文件纳入版本库 |

---

## 8. 最终结论

# 结论：**PASS WITH RISKS**

理由：

1. **本轮唯一代码改动（N-01 / N-03）已修复并独立复现通过**：
   - **N-01**：缓存预热后 `PUT`/`PATCH` 写接口响应均为**新值**（title/version/status），随后 `GET` 为新值；下架可见性未被缓存污染（游客 404/3002、教师 200）；还原正常；**应用日志 0 unhandled、0 个 5xx**，缓存预热不导致 500。单测 `detailFreshShouldBypassCacheAndReturnDbValue` 通过。
   - **N-03**：>20MB 上传 → **400/1001**（契约 §14 对齐）；OpenAPI `3.1.0` 且移除 413。
2. **门禁数据达标**：43 类 / **202 tests / 0 fail / 0 error / 0 skip**；`clean test` / `clean package` / `verify` 全绿（jar 62,789,511 B）；前端 233 tests + 构建通过（零改动、dist 无 mock-pay、gzip 292 KB）；红线 RED-01～07 未触碰；迁移 V1–V6；无硬编码密钥 / 无 `-DskipTests`。
3. **无回归、无新增阻塞缺陷**：F-01（3 接口 403/2002）、F-02（建课 201）、幂等（同体重放 + 跨用户 4003）、魔数、OSS 公网 200、登录/注册限流、退款审计等抽检全部通过；G4 R-1/R-2/R-4 已关闭；R-6 中“注册限流”本轮已 E2E 取证。
4. **残余风险均为契约覆盖深度（R-3′）、环境红色门禁（R-5）、未验证 E2E 项（R-6）、数据/流程提示（R-7/R-9/R-10）与范围外项（R-8）**，不阻塞功能门禁，可由 G5 Round3 复审 + G7 人类审批时显式接受或安排补测。
5. 建议：将本报告与 `docs/evidence/M1-gate.md`（G6）一并提交人类 G7 审批；发布前执行 R-7（干净库重跑）与 R-5（Docker/Redis 7.x/浏览器 E2E）补跑，并在提交中纳入 G5 Round3 审查文件。

---

## 附录 A：清理与安全说明

- **后端 E2E 实例**：`java -jar … --server.port=18090`（本轮 PID 21600，由本验证启动）——验证结束**已停止**，端口已释放；未触碰其它 Agent 的 JVM（`:8080`）。
- **Redis**：沿用当前 6379 实例（其它 Agent 亦在使用），**未执行 shutdown**；交付前可 `redis-cli -h 127.0.0.1 -p 6379 shutdown nosave`。
- **临时文件**：`logs/r3-e2e.ps1`、`logs/r3-assets/`（含 21MB 超限样本与上传夹具）、`logs/r3-app.pid` 已删除；保留原始证据日志 `logs/r3-*.log`（均被 `.gitignore` 忽略、不含密钥）。
- **安全**：未回显/未落盘任何密码、AccessKey、会话 Token、`PAYMENT_CALLBACK_SECRET`；OSS AK 仅由用户环境变量注入运行进程；`.env.local` 未被 git 跟踪。
- **git**：本验证**未执行任何 commit**、未修改源码/配置/测试/前端；唯一写入为覆盖本文件 `docs/evidence/M1-verification.md` 及被忽略的 `logs/`；代码树起止均为 HEAD `5a66401` 的干净状态（未提交项仅并发 G5 审查文档）。

## 附录 B：证据文件清单（轮次 3）

| 文件 | 内容 |
| --- | --- |
| `logs/r3-mvn-clean-test.log` / `r3-mvn-clean-package.log` / `r3-mvn-verify.log` | 后端命令完整回显（`Tests run: 202, Failures: 0, Errors: 0, Skipped: 0`；jar 体积） |
| `logs/r3-fe-type-check.log` / `r3-fe-test.log` / `r3-fe-build.log` | 前端回显（36 files / 233 tests / dist 体积） |
| `logs/r3-e2e-results.log` | 主 E2E 34 项逐条 PASS/FAIL（含 N-01 专项 9 项） |
| `logs/r3-e2e-followup.log` | 补充复验 9 项（注册限流取证 + 级联项全绿） |
| `logs/r3-db-check.log` | Flyway/生成列/唯一索引/课程还原状态/表计数 |
| `logs/r3-app.out.log` | 应用日志（0 unhandled、0 个 5xx、access denied→403、upload too large→400 正常映射） |
| `campuslearn-core/target/surefire-reports/` | 43 个测试类 XML（逐类求和 = 202） |

## 附录 C：本轮对开发库（`campuslearn`，共享）的数据变更

- **未新增用户**（注册限流 10/h 已饱和，主脚本注册请求被 429/6001 拒绝，未产生脏数据；补充复验使用轮次 2 的 `ver2_185535` / `ver2b_185535`）。
- 新增课程：id=10「三轮草稿课程 191141」（DRAFT，teacher_id=4）；**课程 1 经 N-01 验证后被还原**为原标题「Java 后端实战：Spring Boot 3 与微服务」、ON_SHELF，version=9（4 次写操作：PUT 改标题→PATCH 下架→PATCH 上架→PUT 还原标题，version 递增属预期）。
- 新增订单 1 笔：id=15（course5，REFUNDED，完整支付+退款链路）；新增 payment 1、refund 1、幂等记录若干；新增审计（退款/课程更新等）。
- 新增 OSS 对象 2 个（真实 PNG 封面 ×1 成功；伪造 PNG/超限文件被拒绝未入库）与课程文档若干；`files` 表 +1。
- 结束时库计数：users=15 / courses=10 / orders=15 / audit_logs=27 / files=11 / idempotency_records=15。
- 说明：dev 库为共享可变状态（含历史轮次与另一 JVM `:8080` 写入）；发布证据建议在干净库复跑（R-7）。
