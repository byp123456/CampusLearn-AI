# M1 业务闭环 — 阶段规格（Spec）

> 依据：`CampusLearn_AI_PRD.md`（M1）、`Implements.md`（v1.1 契约）、`AGENTS.md`、`TECH_STACK.md`。
> M1 出口：**用户 / 课程 / 订单 P0 闭环可用；重复下单与重复回调被拦截；订单状态机测试通过。**

- 阶段：M1 业务闭环
- 状态：**待人类审批（含 RED-04 专项审批）**
- 起草：Lead（2026-11-30）
- 前置：M0 底座完成（`docs/spec/M0-core.md`）

---

## 1. 已冻结输入

| 编号 | 决策 | 来源 |
| --- | --- | --- |
| D-03 | 支付用**模拟回调**（预留验签接口）；本期**后端 API 为主**，不做前端；知识库文档格式 **Markdown + PDF 文本层优先**；Ollama 为**可选 profile**；AI 评测集 **50–200 条** | PRD §15 默认建议，用户 2026-11-30 确认冻结 |
| D-01 | 集成测试先跑本地真实 MySQL 8 + 真实 Redis；Testcontainers 代码保留，Docker 就绪后补跑 | `docs/00-environment.md` |

## 2. 范围

### 2.1 In Scope（M1 必须）

| 域 | 内容 | 对应 |
| --- | --- | --- |
| 认证 | 注册、登录、退出、当前用户、更新资料；Redis 会话；BCrypt；统一 401/2001 | USER-01/02、契约 §3.1–3.5 |
| 权限 | GUEST/STUDENT/TEACHER/OPERATOR/ADMIN；403/2002；冻结用户 403/2003 | USER-03、契约 §1.4/§15 |
| 限流 | 登录（IP+账号 5/min 滑动窗口）、注册（IP 10/h 滑动窗口）、管理端写操作（30/min 令牌桶）；429/6001 + 限流响应头 | 契约 §1.7 |
| 用户管理 | 冻结/注销（二次确认 `confirm=true`）、审计 | USER-04、契约 §3.6 |
| 课程 | 列表（筛选/排序/分页上限）、详情（上下架可见性）、创建/更新（乐观锁）/上下架软下架、教师本人校验 | COURSE-01/02/04、契约 §4.1–4.5 |
| 订单 | 创建（`Idempotency-Key`）、我的订单、详情、取消、模拟支付回调、退款（二次确认）、状态机、过期关单 | ORDER-01~04、契约 §5.1–5.6、§17.1 |
| 后台 | 用户列表、订单列表、审计日志查询、课程强制下架 | ADMIN-01、契约 §10.1–10.4 |
| 横切 | 分页守门（page*pageSize≤10000）、乐观锁（5001）、审计（同事务）、缓存（课程详情）、`EXPLAIN` 证据 | PRD §5/§7/§8 |
| 测试 | 每接口：正常 + 参数错误 + 权限错误；幂等/回调/状态机集成测试；真实 MySQL + Redis | 契约 §16 |

### 2.2 Out of Scope（M1 不做，不得偷做）

- AI 答疑、RAG、DashScope、Resilience4j、pgvector、内部签名接口（M2）。
- 推荐、埋点、FAQ、质量台（M3）。
- 课程与知识库文档绑定 `POST /courses/{id}/documents`（依赖 M2 文档模型；**显式延后并登记**，不是遗漏）。
- 流式 SSE、Micrometer/Prometheus/Zipkin、RocketMQ。
- 真实支付渠道对接（仅模拟回调 + 验签算法）。
- 前端/管理端页面。

## 3. 关键决策（需审批，标 ★ 为红线相关）

