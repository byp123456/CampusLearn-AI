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

## 3.2 M1.7/M1.8 学习相关决策（2026-12-01/02 用户批准）

> 触发：用户 2026-12-01 需求「新增学习模块：选课/购课后学习、章节进度、学习记录、完成状态；学习进度幂等更新；学习行为写入画像供推荐使用」。
> 台账规则：唯一索引/幂等设计必须登记审批。**本组不触碰订单域，RED-04 不适用**；学习模块文档见 `docs/spec/M1.7-learning.md`、契约见 `Implements.md` §19。
> 现状：M1.7 已发布（2026-12-01）；M1.8 教师学习管理代码/E2E 完成、待门禁（D-L-11～D-L-17，2026-12-02）。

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
| D-L-11 | 支付成功自动开通学习：订单支付成功在事务内发布 `OrderPaidEvent`，learning 模块 `@TransactionalEventListener(AFTER_COMMIT)` 自动创建 PURCHASE 学习档案（幂等、失败不阻塞支付）；订单详情提供「去学习」兜底补偿历史已支付订单 | 中（跨模块事件） | 已批准（2026-12-02 用户反馈修复） |
| D-L-12 | 教师章节/课时模型：P0 采用**单层**（course_chapters=原子学习单元）；教师本人/运营/管理员可增删改排序；删除为软删除，有学习者需 `force=true`，学习进度保留、完成不回退；不引入二级 lessons（登 M2 演进） | 中（内容模型） | 已批准（2026-12-02 用户选择单层） |
| D-L-13 | 教师学生学习进度列表：只读分页/状态筛选；learning 模块对 `user/api`（昵称）与 `course/api`（文档内容）新增只读依赖，仍禁止跨模块 Mapper/Entity | 低（模块边界） | 已批准（2026-12-02 用户批准 P0） |
| D-L-14 | 销量与学习人数：`courses.student_count` 作为学习人数冗余列（V8 按档案数校准）；开通学习成功后 +1（`CourseStatsApi`）；销量统计由订单模块按课程聚合已支付订单 | 低 | 已批准 |
| D-L-15 | 免费试看：章节/文档 `free_preview`；公开文档列表仅返回试看项，全量文档经 learning 权益接口；视频上传 `COURSE_VIDEO`（mp4/webm ≤100MB，魔数校验，OSS 公网） | 中（内容权限） | 已批准 |
| D-L-16 | 教师答疑管理（提问/回答/FAQ/转 AI）归 M2 答疑模块，不在学习模块实现；审核状态机（提交审核→通过）同样 M2 演进 | 低 | 已批准（范围边界） |
| D-L-17 | 购买权限放宽：所有登录角色（STUDENT/TEACHER/OPERATOR/ADMIN）均可下单、取消本人订单、购买后自动开通学习；教师/运营可作为学习者购买其他课程（用户 2026-12-02 明确要求；契约 §15 权限矩阵同步更新） | 低（权限矩阵） | 已批准（用户要求） |

### 3.2.1 M1.8 修复轮决策（2026-12-02，待 G7 追认）

