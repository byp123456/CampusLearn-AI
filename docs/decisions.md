# 决策记录（审批台账）

> 规则：任何"版本锁定 / 边界 / 幂等与唯一索引 / 数据模型取舍 / 测试策略"变更必须登记在此并经人类审批。
> 状态：`已批准` / `待审批` / `已拒绝` / `已废弃`。

## 1. 已批准

| 编号 | 决策 | 日期 | 审批 | 备注 |
| --- | --- | --- | --- | --- |
| D-01 | 集成测试先跑本地真实 MySQL 8；Testcontainers **尚未引入**（G5 R-02 纠偏），Docker 就绪后新增容器化测试并补跑 `./mvnw verify` | 2026-11-30 | 用户 | 满足"禁止 H2"实质；红色门禁项显式登记 |
| D-02 | 密钥/密码只走环境变量或 `${...}`，`.env.local` 不入仓 | 2026-11-30 | 用户 | RED-06 |
| D-03 | PRD §15 五问按默认冻结：模拟支付、后端 API 为主、MD+PDF、Ollama 可选、评测集 50–200 | 2026-11-30 | 用户 | 见 `docs/00-environment.md` |
| D-04 | 本地开发临时使用 Redis 3.2.100（仅 127.0.0.1），实测 M1/M2 所需命令全支持；交付基线仍为 Redis 7.x，M4 前必须用 7.x 补跑 | 2026-11-30 | 用户 | 偏离 AGENTS §2 版本锁定，已获审批 |
| D-05 | 应用连接 MySQL 用**专用最小权限账号** `campuslearn`（仅 `campuslearn`/`campuslearn_test` 两库），root 仅用于初始化；root 口令弱（6 位数字）不用于应用配置 | 2026-11-30 | Lead 执行 + 用户提供 root | 凭据仅存 `.env.local`（已 gitignore）；RED-06 |

## 2. M0 决策（已随 M0 批准，2026-11-30）

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M0-01 | 根工程仅含 `campuslearn-core`；ai-service 到 M2 作为独立 Maven 工程引入 | 低 | 已批准 |
| D-M0-02 | Spring Boot 锁 3.3.x 最新可用补丁，实际落地 **3.3.13**（Maven Central 最新 3.3.x） | 低（版本锁定） | 已批准 |
| D-M0-03 | M0 不引入 MyBatis-Plus/Redis/Spring AI/Resilience4j，到使用它的里程碑再引入 | 低 | 已批准 |
| D-M0-04 | M0 无 Testcontainers 测试；M1 首次 DAO 集成测试引入 | 中（测试覆盖） | 已批准 |
| D-M0-05 | 时间统一 ISO-8601 带偏移（Asia/Shanghai），Jackson 全局配置 | 低 | 已批准 |
| D-M0-06 | 未知路径统一 3001/HTTP 404 统一错误体 | 低（契约未覆盖） | 已批准 |
| D-06 | 测试环境特例：Mockito 使用 `mock-maker-subclass`（沙箱阻断 self-attach），仅测试类路径生效 | 低（仅测试） | 已批准（Lead 记录，人类可复核） |
| D-M0-07 | 契约未定义错误码的协议级 4xx（405/415）统一映射 `1001 + HTTP 400`，禁止落到 500/7001；**406 已由 D-M0-09 取代** | 低（契约留白） | 已批准（随 G5 修复） |
| D-M0-08 | 时间契约：对外 DTO/VO 只允许带偏移时间类型（`OffsetDateTime` 等），禁止 `LocalDateTime`/`Instant`；用 ArchUnit 规则 + JVM 默认时区 `Asia/Shanghai` 机械保证 | 低 | 已批准（随 G5 修复） |
| D-07 | `mock-maker-subclass` 的 M1 副作用（无法 mock final/record/static）登记为 M1 首个任务 T1.0 评估；恢复 inline 需更宽松的执行环境 | 中（测试能力） | 待 M1 T1.0 处理 |
| D-M0-09 | 406 Not Acceptable 返回**空 406 体**（不返回统一 JSON）：Accept 头不可满足时 JSON 二次协商仍会失败，强行统一体会掩盖真实协商错误。注：N-2 的 `UnifiedErrorController` 405/422 状态映射对齐**仍未处理**，转 M1 T1.0 | 低（契约留白） | 已批准（G5 Round 3 R-5 决策） |
| D-M0-10 | B-1/B-2 残余项转 M1 T1.0（终审 R-1～R-5）：① 真实容器 ERROR dispatch 端到端未构造（`/error` 仅端点级；`UnifiedErrorController` 缺 422 映射、405 状态口径与 D-M0-07 不一致）；② `MaxUploadSizeExceededException`/`MultipartException`/`MissingPathVariableException`/`MissingRequestCookieException`/`ErrorResponseException` 基类/`AsyncRequestTimeoutException` 未处理；③ 时间守卫 ArchUnit 空集、四包外类型、`LocalDateTime`/`Instant` 序列化断言缺失；④ 错误响应内容协商仅 406 处理，`Accept` 不可满足时二次协商未测；⑤ `HandlerMethodValidationException` 嵌套字段路径、`MissingServletRequestPart` 零测试、406 空体/traceId 断言、`bind` 脱敏断言真空；⑥ `BindException` 处理器在当前 Spring 版本近乎不可达（R3-O-1，删除或补直调单测并修正表述）；⑦ 断言强度（路径参数 `field=id`、406 空体）与 `handleTypeMismatch`/`handleUnreadableBody` 直接用例（R3-O-3/O-5） | 中（测试覆盖） | **待人类在 G7 审批确认** |

