# M1（含 M1.5 前端 / M1.6 资料·角色·上传）— 独立审查记录（G5）

> 审查人：独立审查 Agent（G5，与编码 Agent 无共享上下文）
> 审查日期：2026-12-01
> 审查对象：`873049c..9a918ba`（HEAD `9a918ba`，工作区 `git status` 干净）
> 审查依据：`AGENTS.md`、`docs/01-process.md`、`Implements.md` v1.1、`docs/spec/M1-business.md`、`docs/spec/M1.6-profile-role-upload.md`、`docs/spec/FE-mvp.md`、`docs/decisions.md`、`docs/evidence/*`
> 审查方式：静态审查（逐文件读码 + grep/git 只读命令）；**未运行**服务、未执行构建、未修改任何源码/配置/测试/前端文件；本文件是唯一写入。
> 前置说明：仓库内**不存在** `docs/evidence/M1-verification.md`（G4 独立验证未执行），本审查以编码 Agent 自测证据为输入，**不能替代 G4**，也不能把自测结论当作审查豁免。

---

## 1. 审查范围

### 1.1 提交列表（M1 相关，含前端与 M1.6）

| 提交 | 内容 |
| --- | --- |
| `ddf8433` | M1 持久化/安全/状态机，V1–V4 迁移（含 ★RED-04） |
| `979050e` | 认证会话与用户资料 |
| `27d8426` | updated_at 刷新 + M1 self 证据 |
| `59d43bd` | Vue 前端脚手架与登录/课程页 |
| `8d84f43` | `@Mapper` 扫描修复 |
| `80f7fa5`/`64cf6cc`/`026c20` | 构建环境整理（Maven/IDEA，非功能） |
| `2d06129` | 本地教师/管理员种子（env 密码） |
| `287d5d3` | 审计 + 管理员用户管理 |
| `ce758e1` | 课程目录/后台 CRUD |
| `cdb800d` | 课程决策/进度文档 |
| `00fb493` | 演示课程种子 |
| `45f18e5` | 订单幂等 + 支付回调 |
| `94fb207` | 限流 + EXPLAIN 证据 |
| `ab40800` | 后端契约缺口（供前端联调） |
| `111a430` | 下单/管理端页面 |
| `9055ae6` | 前端交付后进度文档 |
| `d3f77a0` | M1.6 后端：V6 迁移、OSS 上传、课程文档、资料扩展、角色管理 |
| `ef765fd` | M1.6 前端：/me、FileUpload、文档面板、角色弹窗 |
| `9a918ba`（HEAD） | M1.6 补充单测 |

### 1.2 代码/文档覆盖

- 后端：`campuslearn-core/src/main/java/com/campuslearn/**` 全部 120 个 Java 文件、`db/migration/V1–V6`、`application*.yml`、`logback-spring.xml`、测试 40 类/175 个 `@Test`。
- 前端：`frontend/src/**` 全部 36 个 spec 与页面/请求层/工具。
- 文档/证据：`AGENTS.md`、`docs/01-process.md`、`Implements.md`、M1/M1.6/FE spec、`docs/decisions.md`、`M1-explain.md`、`self-M1*.md`、`M1.6-self.md`、`FE-self2/3.md`。
- 环境事实（只读探测）：MySQL 3306 UP、Redis 6379 UP（3.2.100，D-04）、Docker 未安装。

---

## 2. 结论摘要

**发布建议：BLOCK（不可进入 G6/G7，需修复后 G4 全量重跑 + G5 复审）。**

核心业务设计方向是正确的：订单事务被拆到独立 Bean（`OrderCreateService` 编排 / `OrderTxService` 事务），事务内无远程/AI 调用；RED-04 的生成列 + 复合唯一索引与 D-M1-03 批准版本一致且 V3 自创建后未改动；幂等采用「DB 权威 + Redis 预判 + 请求 hash」；N+1 已消除、分页守门与 MP maxLimit 双保险、脱敏与错误码基本对齐契约；无硬编码密钥、无 `javax.servlet`、无 `BeanUtils`、无 `synchronized` 包远程调用。

但存在 **9 项阻断问题**：方法级权限拒绝预计被兜底异常处理器吞成 500（AC-M1-03/AC-F15 直接不成立）；上传超限与并发唯一冲突落 500；M1/M1.6 关键事务/并发/幂等无任何自动化测试，集成测试基类与 Testcontainers 依赖完全缺失（与 D-01/`docs/00-environment.md` 声明不符）；契约测试矩阵、OpenAPI、G4 验证证据均未交付；M1.6 决策全部未登记。另有退款审计不同事务、幂等键未绑定用户、幂等记录无过期清理、XFF 可伪造限流/审计 IP、OSS 仅扩展名校验、角色白名单缺失、课程文档列表无上限等 10 项 major 问题（见 §4）。

---

## 3. 逐项审查结果

> severity：**blocking**（发布前必须修）/ **major**（本轮修复，或人类书面豁免并登记 decisions）/ **minor** / **nit**。
> 每条附证据（文件:行）与建议。

### 3.1 事务边界（审查重点 #1）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| T-01 | major | `AuthService.java:52,54`；`UserService.java:43,69`；`UserAdminService.java:49,65 / 99,118`；`CourseCommandService.java:71,93 / 100,118` | **Redis 远程调用位于 DB 事务内**（限流判限、会话吊销、缓存失效）。事务持有 DB 连接做网络 IO；Redis 成功而 DB 回滚会造成"会话已吊销/缓存已删但状态未变"的不一致；Redis 异常会连带回滚业务事务（可用性耦合）。违反 AGENTS §5.1「跨服务/RPC 调用不得放在事务内」的精神。 | 将 Redis 操作移到 `TransactionSynchronization.afterCommit` / `@TransactionalEventListener(AFTER_COMMIT)`，或把限流前移到 Controller/拦截器；吊销会话应在业务提交成功后再执行（提交后失败可重试/补偿）。 |
| T-02 | major | `RefundService.java:39-41`；`AuditService.java:34-35` | **退款审计与业务写不在同一事务**：`orderTxService.refund()` 已提交后才 `auditService.record(...)`（REQUIRED 无外层事务 → 独立提交）。违反已批准的 D-M1-08「审计与业务写同事务插入（保证有写必有审计）」。审计失败时退款已生效，出现"有写无审计"。 | 将审计写入移入 `OrderTxService.refund` 所在事务（在该事务内注入/调用 `AuditService.record`），或新增统一的退款事务服务把状态流转+退款单+审计包在同一 `@Transactional` 内。 |
| T-03 | minor | `OrderCreateService.java:70-79` | `idempotencyService.complete()` 在业务事务提交后执行（REQUIRES_NEW）；若 `complete` 失败，订单已创建但接口 500，客户端重试会命中唯一索引得到 4001（而非幂等重放）。 | 至少记录该降级路径并告警；更稳妥：幂等记录与订单同事务、或 `afterCommit` + 补偿重试。 |
| T-04 | minor | `CourseCommandService.java:68`、`CourseQueryService.java:96-116` | 事务内调用 `courseQueryService.detail()` 会把详情写入缓存（`putDetail`，ON_SHELF），事务回滚会留下 300s 的"幽灵缓存"；`update/changeStatus` 在事务内 `evictDetail` 也存在"提交前删缓存 → 并发读把旧值回填"的经典 cache-aside 竞态（`CourseCommandService.java:93,118`）。 | 缓存写/删统一放到 `afterCommit`；详情缓存值可带版本号，读取后校验。 |
| T-05 | minor | `OrderTxService.java:190-206` | 过期关单在**单个事务内循环**处理最多 200 行并逐行 UPDATE，行锁持有到循环结束；会阻塞这些订单上的用户取消/支付。单实例假设下无死锁，但延迟放大。 | 改为分批短事务（每批 20–50 条）或直接 `UPDATE ... LIMIT`（需要历史表时再补批量 insert）。 |
| T-06 | pass | `OrderCreateService` 无 `@Transactional`；`OrderTxService` 全部 public + 跨 Bean 调用；`IdempotencyService.acquire/complete/release` 为 REQUIRES_NEW | 事务拆分与代理调用方式正确；事务内无远程/AI 调用；失败时释放幂等记录（`OrderCreateService.java:72-79`）语义正确。 | 保持。 |
| T-07 | nit | `OrderTxService.java:41` | `DIRECT_PAY_AMOUNT` 常量未使用。 | 删除。 |