> 触发：G5 审查（`docs/reviews/M1.8-review.md`）BLK-01～05 / MAJ-01～08 修复；代码/测试/证据见 `docs/evidence/self-M1.8-fix.md`。
> 状态：**待 G7 追认**（本轮为审查阻断修复，不改变 P0 范围；G4 r2 全量复跑 + G5 复审后提交 G7 追认）。

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-L-18 | **视频直链裁剪（安全默认）**：公开 `GET /api/v1/courses/{id}` 对非管理视角（游客/学生/非本人教师）将**非试看章节** `videoUrl` 置为 `null`（`freePreview=true` 保留试看直链）；教师本人/OPERATOR/ADMIN 全量；已开通学生通过 `GET /api/v1/learning/courses/{id}` 获取全量 videoUrl。缓存保存完整快照、读取时按视角裁剪，避免缓存泄露。M4 仍登记签名 URL/防盗链硬化 | 中（内容权限） | 待 G7 追认 |
| D-L-19 | **章节数/完成统计口径**：课程级 `totalChapters/completedChapters/progressPercent` 统一按**当前未删除章节**计算（读路径 + 上报路径一致）；非终态推导永不产生 COMPLETED（完成只能来自上报的章节完成迁移，软删除不误完成）；章节新增/软删除提交后由 learning 侧按课程批量重算受影响学习档案（保留 COMPLETED 历史状态不降级）。配套 V9 迁移为 `/learning/students` 分页增加 `(course_id, last_studied_at, id)` 索引（消除 filesort） | 中（数据正确性） | 待 G7 追认 |
| D-L-20 | **支付成功自动开通 = REQUIRES_NEW 独立新事务**：`PaymentEnrollmentService(Impl)` 以 `@Transactional(propagation=REQUIRES_NEW)` 在 AFTER_COMMIT 监听器中完成「档案 insert + student_count +1 + learning_signals outbox」原子写；画像聚合注册在新事务 afterCommit 上触发，失败仍由 replay job 兜底；监听器保留 catch 不阻塞支付。不改 order 幂等/唯一索引逻辑（RED-04 不适用） | 中（事务边界） | 待 G7 追认 |
| D-L-21 | **视频上传：webm EBML 字节魔数 + 流式上传**：WebM 魔数按字节数组 `1A 45 DF A3` 比较（修复原字符串转义导致的 webm 必败）；视频经 `ObjectStorage.upload(key, InputStream, contentLength, contentType)` 流式上传，仅读取文件头 512 字节做魔数校验，禁止 `getBytes()` 全量缓冲 100MB（图片/文档仍为小文件 byte[] 路径） | 低（资源/安全） | 待 G7 追认 |
| D-L-22 | **本地课程种子 `student_count=0`**：`CourseDevDataSeeder` 在 V8 校准之后运行，种子不得写静态演示人数（否则干净库「学习人数=档案数」AC-T-07 天然不成立）；课程演示人数从 0 开始，真实人数由开通学习 API 递增 | 低（演示数据口径） | 待 G7 追认 |

## 3.3 M2 AI 答疑决策（2026-12-02 用户批准）