## 3. M1 决策（已批准）

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M1-01 | Spring Security 6 stateless + Redis opaque token，不用 JWT | 中（安全设计） | 已批准（2026-11-30 用户批准） |
| D-M1-02 | 会话 TTL 7200s；`auth:uid:{userId}` 集合支持冻结即时吊销 | 低 | 已批准（2026-11-30 用户批准） |
| **D-M1-03** | **订单唯一性：生成列 `active_flag` + `UNIQUE(user_id, course_id, active_flag)`** | **高 — RED-04，必须专项审批** | **已批准（RED-04 人工审批 2026-11-30）** |
| D-M1-04 | 手机号只存脱敏值，M1 不做加解密 | 中（隐私） | 已批准（2026-11-30 用户批准） |
| D-M1-05 | 幂等记录落表（Key 主键 + 请求 hash + 响应快照 + 24h），Redis 仅快速预判 | 中（一致性） | 已批准（2026-11-30 用户批准） |
| D-M1-06 | Flyway 管理 schema，禁用 `ddl-auto` | 低 | 已批准（2026-11-30 用户批准） |
| D-M1-07 | 集成测试双数据源：Docker 可用走 TC，否则走本地实例 | 中（环境差异） | 已批准（2026-11-30 用户批准） |
| D-M1-08 | 审计与业务写同事务插入 | 低 | 已批准（2026-11-30 用户批准） |
| D-M1-09 | tags/interestTags 用 MySQL JSON 列 | 低 | 已批准（2026-11-30 用户批准） |
| D-M1-10 | 版本锁定：MyBatis-Plus 3.5.x 补丁、Flyway/Spring Security 随 Boot BOM | 低（版本锁定） | 已批准（2026-11-30 用户批准） |
| D-M1-11 | 物理表名统一用**复数**（users/courses/orders/payments/refunds/file 等），与 Flyway 迁移一致 | 低 | 已批准（实现时登记） |
| D-M1-12 | 契约未定义的扩展接口：`GET /api/v1/courses/manage`（教师本人/运营/管理员），用于课程管理列表 | 低（契约补充） | 已批准（实现时登记） |
| D-M1-13 | 课程详情缓存：Redis `course:detail:{id}` TTL 300s，仅缓存上架课程，写后主动失效 | 低 | 已批准（实现时登记） |
| D-M1-14 | 支付回调验签：HMAC-SHA256 覆盖原始请求体（`X-Sign`），密钥 `PAYMENT_CALLBACK_SECRET`；验签失败 401/2001；`paymentNo` 唯一保证回调幂等 | 中（安全） | 已批准（实现时登记） |
| D-M1-15 | local profile 提供 `POST /api/v1/orders/{orderId}/mock-pay`，走真实回调+验签链路；生产不注册（D-FE-04 落地） | 中（订单域，未改幂等/唯一索引） | 已批准（实现时登记） |
| D-M1-16 | 过期关单 `@Scheduled` 每分钟批量条件更新（LIMIT 200），M1 单实例假设；多实例需分布式锁（演进项） | 低 | 已批准（实现时登记） |
| D-M1-17 | 限流：登录 IP+账号 5/min、注册 IP 10/h（滑动窗口），管理端写 30/min（令牌桶）；超限 429/6001 + `Retry-After`/`X-RateLimit-*` | 低 | 已批准（实现时登记） |


