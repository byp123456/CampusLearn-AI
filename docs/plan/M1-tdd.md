> 测试策略：单元测试 Mockito；集成/E2E 使用本机真实 MySQL 8.0 + Redis 3.2（D-01/D-M1-07）；Testcontainers 因无 Docker 暂未执行，列为红色门禁项，Docker 就绪后必须补跑并全量复验。

# M1 业务闭环 — TDD 执行计划

> 前置：`docs/spec/M1-business.md` 获批（含 RED-04 专项审批）。按 **失败测试 → 实现 → 通过** 推进。
> 环境注入同 M0：`JAVA_HOME=D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`，`PATH` 加 JDK bin 与 `D:\JAVA\apache-maven-3.9.9\bin`。

## 0. 环境前置（硬阻塞，未就绪不开工）

| 依赖 | 要求 | 注入方式 |
| --- | --- | --- |
| MySQL 8.0 | 库 `campuslearn`、`campuslearn_test`，账号具 DDL+DML 权限 | `DB_URL` / `DB_USER` / `DB_PASSWORD` |
| Redis 7.x | 本地或远程实例，库 0（测试库建议 1） | `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` |
| 支付回调密钥 | HMAC 密钥，测试用固定值 | `PAYMENT_CALLBACK_SECRET` |
| 会话密钥 | 无（opaque token 随机） | — |

凭据放工作区 `.env.local`（已 `.gitignore`），由 `scripts/load-env.ps1` 注入当前 shell；禁止入仓、禁止贴日志。

## 1. 任务图

```
T1.1 依赖/配置 ─ T1.2 集成测试基类 ─┬─ T1.6 user 迁移/实体 ─ T1.7 认证链路 ─ T1.9 限流接入 ─ T1.8 冻结/吊销
T1.3 枚举/状态机 ──────────────────┤
T1.4 审计服务 ─────────────────────┤
T1.5 限流 Lua ─────────────────────┘
                                   ├─ T1.10 课程迁移/实体 ─ T1.11 列表/详情/缓存 ─ T1.12 课程写/审计
                                   ├─ T1.13 订单迁移/实体 ─ T1.14 下单/幂等/唯一 ─ T1.15 查询/取消
                                   │                         └─ T1.16 回调 ─ T1.17 退款 ─ T1.18 过期关单
                                   └─ T1.19 后台查询/强制下架
T1.20 EXPLAIN ─ T1.21 契约测试补全 ─ T1.22 证据/提交
T1.23 OpenAPI v1.yaml + 一致性测试
```

- 并行组：{T1.3, T1.4, T1.5}；{T1.6, T1.10, T1.13}（迁移文件分别 V1/V2/V3，写作用域不重叠）；{T1.17, T1.18, T1.19}。
- 串行硬依赖：T1.1→T1.2→其余；T1.14 依赖 T1.13；T1.16 依赖 T1.14；T1.18 依赖 T1.13/14；T1.20 依赖有 SQL 的查询任务。

### T1.0 测试与时间基线（G5 转入，M1 首任务）

| 项 | 内容 |
| --- | --- |
| 背景 | M0 审查登记 D-07（`mock-maker-subclass` 无法 mock final/record/static）、D-M0-08（时间类型守卫）、D-M0-10（B-1/B-2 残余） |
| 红 | ① 真实容器 ERROR dispatch 端到端：测试过滤器 `sendError` → `/error` 统一体 + traceId 非空；② 首个真实 DTO 使用 `OffsetDateTime` 并序列化带偏移，误用 `LocalDateTime` 时 ArchUnit 失败；③ 补齐其余绑定异常场景（`MissingPathVariable`/`MissingServletRequestPart`/`BindException` 的覆盖确认） |
| 实现 | ① 评估恢复 Mockito inline mock maker（需可 self-attach 环境；不可恢复则登记影响）；② 时间守卫在首个 DTO 落地后移除 `allowEmptyShould` 并验证非空生效；③ `scripts/mvn-env.ps1` 机器路径硬编码改为环境变量/文档化，CI 用标准 `./mvnw`；④ **R-1** 真实容器 ERROR dispatch 端到端（测试过滤器 `sendError` → `/error` 统一体 + traceId）+ `UnifiedErrorController` 422 映射/405 状态口径；⑤ **R-2** `MaxUploadSizeExceededException`/`MultipartException`/`MissingPathVariableException`/`MissingRequestCookieException`/`ErrorResponseException`/`AsyncRequestTimeoutException` 处理器与测试；⑥ **R-4** `Accept: application/xml` × 未知路径内容协商用例；⑦ **R-5** HMVE 嵌套字段路径、`@RequestPart` 缺参用例、406 空体/traceId 断言、`bind` 脱敏断言修正 |
| 完成判据 | ④～⑦ 全部有真实覆盖或明确删除；Mockito/时区/环境脚本三项守卫闭环；`docs/decisions.md` 更新 D-07/D-M0-10 状态 |