### 3.2 模块边界（审查重点 #2）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| B-01 | minor | `CourseDocumentService.java:8,36,87`；`FileService.java`（`requireFile` 返回 Entity） | 课程模块直接注入 **common.file 的 Mapper/Entity**（`FileRecordMapper`、`FileRecord`），并用 `FileService.requireFile()` 跨服务返回 Entity。违反 AGENTS §3.1「模块之间只能通过 Service 接口，禁止跨模块注入 Mapper/Entity」与「Service 返回 DTO/VO，不返回 Entity」。当前 ArchUnit 规则（`ArchitectureTest.java:35-37`）只约束 service 使用 mapper，未禁止跨模块 common.file。 | `FileService` 增加 `FileVO fileOf(long id)` / `Map<Long, FileVO> filesOf(Collection<Long>)`；课程模块只依赖 VO。M2 前评估把 `file` 从 common 提升为独立模块接口。 |
| B-02 | minor | `common/file/**`（Controller/表/VO/Service） | `common` 承载了完整业务域（文件域，含表、接口、OSS 上传），与 AGENTS §3.1 对 common（统一返回/异常/工具）的定位不符，后续持久化能力会持续膨胀。 | 在 decisions 中明确「common.file 为公共业务能力」并登记，或拆模块。 |
| B-03 | pass | 订单→课程仅 `CourseQueryApi`（`OrderCreateService.java:9,26,61`）；课程→用户仅 `UserQueryService` 且批量（`CourseQueryService.java:195-198`，`UserQueryServiceImpl.nicknamesOf` 用 `selectBatchIds`）；`ArchitectureTest.java:40-43` 禁止 common 反向依赖业务 | 跨模块调用与 common 反向依赖约束正确。 | 保持，并为 `common.file` 补一条 ArchUnit 规则。 |
| B-04 | pass | Controller 无 Mapper 依赖、无 Entity 出参（ArchUnit `controllersMustNotDependOnMappers/Entities`） | 分层符合规范。 | 保持。 |

### 3.3 数据访问 / N+1 / 索引（审查重点 #3）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| D-01 | major | `CourseDocumentService.java:77-95` | 课程文档列表 `selectList` **无 limit/分页直接返回前端**，违反 AGENTS §5.2「禁止无 limit 的 selectList 直接返回前端」。文档数量增长后响应不可控。 | 加分页（响应带 total）或硬上限（如 200）+ 明确契约字段。 |
| D-02 | major | `docs/evidence/M1-explain.md:63-70` vs `:142`；M1.6 新增查询无 EXPLAIN | ① EXPLAIN 证据与 SQL 不一致：订单列表 SQL 实际走 `uk_orders_user_course_active`，结论却写 `idx_orders_user_status(user_id,status,id)`；② 证据数据量仅 6 课程/2 订单，代表性弱（已按 AC-M1-17 允许百级表，但结论应如实）；③ M1.6 新增的 `course_documents`/`files` 查询**无 EXPLAIN**，不满足 AGENTS §5.2「新增或修改的查询必须附 EXPLAIN」。 | 重跑并修正结论；为 `course_documents`（含可见性/排序）、`files` 批量查询补 EXPLAIN；数据量不足时明确标注。 |
| D-03 | minor | `Order.java:52` | `orders.version` 列存在但实体无 `@Version`，从未递增/校验（与 M1 spec §4.3「version INT 乐观锁」不符）。当前一致性靠 `FOR UPDATE`，但死字段会误导后续开发。 | 补 `@Version` 或在 decisions 登记「订单用行锁不用乐观锁」并删除列/注释。 |
| D-04 | pass | 课程列表批量教师名（`CourseQueryService.java:195-198`）、文档批量 files（`CourseDocumentService.java:87`）、订单详情固定 3 查询、订单列表无关联查询 | 未发现 N+1。 | 保持。 |
| D-05 | pass | `PageGuard` 用于课程/订单/用户/审计列表；`MybatisPlusConfig.java:30` `maxLimit=100` 双保险 | 分页上限守门达标。 | 保持。 |
| D-06 | pass | `OrderMapper.java:17-21`（FOR UPDATE）、`:23-25` + `OrderTxService.java:195-199`（过期条件更新） | 行锁使用合理、锁顺序无环；过期关单用条件更新防覆盖并发支付，正确。 | 保持；补并发集成测试（见 R-01）。 |
| D-07 | minor | `CourseQueryService.java:97-99` | 详情缓存在**可见性校验之前**直接返回。当前只缓存 ON_SHELF 快照，但下架/更新的缓存竞态（T-04）会让已下架课程最多 300s 可见。 | 读取缓存前不做权限判断（当前可接受），但需保证 afterCommit 失效；可在缓存值里带 status 并在返回前复核。 |
| D-08 | minor | V6 索引（`files`、`course_documents`） | 新表索引设计与查询形态匹配，但无执行计划证据（见 D-02）。 | 补证据。 |

