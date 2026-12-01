# M1-C 订单模块 — 自测证据（编码 Agent）

> 非门禁证据；门禁以独立验证 Agent 的 `M1-verification.md` 为准。
> 环境：真实 MySQL 8.0 / Redis 3.2（D-04）/ jar 启动（`--spring.profiles.active=local`）。

## 1. 构建与测试

- `.\mvnw.cmd clean package`：**BUILD SUCCESS**，150 tests / 0 fail / 0 skip（含订单/幂等/回调单测）
- 新增数据表已由 Flyway V3/V4 建好：orders / order_status_histories / payments / refunds / idempotency_records

## 2. 端到端调用链（真实 HTTP）

学生注册/登录 → 下单 → 幂等重放/冲突 → 重复下单拦截 → 模拟支付 → 已购拦截 → 取消 → 管理员退款

| # | 场景 | 请求 | 结果 |
| --- | --- | --- | --- |
| 1 | 注册 | POST /auth/register | 200 |
| 2 | 登录 | POST /auth/login | 200（token 32 位） |
| 3 | 下单 course=1 | POST /orders，`Idempotency-Key=K1` | **201**，orderNo=ORD20261130230152517，9900 分 |
| 4 | 同 Key 同体重放 | 同 #3 | **201** + 响应头 `Idempotent-Replay: true`，orderId 相同（AC-M1-10） |
| 5 | 同 Key 异体 | courseId=2 | **409 / 4003**（AC-M1-10） |
| 6 | 重复下单同课程 | 新 Key | **409 / 4001**（RED-04 唯一索引生效，AC-M1-09） |
| 7 | 模拟支付 | POST /orders/1/mock-pay | 200，status=**PAID**（走真实 HMAC 回调链路） |
| 8 | 已购买再下单 | 新 Key | **422 / 5001**「已购买该课程」 |
| 9 | 下单 course=2 并取消 | POST /orders/2/cancel | 201 / 200，status=**CANCELLED** |
| 10 | 我的订单 | GET /orders | 200，total=2，状态 PAID/CANCELLED |
| 11 | 管理员订单列表 | GET /admin/orders | 200，total=2，仅 ADMIN |
| 12 | 退款 | POST /admin/orders/1/refund confirm=true | 200，status=**REFUNDED**（PAID→REFUNDING→REFUNDED） |
| 13 | 订单详情时间线 | GET /orders/1 | 4 条历史：创建→支付→退款中→已退款，payment 存在 |

## 3. 关键实现对照

- **幂等**：DB `idempotency_records` 为权威（hash/响应快照/24h）+ Redis 快速预判；同体重放、异体 4003、并发 4003。
- **RED-04**：`orders.active_flag` 生成列 + `uk_orders_user_course_active`；取消/过期自动释放名额（已实测重复下单 4001）。
- **支付回调**：HMAC-SHA256 覆盖原始请求体（密钥来自 `PAYMENT_CALLBACK_SECRET`）；`paymentNo` 幂等；金额不一致 5001；验签失败 401/2001。
- **状态机**：非法流转 4002；每次流转写 `order_status_histories`。
- **过期关单**：`@Scheduled` 每分钟批量条件更新（LIMIT 200）；测试 profile 关闭初始触发。
- **审计**：退款等 ADMIN 高风险操作写 `audit_logs`（同事务）。
- **模块边界**：订单模块只依赖 `CourseQueryApi` / 审计服务接口，不触碰课程 User/Mapper。

## 4. 未完成（下一步）

| 项 | 说明 |
| --- | --- |
| T1.9 限流 | 登录/注册/管理端写操作 Redis 限流未做 |
| T1.20 EXPLAIN | 课程/订单/审计查询的 EXPLAIN 证据待补 |
| T1.21 契约测试矩阵 | 正常/参数错误/权限错误三例矩阵待补 |
| T1.23 OpenAPI | docs/openapi/v1.yaml + 一致性测试待做 |
| 前端 F6–F9 | 下单/模拟支付/订单页/管理端页面待接 |
| Docker | Testcontainers 红色门禁项仍待补跑 |