| 编号 | 决策 | 理由 | 状态 |
| --- | --- | --- | --- |
| D-M1-01 | 鉴权用 **Spring Security 6 stateless 过滤器链** + Redis opaque token（UUID），不用 JWT | 需要 401/403 精确映射与角色注解；JWT 无法主动登出/冻结即时生效 | 待审批 |
| D-M1-02 | 会话 Token 存 Redis：`auth:token:{token}` → `{userId,role,status}`，TTL 7200s；另存 `auth:uid:{userId}` Set 用于冻结时批量吊销 | 对齐契约 §3.2 `expiresIn=7200`；冻结即时失效 | 待审批 |
| D-M1-03 ★ | 订单唯一性用 **生成列 + 复合唯一索引**：`active_flag = CASE WHEN status IN ('PENDING_PAYMENT','PAID') THEN 1 ELSE NULL END STORED`，`UNIQUE(user_id, course_id, active_flag)` | MySQL 无部分唯一索引；NULL 不参与唯一，取消/过期自动释放名额。**属 RED-04，必须人工审批** | 待审批 |
| D-M1-04 | 手机号**只存脱敏值**（如 `138****5678`），M1 不采集明文、不做加解密；如需短信能力再引入 AES-GCM | 满足"加密或脱敏存储"且不引入密钥管理复杂度 | 待审批 |
| D-M1-05 | 幂等记录落表 `idempotency_record`（Key 主键 + 请求体 sha256 + 响应快照 + 24h 过期），Redis 仅做快速预判 | 契约 §1.6 要求"同 Key 同体返回首次结果/异体 409/并发 409"，必须有持久化权威记录 | 待审批 |
| D-M1-06 | 数据库迁移用 **Flyway**（`V1__`…`V4__`），生产禁用 `ddl-auto` | 可审计、可回放；EXPLAIN 有稳定 schema | 待审批 |
| D-M1-07 | 集成测试基类**双数据源**：Docker 可用 → Testcontainers；不可用 → 本地 MySQL/Redis（环境变量注入） | 同时满足 D-01 与 AGENTS 的 Testcontainers 最终目标 | 待审批 |
| D-M1-08 | 审计与业务写操作**同事务**插入（同步），不同步到消息队列 | 保证"有写必有审计"；M1 无 MQ | 待审批 |
| D-M1-09 | `tags`/`interestTags` 用 MySQL JSON 列（≤10 个，大小写不敏感归一存小写） | 无按标签检索的 P0 需求；M3 再评估拆表 | 待审批 |
| D-M1-10 | 版本锁定：MyBatis-Plus 3.5.x（实现时取仓库最新可用补丁）、Flyway 随 Boot 3.3 BOM、spring-security 随 Boot | 遵守 AGENTS §2；补丁以实际解析成功为准 | 待审批 |

## 4. 数据模型（MySQL 8.0，InnoDB，utf8mb4_0900_ai_ci，DATETIME(3)）

> 迁移文件：`campuslearn-core/src/main/resources/db/migration/V1__user.sql`、`V2__course.sql`、`V3__order.sql`、`V4__audit_idempotency.sql`。
> 所有表含 `created_at`、`updated_at`（`updated_at ON UPDATE CURRENT_TIMESTAMP(3)`）。

### 4.1 user

| 列 | 类型 | 约束 |
| --- | --- | --- |
| id | BIGINT UNSIGNED | PK AUTO_INCREMENT |
| username | VARCHAR(32) | NOT NULL，`uk_username` |
| email | VARCHAR(128) | NOT NULL，`uk_email` |
| password_hash | VARCHAR(100) | NOT NULL（BCrypt，强度 10） |
| nickname | VARCHAR(32) | NOT NULL |
| avatar_url | VARCHAR(512) | NULL |
| phone | VARCHAR(20) | NULL（仅脱敏值，D-M1-04） |
| role | VARCHAR(16) | NOT NULL DEFAULT 'STUDENT' |
| major | VARCHAR(64) | NULL |
| interest_tags | JSON | NULL，≤10，存归一后小写 |
| status | VARCHAR(16) | NOT NULL DEFAULT 'ACTIVE'（ACTIVE/FROZEN/CANCELLED） |
| version | INT | NOT NULL DEFAULT 0（乐观锁） |

