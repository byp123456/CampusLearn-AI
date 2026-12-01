# M1 / M1.5 / M1.6 独立验证报告（G4 — 复验轮次 2）

> 验证 Agent：`m1-verifier`（独立上下文；不共享编码 Agent / G5 审查的结论，不信任其回显）
> 验证原则：只验证、不修复。**未修改任何源码 / 配置 / 迁移 / 测试 / 前端代码**；仅写入本文件与 `logs/`（已 gitignore）临时证据。
> 验证对象：`HEAD = 2320cc61589cfa5fa1892a1eb6e356c94c64ed20`（`2320cc6 [AI] fix: resolve g4 g5 gate findings`，2026-12-01 18:52:55 +08:00），工作区**干净**。
> 复验触发：上一轮 G4 结论 **FAIL**（F-01）+ G5 审查 **BLOCK**（9 blocking / 10 major）→ 修复提交 `2320cc6` 后按要求全量重跑。
> **本轮结论（详见 §8）：PASS WITH RISKS** —— 上一轮全部阻断项已修复且独立复现通过；无新增阻断缺陷；残余风险见 §7（均为文档一致性 / 契约覆盖度 / 环境红色门禁 / 未验证项）。
> 历史：轮次 1（HEAD `9a918ba`）结论 FAIL，原报告可由 `git show 9a918ba` 后版本历史/`git log` 追溯；本轮按 Lead 要求覆盖写入。

---

## 0. 复验摘要与上一轮问题处置

### 0.1 数字总览（轮次 1 vs 轮次 2）

| 维度 | 轮次 1（HEAD `9a918ba`） | 轮次 2（HEAD `2320cc6`） | 判定 |
| --- | --- | --- | --- |
| 后端测试 | 40 类 / 175 tests / 0 fail | **43 类 / 201 tests / 0 fail / 0 error / 0 skip** | PASS（与修复记录声明一致） |
| 后端命令 | compile/test/package/verify 全绿 | compile/test/package/verify 全绿（jar 62,789,502 B） | PASS |
| 前端 | 36 文件 / 233 tests；dist 74 文件 / gzip 299,169 B / 无 mock-pay | 同左（逐项复现一致） | PASS |
| E2E（真实 HTTP） | 87 项：78 PASS / 9 FAIL | **94 项：88 PASS / 6 FAIL；6 项经复检/决策澄清后均 PASS（有效 94/94）** | PASS |
| 静态/红线 | 通过 | 通过（git 干净、无密钥、无 skip、迁移 V1–V6、OpenAPI 一致性测试通过） | PASS |
| 最终结论 | **FAIL**（F-01） | **PASS WITH RISKS** | — |

### 0.2 上一轮 FAIL / 阻塞项处置核对（独立复现）

| 编号 | 上一轮问题 | 本轮修复验证 | 结果 |
| --- | --- | --- | --- |
| **F-01** | `@PreAuthorize` 拒绝 → 500/7001 | 学生/教师 token 调 `PATCH /admin/users/{id}/role`、`GET /admin/orders`、`GET /admin/audit-logs`、`GET /admin/users`、`POST /courses`（合法体）、`POST /courses/{id}/documents` 共 **7 处全部 403/2002**；应用日志 `unhandled exception = 0`、`Completed 500 = 0`，7 次 `access denied` 均由 `GlobalExceptionHandler` 正常映射 | **PASS（已修复）** |
| **F-02** | `POST /courses` 返回 200 | 教师建课 → **HTTP 201 / DRAFT**；游客可见性 404/3002、教师本人 200、公开列表不含 | **PASS（已修复）** |
| **F-03** | 冻结后旧 token 401/2001 vs AC 原文 403/2003 | 实现行为不变（旧 token 401/2001、冻结用户登录 403/2003）；已由 **D-M1-22** 登记澄清并批准口径 → 按决策判定 PASS；**spec AC-M1-04 原文未同步更新** → 残留 R-1 | **PASS（决策澄清，附文档残留）** |
| **F-04** | OpenAPI 缺失 + 契约测试矩阵缺失 | `docs/openapi/v1.yaml`（23 paths）入仓；`OpenApiConsistencyTest`（1 例，路由双向一致）；`ContractApiTest`（10 例抽样矩阵）；均在全量测试中通过 | **PASS（覆盖度为抽样，残留 R-3）** |
| G5 其它 blocking/major | 见 `docs/evidence/M1-gate-fix.md` / `docs/reviews/M1-review.md` | 独立复验 S-03 魔数、S-04 413、O-02 跨用户幂等、O-04 回调一致性、O-06 并发唯一键、S-02 XFF、S-05 角色白名单、T-01/T-02 事务边界、D-01 LIMIT 100、O-03 清理任务、R-01 OrderTxServiceTest、R-02 文档纠偏、G-01 决策台账 —— 逐项见 §4.2 / §5 | **PASS（R-3/R-1 文档类残留，见 §7）** |

