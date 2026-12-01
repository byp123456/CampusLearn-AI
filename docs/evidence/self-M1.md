# M1 编码 Agent 自测记录（self-evidence，M1-A 认证与用户）

> 不作为门禁证据；门禁以独立验证 Agent 的 `docs/evidence/M1-verification.md` 为准。
> 环境：JDK 21 / MySQL 8.0.46 / Redis 3.2.100（D-04）/ Windows 11 / 无 Docker。

## 1. 构建与测试

```powershell
PS> .\mvnw.cmd clean package
[INFO] Tests run: 88, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
jar: campuslearn-core-0.1.0-SNAPSHOT.jar 45.7MB
[exit code: 0]
```

覆盖：状态机（订单/课程/用户）、错误码契约、统一响应、异常处理、traceId、脱敏、标签归一化、AuthService（注册/登录/冻结/登出）、UserService（乐观锁/资料）。

## 2. 数据库迁移（真实 MySQL 核实）

```text
flyway_schema_history（campuslearn_test）：
1 users / 2 courses / 3 orders / 4 audit idempotency，success=1
表：audit_logs, course_chapters, courses, flyway_schema_history,
    idempotency_records, order_status_histories, orders, payments, refunds, users

RED-04 核实（show create table orders）：
  active_flag tinyint GENERATED ALWAYS AS ((case when (status in ('PENDING_PAYMENT','PAID')) then 1 else null end)) STORED
  UNIQUE KEY uk_orders_user_course_active (user_id, course_id, active_flag)
```

## 3. 端到端冒烟（真实 jar + 真实 MySQL + 真实 Redis 3.2）

启动：`java -jar campuslearn-core-0.1.0-SNAPSHOT.jar --spring.profiles.active=local --server.port=18080`；readiness = UP（db UP、redis UP）。

| # | 请求 | 结果 |
| --- | --- | --- |
| 1 | `POST /api/v1/auth/register` | 200；返回脱敏 VO：email=`sm***@example.com`、tags=`["java","ai"]`（大小写去重）、updatedAt 带 `+08:00`、无 password |
| 2 | 重复注册 | **409 / 4001**「用户名或邮箱已存在」 |
| 3 | 错误密码登录 | **401 / 2001**「账号或密码错误」 |
| 4 | 正确登录 | 200；`token` + `expiresIn=7200` + 用户摘要 |
| 5 | 无 token `GET /users/me` | **401 / 2001** |
| 6 | 带 token `GET /users/me` | 200；脱敏字段正确 |
| 7 | `PUT /users/me`（昵称+标签） | 200；tags 归一为 `["vue","spring"]` |
| 8 | `POST /auth/logout` | 200 |
| 9 | 登出后 `GET /users/me` | **401 / 2001**（会话已吊销） |

traceId：每次响应头 `X-Trace-Id` 与响应体 `traceId` 一致。

## 4. 冒烟中发现并修复的缺陷

1. **`updatedAt` 更新不刷新**：`strictUpdateFill` 在字段非 null 时不覆盖，导致 `updated_at` 不随更新变化 → 改为 `setFieldValByName` 强制覆盖。
2. 单测 `UserServiceTest` 用 `OffsetDateTime.now()` 构造期望值导致偶发不相等 → 改为固定时间常量（确定性测试）。

## 5. 未完成 / 下一步

| 项 | 说明 |
| --- | --- |
| T1.2 集成测试基类 | 当前 @SpringBootTest 直连本地 MySQL；Testcontainers 双数据源待 Docker |
| T1.8 冻结/注销+会话吊销 | 未实现（需 Admin 权限；M1-A 剩余） |
| T1.9 登录/注册限流 | 未实现（Redis Lua 滑动窗口） |
| T1.10–T1.19 课程/订单/后台 | 未开始 |
| 前端 | M1.5 第一段（脚手架/请求层/登录页/课程页）由独立 Agent 进行中，验收后独立记录 |