索引：`uk_username`、`uk_email`、`idx_role_status(role, status)`、`idx_created_at(created_at)`。

### 4.2 course / course_chapter

course：`id` PK；`title VARCHAR(128)`；`description TEXT`；`cover_url VARCHAR(512)`；`teacher_id BIGINT`；`category VARCHAR(32)`；`major VARCHAR(64)`；`tags JSON`；`difficulty VARCHAR(16)`；`price_cent INT UNSIGNED`；`student_count INT UNSIGNED DEFAULT 0`；`status VARCHAR(16)`（DRAFT/ON_SHELF/OFF_SHELF）；`version INT`；`created_at/updated_at`。

索引：`idx_status_category_major(status, category, major)`、`idx_teacher(teacher_id)`、`idx_status_hot(status, student_count)`、`idx_created_at(created_at)`。

course_chapter：`id` PK；`course_id BIGINT`；`title VARCHAR(128)`；`sort_order INT`；索引 `idx_course_sort(course_id, sort_order)`。

### 4.3 order 域（★ RED-04 审批对象）

order：`id` PK；`order_no CHAR(20)` `uk_order_no`；`user_id`；`course_id`；`course_snapshot JSON`（title/priceCent 冻结）；`amount_cent INT UNSIGNED`；`status VARCHAR(20)`；`expire_at DATETIME(3)`；`paid_at`；`cancelled_at`；`cancel_reason VARCHAR(200)`；`version INT`；`created_at/updated_at`。

- 生成列：`active_flag TINYINT GENERATED ALWAYS AS (CASE WHEN status IN ('PENDING_PAYMENT','PAID') THEN 1 ELSE NULL END) STORED`。
- 唯一：`uk_user_course_active(user_id, course_id, active_flag)`（★）。
- 索引：`idx_user_status(user_id, status, id)`、`idx_status_expire(status, expire_at)`、`idx_course(course_id)`。

order_status_history：`id`、`order_id`、`from_status`、`to_status`、`operator_id`、`reason VARCHAR(200)`、`created_at`；`idx_order(order_id, id)`。

payment：`id`、`payment_no VARCHAR(40) uk_payment_no`、`order_id`、`order_no CHAR(20)`、`amount_cent`、`status VARCHAR(16)`、`paid_at`、`created_at`；`idx_order(order_id)`。

refund：`id`、`refund_no VARCHAR(40) uk_refund_no`、`order_id`、`amount_cent`、`status VARCHAR(16)`、`reason VARCHAR(200)`、`operator_id`、`created_at`、`confirmed_at`；`uk_order(order_id)`（原型一单一退款）。

### 4.4 横切表

idempotency_record：`idempotency_key VARCHAR(64) PK`、`user_id`、`request_hash CHAR(64)`、`response_body JSON NULL`、`http_status SMALLINT NULL`、`state VARCHAR(16)`（PROCESSING/COMPLETED）、`created_at`、`expires_at`；`idx_expires(expires_at)`。

audit_log：`id`、`actor_id`、`actor_role VARCHAR(16)`、`action VARCHAR(64)`、`target_type VARCHAR(32)`、`target_id VARCHAR(64)`、`before_hash CHAR(64) NULL`、`after_hash CHAR(64) NULL`、`result VARCHAR(16)`、`ip VARCHAR(64)`、`user_agent VARCHAR(256)`、`trace_id VARCHAR(64)`、`created_at`；`idx_actor_time(actor_id, created_at)`、`idx_action_time(action, created_at)`、`idx_target(target_type, target_id)`。

### 4.5 缓存与 Redis Key 规范