### 3.4 订单一致性 / RED-04（审查重点 #4）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| O-01 | pass | `V3__orders.sql:17-24`（自 `ddf8433` 创建后未修改）；`OrderTxService.java:78-84` | RED-04 未擅改：`active_flag` 生成列 CASE（PENDING_PAYMENT/PAID）+ `uk_orders_user_course_active` 与 D-M1-03 批准一致；取消/过期自动置 NULL 释放名额；并发重复下单由唯一索引兜底（catch DuplicateKey → 4001）。 | 保持。若后续想调整 `active_flag` 语义（如纳入 REFUNDING）必须重新走 RED-04 人工审批。 |
| O-02 | major | `IdempotencyService.java:45-57`、`:61-64`；`OrderCreateService.java:50` | **幂等键未绑定用户**：`acquire` 存了 `user_id`，但 `findReplay` 重放时只校验 key+requestHash，不校验用户。客户端可自定义非 UUID 的 Key，两个用户复用同一 Key+同体时，后者会拿到前者的订单快照（越权读取），并绕过"本人互斥"语义。 | `findReplay` 增加 `record.userId == 当前 userId` 校验（不匹配 4003）；OrderController 校验 Key 为 UUID（含长度 ≤64）。 |
| O-03 | major | `IdempotencyService.java:120-124`（全仓 grep 无调用方） | **幂等记录无过期清理**：`purgeExpired` 从未被调度；契约 §1.6「Key 24h 过期后可复用」与 M1 spec §7.3「定时清理」未实现，表无限增长，过期 key 永远返回重放/冲突。 | 增加 `@Scheduled` 清理（单实例假设须写入文档）或启动时/低频清理；补测试。 |
| O-04 | major | `OrderTxService.java:93-100`、`:108-110`；契约 §5.5；spec §7.4 | **回调缺少 orderNo/paymentNo 一致性校验**（契约强制项）：paymentNo 命中即幂等返回，不校验 existingPayment.orderNo 与回调 orderNo 一致；订单已 PAID 时收到不同 paymentNo 的回调静默返回，不落第二笔支付、不告警、无日志（`OrderTxService` 无 logger），违反契约 §5.5「+ 告警」。 | 增加一致性校验（不一致 → 5001/告警）；金额不一致、重复支付、orderNo 不匹配均落 WARN/ERROR（含 traceId）；考虑记录异常支付流水。 |
| O-05 | minor | `OrderController.java:51-55`；`GlobalExceptionHandler.java:227-230` | `Idempotency-Key` 无格式/长度校验；>64 字符会触发 DB 错误 → 落 catch-all → 500/7001。 | 加 UUID/长度校验返回 1001；参见 O-06 的统一数据完整性异常映射。 |
| O-06 | blocking | `AuthService.java:55-73`；`UserService.java:93-103`；`GlobalExceptionHandler.java:227-230` | **并发唯一冲突未映射为 4001**：注册、改用户名/邮箱都是"先查后插/先查后改"，DB 唯一索引存在（`uk_users_username/uk_users_email`）但 `DuplicateKeyException` 无处理器 → 500/7001。契约/验收要求并发重复场景仍返回 4001（AC-M1-01、M1.6 AC-F14）。 | `GlobalExceptionHandler` 增加 `DataIntegrityViolationException`/`DuplicateKeyException` → 409/4001（或按场景补 catch 转 BizException）；补并发测试。 |
| O-07 | minor | `OrderTxService.java:115-129` | 重复 paymentNo 的 `catch (DuplicateKeyException) → return order` 分支实际被 `:108` 的 PAID 提前返回拦截，基本不可达；若可达则会"订单已更新但支付流水缺失"后提交。 | 删除或改为显式异常/告警，避免不可达容错代码误导。 |
| O-08 | minor | `OrderTxService.java:108-112` | 订单 EXPIRED 后收到 SUCCESS 迟到回调 → `assertTransit(EXPIRED, PAID)` 抛 4002，支付方持续重试后进入人工对账（契约 §5.5 有对账遗留语义）。M1 模拟支付可接受。 | 在 decisions/演进项登记「迟到支付人工对账」；回调分支对 EXPIRED 记录告警。 |
| O-09 | minor | `V3__orders.sql:17-19`；`OrderTxService.java:155-185` | `active_flag` 不含 REFUNDING/REFUNDED。当前退款 PAID→REFUNDING→REFUNDED 在同一事务内完成，REFUNDING 不可见，因此暂不产生漏洞；若未来改为异步退款，REFUNDING 期间会释放唯一名额，允许同课程再次下单。 | 在 decisions 登记「退款必须同事务完成」的前提条件。 |
| O-10 | pass | `PaymentCallbackService.java:33-38,60-71,73-82,92-101` | 回调验签 HMAC-SHA256 覆盖请求体、常量时间比较、密钥仅环境变量、空密钥 fail-closed；金额不一致 5001 正确（`OrderTxService.java:105-107`）。 | 保持。 |
| O-11 | minor | `OrderController.java:86-90`；`PaymentCallbackService.java:40-42,60-71` | 验签对象是 `String rawBody`（Spring 先按字符集解码，再按 UTF-8 重编码后 HMAC）。非 ASCII/非 UTF-8 报文会验签失败；契约要求"签名覆盖原始请求体"。 | 改为 `@RequestBody byte[]` 或直接读 `InputStream` 计算 HMAC。 |
| O-12 | nit | `PaymentCallbackService.java:92-101` | `paidAt` 解析失败静默回退 `now`，无日志。 | 记录 WARN（不含敏感信息）。 |
| O-13 | pass | `OrderStateMachine.java`（全部合法/非法边）、`OrderTxService` 每次流转写 `order_status_histories` | 状态机与契约 §17.1 一致；非法流转 4002；支付/取消/退款历史同事务写入。 | 保持；补集成测试（R-01）。 |