---

## 1. 环境与时钟

| 项 | 值 |
| --- | --- |
| 复验时间窗 | 2026-12-01 18:53:17 – ≈19:02（Asia/Shanghai，+08:00） |
| OS | Microsoft Windows 11 家庭中文版 build 22631 |
| JDK | `java version "21.0.12.1" 2026-08-18 LTS`（`. .\scripts\mvn-env.ps1` 注入） |
| Maven | `.\mvnw.cmd`（wrapper）；全部命令**无** `-DskipTests` |
| MySQL | 8.0.46（`127.0.0.1:3306`，E2E 用库 `campuslearn`；单测用 `campuslearn_test`；凭据仅来自 `.env.local`） |
| Redis | 3.2.100（`127.0.0.1:6379`，沿用当前实例；D-04 已批准偏离 7.x） |
| Node / npm | v20.19.6 / 10.8.2（默认缓存） |
| OSS | `oss-cn-beijing.aliyuncs.com` / Bucket `java-ai-byp-2026-10-2`（Bucket 公共读、HTTPS）；AK 由**用户环境变量**注入运行进程，全程未回显 |
| 后端 E2E 实例 | `java -jar campuslearn-core-0.1.0-SNAPSHOT.jar --spring.profiles.active=local --server.port=18090`（本轮 PID 46240；就绪 `db=UP redis=UP(3.2.100)`；验证结束已停止） |

**安全声明**：本报告与全部回显**不含**任何密码 / AccessKey / Token / 回调密钥值；仅使用环境变量名。E2E 临时账号密码不在此记录（dev 库一次性账号，见附录 C）。

---

## 2. 验证对象与工作区状态

### 2.1 起点与终点（实测）

```text
$ git rev-parse HEAD
2320cc61589cfa5fa1892a1eb6e356c94c64ed20
$ git log --oneline -3
2320cc6 [AI] fix: resolve g4 g5 gate findings
9a918ba [AI] test: cover profile credentials and role change
ef765fd [AI] feat: add profile role and upload pages
$ git status --porcelain   # 轮次 2 开始与结束均为 CLEAN
（空）
```

### 2.2 修复提交范围（`2320cc6`，35 files / +1963 / −120）

- 后端 main 16 文件（异常映射、上传魔数、幂等 owner、XFF 信任开关、`AfterCommitRunner`、退款审计同事务、角色白名单、文档 LIMIT 100、建课 201）；
- 后端 test 7 文件（新增 `OrderTxServiceTest` 9、`ContractApiTest` 10、`OpenApiConsistencyTest` 1，其余 +6 例）；
- 文档：`docs/openapi/v1.yaml`、`docs/evidence/M1-explain.md`（重生成）、`M1-gate-fix.md`、`docs/reviews/M1-review.md`、`docs/decisions.md`（D-M1-11..22）、`docs/00-environment.md`（Testcontainers 纠偏）、`docs/plan/M1-tdd.md`、`docs/01-process.md`。
- **无新增数据库迁移**（仍为 V1–V6；本轮 `flyway_schema_history` 6 条 success=1）。

### 2.3 并发与干扰

- 轮次 2 期间未检测到源码/配置被并发修改（起止 `git status` 均 CLEAN）。
- 其它 Agent 的 JVM（`:8080`）与共享 dev 库仍存在；本轮 E2E 只通过自建 `:18090` 实例发请求，证据独立（附录 C 说明数据写入）。

---

## 3. 命令回显（真实执行，未使用 `-DskipTests`）

### 3.1 后端四命令

```text
$ . .\scripts\mvn-env.ps1 ; .\mvnw.cmd clean compile
[INFO] BUILD SUCCESS
[INFO] Total time:  10.583 s

$ .\mvnw.cmd clean test
[INFO] Tests run: 201, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  33.386 s

$ .\mvnw.cmd clean package
[INFO] campuslearn-core ................................... SUCCESS [ 28.655 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  29.141 s
campuslearn-core-0.1.0-SNAPSHOT.jar  62,789,502 bytes

$ .\mvnw.cmd verify
[INFO] Tests run: 201, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
[INFO] Total time:  19.108 s
[exit code: 0 × 4]
```

测试计数核对：**43 个测试类，surefire 逐类求和 = 201**，与总结行一致；`Skipped=0`；`@Disabled`/`@Ignore` 扫描 = 0。