## 3.1 M1.6 决策（资料/角色/文件，2026-12-01 用户批准）

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M1-18 | 文件存储：阿里云 OSS `oss-cn-beijing.aliyuncs.com` / Bucket `java-ai-byp-2026-10-2`（公共读、HTTPS）；UUID 文件名 + 父目录 `yy/MM/dd`；SDK `aliyun-sdk-oss 3.18.5`；AccessKey 仅环境变量（RED-06） | 中（外部依赖 + 公共读） | 已批准（2026-12-01 用户） |
| D-M1-19 | 资料/角色规则：改用户名/邮箱/密码需当前密码；改密吊销全部会话；ADMIN 不能改自己角色、变更即吊销会话 + 审计；角色权限管理为契约扩展 | 低 | 已批准（2026-12-01 用户选择"推荐规则"） |
| D-M1-20 | Redis 3.2 兼容约束：限流 Lua 禁止 HSET 多字段（改 HMSET）；新增 Redis 脚本须在 3.2 验证 | 低（环境） | 已批准（E2E 发现，D-04 派生物） |
| D-M1-21 | 事务边界：Redis 远程副作用（会话吊销/缓存失效）一律事务提交后执行（AfterCommitRunner）；审计写仍与业务写**同事务**（D-M1-08，两者不矛盾）。G5 复审登记。 | 中（一致性） | 已批准（G5 复审修复项） |
| D-M1-22 | 账号冻结/注销即吊销全部会话：冻结后旧 token 请求返回 401/2001（会话已失效），重新登录返回 403/2003；AC-M1-04 相应澄清，避免为保留 token 而引入每请求用户状态查询 | 低（契约澄清） | 已批准（G4 F-03 修复登记） |

## 3.2 M1.7 学习模块决策（2026-12-01 用户批准）