> 前置已实测就绪（2026-12-02）：PostgreSQL 18.7 + pgvector 0.8.7、`campuslearn_ai`/`campuslearn_ai_test` 库与账号、DashScope Key（`text-embedding-v3` 1024 维 + `qwen-plus` 均 HTTP 200）、Spring AI Alibaba M6.1 依赖已缓存并验证类存在；详见 `docs/00-environment.md` §6。
> **G1 已批准（2026-12-02 用户："批准 M2 + 排期 A"）**：排期 A = 先收尾 M1.8 门禁（G4/G5/G7），再开始 M2 编码；执行计划见 `docs/plan/M2-tdd.md`。

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M2-01 | **版本锁定**：Spring AI Alibaba **1.0.0-M6.1** + Spring AI **1.0.0-M6** + Spring Boot **3.3.13 不变**；Resilience4j **2.2.0**；PostgreSQL 18.7 + pgvector 0.8.7；embedding `text-embedding-v3`（1024 维）；chat 默认 `qwen-plus`（`qwen-max` 配置切换，禁止硬编码） | 中（版本锁定） | 已批准（2026-12-02 用户） |
| D-M2-02 | **工程形态**：`ai-service` 独立 Maven 工程（自带 wrapper），端口 **8081**；不并入根聚合（D-M0-01）；业务单体 8080 不变 | 低 | 已批准（2026-12-02 用户） |
| D-M2-03 | **数据归属与契约**：RAG/FAQ/质量数据存 ai-service PG（`campuslearn_ai`）；业务主数据仍在业务 MySQL；内部签名接口扩展为契约 **v1.4**（Implements §11.4–11.9） | 中（边界/契约） | 已批准（2026-12-02 用户） |
| D-M2-04 | **解析/切分**：PDF/Markdown/TXT 为 P0，DOCX/PPTX 走 Tika；chunk **800/overlap 100** 可配；入库异步任务有终态与版本化（contentHash 变化 → 新版本，旧版 SUPERSEDED） | 低 | 已批准（2026-12-02 用户） |
| D-M2-05 | **检索/兜底阈值**：topK=5、similarity 阈值 **0.5**（可配）；FAQ（课程级→全局）→"未找到可靠内容"两级兜底；低置信 Redis 缓存 TTL **10min**；生成 temperature 0.2 | 低 | 已批准（2026-12-02 用户） |
| D-M2-06 | **韧性参数**：业务→AI connect 2s / read 5s，熔断 failureRate 50% / open 30s；AI→DashScope connect 2s / read 10s，熔断 failureRate 50% / open 30s；降级 `FAQ`/`AI_BUSY`/`HOT_COURSE` | 中（稳定性） | 已批准（2026-12-02 用户） |
| D-M2-07 | **语料策略**：`docs/kb/` 6–12 篇 demo Markdown（Agent 起草 + **人类抽检**）+ local profile 种子入库；正式链路仍走 OSS 上传 + `/admin/rag/ingest` | 低 | 已批准（2026-12-02 用户） |
| D-M2-08 | **P1 边界**：AI-07 SSE 流式、Ollama 兜底、会话历史、质量台可视化、RAG-03 重排、教师答疑工作台均为 P1，不阻塞 M2 出口 | 低 | 已批准（2026-12-02 用户） |
| **D-M2-09 ★** | **RED-01 处置**：`spring-ai-alibaba-core` 传递依赖 `nacos-client-mse-extension` / `spring-alibaba-nacos-config`；T2.1 优先 **exclude** 并验证启动/聊天/embedding 正常；若不可行，仅登记为"库级传递、不启用注册/配置中心"，由人类确认，**不得引入 Nacos 治理** | 中（红线） | 已批准（2026-12-02 用户） |
| D-M2-10 | **RAG 管理数据落位（T2.11 实现）**：业务 RAG 管理复用既有 `course_documents`（V10 只加列：`file_type/content_hash/ingest_task_id/rag_status/deleted/deleted_at` + 索引），软删保留审计；M1.6 预览文档删除保持物理删除；内部 ingest 的 `documentId` 即 `course_documents.id` | 中（数据模型） | 已实现（2026-12-03，待 G5/G7 审查追认） |
| D-M2-11 | **T2.14 实测调优**：DashScope options 改用原生 `DashScopeChatOptions`（修复 maxTokens 不兼容）；`spring.ai.dashscope.read-timeout` 20s、ai-service 熔断慢调用 15s；业务→AI read timeout 默认 25s、业务熔断慢调用 15s；新增咨询/服务意图检测兜底（不检索不调模型，FAQ/未找到）；阈值 0.5/咨询兜底不改 RAG 主链路 | 中（配置/体验） | 已实现（2026-12-03，待 G5/G7 审查追认） |
| D-M2-12 | **G5 r1 修复轮语义（2026-12-03）**：咨询/服务意图改为评分检测（未见正例 28/28、技术负例 0/26）；低置信缓存 global key 加 scopeHash；删除后重入新建 documentId（V11 生成列唯一索引）；RAG 同步钩子改 AFTER_COMMIT 异步派发（尽力 SLO、无 outbox）；评测增加 strict 引用指标；前端 AI 请求 timeout 30s | 中（质量/行为） | 已实现（2026-12-03，G4 r2/G5 r2 验证，待 G7 追认） |

## 3.4 M3 推荐与运营决策（2026-12-04 用户批准）