### 3.5 安全（审查重点 #5）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| S-01 | blocking | `GlobalExceptionHandler.java:227-230`（catch-all `@ExceptionHandler(Exception.class)`，全仓无 AccessDenied/Authentication 处理器）；`SecurityConfig.java:31`（`@EnableMethodSecurity`）、`:50`（GET `/api/v1/courses/**` permitAll，含 `/courses/manage`）；`CourseQueryController.java:56-57`、`CourseCommandController`、`UserAdminController` 等 `@PreAuthorize` | **方法级权限拒绝会被兜底异常处理器吞成 500/7001**：`@PreAuthorize` 抛出的 `AccessDeniedException`（匿名时 `AuthorizationDeniedException`）先进入 `@RestControllerAdvice`，被 `@ExceptionHandler(Exception.class)` 捕获，`SecurityErrorWriter`（URL 层 `AccessDeniedHandler`）不会生效。可预期：学生 POST `/api/v1/courses` → 500/7001（应 403/2002）；未登录 GET `/api/v1/courses/manage` → 500（应 401/2001）；学生访问 `/api/v1/admin/**` 写接口 → 500。**AC-M1-03 权限矩阵、M1.6 AC-F15「学生调用 403」直接不成立**（自测只验证了服务层 BizException 的 403，未覆盖 @PreAuthorize 拒绝路径）。【静态推断高置信；需 G4 用真实 HTTP/独立 MockMvc 复现确认】 | 新增 `@ExceptionHandler(AccessDeniedException.class)`：匿名 → 401/2001，已登录 → 403/2002（或重新抛给 `ExceptionTranslationFilter`）；对 `AuthenticationException` 同样处理；补权限矩阵 MockMvc 测试（AC-M1-03 全行）。 |
| S-02 | major | `RequestInfo.java:33-36`（X-Forwarded-For 无条件信任）；`AuthService.java:109-112` | 限流 IP 维度与审计 IP 均取自可伪造的 `X-Forwarded-For` 首段：旋转该头即可绕过「IP+账号」「IP」限流，并污染审计 ip。 | 只在可信代理后读取 XFF（`server.forward-headers-strategy` + 配置可信代理/`remoteIpHeader`），否则使用 `remoteAddr`；审计与限流统一走该工具。 |
| S-03 | major | `FileService.java:59-67,73-74,83`；契约 §17.5；M1.6 spec §3 | OSS 上传只做**扩展名**白名单 + 大小校验：无 magic number/内容嗅探（契约要求"扩展名 + magic number 双校验"），且**明文信任客户端 Content-Type** 并原样入库/回传。公共读 Bucket 下可上传伪装内容（如 HTML 内容命名 .png、Content-Type 写 text/html）。另外 `original_name`(255)/`content_type`(128) 超长会触发 DB 错误 → 500。 | 服务端按文件头白名单校验类型并强制映射 Content-Type；对 `originalName`/`contentType` 截断或校验；OSS 侧配置 `Content-Disposition: attachment` 与防盗链。 |
| S-04 | blocking | `application.yml:16-17`（multipart 20MB）；`GlobalExceptionHandler` 无 `MaxUploadSizeExceededException`/`MultipartException` 处理器（D-M0-10 ② 遗留） | 上传超过 20MB（文档实际 20MB 文件因 multipart 开销也会超 `max-request-size`）时抛 `MaxUploadSizeExceededException` → 落 catch-all → **500/7001**。M1.6 AC-F16 要求"超限/类型不符 400/1001"。 | 增加 handler → 1001/400（或 4001/409，按契约裁定并写回 Implements）；补 HTTP 层测试。 |
| S-05 | major | `UserAdminService.java:108,140-147` | 角色变更未做可分配白名单：`parseRole` 接受 `Role` 全枚举，ADMIN 可将用户设为 `GUEST`/`INTERNAL`（契约 §1.4：GUEST 不落库、INTERNAL 仅内部调用）。前端限制 `ASSIGNABLE_ROLES`，但服务端未校验。 | 仅允许 `STUDENT/TEACHER/OPERATOR/ADMIN`，否则 1001。 |
| S-06 | pass | `SecurityConfig.java:63-65`（BCrypt-10）；`UserService.java:69`、`UserAdminService.java:65,118`（revokeAll）；`BearerTokenAuthenticationFilter`（冻结即时 403/2003）；`ErrorCode` 逐行对齐契约 §14 | BCrypt、改密/角色变更吊销会话、冻结即时生效、错误码/HTTP 映射正确。 | 保持。 |
| S-07 | minor | `AuthService.java:88-91` | 账号不存在时短路 `passwordEncoder.matches`，存在用户名枚举时序差（文案已统一 2001）。 | 对不存在账号执行一次 dummy BCrypt。 |
| S-08 | minor | `UserService.java:43-76`；`CourseDocumentService.java:97-110`；契约 §13「所有写操作/高风险落审计」 | 修改用户名/邮箱/密码、删除课程文档均**无审计**；AC-M1-15 只列了冻结/课程写/退款/强制下架，契约 §13 与 AC 口径不一致。 | 补审计（action 如 `USER_CREDENTIAL_UPDATE`/`COURSE_DOC_DELETE`），或在 decisions 中显式登记豁免。 |
| S-09 | minor | `AuditLogVO.java:8-20` | 审计查询 VO 缺契约 §13 的 `beforeHash/afterHash` 字段。 | 补字段（仅 hash，不泄露原始数据）。 |
| S-10 | minor | `UserConverter.java:19-22`；`LogMasker.java:40-58`；`docs/spec/M1-business.md` D-M1-04 | 手机号按 D-M1-04 只存脱敏值，但 VO 又调用 `maskPhone`，对 `138****5678` 不匹配 → 返回 `***`，与契约 §3.4 示例 `138****5678` 不符。M1 不采集 phone，实际影响小。 | phone 直接原样返回（其本身已脱敏）或返回 null。 |
| S-11 | nit | `SecurityConfig.java:53` | 生产配置保留 `/test/probe/**` permitAll（仅测试源码存在该 Controller）。 | 移到 test profile 的安全配置或删除。 |
| S-12 | pass | 全仓扫描：无 `AKID/LTAI/硬编码 secret/password`；`.env.local` 被 `.gitignore:16` 覆盖且未入仓；`DevDataSeeder` 密码来自 `DEV_ADMIN_PASSWORD/DEV_TEACHER_PASSWORD` | RED-06 遵守。 | 保持；`print-idea-env.ps1` 会把密钥打印到终端，避免在共享终端/CI 使用。 |