| Key | 类型 | TTL | 用途 |
| --- | --- | --- | --- |
| `auth:token:{token}` | String(JSON) | 7200s | 会话 |
| `auth:uid:{userId}` | Set | 7200s | 用户会话集合（冻结/注销时批量吊销） |
| `course:detail:{courseId}` | String(JSON) | 300s | 课程详情缓存（写操作失效） |
| `rate:login:{ip}:{account}` | ZSet(Lua 滑动窗口) | 窗口自动清理 | 登录限流 |
| `rate:register:{ip}` | ZSet | 1h | 注册限流 |
| `rate:admin:{userId}` | Hash(Lua 令牌桶) | 按令牌补充 | 管理端写限流 |
| `order:idem:{key}` | String | 24h | 幂等快速预判（DB 为权威） |

禁止存敏感明文（密码、完整手机号、Token 原文入日志）。

## 5. 状态机

- **订单**：`PENDING_PAYMENT → PAID | CANCELLED | EXPIRED`；`PAID → REFUNDING → REFUNDED`。非法流转 → `4002`（409）。取消/过期释放 `active_flag` 名额。
- **课程**：`DRAFT → ON_SHELF ↔ OFF_SHELF`；非法 → `4002`。
- **用户**：`ACTIVE → FROZEN → ACTIVE`；`ACTIVE/FROZEN → CANCELLED`（终态）。
- 所有流转写 `order_status_history`（订单）/ 审计（课程、用户）。

## 6. 接口落地清单（M1）

| 方法 | 路径 | 权限 | 说明 |
| --- | --- | --- | --- |
| POST | `/api/v1/auth/register` | GUEST | 唯一校验、复杂度、限流 |
| POST | `/api/v1/auth/login` | GUEST | 统一失败文案；冻结 2003；限流 |
| POST | `/api/v1/auth/logout` | 登录态 | 删会话 |
| GET | `/api/v1/users/me` | 登录态 | 脱敏 VO |
| PUT | `/api/v1/users/me` | 登录态 | 乐观锁 version |
| PATCH | `/api/v1/admin/users/{userId}/status` | ADMIN | `confirm=true`，审计 |
| GET | `/api/v1/courses` | GUEST+ | 筛选/排序白名单/分页上限 |
| GET | `/api/v1/courses/{courseId}` | GUEST+ | 未上架仅本人教师/管理员 |
| POST | `/api/v1/courses` | TEACHER/OPERATOR/ADMIN | 默认 DRAFT |
| PUT | `/api/v1/courses/{courseId}` | TEACHER 本人/OPERATOR/ADMIN | 乐观锁 |
| PATCH | `/api/v1/courses/{courseId}/status` | 同上 | 上下架；强制下架审计 |
| POST | `/api/v1/orders` | STUDENT | `Idempotency-Key` 必填 |
| GET | `/api/v1/orders` | 本人/ADMIN | 分页；ADMIN 可按 userId |
| GET | `/api/v1/orders/{orderId}` | 本人/ADMIN | 含 payment/timeline |
| POST | `/api/v1/orders/{orderId}/cancel` | 本人/ADMIN | 状态机 |
| POST | `/api/v1/orders/payment/callback` | 支付方（验签） | 幂等 + 金额校验 |
| POST | `/api/v1/admin/orders/{orderId}/refund` | ADMIN | `confirm=true`，审计 |
| GET | `/api/v1/admin/users` | ADMIN | 脱敏、分页 |
| GET | `/api/v1/admin/orders` | ADMIN | 分页 |
| GET | `/api/v1/admin/audit-logs` | ADMIN | 分页 |
| PATCH | `/api/v1/admin/courses/{courseId}/status` | ADMIN | 强制下架 + 审计 |

统一返回/错误体沿用 M0 的 `ApiResponse` 与 `ErrorCode`；HTTP 映射见契约 §14。

## 7. 关键机制规格