> 前置：M1.7 画像（`LearningProfileApi`）与 M2 质量数据（`low_confidence_queries`）已就绪；M2 G6 通过、G7 发布审批仍待人类（本阶段可并行开发，不阻塞）。
> 依据：`docs/spec/M3-recommend.md` v0.1、`docs/plan/M3-tdd.md` v0.1、PRD §6.6/§6.7、Implements §7/§9/§11.2/§11.9、AGENTS §6.3。

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M3-01 | **模块落位**：业务新建 `recommend` 模块；跨模块只读经新 `UserProfileApi`（major/interestTags）、新 `CourseRecommendApi`（on-shelf 候选批量）、现有 `LearningProfileApi`/`LearningAccessApi`；禁止跨模块 Mapper/Entity | 中（边界） | 已批准（2026-12-04 用户） |
| D-M3-02 | **冷启动公式**：`score = 0.55*tag + 0.25*major + 0.20*hot`；排除已开通/下架/当前课程；无标签走热门；稳定排序；不引入 CF/embedding 召回 | 低 | 已批准（2026-12-04 用户） |
| D-M3-03 | **行为相似口径**：`recentCourseIds` 的 tags/category + `tagWeights` 加权；不足 limit 用冷启动补位；只读画像 | 低 | 已批准（2026-12-04 用户） |
| D-M3-04 | **LLM 重排预算**：ai-service `/internal/v1/recommend/rerank`（仅重排+解释，不新增候选）；业务侧 **600ms 预算 + 独立熔断**；超时/异常/非法 JSON 保留规则结果（`fallback=true/explainAvailable=false`），不空推荐/不 5xx | 中（体验） | 已批准（2026-12-04 用户） |
| D-M3-05 | **埋点**：`recommend_events`（eventId UNIQUE，单批≤100，EXPOSURE/CLICK/DETAIL_VIEW，±5min 容忍）；写失败可丢并日志（P0 接受，不引入 MQ） | 低（数据） | 已批准（2026-12-04 用户） |
| D-M3-06 | **质量台口径**：P0 低置信列表 + 近似指标（`chatTotal` 自启动累计、`noCitationCount` 恒 0 等，前端必须标注口径）；FAQ 复用 M2 API；「加入 FAQ」为业务组合动作，不新增内部接口 | 中（数据真实性） | 已批准（2026-12-04 用户） |
| D-M3-07 | **前端范围**：课程中心「为你推荐」+ 课程详情「相关课程」+ 管理端 `/admin/ai/quality`、`/admin/ai/faq`；未登录不请求推荐；失败静默 | 低 | 已批准（2026-12-04 用户） |
| D-M3-08 | **教师答疑/审核状态机**（D-L-16）：P1，建议 M3.5 或 M4 前单独阶段；不阻塞 M3 P0 | 中（范围） | 已批准（2026-12-04 用户） |
| D-M3-09 | **契约版本**：Implements/OpenAPI **v1.5.0**，补 recommendations/events/quality 4 路径与 M3 实现状态；推荐/FAQ 既有字段不变 | 低（契约） | 已批准（2026-12-04 用户） |
| D-M3-10 | **M3 出口**：P0（推荐+LLM 重排+埋点+质量台+FAQ UI）通过 G4/G5/G6/G7；P1（教师答疑、NDCG 报表）显式登记不阻塞 | 低 | 已批准（2026-12-04 用户） |
| D-M3-11 | **LLM 解释异步化（G5 修复，2026-12-04）**：`GET /recommendations` 只做规则召回立即返回（首次 `explainAvailable=false/fallback=false`）；后台异步 rerank 成功写 Redis 缓存（key=user+scene+courseId+itemIds，TTL 300s），后续同请求命中返回 `explainAvailable=true`；CB 增加慢调用 1200ms/50%（业务与 ai-service rerank），CB OPEN 跳过 AI；`fallback` 仅无候选/空结果，不再代表"解释未就绪" | 中（行为） | ✅ 已实现并校准（G5 r2 关闭 NEW-MAJ-01：慢调用业务 3000ms/ai 4000ms；Spec/Plan v0.2 已回填；待 G7 追认） |
## 3.5 M4 硬化答辩决策（2026-12-05 用户批准）