## 2. 任务卡（每卡含红测 → 实现 → 验证）

### T1.1 依赖与配置

- 写作用域：`pom.xml`、`campuslearn-core/pom.xml`、`src/main/resources/application*.yml`、`src/main/java/com/campuslearn/config/**`
- 红：`ConfigBindingTest`（`@ConfigurationProperties` 绑定与默认值）、`RedisConfigTest`（序列化器可读写 JSON）、`MybatisConfigTest`（分页拦截器上限、乐观锁拦截器存在）
- 实现：新增 `mybatis-plus-boot-starter`、`mysql-connector-j`、`flyway-core`+`flyway-mysql`、`spring-boot-starter-data-redis`、`spring-boot-starter-security`、`spring-security-crypto`、`lombok`（已在）；配置 Hikari、Flyway、Redis、Jackson；环境变量占位
- 验证：`.\mvnw.cmd clean compile`、`.\mvnw.cmd test -Dtest='ConfigBindingTest,RedisConfigTest,MybatisConfigTest'`
- 判据：无硬编码凭据；所有配置项有默认值或显式必填校验

### T1.2 集成测试基类（双数据源/双 Redis）

- 写作用域：`src/test/java/.../support/**`
- 红：`IntegrationSmokeTest`：上下文加载、Flyway 迁移版本 ≥1、MySQL `SELECT 1`、Redis `PING`
- 实现：`AbstractIntegrationTest`：Docker 可用 → Testcontainers（MySQL 8 + Redis 7，复用容器）；否则读取 `DB_*`/`REDIS_*` 环境变量；统一清理策略；`@Tag("integration")`
- 验证：`.\mvnw.cmd test -Dtest=IntegrationSmokeTest`
- 判据：无 Docker 时走本地实例并绿；Docker 就绪时同套测试走容器并绿（最终补跑）

### T1.3 枚举与状态机

- 写作用域：`.../common/enums/**`、`.../order/domain/**`、`.../course/domain/**`、`.../user/domain/**`
- 红：`OrderStateMachineTest`（契约 §17.1 全部合法边 + 非法边）、`CourseStateMachineTest`、`UserStateMachineTest`
- 实现：枚举 `Role/UserStatus/CourseStatus/Difficulty/OrderStatus/PaymentStatus/RefundStatus/FallbackType(预留)`；`OrderStateMachine` 等纯函数
- 验证：`.\mvnw.cmd test -Dtest='*StateMachineTest'`
- 判据：状态机无歧义；枚举值与契约 §17.3 完全一致

### T1.4 审计服务

- 写作用域：`.../common/audit/**`、`V4__audit_idempotency.sql`
- 红：`AuditServiceTest`：写审计行字段齐全；`before/after` hash 稳定（同输入同 hash）；IP 仅存网段；不可更新（无 update 方法）
- 实现：`AuditLog` entity/mapper、`AuditService.record(AuditCommand)`（同事务）、hash 工具
- 验证：`.\mvnw.cmd test -Dtest=AuditServiceTest`
- 判据：写操作可复用；traceId 取自 MDC

### T1.5 限流（Redis Lua）

- 写作用域：`.../common/ratelimit/**`
- 红：`SlidingWindowRateLimiterTest`（第 N+1 次拒绝、窗口过期恢复）、`TokenBucketRateLimiterTest`（补充速率、并发原子性）
- 实现：`RateLimiter` 接口 + `RedisSlidingWindowRateLimiter` + `RedisTokenBucketRateLimiter` + Lua 脚本资源；限流异常 `BizException(6001)`
- 验证：`.\mvnw.cmd test -Dtest='*RateLimiterTest'`（需真实 Redis）
- 判据：并发测试无超发；脚本原子

### T1.6 用户迁移与持久层