1. **鉴权过滤器**：解析 `Authorization: Bearer` → Redis 查会话 → 校验用户 status（FROZEN → 2003）→ `SecurityContext` 注入 `ROLE_*`；未认证/失效 → 401/2001；角色不足 → 403/2002；均返回统一体。
2. **冻结即时生效**：冻结时删除 `auth:uid:{userId}` 全部 token 并置状态；后续请求 2003。
3. **幂等（下单）**：先 Redis `SET NX` 预判 → DB `idempotency_record` 插入（PROCESSING）→ 业务事务（订单 + 历史）→ 成功后回填响应快照（COMPLETED）。同 Key 同请求体：返回首次 HTTP 状态 + `Idempotent-Replay: true`；异体 → `4003`；并发 → `409/4003`。Key 24h 过期，定时清理。
4. **回调幂等**：`payment_no` 唯一 + 订单行锁（`SELECT ... FOR UPDATE`）；重复回调直接 ack；`amount_cent` 不一致 → `5001` + 告警日志（含 traceId）。
5. **事务边界**：事务只在 Service public 方法；远程调用（M2 AI）一律事务提交后；禁止 `this.xxx()` 自调用事务方法。
6. **分页守门**：`page≥1`、`1≤pageSize≤100`、`page*pageSize≤10000`，违规 `1002`；排序字段白名单（`hot/new/price_asc/price_desc`）→ 禁止把前端字符串拼进 SQL。
7. **乐观锁**：MP `@Version`；冲突 → `5001`。
8. **缓存一致**：课程详情 cache-aside；创建/更新/上下架后删除 key（先更新 DB 后删缓存）；不缓存列表 P0。
9. **审计**：统一 `AuditService.record(...)` 同事务写；`before_hash/after_hash` 用规范化 JSON 的 SHA-256；`ip` 仅保留网段。
10. **脱敏**：`LogMasker` 用于日志；VO 层邮箱/手机号脱敏；`password` 永不出现在响应体与日志。
11. **限流实现**：登录/注册用 Redis ZSET Lua 滑动窗口；管理端写用令牌桶 Lua（原子）；超限 429/6001 + `Retry-After`、`X-RateLimit-*`。
12. **过期关单**：`@Scheduled` 每分钟批量：`UPDATE ... WHERE status='PENDING_PAYMENT' AND expire_at < NOW() LIMIT 200` + 历史 + 释放名额；单实例假设写入文档。

## 8. 验收标准（机械可验证）

| 编号 | 验收项 | 判据 |
| --- | --- | --- |
| AC-M1-01 | 注册/登录/退出 | 注册返回脱敏 VO；重复用户名/邮箱 → 4001；错误密码统一 2001；logout 后旧 token → 2001 |
| AC-M1-02 | 参数校验 | 非法 username/email/password/分页/排序 → 400 + 1001（errors[]），无 500 |
| AC-M1-03 | 权限矩阵 | 游客下单 → 401；学生建课 → 403；教师改他人课程 → 403；管理员接口越权 → 403 |
| AC-M1-04 | 冻结即时生效 | 冻结即吊销全部会话：冻结后旧 token 请求 → **401/2001（会话已失效，D-M1-22）**；冻结用户重新登录 → 403/2003；解冻恢复；审计存在 |
| AC-M1-05 | 限流 | 登录第 6 次/分钟 → 429/6001 + `Retry-After`；注册超限同理 |
| AC-M1-06 | 课程列表 | 筛选/排序/分页正确；`pageSize=101` 或深翻页 → 1002；无全量返回 |
| AC-M1-07 | 课程可见性 | 未上架课程游客 404/3002；教师本人/管理员可见；下架后列表不出现 |
| AC-M1-08 | 课程写 | 创建默认 DRAFT；更新乐观锁冲突 → 5001；上下架状态机非法 → 4002 |
| AC-M1-09 ★ | 重复下单 | 同 user+course 未完成订单第二次 → 4001；取消后可再下单；已支付 → 5001 |
| AC-M1-10 ★ | 幂等键 | 同 Key 同体重放返回首次结果 + `Idempotent-Replay: true`；同 Key 异体 → 4003；并发 → 4003 |
| AC-M1-11 ★ | 支付回调 | 重复回调不重复变更；金额不一致 → 5001；验签失败 → 401；订单进入 PAID |
| AC-M1-12 ★ | 状态机 | 非法流转（CANCELLED→PAID 等）→ 4002；合法流转全部有测试 |
| AC-M1-13 | 过期关单 | 过 `expire_at` 后调度置 EXPIRED，名额释放，可重新下单 |
| AC-M1-14 | 我的订单/详情 | 仅本人/管理员；越权 → 2002；金额全部为「分」 |
| AC-M1-15 | 审计 | 冻结/课程写/退款/强制下架均有审计行；不可修改；ADMIN 才能查 |
| AC-M1-16 | 缓存 | 详情第二次读取命中缓存；更新后缓存失效（读到新值） |
| AC-M1-17 | SQL 证据 | 列表/详情/订单查询附 `EXPLAIN`：索引命中、rows、是否全表（百级表允许全表需显式说明） |
| AC-M1-18 | 验证命令 | `clean compile/test/verify/clean package` 全绿；测试数报告；无 skip |