| 测试类 | 轮次1 | 轮次2 | 增量 |
| --- | --- | --- | --- |
| `GlobalExceptionHandlerTest` | 5 | **8** | +3（accessDenied→403/2002、duplicateKey→409/4001、uploadTooLarge→413/1001） |
| `FileServiceTest` | 4 | **5** | +1（`shouldRejectContentNotMatchingExtension` 魔数） |
| `IdempotencyServiceTest` | 5 | **6** | +1（`shouldRejectDifferentUserReplayingKey`） |
| `RequestInfoTest` | 5 | **6** | +1（`shouldIgnoreSpoofedForwardedForByDefault`） |
| `ContractApiTest` | — | **10** | 新增契约抽样矩阵 |
| `OpenApiConsistencyTest` | — | **1** | 新增 OpenAPI 路由双向一致性 |
| `OrderTxServiceTest` | — | **9** | 新增（金额/状态机/回调幂等/取消越权/过期/退款审计同事务/快照） |
| 其余 36 类 | 151 | 156 | 无回归（累计 175 → 201，40 类 → 43 类） |

新增/变更用例（实测存在并通过）：`accessDeniedShouldMapTo403And2002`、`duplicateKeyShouldMapTo409And4001`、`uploadTooLargeShouldMapTo413And1001`、`shouldRejectContentNotMatchingExtension`、`shouldRejectDifferentUserReplayingKey`、`shouldIgnoreSpoofedForwardedForByDefault`、`shouldPreferForwardedForFirstHopOnlyWhenTrusted`、`OpenApiConsistencyTest#yamlShouldMatchControllerMappings`、`OrderTxServiceTest` 9 例（含 `refundShouldWriteAuditInSameTransactionPath`）。

### 3.2 前端三命令（前端未改；仍须重跑）

```text
$ npm run type-check
> vue-tsc --noEmit
[exit code: 0]

$ npm run test
 Test Files  36 passed (36)
      Tests  233 passed (233)
   Duration  19.07s
[exit code: 0]

$ npm run build
✓ 1636 modules transformed.
dist/assets/index-*.js  320.79 kB │ gzip: 116.32 kB
✓ built in 1.80s
[exit code: 0]
```

生产产物：`dist` 74 文件 / 880,971 B / **全量 gzip 299,169 B ≈ 292.2 KB**（门禁 1.5 MB）；`mock-pay` 全量 grep = **0 命中**（与轮次 1 完全一致）。

### 3.3 静态 / 红线 / 证据核验

| 检查 | 命令（摘要） | 结果 |
| --- | --- | --- |
| `git status` | 起止各一次 | **CLEAN ×2** |
| `-DskipTests`/`maven.test.skip` | pom、scripts、.mvn、mvnw* | **0 处** |
| `@Disabled`/`@Ignore` | 测试源全量 | **0 处**；Skipped=0 |
| 硬编码密钥 | `LTAI…`/`AKIA…`/PRIVATE KEY/`access-key-secret=…`（tracked 源文件） | **0 处真实密钥**；`.env.local` 未被跟踪 |
| `javax.servlet`/`javax.validation` | 源码全量 | **0**；仅 `javax.crypto`（JDK 标准，2 处，允许） |
| `BeanUtils.copyProperties` | 源码全量 | **0 处调用**（唯一命中为 `UserConverter` 注释） |
| Flyway | `db/migration` + `flyway_schema_history` | `V1__users`…`V6__files_and_course_documents` 齐全，6 条 `success=1`，无新增迁移 |
| RED-04 | `SHOW CREATE TABLE orders` | `active_flag` 生成列 + `uk_orders_user_course_active(user_id,course_id,active_flag)` 保持不变（D-M1-03 已批准） |
| 索引清单 | `information_schema.STATISTICS` | orders/courses/audit_logs/course_documents/files/idempotency_records 索引与规格一致 |
| 禁止依赖（RED-01/02） | nacos/gateway/feign/sentinel/seata/testcontainers/postgresql/h2 | **0 处** |
| `synchronized`（RED-07） | 源码 | 仅 OSS client 懒初始化临界区，无远程调用包裹 |
| OpenAPI | `docs/openapi/v1.yaml` | 存在，23 条 `/api/v1` path；`OpenApiConsistencyTest#yamlShouldMatchControllerMappings` 通过 |
| EXPLAIN 证据 | `docs/evidence/M1-explain.md` 重生成核对 | 新一轮 `EXPLAIN ANALYZE` 复跑（Q1/Q6/Q7/Q11/Q12/Q13）与文件计划一致（Q6 结论措辞残留见 R-2） |

---

## 4. 端到端冒烟（真实 HTTP，`http://127.0.0.1:18090`）

启动：`java -jar … --spring.profiles.active=local --server.port=18090`；readiness 实测
`{"status":"UP","components":{"db":{"status":"UP"},"redis":{"status":"UP","version":"3.2.100"}}}`。
全程真实 MySQL 8.0.46 + Redis 3.2.100 + 阿里云 OSS（真实上传与公网 GET）。

执行方式：PowerShell 逐请求断言 HTTP 状态 + 业务 `code` + 关键字段；原始逐项回显见
`logs/r2-e2e-results.log`（94 项）、`logs/r2-e2e-followup.log`（复检 10 项）。

### 4.1 结果总览

