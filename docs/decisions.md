# 决策记录（审批台账）

> 规则：任何"版本锁定 / 边界 / 幂等与唯一索引 / 数据模型取舍 / 测试策略"变更必须登记在此并经人类审批。
> 状态：`已批准` / `待审批` / `已拒绝` / `已废弃`。

## 1. 已批准

| 编号 | 决策 | 日期 | 审批 | 备注 |
| --- | --- | --- | --- | --- |
| D-01 | 集成测试先跑本地真实 MySQL 8；Testcontainers 代码保留，Docker 就绪后补跑 | 2026-11-30 | 用户 | 满足"禁止 H2"实质要求 |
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
| D-M0-07 | 契约未定义错误码的协议级 4xx（405/415/406）统一映射 `1001 + HTTP 400`，禁止落到 500/7001 | 低（契约留白） | 已批准（随 G5 修复） |
| D-M0-08 | 时间契约：对外 DTO/VO 只允许带偏移时间类型（`OffsetDateTime` 等），禁止 `LocalDateTime`/`Instant`；用 ArchUnit 规则 + JVM 默认时区 `Asia/Shanghai` 机械保证 | 低 | 已批准（随 G5 修复） |
| D-07 | `mock-maker-subclass` 的 M1 副作用（无法 mock final/record/static）登记为 M1 首个任务 T1.0 评估；恢复 inline 需更宽松的执行环境 | 中（测试能力） | 待 M1 T1.0 处理 |
| D-M0-09 | 406 Not Acceptable 返回**空 406 体**（不返回统一 JSON）：Accept 头不可满足时 JSON 二次协商仍会失败，强行统一体会掩盖真实协商错误 | 低（契约留白） | 已批准（G5 复审 N-2 处理） |
| D-M0-10 | B-1/B-2 **残余项转 M1 T1.0**：真实容器 ERROR dispatch 端到端用例、其余 Spring 绑定异常（MissingPathVariable/MissingServletRequestPart/BindException 之外的场景）、时间守卫四包外类型约定。M0 门禁以"残余已登记"放行，由人类发布审批确认 | 中（测试覆盖） | **待人类在 G7 审批确认** |

## 3. 待审批 — M1

| 编号 | 决策 | 风险 | 状态 |
| --- | --- | --- | --- |
| D-M1-01 | Spring Security 6 stateless + Redis opaque token，不用 JWT | 中（安全设计） | 待审批 |
| D-M1-02 | 会话 TTL 7200s；`auth:uid:{userId}` 集合支持冻结即时吊销 | 低 | 待审批 |
| **D-M1-03** | **订单唯一性：生成列 `active_flag` + `UNIQUE(user_id, course_id, active_flag)`** | **高 — RED-04，必须专项审批** | **待审批** |
| D-M1-04 | 手机号只存脱敏值，M1 不做加解密 | 中（隐私） | 待审批 |
| D-M1-05 | 幂等记录落表（Key 主键 + 请求 hash + 响应快照 + 24h），Redis 仅快速预判 | 中（一致性） | 待审批 |
| D-M1-06 | Flyway 管理 schema，禁用 `ddl-auto` | 低 | 待审批 |
| D-M1-07 | 集成测试双数据源：Docker 可用走 TC，否则走本地实例 | 中（环境差异） | 待审批 |
| D-M1-08 | 审计与业务写同事务插入 | 低 | 待审批 |
| D-M1-09 | tags/interestTags 用 MySQL JSON 列 | 低 | 待审批 |
| D-M1-10 | 版本锁定：MyBatis-Plus 3.5.x 补丁、Flyway/Spring Security 随 Boot BOM | 低（版本锁定） | 待审批 |

## 4. 已拒绝 / 已废弃

| 编号 | 内容 | 原因 | 日期 |
| --- | --- | --- | --- |
| — | — | — | — |

## 5. 审批操作

- 人类审批方式：在对话中回复编号与结论（如"D-M1-03 同意"），由 Lead 回填本表。
- 涉及 RED-01～07 的决策，未获批准前编码 Agent 不得实施。