- 写作用域：`V1__user.sql`、`.../user/entity/**`、`.../user/mapper/**`
- 红：`UserMapperTest`（插入/唯一冲突/按用户名邮箱查询/版本更新）
- 实现：`User` entity（`@Version`、JSON tags TypeHandler）、`UserMapper`（MP BaseMapper）
- 验证：`.\mvnw.cmd test -Dtest=UserMapperTest`
- 判据：`uk_username/uk_email` 冲突转为 `BizException(4001)`

### T1.7 认证链路（注册/登录/退出/me/更新）

- 写作用域：`.../user/controller/**`、`.../user/service/**`、`.../user/dto/**`、`.../config/security/**`
- 红：`AuthControllerTest`（MockMvc：注册成功脱敏、重复 4001、弱密码 1001、登录错 2001、logout 后 2001）；`SecurityFilterTest`（无 token 401、坏 token 401、角色 403、冻结 2003）；`UserServiceTest`（BCrypt、乐观锁 5001）
- 实现：`SecurityFilterChain`、`SessionTokenService`（Redis）、`AuthService`、`UserService`、DTO/VO + MapStruct、`UserContext`
- 验证：`.\mvnw.cmd test -Dtest='AuthControllerTest,SecurityFilterTest,UserServiceTest'`
- 判据：错误码/HTTP 严格对齐契约 §3；密码/哈希不入日志

### T1.8 冻结/注销与会话吊销

- 写作用域：`.../user/service/UserAdminService.java`、`.../user/controller/UserAdminController.java`
- 红：`UserAdminServiceTest`：冻结后旧 token 立即 2003；解冻恢复；`confirm=false` → 1001；审计落库
- 实现：冻结/解冻/注销状态机 + Redis 吊销 + 审计
- 验证：`.\mvnw.cmd test -Dtest=UserAdminServiceTest`
- 判据：AC-M1-04

### T1.9 登录/注册/管理端限流接入

- 写作用域：`.../user/service/AuthService.java`（接入）、`.../config/ratelimit/**`
- 红：`AuthRateLimitTest`：6 次/分钟 → 429/6001 + 头齐全；注册 11 次/小时 → 429
- 实现：拦截或服务内调用限流器；响应头写入
- 验证：`.\mvnw.cmd test -Dtest=AuthRateLimitTest`
- 判据：AC-M1-05

### T1.10 课程迁移与持久层

- 写作用域：`V2__course.sql`、`.../course/entity/**`、`.../course/mapper/**`
- 红：`CourseMapperTest`：筛选/排序/分页 SQL 正确；唯一/索引存在
- 实现：`Course`、`CourseChapter` entity/mapper；列表查询用 MP Wrapper 或 XML
- 验证：`.\mvnw.cmd test -Dtest=CourseMapperTest`
- 判据：无 N+1（详情章节一次查询）

### T1.11 课程列表/详情 + 缓存

- 写作用域：`.../course/service/CourseQueryService.java`、`.../course/controller/CourseQueryController.java`、`.../course/dto/**`、`.../course/cache/**`
- 红：`CourseQueryServiceTest`：筛选/排序/可见性/分页上限 1002/深翻页 1002；缓存命中与失效
- 实现：查询服务、分页守门、cache-aside（`course:detail:{id}` TTL 300s）
- 验证：`.\mvnw.cmd test -Dtest=CourseQueryServiceTest`
- 判据：AC-M1-06/07/16

### T1.12 课程写（创建/更新/上下架）+ 审计

- 写作用域：`.../course/service/CourseCommandService.java`、`.../course/controller/CourseCommandController.java`
- 红：`CourseCommandServiceTest`：默认 DRAFT、教师本人校验、乐观锁 5001、状态机 4002、审计落库、缓存失效
- 实现：事务内写课程 + 历史/审计 + 事务提交后删缓存
- 验证：`.\mvnw.cmd test -Dtest=CourseCommandServiceTest`
- 判据：AC-M1-08/15；事务内无远程调用

### T1.13 订单迁移/实体/历史（★ 审批后）

- 写作用域：`V3__order.sql`、`.../order/entity/**`、`.../order/mapper/**`
- 红：`OrderMapperTest`：`uk_user_course_active` 冲突；状态历史插入；行锁查询
- 实现：`Order`（含 active_flag 生成列只读映射）、`OrderStatusHistory`、`Payment`、`Refund` entity/mapper
- 验证：`.\mvnw.cmd test -Dtest=OrderMapperTest`
- 判据：唯一索引行为符合 AC-M1-09；变更需 RED-04 审批留痕