## 9. 测试策略

- **单元**：状态机（全部合法/非法边）、幂等服务、限流 Lua 封装（真实 Redis）、脱敏、缓存 key、乐观锁冲突分支、签名校验。
- **集成**（真实 MySQL + Redis，D-01/D-M1-07）：注册登录链路、权限矩阵、课程 CRUD/分页/可见性、下单并发与唯一索引、幂等重放、回调重复、退款、过期关单、缓存失效、审计。
- **契约测试**：每接口 ≥ 正常/参数错误/权限错误 三例（契约 §16）。
- **EXPLAIN**：课程列表、订单列表、订单详情、审计查询、过期扫描；结果贴入 `docs/evidence/M1-verification.md`。
- **禁止**：H2、mock 掉 MySQL/Redis 核心行为、`-DskipTests`。

## 10. 红线自查

| 红线 | M1 落点 | 状态 |
| --- | --- | --- |
| RED-01 | 无 Nacos/Gateway/Feign/Sentinel/Seata | 遵守 |
| RED-02 | 只用业务 MySQL，不引入 PG | 遵守 |
| RED-03 | M1 无 ai-service | 不适用 |
| RED-04 ★ | **唯一索引与幂等设计（D-M1-03）需人工审批后才可实施** | 待审批 |
| RED-05 | 五条命令实跑，无 skip | 遵守 |
| RED-06 | DB/Redis/支付密钥全走环境变量 | 遵守 |
| RED-07 | M1 无远程调用；`synchronized` 不包 IO | 遵守 |

## 11. 依赖与阻塞

| 编号 | 事项 | 处置 |
| --- | --- | --- |
| B-04 | MySQL 凭据/测试库 | **已解决**：`campuslearn` 账号 + `campuslearn`/`campuslearn_test` 两库就绪（D-05） |
| B-02 | Redis 7.x 未就绪 | **已缓解**：D-04 批准本机 3.2.100 开发（127.0.0.1）；M4 前用 7.x 复跑 |
| B-01 | 无 Docker | D-01/D-M1-07 双数据源；最终补 Testcontainers |
| B-07 | Flyway 首次迁移需 MySQL DDL 权限 | 已授予两库 DDL 权限 |

## 12. 审批

- ☑ 批准 M1 范围与 D-M1-01～10（2026-11-30 用户批准）
- ☑ 专项批准 **D-M1-03（RED-04 订单唯一索引/幂等设计）**：☑ 同意生成列+复合唯一索引（2026-11-30 用户批准）
- 审批人 / 日期：用户 / 2026-11-30
- 意见：

## 13. 变更记录

| 版本 | 日期 | 变更 | 审批 |
| --- | --- | --- | --- |
| v0.1 | 2026-11-30 | 初稿（文档阶段，未编码） | 待审批 |