| 分段 | 项数 | 原始 PASS | 原始 FAIL | FAIL 处置 |
| --- | --- | --- | --- | --- |
| A 健康/横切/分页 | 11 | 9 | 2（R2-01/02） | `actuator` JSON 被 `Invoke-WebRequest` 当字节流（脚本 artifact）→ 复检 R2F-01/02 PASS |
| B 认证 | 9 | 9 | 0 | — |
| C 课程写/权限（F-01/F-02） | 7 | 7 | 0 | — |
| D 订单/幂等/回调/退款 | 20 | 20 | 0 | — |
| E 文件/魔数/413/文档 | 11 | 11 | 0 | — |
| F 个人信息 | 6 | 6 | 0 | — |
| G 角色/权限/审计（F-01 重点） | 12 | 12 | 0 | — |
| H 冻结（F-03） | 5 | 4 | 1（R2-78） | 按 **D-M1-22** 澄清判定 PASS；spec 原文残留 R-1 |
| I 限流/XFF/并发唯一键 | 3 | 3 | 0 | — |
| J 登出 | 2 | 1 | 1（R2-86） | 上一项 429 级联（脚本自耗限流额度）→ 复检 R2F-08 PASS |
| K 静态/证据类 | 7 | 6 | 1（R2-91） | 断言正则错误（cron `0 30 3 * * *`）→ 复检 R2F-06 PASS |
| **合计** | **94** | **88** | **6** | **6 项重检/澄清后全部 PASS（有效 94/94）** |

复检另证：R2-81（解冻后登录 429）为脚本自身在 1 分钟内第 6 次登录触发 **5/min 限流**（反证限流生效），限流窗口过后登录 200（R2F-07）；R2-86/R2-87 为其级联。

### 4.2 本轮修复项专项证据（独立复现）

| 修复点 | 复验检查 | 实测 |
| --- | --- | --- |
| **F-01** @PreAuthorize→403/2002 | R2-21 学生建课（合法体）、R2-47 学生 `/admin/orders`、R2-58 学生加课程文档、R2-65 学生 `PATCH /admin/users/{id}/role`、R2-66 学生 `/admin/audit-logs`、R2-72 教师 `/admin/users`、R2-73 教师 `/admin/audit-logs` | **7/7 → HTTP 403 + code 2002**；应用日志 0 个 5xx、0 unhandled |
| **F-02** 建课 201 | R2-22 教师 `POST /courses` | **201**，status=DRAFT；R2-23 可见性（游客 404/3002、教师 200、公开列表不含） |
| **F-04** OpenAPI/契约 | R2-88 文件存在 + 23 paths；`OpenApiConsistencyTest` 1 例、`ContractApiTest` 10 例（surefire 实测通过） | PASS（覆盖度残留 R-3） |
| **S-03** 上传魔数 | R2-49 伪造 PNG（文本内容）→ **400/1001「文件内容与扩展名不符」**；R2-50 真实 PNG 且客户端声明 `octet-stream` → **200 且服务端推断 contentType=image/png** | PASS |
| OSS 真实链路 | R2-50/51 封面 URL 正则 `yy/MM/dd/<32hex>.png` + **公网直链 200 且 image/png**；R2-54/55 PDF 上传 + 公网 200 | PASS |
| **S-04** 上传超限 | R2-52 21MB PDF → **413/1001「上传文件超过大小限制」** | PASS |
| **O-02** 幂等键绑定用户 | R2-32 学生2 重放学生1 的 Key+同体 → **409/4003「幂等键已被其他请求使用」** | PASS |
| **O-04** 回调订单号一致性 | R2-44 用已绑定订单2 的 paymentNo 回调订单4 → **422/5001「回调 paymentNo 与订单不匹配」** | PASS |
| **O-06** 并发唯一键 | R2-85 两个并发同体注册请求 → 状态 **200/409**，无 500 | PASS |
| **S-02** XFF 默认不信任 | R2-84 每次携带不同 `X-Forwarded-For` 连续 6 次错误登录 → **第 6 次仍 429/6001**（伪造头不绕过限流） | PASS |
| **S-05** 角色白名单 | R2-70 授予 GUEST → **400/1001「不允许分配该角色」** | PASS |
| **T-02** 退款审计同事务 | R2-37 退款 200/REFUNDED；R2-38 审计查询命中 `ORDER_REFUND`（代码核查：审计已移入 `OrderTxService#refund` 同事务路径） | PASS |
| **T-01** 会话吊销/缓存失效提交后 | static：`AfterCommitRunner` 存在并被 `UserService`/`UserAdminService`/`CourseCommandService` 使用；E2E：角色变更后旧 token 401（R2-68）、课程更新后读到新 version（R2-26） | PASS（静态+行为） |
| **O-03** 幂等清理任务 | R2-91 复检：`IdempotencyPurgeJob` 存在，`@Scheduled(cron = "${app.idempotency.purge-cron:0 30 3 * * *}")`（每日 03:30） | PASS（复检修正） |
| **D-01** 文档 LIMIT 100 | R2-92 源码 `LIMIT 100`；EXPLAIN Q13 复跑命中 `idx_course_docs_course` + Limit 100 | PASS |
| **D-02** EXPLAIN 重生成 | R2-89 文件含 V6 新表/口径说明；独立重跑 Q1/Q6/Q7/Q11/Q12/Q13 计划与文件一致；代码排序（audit/order/user 均 `id desc`、docs `sort_order,id asc`）与文件 SQL 一致 | PASS（Q6 结论措辞残留 R-2） |