### 3.6 前端安全 / 正确性（审查重点 #6）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| F-01 | minor | `frontend/src/api/http.ts:52-58,158-166`；`docs/evidence/FE-self3.md:294` | 401 豁免依赖后端**固定中文文案** `当前密码错误` + url 含 `/users/me`：后端改文案/本地化会误清 session 并跳登录。已自行登记为遗留项。 | 后端为"当前密码错误"使用独立业务码（或响应头标记），前端按 code 豁免；`!url` 兜底可去掉。 |
| F-02 | minor | `frontend/src/api/http.ts:158-166`（仅处理 2001） | 冻结/注销的 403/2003 不清本地会话、不跳登录：被冻结用户界面仍显示已登录，只弹错误。 | 2003 同样 `clearSession + 跳登录`（或展示冻结页）。 |
| F-03 | pass | `frontend/src/utils/token.ts`（localStorage，D-FE-03 已批准登记 XSS 风险）；全仓 grep 无 `v-html`/`innerHTML`/`eval`；外链 `rel="noopener noreferrer"`（`FileUpload.vue`） | XSS 风险控制达标。 | 保持；M4 评估 httpOnly cookie。 |
| F-04 | pass | `frontend/src/utils/file.ts` vs `FileService` 限制一致（图片 5MB / 文档 20MB / 扩展名白名单）；`FileUpload.vue` 有进度/失败/重试 | 上传组件限制与服务端一致。 | 保持；服务端补 magic number（S-03）。 |
| F-05 | pass | `frontend/src/utils/idempotency.ts`；`views/order/Checkout.vue`（进页生成、失败复用、成功重置、4003 重置） | 幂等键生命周期与契约 §1.6 一致。 | 保持。 |
| F-06 | minor | `frontend/src/api/admin.ts` 注释"`GET /admin/audit-logs` 后端尚未注册"；`AdminCourseForm.vue:139`、`courseFormRules.ts:236` 注释"后端 CourseDetailVO 未返回 version" | 注释过期：后端已实现审计查询（`AuditLogAdminController`）且 `CourseDetailVO.java:23` 已返回 version。 | 清理注释，避免误导读代码的人。 |
| F-07 | minor | `ProfileView` / `profileRules.ts`（`UserVO` 无 version） | 资料更新不会携带乐观锁版本（后端 `UserVO` 未返回 version），并发修改最后写入获胜，5001 兜底实际不生效。 | 后端 `UserVO` 补 `version`，前端回传；或与服务端一起登记"资料不做乐观锁"。 |
| F-08 | pass | `docs/evidence/FE-self3.md:287-300` | 前端 M1.6 未做真实 HTTP 联调、无浏览器 E2E/截图、未执行 `npm ci`——均已如实登记为未完成项，不视为隐瞒；但门禁前必须补 smoke。 | G4 启动后端补做真实 smoke（上传/资料/角色/文档）。 |
| F-09 | pass | `config/env.ts` + `OrderDetail.vue` 动态 import + 后端 `@Profile("local")` | 模拟支付入口双端仅在 local 生效，生产不注册。 | 保持（构建产物验证由 G4/前端复核）。 |

### 3.7 测试覆盖（审查重点 #7）

| ID | Severity | 证据 | 问题 | 建议修复 |
| --- | --- | --- | --- | --- |
| R-01 | blocking | `src/test/java/com/campuslearn/order/service/` 仅有 `OrderCreateServiceTest`/`PaymentCallbackServiceTest`；**无 `OrderTxServiceTest`**；无 `OrderQueryService/OrderCancelService/RefundService/LocalMockPaymentService` 测试；无 `SessionTokenService`/`BearerTokenAuthenticationFilter`/`SecurityConfig` 测试；唯一 MockMvc 测试是 `/test/probe` 冒烟（`ApiSmokeTest`） | AGENTS §8「新增 public 方法必须有对应单测；涉及事务、并发、SQL 的改动必须有集成测试」不满足。最核心的 `OrderTxService.createOrder/markPaid/cancel/refund/expireOrders`、幂等并发、回调重复、退款、过期关单、会话吊销均无自动化回归；AC-M1-09/10/11/12/13 只有编码 Agent 手工 E2E（`self-M1-order.md`）。 | 补 `OrderTxService` 单测 + 真实 MySQL/Redis 集成测试（并发下单/同 Key 并发/重复回调/金额不一致/取消后重下/过期释放名额/退款原子性）；补安全链 MockMvc 测试（401/403/2003 矩阵）。 |
| R-02 | blocking | `pom.xml` 无 Testcontainers 依赖（全仓 grep 0 命中）；无 `AbstractIntegrationTest`；`docs/00-environment.md:74` 却声明"Testcontainers 依赖与容器化测试代码保留在工程中"；`docs/plan/M1-tdd.md:58` T1.2 未交付；`src/test/resources/application-test.yml` 指向本机 MySQL | 集成测试基础设施缺失，且与 D-01/`docs/00-environment.md` 的声明**不一致**（决策未落地）。`@SpringBootTest` 冒烟依赖本机 MySQL，但不触碰 M1 业务表；仓库内无任何真实 DB/Redis 行为测试证据。 | 引入 `spring-boot-testcontainers`/`testcontainers:mysql` 与本地实例双数据源基类（D-M1-07 原方案）；先跑本地真实 MySQL 8 + Redis 的集成测试并写入 `M1-verification.md`，Docker 就绪后补容器链路。 |
| R-03 | blocking | 无 M1 接口 MockMvc 契约测试；`self-M1-order.md:47` T1.21 未完成；契约 §16 | 契约测试矩阵（每接口 正常/参数错误/权限错误）完全缺失，AC-M1-02/03 与 M1.6 AC-F15 无法自动化验证。 | 按契约 §16 建矩阵（至少 P0 接口 3 例/接口）；与 S-01 修复联动。 |
| R-04 | blocking | `docs/openapi/` 目录不存在；`docs/plan/M1-tdd.md:29` T1.23 未完成；契约 §16「OpenAPI 3.1 入仓 + 一致性校验」 | 单一事实源 OpenAPI 未交付，Markdown↔OpenAPI 一致性 CI 校验无从谈起。 | 交付 `docs/openapi/v1.yaml` + 一致性测试；或在 decisions 中由人类书面批准"本期暂缓 OpenAPI"并登记风险。 |
| R-05 | minor | `src/test/java/com/campuslearn/config/TestSecurityConfig.java`（`@Profile("test")` + permitAll 过滤链，优先级最高） | 测试 profile 用 permitAll 链覆盖真实安全链，`SecurityConfig`/`BearerTokenAuthenticationFilter` 实际未被端到端测试（该文件注释称"真实安全链仍被测试覆盖（T1.7 安全测试）"与事实不符）。 | 增加真实链的 MockMvc 测试（独立上下文，不加载 TestSecurityConfig）。 |
| R-06 | pass | 40 个测试类 / 175 个 `@Test`（grep 计数与 `M1.6-self.md:8`/`9a918ba` commit 一致）；无 `@Disabled`/`@Ignore`/`-DskipTests`（文档文本除外） | 测试数量与自述一致；时间断言使用固定 `OffsetDateTime`（`UserServiceTest`）。 | 保持；关注覆盖率而非数量。 |
| R-07 | minor | `src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`（`mock-maker-subclass`） | D-07/T1.0「M1 首任务评估」无证据，T1.0 未完成；仍无法 mock final/record/static。 | 给出评估结论并登记 decisions（维持或恢复 inline）。 |
| R-08 | pass | 全仓扫描无 H2、无 `-DskipTests`、无 skip | 测试真实性纪律遵守。 | 保持。 |
| R-09 | minor | 前端 233 个 Vitest（`FE-self3.md:337` 自述）；本审查抽查 `http.spec.ts`/`profileRules.spec.ts`/`FileUpload.spec.ts` 存在 | 前端单测覆盖面尚可，但无浏览器 E2E、未做真实 HTTP 联调（已登记）。 | G4/前端补 smoke 与截图证据。 |