### T1.14 创建订单（幂等 + 唯一 + 事务）

- 写作用域：`.../order/service/OrderCreateService.java`、`.../order/controller/OrderController.java`、`.../common/idempotency/**`
- 红：`OrderCreateServiceTest`：正常创建、重复 4001、同 Key 重放、异体 4003、并发仅一单成功、取消后可再下、已购 5001、超时未支付不可重复创建
- 实现：`IdempotencyService`（DB 权威 + Redis 预判）、订单号生成（`ORD`+日期+序列）、快照冻结、事务
- 验证：`.\mvnw.cmd test -Dtest='OrderCreateServiceTest,IdempotencyServiceTest'`
- 判据：AC-M1-09/10/11；并发测试用真实 MySQL

### T1.15 订单查询/取消

- 写作用域：`.../order/service/OrderQueryService.java`、`.../order/service/OrderCancelService.java`、对应 controller
- 红：`OrderQueryServiceTest`（本人/越权/分页）、`OrderCancelServiceTest`（状态机、名额释放、历史）
- 实现：查询/取消服务；详情含 payment/timeline
- 验证：`.\mvnw.cmd test -Dtest='OrderQueryServiceTest,OrderCancelServiceTest'`
- 判据：AC-M1-14

### T1.16 支付回调（模拟支付）

- 写作用域：`.../order/payment/**`、`.../order/controller/PaymentCallbackController.java`
- 红：`PaymentCallbackServiceTest`：验签失败 401、金额不一致 5001、重复回调幂等 ack、成功置 PAID + payment 流水 + 历史
- 实现：HMAC-SHA256 验签（`PAYMENT_CALLBACK_SECRET`）、`payment_no` 唯一、行锁、`local` profile 模拟器 `MockPaymentSigner`（放 `src/test/java` 或 local profile 包）
- 验证：`.\mvnw.cmd test -Dtest=PaymentCallbackServiceTest`
- 判据：AC-M1-11；回调验签不 mock 掉

### T1.17 退款（二次确认 + 审计）

- 写作用域：`.../order/service/RefundService.java`、对应 controller
- 红：`RefundServiceTest`：仅 PAID 可退、`confirm=false` 1001、金额上限、状态 REFUNDING→REFUNDED、审计、重复退款 4002
- 实现：退款状态机 + 审计
- 验证：`.\mvnw.cmd test -Dtest=RefundServiceTest`
- 判据：AC-M1-12/15

### T1.18 过期关单调度

- 写作用域：`.../order/job/OrderExpireJob.java`、`.../config/SchedulingConfig.java`
- 红：`OrderExpireJobTest`：过期单置 EXPIRED + 历史 + 名额释放 + 重复执行幂等；未到期不动
- 实现：`@Scheduled(fixedDelay=60s)` 批量更新（LIMIT 200），单实例假设注释
- 验证：`.\mvnw.cmd test -Dtest=OrderExpireJobTest`
- 判据：AC-M1-13；SQL 附 EXPLAIN

### T1.19 后台查询（用户/订单/审计）+ 强制下架

- 写作用域：`.../admin/controller/**`、`.../admin/service/**`、`.../admin/dto/**`
- 红：`AdminControllerTest`：管理员可查、非管理员 403、分页上限、脱敏、强制下架审计 + 缓存失效
- 实现：查询服务（复用 Mapper）、强制下架走课程服务
- 验证：`.\mvnw.cmd test -Dtest=AdminControllerTest`
- 判据：AC-M1-03/15

### T1.20 EXPLAIN 与索引核对

- 写作用域：`docs/evidence/M1-explain.md`
- 内容：课程列表（含各筛选组合）、订单列表、订单详情、审计查询、过期扫描；`EXPLAIN ANALYZE` 优先；记录 rows/索引/是否全表；百级表全表扫描需说明并给出后续索引方案
- 验证：MySQL CLI 实际执行；输出入证
- 判据：AC-M1-17

### T1.21 契约测试补全 + 检查表

- 写作用域：`src/test/java/.../contract/**`
- 内容：对 M1 全部接口执行「正常 / 参数错误(errors[]) / 权限错误」三例；生成覆盖表 `docs/evidence/M1-contract-matrix.md`（接口 × 用例 × 结果）
- 验证：`.\mvnw.cmd test -Dtest='*ContractTest'`
- 判据：契约 §16 要求全部有对应用例