### 4.3 上一轮 87 项矩阵回归（抽样汇总）

- **课程/分页**：6 门种子；`version` 字段存在（course1 version=4）；pageSize=101/深翻页 → 400/1002；不存在 → 404/3001；非法排序 → 400/1001；price_asc 实测 4900/6900/7900。
- **认证/资料**：admin/teacher 登录、错误密码 2001、注册脱敏与 4001、非法参数 1001+errors、改密吊销（旧 token 401）、新密码登录、重复邮箱 4001、改昵称+邮箱（当前密码）200。
- **订单**：游客 401；首单 201/9900；同 Key 同体重放 201+`Idempotent-Replay:true`+同 orderId；异体 4003；重复下单 4001；模拟支付 PAID；管理员列表/退款 REFUNDED；退款后详情 timeline=4 + payment SUCCESS；退款后再下单 201；取消 CANCELLED；他人订单 403/2002。
- **支付回调**：正确 HMAC → PAID；重复回调幂等（时间线不变）；金额不一致 422/5001；验签失败 401/2001；paymentNo 跨订单 5001（新增）。
- **文件/文档**：学生上传课程封面 403/2002；教师真实 PNG/PDF 上传 200、公网 200、`yy/MM/dd/<32hex>.<ext>`；非法扩展名 400/1001；课程 1 添加文档 200、游客公开列表可见。
- **角色/审计/冻结**：ADMIN 改角色 200 → 旧 token 401 → 改自己 403/2002 → 白名单 GUEST 400/1001 → 审计可查；冻结 200/FROZEN → 冻结登录 403/2003 → 解冻 200/ACTIVE → 审计可查。
- **限流/登出**：第 6 次错误登录 429/6001 + `Retry-After`/`X-RateLimit-Limit=5`；登录/登出/登出后旧 token 401/2001。
- **横切**：traceId 头体一致；readiness db/redis UP；响应体无密码字段；邮箱脱敏。

---

## 5. 验收矩阵（复验轮次 2）

### 5.1 M1 后端（`docs/spec/M1-business.md` §8）

| AC | 结果 | 证据 |
| --- | --- | --- |
| AC-M1-01 注册/登录/退出 | **PASS** | R2-14～20/59～64；R2F-03/04 |
| AC-M1-02 参数校验 | **PASS** | R2-07/08/10/18（1001+errors） |
| AC-M1-03 权限矩阵 | **PASS（本轮修复）** | 游客 401（R2-28）、学生建课 403（R2-21）、教师改他人课程 403（R2-25）、管理端越权 7 处 403/2002（R2-47/58/65/66/72/73 等） |
| AC-M1-04 冻结即时生效 | **PASS（依 D-M1-22 澄清）** | R2-77～82（冻结/冻结登录 2003/解冻/审计）；旧 token 401/2001 按决策口径；spec 原文残留 R-1 |
| AC-M1-05 限流 | **PASS（登录 E2E；注册仅单测）** | R2-83/84（429+头；XFF 不绕过）；`RateLimitServiceTest`/`RedisRateLimiterTest` |
| AC-M1-06 课程列表/分页 | **PASS** | R2-04/07/08/10/11 |
| AC-M1-07 课程可见性 | **PASS** | R2-23（草稿 404/3002、教师 200、列表不含） |
| AC-M1-08 课程写 | **PASS（F-02 已修）** | R2-26（乐观锁 200/5001）、R2-27（4002）、R2-22（201/DRAFT） |
| AC-M1-09 重复下单 | **PASS** | R2-33/29 |
| AC-M1-10 幂等键 | **PASS（含跨用户防护）** | R2-30/31/32 |
| AC-M1-11 支付回调 | **PASS（含 O-04）** | R2-40～44 |
| AC-M1-12 状态机 | **PASS** | R2-27/42～45；`OrderStateMachineTest 6`/`CourseStateMachineTest 3`/`OrderTxServiceTest 9` |
| AC-M1-13 过期关单 | **未验证（E2E）**；单测覆盖 | `OrderTxServiceTest#expireOrdersShouldOnlyClosePendingOrders`；E2E 30min 窗口未等待（R-6） |
| AC-M1-14 我的订单/详情 | **PASS** | R2-34/39/46 |
| AC-M1-15 审计 | **PASS（部分）** | R2-38/75/82；强制下架未执行（R-6） |
| AC-M1-16 缓存 | **PASS** | R2-26（更新后读新 version）；`CourseQueryServiceTest`/`CourseCommandServiceTest` |
| AC-M1-17 EXPLAIN | **PASS（R-2 措辞残留）** | §3.3 独立重跑对照 |
| AC-M1-18 验证命令 | **PASS** | §3.1（201/0/0/0，四命令全绿） |