### 3.8 红线核对 RED-01～RED-07

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata | ✅ 未触碰 | pom/import 扫描无命中 |
| RED-02 不合并业务 MySQL 与 pgvector | ✅ 未触碰 | M1 无 PG 依赖 |
| RED-03 ai-service 不直连业务 MySQL | ✅ 不适用（M1 无 ai-service） | — |
| **RED-04 不改订单唯一索引/幂等逻辑** | ✅ 未擅改 | `V3__orders.sql` 自 `ddf8433` 创建后无变更；`active_flag` + `uk_orders_user_course_active` 与 D-M1-03 一致；配套语义缺口见 O-02/O-03/O-04（补齐/修复，不涉及索引与幂等断言语义变更；若调整 `active_flag` 语义需重新审批） |
| RED-05 不删除/跳过测试 | ⚠️ 未发现 skip/删除；但"测试通过"仅编码 Agent 自述，G4 未独立重跑 → 门禁项未满足 | 全仓扫描 + 无 `M1-verification.md` |
| RED-06 不硬编码密钥 | ✅ 未触碰 | 全仓扫描无 AK/密钥；`.env.local` gitignore；OSS/DB/支付密钥均 env |
| RED-07 不在 synchronized 内远程调用 | ✅ 未触碰 | 唯一 `synchronized`（`AliyunOssStorage.java:52`）仅保护 OSS client 构造，不含网络调用；虚拟线程配置见 `AsyncConfig` |
| 其他：`javax.*` | ✅ 仅 `javax.crypto`（JDK 标准，不属于 `javax.servlet/javax.validation` 禁项） | `PaymentCallbackService.java:10-11` |
| 其他：`BeanUtils.copyProperties` | ✅ 无（仅注释提及） | grep |
| 其他：空 catch | ✅ 无空吞；但 `AliyunOssStorage.java:39-40` 转换 `BizException` 时**丢弃原始异常且不记录日志**（见 §4 minor M-13） | grep/read |
| 其他：`-DskipTests` | ✅ 无 | 全仓扫描（仅文档说明命中） |

---

## 4. 问题汇总

### 4.1 阻断问题（发布前必须修复）

| ID | 证据（文件:行） | 一句话问题 |
| --- | --- | --- |
| **S-01** | `GlobalExceptionHandler.java:227-230`、`SecurityConfig.java:31,50`、`CourseQueryController.java:56-57` | `@PreAuthorize` 拒绝被 catch-all 吞成 500/7001，AC-M1-03 权限矩阵与 M1.6 AC-F15 不成立（需 G4 复现确认） |
| **S-04** | `application.yml:16-17`、`GlobalExceptionHandler`（无 MaxUpload handler） | 上传 >20MB → 500/7001，AC-F16「超限 400/1001」不成立 |
| **O-06** | `AuthService.java:55-73`、`UserService.java:93-103`、`GlobalExceptionHandler.java:227-230` | 并发重复用户名/邮箱 → 500/7001（应 4001） |
| **R-01** | `src/test/java/com/campuslearn/order/service/`（无 OrderTxServiceTest 等） | 最核心事务/并发/幂等/回调/退款/过期关单零自动化测试 |
| **R-02** | `pom.xml`（无 Testcontainers）、`docs/00-environment.md:74`、`docs/plan/M1-tdd.md:58` | 集成测试基类/Testcontainers 缺失且与 D-01 声明不符，无真实 DB 行为测试 |
| **R-03** | 无 M1 接口 MockMvc 测试；`self-M1-order.md:47` | 契约测试矩阵（正常/参数/权限）未交付 |
| **R-04** | `docs/openapi/` 不存在；`docs/plan/M1-tdd.md:29` | OpenAPI 单一事实源与一致性校验未交付 |
| **G-01** | `docs/decisions.md:46`（M1 决策止于 D-M1-10）；`V1__users.sql:2`（引用 D-M1-11）；`CourseQueryController.java:54`（引用 D-M1-12） | 决策台账缺失：D-M1-11/D-M1-12 被代码引用但未登记；**M1.6 全部决策未登记**（OSS 公共读、files/course_documents 表结构、上传限制、password_changed_at、角色规则、aliyun-sdk-oss 3.18.5 版本）；任务书提到的 D-M1-14..20 在仓库中不存在 |
| **G-02** | 无 `docs/evidence/M1-verification.md`；`docs/01-process.md:41-44` | G4 独立验证未执行，G5 不替代 G4；发布证据链缺失 |

### 4.2 Major（本轮修复，或人类书面豁免并登记 decisions）

| ID | 证据（文件:行） | 一句话问题 |
| --- | --- | --- |
| T-01 | `AuthService.java:52,54` 等 4 处 | Redis 调用在 DB 事务内（限流/会话吊销/缓存失效） |
| T-02 | `RefundService.java:39-41` | 退款审计与业务写不同事务，违反 D-M1-08 |
| O-02 | `IdempotencyService.java:45-57`、`:61-64` | 幂等键未绑定用户，跨用户可重放他人订单快照 |
| O-03 | `IdempotencyService.java:120-124` | 幂等记录 24h 过期清理未实现（表无限增长、Key 永不复用） |
| O-04 | `OrderTxService.java:93-100,108-110` | 回调缺 orderNo/paymentNo 一致性校验与重复支付告警日志 |
| S-02 | `RequestInfo.java:33-36`、`AuthService.java:109-112` | X-Forwarded-For 可伪造 → 限流绕过 + 审计 IP 污染 |
| S-03 | `FileService.java:59-67,73-74` | OSS 上传仅扩展名校验、信任客户端 Content-Type、无 magic number（契约 §17.5） |
| S-05 | `UserAdminService.java:108,140-147` | 角色变更未限制 GUEST/INTERNAL |
| D-01 | `CourseDocumentService.java:77-95` | 课程文档列表 `selectList` 无上限直接返回前端（AGENTS §5.2） |
| D-02 | `docs/evidence/M1-explain.md:63-70,142` | EXPLAIN 证据结论与 SQL 不一致；M1.6 新查询无 EXPLAIN |

### 4.3 Minor / Nit（可排期，不阻断发布；建议本轮一并清理）