> 触发：用户 2026-12-01 需求「新增学习模块：选课/购课后学习、章节进度、学习记录、完成状态；学习进度幂等更新；学习行为写入画像供推荐使用」。
> 台账规则：唯一索引/幂等设计必须登记审批。**本组不触碰订单域，RED-04 不适用**；学习模块文档见 `docs/spec/M1.7-learning.md`、契约见 `Implements.md` §19。
> 本轮**先不动代码**：仅文档与契约；审批通过后再按 G2 拆计划。

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-L-01 | **开通即授权**：`enroll` 时校验「已支付订单或免费上架课程」，之后学习接口只校验学习档案存在；退款后权益回收登记为 P1 缺口（后续用订单退款事件补） | 中（权益完整性） | 已批准（2026-12-01 用户） |
| **D-L-02** | **进度幂等：`uk(user_id, chapter_id)` 唯一索引 + 服务端单调合并**（百分比只增、状态单向、位置 LWW）；不使用 `Idempotency-Key`/客户端 `version` | 中（并发与幂等；不触碰订单域） | 已批准（2026-12-01 用户） |
| D-L-03 | **完成状态服务端推导且不可逆**：章节 100% → 完成；全部章节完成 → 课程完成；新增章节不重置已完成者；章节只增不删为本期约束 | 低 | 已批准（2026-12-01 用户） |
| D-L-04 | **学习行为画像 = 本地 outbox**：`learning_signals` 与学习写同事务，事务提交后异步聚合 `user_learning_profiles`；M3 推荐通过 `LearningProfileApi` 只读；失败按 `id` 游标重放 | 中（异步一致性） | 已批准（2026-12-01 用户） |
| D-L-05 | **写放大治理**：客户端心跳 + 服务端合并落库（默认 ≥30s 或进度/状态变化）；`durationSec` 上限 3600；进度上报限流 120 次/分钟/用户 | 低 | 已批准（2026-12-01 用户） |
| D-L-06 | **模块边界与命名**：`learning` 只经 `CourseQueryApi`/`OrderAccessApi` 读数据；Service 接口 `LearningService`、实现 **`LearningServiceImpl`（模块名 + Impl）**；跨模块 API 放 `api/` | 低 | 已批准（2026-12-01 用户） |
| D-L-07 | 学习数据只增不删；用户注销后的数据保留/脱敏在 M4 合规阶段处理 | 低 | 已批准（2026-12-01 用户） |
| D-L-08 | 学习模块**零新增中间件**：不引入 MQ/ES；画像本地 outbox + 异步聚合，限流复用现有 Redis | 低 | 已批准（2026-12-01 用户） |
| D-L-09 | 学习数据默认不走缓存；后续如加缓存必须在契约登记失效策略 | 低 | 已批准（2026-12-01 用户） |
| D-L-10 | P1 接口（继续学习/教师概览）不阻塞 M1.7 出口；未完成显式登记残余 | 低 | 已批准（2026-12-01 用户） |

## 4. 前端决策（已批准）

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-FE-01 | **修订 PRD §15 第 2 项**：本期交付 Web 前端（学生端 6 页 + 管理端 4 页），不再是"仅后端 API"；新增里程碑 M1.5 | 中（范围扩大） | 已批准（2026-11-30 用户批准） |
| D-FE-02 | 技术栈：Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + Axios；测试 Vitest（Playwright 可选）；版本在 F1 锁定并登记 | 低 | 已批准（2026-11-30 用户批准） |
| D-FE-03 | 鉴权 token 存 `localStorage`（opaque token；登记 XSS 风险，安全加固阶段可改 httpOnly cookie + 后端 cookie 校验） | 中（安全） | 已批准（2026-11-30 用户批准） |
| D-FE-04 | 模拟支付入口：后端 `local` profile 提供 `POST /api/v1/orders/{orderId}/mock-pay`，复用回调服务，生产 profile 不注册；前端仅 local 构建显示按钮 | 中（订单域，需确认不改幂等/唯一索引） | 已批准（2026-11-30 用户批准） |
| D-FE-05 | CORS：后端白名单来自 `CORS_ALLOWED_ORIGINS`（默认 `http://localhost:5173,http://127.0.0.1:5173`），生产按部署域名配置 | 低 | 已批准（2026-11-30 用户批准） |
| D-FE-06 | 部署形态：前后端分离独立部署（前端 5173/静态服务，后端 8080），不做单 jar 内嵌前端 | 低 | 已批准（2026-11-30 用户批准） |
## 5. 已拒绝 / 已废弃

| 编号 | 内容 | 原因 | 日期 |
| --- | --- | --- | --- |
| — | — | — | — |

## 6. 审批操作

- 人类审批方式：在对话中回复编号与结论（如"D-M1-03 同意"），由 Lead 回填本表。
- 涉及 RED-01～07 的决策，未获批准前编码 Agent 不得实施。


