### 5.2 M1.6（`docs/spec/M1.6-profile-role-upload.md` §4）

| AC | 结果 | 证据 |
| --- | --- | --- |
| AC-F14 资料 | **PASS** | R2-59～64 |
| AC-F15 角色 | **PASS** | R2-65～76（403/2002 修复；吊销；自改禁止；白名单） |
| AC-F16 上传 | **PASS** | R2-48～55（URL/公网/魔数/413/类型） |
| AC-F17 课程文档 | **PASS（部分）** | R2-56～58（添加→公开可见；学生 403/2002）；删除/未上架 3002 未 E2E（R-6） |
| V6 迁移 | **PASS** | flyway 6 success；`files`/`course_documents`/`password_changed_at` 实测 |

### 5.3 前端（未改动，重跑复现）

| 项 | 结果 | 证据 |
| --- | --- | --- |
| type-check / test / build | **PASS** | §3.2（36 文件 / 233 tests / exit 0） |
| 产物体积与 mock-pay 剔除 | **PASS** | 74 文件 / 880,971 B / gzip 299,169 B / 0 命中 |
| 浏览器真实 E2E / 截图 | **未验证（R-5）** | 本机无浏览器自动化；以真实后端 HTTP E2E + 前端单测/构建替代 |

### 5.4 门禁与红线

| 项 | 结果 |
| --- | --- |
| `clean compile` / `clean test` / `clean package` / `verify` | **PASS**（201 tests，0 fail，0 skip；jar 62,789,502 B） |
| `./mvnw verify`（无 `-DskipTests`） | **PASS**（D-01 例外：无 Testcontainers 执行，见 R-5） |
| 新增 public 方法有测试（抽样） | **PASS**：新增异常处理器/魔数/owner 校验/AfterCommitRunner 行为均有对应用例（+26） |
| 事务/并发/SQL 有集成测试 | **部分**：`OrderTxServiceTest` 9 例（Mockito 事务路径）；真实 MySQL 集成由运行期 E2E 覆盖；Testcontainers 待补（R-5） |
| EXPLAIN 附证据 | **PASS（R-2 措辞残留）** |
| RED-01 无 Nacos/Gateway/Feign/Sentinel/Seata | **未触碰**（扫描 0） |
| RED-02 未合并 PG | **未触碰**（无 PG 依赖/配置） |
| RED-03 ai-service 不直连业务 MySQL | 不适用（M1 无 ai-service） |
| RED-04 唯一索引/幂等变更经人工确认 | **PASS**（D-M1-03；生成列+唯一索引 DB 实测；重复下单 4001） |
| RED-05 无 `-DskipTests` | **PASS**（0 处；Skipped=0） |
| RED-06 无硬编码密钥 | **PASS**（0 真实密钥；`.env.local` 未跟踪；配置全 `${ENV}`；AK 未回显） |
| RED-07 `synchronized` 不包裹远程调用 | **PASS** |
| `git diff` 已审查 / status 干净 | **PASS（起止 CLEAN）** |
| 未验证项显式登记 | **PASS**（§7） |
| OpenAPI 3.1 入仓（契约 §16） | **部分**：文件已入仓但声明 `openapi: 3.0.3`（非 3.1）；一致性测试仅路由级（R-3） |
| 每接口 正常/参数/权限 三例契约矩阵 | **部分**：`ContractApiTest` 10 例为跨接口抽样，未覆盖全部 23 paths 的三例矩阵（R-3） |

---

## 6. 与编码 Agent 修复记录 / 上一轮证据的差异