| ID | Severity | 证据 | 问题 |
| --- | --- | --- | --- |
| B-01 | minor | `CourseDocumentService.java:8,36,87` | 课程模块跨模块注入 common.file Mapper/Entity（AGENTS §3.1） |
| B-02 | minor | `common/file/**` | common 承载业务域（文件），定位漂移 |
| D-03 | minor | `Order.java:52` | orders.version 为死字段（无 @Version） |
| D-07 | minor | `CourseQueryService.java:97-99` | 缓存竞态下已下架课程最多 300s 可见 |
| T-03 | minor | `OrderCreateService.java:70-79` | 幂等 complete 失败导致"订单已建但 500" |
| T-04 | minor | `CourseCommandService.java:68,93,118` | 事务内写/删缓存（幽灵缓存/回填竞态） |
| T-05 | minor | `OrderTxService.java:190-206` | 过期关单单事务循环 200 行锁 |
| O-05 | minor | `OrderController.java:51-55` | Idempotency-Key 无格式/长度校验 |
| O-07 | minor | `OrderTxService.java:115-129` | 不可达的 DuplicateKey 容错分支 |
| O-08 | minor | `OrderTxService.java:108-112` | 迟到支付（EXPIRED 后 SUCCESS）无对账处理 |
| O-09 | minor | `V3__orders.sql:17-19` | active_flag 不含 REFUNDING（当前单事务安全，需登记前提） |
| O-11 | minor | `OrderController.java:86-90` | 回调验签基于解码后 String 而非原始字节 |
| S-07 | minor | `AuthService.java:88-91` | 账号不存在时无 dummy BCrypt（时序枚举） |
| S-08 | minor | `UserService.java:43-76`、`CourseDocumentService.java:97-110` | 敏感写操作无审计（契约 §13 与 AC 口径不一致） |
| S-09 | minor | `AuditLogVO.java:8-20` | 审计 VO 缺 beforeHash/afterHash |
| S-10 | minor | `UserConverter.java:19-22`、`LogMasker.java:40-58` | phone 二次脱敏恒为 `***` |
| F-01 | minor | `frontend/src/api/http.ts:52-58` | 401 豁免依赖后端固定文案 |
| F-02 | minor | `frontend/src/api/http.ts:158-166` | 403/2003 冻结不清会话 |
| F-06 | minor | `admin.ts`、`AdminCourseForm.vue:139` | 前端注释过期（审计接口/version） |
| F-07 | minor | `UserVO`（无 version） | 资料乐观锁未生效（前端注释已承认） |
| R-05 | minor | `TestSecurityConfig.java` | 测试 profile 用 permitAll 覆盖真实安全链，注释与事实不符 |
| R-07 | minor | `mockito-extensions` | D-07/T1.0 未评估，mock-maker-subclass 限制仍在 |
| R-09 | minor | `FE-self3.md:287` | 前端 M1.6 未真实 HTTP 联调、无浏览器 E2E |
| M-13 | minor | `AliyunOssStorage.java:39-40` | OSS 异常转换时丢弃 cause、不记录日志（排障困难） |
| M-14 | minor | `docs/00-environment.md:16,74`；`docs/01-process.md:98-100`；`docs/spec/M1.6-...:4` | 文档事实漂移：git init 状态、Testcontainers 声明、阶段状态/测试数过期 |
| M-15 | nit | `OrderTxService.java:41`；`AdminOrderController`/`AuditLogAdminController` 的 `parseTime` | 未使用常量、重复代码 |
| M-16 | nit | `SecurityConfig.java:53` | `/test/probe/**` 生产白名单残留 |

---

## 5. 验收标准 / 门禁清单对照

### 5.1 M1 验收（`docs/spec/M1-business.md` §8）

| AC | 结论 | 依据 |
| --- | --- | --- |
| AC-M1-01 注册/登录/退出 | ⚠️ 顺序路径代码正确且自测通过；**并发唯一冲突 → 500（O-06）**；无自动化测试（R-01） | `AuthService`、`self-M1.md` |
| AC-M1-02 参数校验 | ✅ DTO 校验 + 统一 1001/errors（`GlobalExceptionHandler`），`ApiSmokeTest` 覆盖绑定/类型/缺失场景 | 代码+测试 |
| AC-M1-03 权限矩阵 | ❌ **S-01**：@PreAuthorize 拒绝预计 500/7001；且无权限矩阵测试 | `GlobalExceptionHandler.java:227`、`SecurityConfig.java:31,50` |
| AC-M1-04 冻结即时生效 | ✅ 代码正确（filter + revokeAll），无自动化测试 | `BearerTokenAuthenticationFilter`、`UserAdminService` |
| AC-M1-05 限流 | ✅ 代码实现；⚠️ IP 维度可被 XFF 伪造（S-02） | `RateLimitService`、`RedisRateLimiter` |
| AC-M1-06 课程列表/分页 | ✅ PageGuard + 排序白名单；测试仅单测 | `CourseQueryService` |
| AC-M1-07 课程可见性 | ✅ 代码正确 | `CourseQueryService.assertVisible` |
| AC-M1-08 课程写/乐观锁/状态机 | ✅ 代码正确（@Version + 4002）；单测有 CourseStateMachineTest | `CourseCommandService` |
| AC-M1-09 重复下单 | ✅ 代码+自测 E2E（唯一索引失败→4001）；无自动化回归 | `OrderTxService.java:78-84` |
| AC-M1-10 幂等键 | ✅ 代码+自测 E2E；⚠️ O-02/O-03 语义缺口 | `OrderCreateService`、`IdempotencyService` |
| AC-M1-11 支付回调 | ✅ 代码+自测 E2E；⚠️ O-04 一致性与告警缺失 | `PaymentCallbackService`、`OrderTxService` |
| AC-M1-12 状态机 | ✅ 单测完整（OrderStateMachineTest） | 测试 |
| AC-M1-13 过期关单 | ⚠️ 代码存在（`OrderExpireJob`），**无任何测试**（R-01） | 代码 |
| AC-M1-14 订单查询越权 | ✅ 代码正确；无测试 | `OrderQueryService.assertVisible` |
| AC-M1-15 审计 | ⚠️ 冻结/课程写/强制下架同事务 ✔；**退款审计不同事务（T-02）**；无测试 | `RefundService.java:39-41` |
| AC-M1-16 缓存 | ✅ 代码 cache-aside；⚠️ 失效竞态（D-07/T-04）；无测试 | `RedisCourseCache` |
| AC-M1-17 EXPLAIN | ⚠️ 部分（D-02） | `M1-explain.md` |
| AC-M1-18 验证命令 | ❌ G4 未执行、无 `M1-verification.md`（G-02） | 仓库事实 |

### 5.2 M1.6 验收（`docs/spec/M1.6-...md` §4）

| AC | 结论 | 依据 |
| --- | --- | --- |
| AC-F14 改资料/错密码/重复用户名/改密吊销 | ⚠️ 顺序路径代码+自测通过；**并发唯一冲突 500（O-06）**；无自动化集成测试 | `UserService`、`UserServiceTest`（单测） |
| AC-F15 角色变更/改自己 403/学生 403 | ⚠️ 「改自己 403」为服务层 BizException 生效；**「学生调用 403」依赖 @PreAuthorize → S-01 预计 500** | `UserAdminService`、S-01 |
| AC-F16 上传 URL/限制/超限 1001 | ⚠️ 类型/5MB 应用层校验 ✔；**>20MB → 500（S-04）**；无 magic number（S-03） | `FileService`、`application.yml:16-17` |
| AC-F17 文档上传/公开列表/未上架 3002/非本人 403 | ⚠️ 服务层逻辑正确；「学生调用」等角色拒绝依赖 S-01；列表无分页（D-01） | `CourseDocumentService` |