> 前置：M0–M1.7 已发布；M1.8/M2/M3 G6 通过、**G7 未签**；M4 为最终硬化里程碑（PRD §13）。
> 依据：`docs/spec/M4-hardening.md` v0.1、`docs/plan/M4-tdd.md` v0.1、`docs/evidence/M4-baseline-audit.md`、PRD §7/§12、AGENTS §7。

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M4-01 | **发布收尾**：G7 签收后按 M1.8→M2→M3→M4 生成四个交付包（脚本化、SHA256/清单、排除密钥/构建产物）；可合并审批但分阶段记录接受项 | 低 | 已批准（2026-12-05 用户） |
| D-M4-02 | **Testcontainers**：新增依赖 + `container` profile/tag 容器测试；Docker 未安装时显式红色门禁 + G7 书面接受，**禁止 H2/静默 skip** | 中（环境） | 已批准（2026-12-05 用户；**Docker 不安装、红门禁接受**） |
| D-M4-03 | **Redis 7.x**：优先 Docker `redis:7`；次选 Memurai/WSL；仍不可得则 3.2 偏离书面接受并在交付说明登记 | 中（环境） | 已批准（2026-12-05 用户；**不安装、3.2 偏离接受**） |
| D-M4-04 | **OSS 直链**：优先私有 Bucket + 签名 URL；若配置成本高则保持公共读 + 防盗链/Referer 说明并由 G7 接受（契约 §17.5 回填） | 中（安全） | 已批准（2026-12-05 用户） |
| D-M4-05 | **性能工具**：优先 k6；无安装条件时用 Java/PowerShell harness；报告记录并发/数据量/环境/口径 | 低 | 已批准（2026-12-05 用户） |
| D-M4-06 | **Playwright**：关键路径 ≥5 条；chromium 下载失败时记录环境阻塞并由 G7 接受（保留手工 E2E 证据） | 中（环境） | 已批准（2026-12-05 用户；**浏览器安装失败则红门禁接受**） |
| D-M4-07 | **安全范围**：越权矩阵/限流/安全头/CORS/日志脱敏/密钥与依赖扫描；httpOnly Cookie 改造 P1（D-FE-03 风险登记） | 中（安全） | 已批准（2026-12-05 用户） |
| D-M4-08 | **测试卫生**：修复 G4-01（唯一用户名/测试库清理），产品代码不加测试专用分支 | 低 | 已批准（2026-12-05 用户） |
| D-M4-09 | **P1 边界**：SSE/多轮/Ollama/教师答疑/NDCG 报表不阻塞 M4；新增需另立 G1 | 低 | 已批准（2026-12-05 用户） |
| D-M4-10 | **M4 出口**：AC-M4-01~12 通过；环境型红门禁（Docker/Redis7/OSS/Playwright）由 G7 书面接受并写入交付说明 | 中 | 已批准（2026-12-05 用户） |
## 4. 前端决策（已批准）

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-FE-01 | **修订 PRD §15 第 2 项**：本期交付 Web 前端（学生端 6 页 + 管理端 4 页），不再是"仅后端 API"；新增里程碑 M1.5 | 中（范围扩大） | 已批准（2026-11-30 用户批准） |
| D-FE-02 | 技术栈：Vue 3 + TypeScript + Vite + Element Plus + Pinia + Vue Router + Axios；测试 Vitest（Playwright 可选）；版本在 F1 锁定并登记 | 低 | 已批准（2026-11-30 用户批准） |
| D-FE-03 | 鉴权 token 存 `localStorage`（opaque token；登记 XSS 风险，安全加固阶段可改 httpOnly cookie + 后端 cookie 校验） | 中（安全） | 已批准（2026-11-30 用户批准） |
| D-FE-04 | 模拟支付入口：后端 `local` profile 提供 `POST /api/v1/orders/{orderId}/mock-pay`，复用回调服务，生产 profile（`prod`）不注册；后端**默认 profile=local**（本地 Run/java -jar 免配置可用），生产必须显式 `--spring.profiles.active=prod`；前端 dev 构建（`.env.development`）显示按钮，生产构建不包含入口 | 中（订单域，不改幂等/唯一索引） | 已批准（2026-11-30；2026-12-02 默认 profile 补充） |
| D-FE-05 | CORS：后端白名单来自 `CORS_ALLOWED_ORIGINS`（默认 `http://localhost:5173,http://127.0.0.1:5173`），生产按部署域名配置 | 低 | 已批准（2026-11-30 用户批准） |
| D-FE-06 | 部署形态：前后端分离独立部署（前端 5173/静态服务，后端 8080），不做单 jar 内嵌前端 | 低 | 已批准（2026-11-30 用户批准） |
## 5. 已拒绝 / 已废弃

| 编号 | 内容 | 原因 | 日期 |
| --- | --- | --- | --- |
| — | — | — | — |

## 6. 审批操作

- 人类审批方式：在对话中回复编号与结论（如"D-M1-03 同意"），由 Lead 回填本表。
- 涉及 RED-01～07 的决策，未获批准前编码 Agent 不得实施。






