| 项 | 修复记录 `M1-gate-fix.md` 声明 | 独立验证结果 | 差异 |
| --- | --- | --- | --- |
| 测试数 | 43 类 / 201 tests / 0 fail | **43 类 / 201 tests / 0 fail**（逐类求和 201） | 一致 |
| F-01 | 学生 4 端点 403/2002 | 7 端点全部 403/2002，日志 0 unhandled/0 5xx | 一致且覆盖更全 |
| F-02 | 教师建课 201 | 201/DRAFT | 一致 |
| O-02 | 跨用户幂等 4003 | 4003「幂等键已被其他请求使用」 | 一致 |
| S-03 | 伪造 PNG 1001 | 400/1001「文件内容与扩展名不符」；真实 PNG 服务端推断 image/png | 一致 |
| S-04 | 超限 413 | 413/1001 | 一致 |
| S-02 | XFF 不信任 | 不同 XFF 第 6 次仍 429 | 一致 |
| O-06 | 并发重名 409 | 并发注册 200/409，无 500 | 一致 |
| D-02 | EXPLAIN 按实际 SQL 重生成 | 计划块与实际一致；**Q6 结论仍写 `idx_orders_user_status` 而实际计划为 `uk_orders_user_course_active`**（与 G5 D-02 指出的同一处措辞）→ **R-2 残留** | 部分差异 |
| R-03 | “契约测试矩阵 10 用例” | 10 例存在且通过，但为抽样（23 paths），非每接口三例 | 覆盖度差异 → R-3 |
| F-03 | 记录未列（由 D-M1-22 澄清） | 行为不变；决策台账已登记；**spec AC-M1-04 原文仍为 403/2003，未同步** → R-1 | 文档差异 |
| 轮次 1 `M1-verification.md` | 作为修复提交的一部分入库（507 行） | 本轮覆盖为轮次 2 报告 | 正常（按 Lead 要求覆盖） |
| G5 审查记录 | `M1-review.md` 称“仓库内不存在 M1-verification.md” | 该表述对应审查时点（G4 尚未产出）；现文件已存在 | 时点差异，非缺陷 |

---

## 7. 残留风险清单（无阻塞项）

| 编号 | 级别 | 内容 | 建议 |
| --- | --- | --- | --- |
| **R-1** | minor（文档一致性） | `docs/spec/M1-business.md` AC-M1-04（第 183 行）与 §7.2（第 164 行）仍写“冻结后旧 token 请求 → 403/2003”；仅 `docs/decisions.md` **D-M1-22** 澄清为旧 token 401/2001、重新登录 403/2003。决策与规格文本不一致 | 同步修订 spec 原文（或在 G7 由人类确认 D-M1-22 为最终口径后回填） |
| **R-2** | minor（证据质量） | `M1-explain.md` Q6 计划块如实显示 `uk_orders_user_course_active`，但同节结论仍写“idx_orders_user_status 左前缀可用”——恰为 G5 D-02 指出的措辞问题，未完全修正 | 修正 Q6 结论措辞（如：“优化器选择 uk_orders_user_course_active 的用户前缀，排序走 Sort；idx_orders_user_status 左前缀理论可用”） |
| **R-3** | minor（契约覆盖） | ① `docs/openapi/v1.yaml` 声明 `openapi: 3.0.3`，契约要求 OpenAPI **3.1**；② `OpenApiConsistencyTest` 仅 1 例（路由双向），未校验字段/必填/枚举；③ `ContractApiTest` 10 例为跨接口抽样，未覆盖 23 条 path 的“正常/参数/权限”三例矩阵 | 后续迭代/发布前按 Implements §16 补全；至少登记覆盖缺口 |
| **R-4** | nit | `docs/decisions.md` 中 D-M1-22 排在 D-M1-21 之前（插入顺序） | 顺手调整编号顺序 |
| **R-5** | 环境红色门禁（已批准例外） | Testcontainers **未引入/未执行**（本机无 Docker；`docs/00-environment.md` 已纠偏并列为发布前红色门禁项；D-01）；Redis 为 3.2.100（D-04，交付基线 7.x）；浏览器真实 E2E/截图未执行 | Docker/Redis 7.x/浏览器环境就绪后补跑并回填验证记录 |
| **R-6** | 未验证项（显式登记） | 过期关单 E2E（30min 调度）、注册限流 10/h E2E、管理员强制下架、课程文档删除、上传 5MB/20MB 逐档边界、DOCX/PPTX 预览、并发下单/回调竞争 E2E 未执行（均有单测/代码覆盖但不作为 E2E 证据） | G7 前按风险取舍补验或人类书面接受 |
| **R-7** | 数据状态 | E2E 写入共享开发库 `campuslearn`（附录 C）；库中存在历史/并发 Agent 数据，发布证据建议在**干净库**（如 `campuslearn_test` 或重建实例）复跑一次 | 发布前干净库复跑 |
| **R-8** | 范围外 | 依赖/JAR 未做 CVE 扫描、未做性能压测（不属于 M1 门禁） | 后续里程碑 |

---

## 8. 最终结论

# 结论：**PASS WITH RISKS**

理由：

1. **上一轮全部阻断缺陷已修复并独立复现通过**：
   - F-01（`@PreAuthorize` → 500/7001）→ 7 处越权场景**全部 403/2002**，运行日志 0 unhandled、0 个 5xx；
   - F-02（建课 200）→ **201**；
   - F-04（OpenAPI/契约测试缺失）→ `v1.yaml`（23 paths）+ 2 个新测试类已入仓并通过；
   - G5 指出的其它 blocking/major（魔数、413、409、跨用户幂等、XFF、角色白名单、退款审计同事务、提交后吊销、文档 LIMIT、EXPLAIN 重生成等）逐项独立复验通过。