### T1.22 验证证据与提交

- 内容：验证 Agent 全量重跑五条命令 → `docs/evidence/M1-verification.md`；审查 Agent → `docs/reviews/M1-review.md`；更新 `docs/01-process.md` 状态；提交（`[AI]` 前缀）
- 判据：门禁清单逐项有证据；未验证项显式登记

### T1.23 OpenAPI v1.yaml + 一致性测试

- 写作用域：`docs/openapi/**`、`src/test/java/.../contract/OpenApiConsistencyTest.java`
- 内容：OpenAPI 3.1 覆盖 M1 已实现接口（字段名/必填/枚举对齐契约）；测试用 swagger-parser 校验文件合法，并断言 yaml 中每个 path 存在于 Spring 映射（反之 M1 已实现接口必须在 yaml 中）
- 判据：契约 §16 单一事实源落地；漂移即测试失败

### T1.24 CORS 白名单 + local 模拟支付接口（前端配套，D-FE-04/05）

- 写作用域：`.../config/CorsConfig.java`、`.../order/controller/MockPayController.java`、`.../order/service/PaymentCallbackService.java`（复用）
- 红：`CorsConfigTest`（预检 `OPTIONS` 返回允许来源；非白名单来源拒绝）；`MockPayServiceTest`（仅 local profile 存在；调用后订单 PAID、重复调用幂等）
- 实现：`CORS_ALLOWED_ORIGINS` 配置解析；`@Profile("local")` 模拟支付端点，复用回调服务（不改幂等/唯一索引，RED-04 不触发）
- 验证：`.\mvnw.cmd test -Dtest='CorsConfigTest,MockPayServiceTest'`
- 判据：生产 profile 不注册 mock-pay；CORS 默认仅本地前端源

### T1.25 前后端联调契约核对

- 写作用域：`docs/evidence/M1-fe-contract.md`
- 内容：对 M1 已实现接口逐一 curl/Postman 回显，核对前端 TS 类型字段名、错误码、分页结构；不一致项回改前端或后端并记录
- 判据：前端 `npm run build` 无类型错误；联调清单逐项打勾
## 3. 编码 Agent 纪律（同 M0，另加）

1. D-M1-03 未获 RED-04 审批前，**不得创建 V3 迁移与唯一索引**。
2. 每个查询先写测试并跑 `EXPLAIN` 记录，再决定索引；禁止事后补 EXPLAIN。
3. 事务方法必须是 public + 经代理调用；跨模块只走 Service 接口。
4. 禁止在循环中 `selectById`；批量用 `selectBatchIds` 或联表。
5. 日志中的邮箱/手机号/Token 必须脱敏；错误响应不含堆栈。

## 4. 验证 Agent（G4）与审查 Agent（G5）

- 验证：干净 shell → `load-env.ps1` → 五条命令；extra：`git diff --stat`、扫描 `-DskipTests`/`javax.`/`BeanUtils.copyProperties`/硬编码密码；EXPLAIN 复核；测试计数。
- 审查顺序：事务边界 → 模块边界 → N+1/索引 → 幂等/回调正确性 → 敏感信息 → 测试覆盖 → 契约字段一致性。
- 审查输出 `docs/reviews/M1-review.md`：阻断/建议/证据；阻断项回编码后 **全量重跑**。

## 5. 提交计划

| 序号 | Commit message |
| --- | --- |
| 1 | `[AI] feat: add mysql redis security and flyway config` |
| 2 | `[AI] test: add dual middleware integration test base` |
| 3 | `[AI] feat: add domain enums and state machines` |
| 4 | `[AI] feat: implement auth session and user profile` |
| 5 | `[AI] feat: implement course catalog and admin crud` |
| 6 | `[AI] feat: implement order idempotency and payment callback` |
| 7 | `[AI] feat: implement refund and expire job` |
| 8 | `[AI] test: add contract and openapi consistency tests` |
| 9 | `[AI] docs: record M1 evidence and explain plans` |

## 6. 门禁（M1 出口）

- [ ] 五条命令全绿（含 `verify`；Testcontainers 项若 Docker 未就绪 → 显式红色登记）
- [ ] AC-M1-01～18 逐条证据
- [ ] RED-04 审批记录在案（`docs/decisions.md`）
- [ ] EXPLAIN 证据齐备
- [ ] 审查阻断项清零
- [ ] 人类发布审批