### 5.3 流程门禁清单（`docs/01-process.md` §4）

| 门禁项 | 状态 | 说明 |
| --- | --- | --- |
| `clean compile` / `test` / `verify` / `clean package` 回显 | ❌ 待 G4 | 无 `M1-verification.md`；本审查未运行构建 |
| 每个新增 public 方法有测试 | ❌ | R-01（OrderTxService 等大量 public 方法无测试） |
| 事务/并发/SQL/降级改动有集成测试（真实中间件） | ❌ | R-02 |
| 新增/修改 SQL 附 EXPLAIN | ⚠️ | D-02 |
| RED-01～07 逐条登记 | ✅（RED-05 证据待 G4） | 见 §3.8 |
| `git diff` 审查：无 skipTests/密钥/空 catch/BeanUtils/javax | ✅ | 本次复核 |
| 未验证项显式登记 | ❌ | 无 G4 验证记录；self 证据中 T1.21/T1.23/Testcontainers 仍未完成 |

---

## 6. 风险与残留（需人类知情）

1. **公共读 Bucket**（M1.6 spec F16 已批准；`docs/plan/M1.6-tdd.md:20` 已登记）：任何拿到 URL 者可读文档/图片，无防盗链；M4 前评估签名 URL/私有读。
2. **单实例定时任务**：`OrderExpireJob`（`OrderExpireJob.java:23-25`）+ 幂等清理（拟新增）依赖单实例假设；多实例部署前需分布式锁或分区。
3. **无 Docker / 无 Testcontainers 链路**：D-01 缓解方案在仓库中未落地（R-02），M4 前必须补跑容器链路；Redis 3.2.100 与交付基线 7.x 的差异（D-04）同样需 M4 复跑。
4. **迟到支付 / 重复支付**：无对账/异常支付流水（O-04/O-08）；真实支付接入前必须补齐。
5. **`active_flag` 不含 REFUNDING**：当前退款单事务完成故安全；若异步化退款需重新评估唯一性（O-09）。
6. **Token 存 localStorage**（D-FE-03 已批准登记 XSS 风险），M4 可改 httpOnly cookie。
7. **上传滥用**：无上传频控/图片压缩/盗链防护，OSS 费用与内容风险需运维策略。
8. **前端 M1.6 未真实联调、无浏览器 E2E/截图**（`FE-self3.md:287-300` 已登记），门禁前补 smoke。
9. **`mock-maker-subclass`**（D-07/T1.0 未评估）限制对 final/record/static 的测试能力。
10. **D-M0-10 残余**（`docs/decisions.md:31`，待 G7 确认）在 M1.6 上传/角色场景被放大：`MaxUploadSizeExceeded`、`MultipartException` 等仍未映射（S-04）。
11. **文档事实漂移**：`docs/00-environment.md:16,74`、`docs/01-process.md:98-100`、`docs/spec/M1.6-...md:4` 与仓库实际不符（git init、Testcontainers、阶段状态/测试数），需在 G8 沉淀前修正。
12. **决策台账缺口**：M1.6 的全部关键取舍未登记（公共读 Bucket、文件表结构、上传限制、密码变更时间、角色规则、新依赖版本），D-M1-11（复数表名）/D-M1-12（`/courses/manage` 契约扩展）被代码引用但未登记；任务书提及的 D-M1-14..20 不存在。需补登记并经人类确认（G6/G7 前置）。

---

## 7. 发布建议

### BLOCK — 不可进入 G7 人类发布审批

**理由**：存在 9 项阻断问题，其中 S-01 直接导致 AC-M1-03/AC-F15 权限矩阵不成立；R-01～R-04 使"测试通过/契约一致"没有可复核证据；G-02 表明 G4 独立验证尚未发生；G-01 使决策审批链不完整。上述均属于 `docs/01-process.md` §6 的"阻断项必须修"。

**发布前必须完成（BLOCK 清单）**：
1. S-01：修复 `@PreAuthorize`/认证拒绝 → 401/403 映射，并补 AC-M1-03 全矩阵 MockMvc 测试（G4 复现确认）。
2. S-04、O-06：上传超限、并发唯一冲突 → 契约错误码（1001/4001）。
3. R-01：为 `OrderTxService`（下单/支付/取消/退款/过期关单）、幂等并发、重复回调、会话吊销补单测 + 真实 MySQL/Redis 集成测试。
4. R-02：按 D-M1-07 补 `AbstractIntegrationTest` 双数据源（本地真实 MySQL 优先）、引入 Testcontainers 依赖并保留容器链路；Docker 缺失作为红色门禁显式登记。
5. R-03、R-04：补 P0 接口契约测试矩阵与 `docs/openapi/v1.yaml` + 一致性校验（或人类书面豁免并登记 decisions）。
6. G-01：补齐 `docs/decisions.md`：D-M1-11/D-M1-12、M1.6 全部决策（含公共读 Bucket、files/course_documents 表结构、上传限制、password_changed_at、角色规则、aliyun-sdk-oss 3.18.5 版本）。
7. G-02：执行 G4 独立验证（干净 shell 五条命令 + 前端 `npm ci && npm run test && npm run build`），落盘 `docs/evidence/M1-verification.md`；本审查不能替代 G4。
8. T-02：退款审计与退款业务同事务（D-M1-08）。
9. O-02/O-03：幂等键绑定用户 + 幂等记录 24h 清理。

**建议同轮修复（major，若人类决定延后须逐项书面豁免并登记 decisions）**：
T-01、O-04、S-02、S-03、S-05、D-01、D-02；其余 minor/nit 可转 M4 待办清单（建议在 G8 沉淀时登记）。

**复审门槛**：上述 BLOCK 项修复后，G4 全量重跑（禁止只跑改动部分），G5 仅复看 BLOCK/major 修复项 + 新增测试证据；复审通过后方可进入 G6 门禁判定。

**可保留的正面结论**：RED-04 唯一索引与幂等设计未被擅改且与审批一致；事务拆分与代理调用方式正确、事务内无远程/AI 调用；无 N+1；分页守门双保险；无硬编码密钥；无 `javax.servlet`/`BeanUtils`/`synchronized` 包远程调用；错误码与脱敏整体对齐契约。本轮修复预期以"补测试 + 异常映射 + 安全加固 + 文档登记"为主，**不涉及架构返工**。