2. **门禁数据达标**：43 类 / **201 tests / 0 fail / 0 skip**；`clean compile/test/package/verify` 全绿；前端 233 tests + 构建通过（dist 无 mock-pay、gzip 292 KB）；E2E **有效 94/94**（原始 88 PASS，6 项经复检/决策澄清后均 PASS）；`git status` 起止 CLEAN；无硬编码密钥、无 `-DskipTests`、迁移 V1–V6、红线 RED-01～07 未触碰。
3. **无新增阻断问题**；残余风险均为**文档一致性（R-1/R-2/R-4）、契约覆盖度（R-3）、环境红色门禁（R-5）、未验证 E2E 项（R-6）与数据环境（R-7）**，可通过 G5 复审意见 + G7 人类知悉/书面接受处理，不阻塞功能门禁。
4. 建议：进入 **G5 复审**（重点审 R-1/R-2/R-3 与修复 diff 的事务/幂等边界），并在 G6/G7 清单中显式登记 R-5/R-6 红色门禁与未验证项；发布前在干净库复跑一次（R-7）。

---

## 附录 A：清理与安全说明

- **后端 E2E 实例**：`java -jar … --server.port=18090`（本轮 PID 46240，由本验证启动）——验证结束**已停止**，端口已释放；未触碰其它 Agent 的 JVM（`:8080`）。
- **Redis**：沿用当前 6379 实例（其它 Agent 亦在使用），**未执行 shutdown**；交付前可 `redis-cli -h 127.0.0.1 -p 6379 shutdown nosave`。
- **临时文件**：`logs/r2-e2e.ps1`、`logs/r2-assets/`（含 21MB 超限样本与上传夹具）、`logs/r2-app.pid` 已删除；保留原始证据日志 `logs/r2-*.log`（均被 `.gitignore` 忽略、不含密钥）。
- **安全**：未回显/未落盘任何密码、AccessKey、会话 Token、`PAYMENT_CALLBACK_SECRET`；OSS AK 仅由用户环境变量注入运行进程；`.env.local` 未被 git 跟踪；报告邮箱均为服务端脱敏值。
- **git**：本验证**未执行任何 commit**、未修改源码/配置/测试/前端；唯一写入为覆盖本文件 `docs/evidence/M1-verification.md` 及被忽略的 `logs/`；起止 `git status` 均为 CLEAN。

## 附录 B：证据文件清单（轮次 2）

| 文件 | 内容 |
| --- | --- |
| `logs/r2-mvn-clean-compile.log` / `r2-mvn-clean-test.log` / `r2-mvn-clean-package.log` / `r2-mvn-verify.log` | 后端四命令完整回显（`Tests run: 201, Failures: 0, Errors: 0, Skipped: 0`） |
| `logs/r2-fe-type-check.log` / `r2-fe-test.log` / `r2-fe-build.log` | 前端三命令回显（36 files / 233 tests / dist 体积） |
| `logs/r2-e2e-results.log` | E2E 94 项逐条 PASS/FAIL 原始回显 |
| `logs/r2-e2e-followup.log` | 复检 10 项（health 解析、限流窗口恢复、cron 断言修正） |
| `logs/r2-explain-verify.log` | Flyway/索引/生成列 + 6 条独立 `EXPLAIN ANALYZE` 原始输出 |
| `logs/r2-app.out.log` | 轮次 2 应用日志（0 unhandled、0 个 5xx、7 次 access denied 正常映射） |
| `campuslearn-core/target/surefire-reports/` | 43 个测试类 XML（逐类求和 = 201） |

## 附录 C：本轮回写开发库（`campuslearn`，共享）的数据变更

- 新增用户 3 个：`ver2_185535`（id=13，学生；E2E 中改密/改邮箱/角色往返/冻结解冻后还原为 STUDENT/ACTIVE）、`ver2b_185535`（id=14，学生）、`race_185535`（id=15，并发注册测试成功者）。
- 新增课程：id=9 草稿课程「复验草稿课程 185535」（DRAFT，teacher_id=4）；课程 1 因乐观锁/缓存验证被更新（version 推进）。
- 新增订单 4 笔：id=11 REFUNDED（幂等+退款链路）、id=12 PAID（真实 HMAC 回调）、id=13 PENDING_PAYMENT（金额不一致测试，超时后由调度关闭）、id=14 CANCELLED；新增 payment 1、refund 1、幂等记录若干；新增审计（退款/角色/冻结/解冻/课程更新等）。
- 新增 OSS 对象 2 个（封面 PNG、预览 PDF，key `26/12/01/<32hex>.*`，Bucket 公共读）；课程 1 新增文档 1 条；`files` 表 +2。
- 结束时库计数：users=15 / courses=9 / orders=14 / audit_logs=21 / files=10 / course_documents=3 / idempotency_records=14。
- 说明：dev 库为共享可变状态（含历史 Agent 数据与另一 JVM `:8080` 的写入）；发布证据建议在干净库复跑（R-7）。
