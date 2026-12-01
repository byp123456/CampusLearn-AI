# CampusLearn AI 接口契约文档 v1.2（冻结候选版）

> 依据《CampusLearn_AI_PRD.md v1.0》与 v1.0 接口文档评审意见生成。  
> 本版定位：**可冻结的前后端联调与验收契约**。v1.1 补齐错误响应体、幂等冲突语义、内部签名算法、SSE 帧序列、限流响应头、RAG 异步终态、审计结构、向后兼容规则与契约测试要求；**v1.2 增量新增学习模块（§19）**。  
> 本文档以 OpenAPI 3.1 为字段单一事实源（附录给出 schema 组织方式），Markdown 负责业务语义、失败路径与红线映射。  
> **v1.2 策略**：为不破坏既有章节编号引用，学习模块契约追加为 §19（原「一句话冻结原则」顺延为 §20）；v1.1 → v1.2 为**纯增量**，无 breaking change。学习模块 OpenAPI 草案先独立入仓（`docs/openapi/learning-v1.2-draft.yaml`），实现阶段合并进 `docs/openapi/v1.yaml`。

---

## 0. 文档信息与变更管理

### 0.1 版本信息

| 项      | 内容                                                    |
| ------ | ----------------------------------------------------- |
| 项目     | CampusLearn AI                                        |
| 文档版本   | v1.2（冻结候选；v1.2 增量新增学习模块 §19）                          |
| 生成日期   | 2026-12-01（v1.2 学习模块）                                |
| 架构基线   | 模块化单体 + 独立 `ai-service`（模式 B）                         |
| 鉴权方式   | 会话 Token（Redis），`Authorization: Bearer <token>`       |
| 字符集    | UTF-8，`Content-Type: application/json; charset=UTF-8` |
| 金额单位   | 整数「分」（`*Cent`），禁止浮点                                   |
| API 版本 | 路径 `/api/v1`；内部服务 `/internal/v1`                      |

### 0.2 变更策略

- **单一事实源**：字段级定义以 OpenAPI 3.1 文档为准，本文档为语义与契约说明。
- **版本升级规则**：路径级版本 `/api/v1`；仅发生 breaking change 时升 `/api/v2`。
- **breaking change 定义**：删除字段/接口、修改字段类型、收窄枚举、修改错误码含义、修改幂等/签名语义。
- **废弃流程**：字段标注 `deprecated: true` + `sunsetAt` 日期，至少保留一个迭代周期，提前公告。
- **变更记录**：见第 18 节 CHANGELOG；每次契约变更必须登记。

### 0.3 向后兼容四条硬规则

1. 只增字段，不删字段（废弃用 `deprecated` 标记）。
2. 枚举只加值，不改值、不复用旧值。
3. 错误码只加不删，不复用已废弃 code。
4. 路径版本只在 breaking change 时升级；同一版本内语义不得漂移。

---

## 1. 通用契约约定

### 1.1 基础路径

| 模块        | 前缀              | 暴露范围         |
| --------- | --------------- | ------------ |
| 业务单体      | `/api/v1`       | 公网/前端        |
| 学习        | `/api/v1/learning` | 登录用户（**仅本人**学习数据，见 §19） |
| 管理端       | `/api/v1/admin` | 仅管理员/运营      |
| AI 服务（内部） | `/internal/v1`  | 仅业务单体，校验内部签名 |
| 健康检查      | `/actuator`     | 内网/运维        |

### 1.2 统一成功响应

```json
{ "code": 0, "message": "OK", "data": {}, "traceId": "a1b2c3d4e5f6" }
```

| 字段      | 类型                | 必填  | 说明                        |
| ------- | ----------------- | --- | ------------------------- |
| code    | integer           | 是   | 0 成功；非 0 业务错误码            |
| message | string            | 是   | 可直接展示的用户可读信息，禁止含堆栈/SQL/密钥 |
| data    | object/array/null | 是   | 成功为业务数据；失败为 null          |
| traceId | string            | 是   | 全链路追踪 ID，贯穿业务与 ai-service |

### 1.3 统一错误响应（含字段级 errors）

```json
{
  "code": 1001,
  "message": "参数校验失败",
  "data": null,
  "traceId": "a1b2c3d4e5f6",
  "errors": [
    { "field": "email", "reason": "格式非法", "rejectedValue": "ab@" }
  ]
}
```

| 字段                     | 类型     | 必填  | 说明                                    |
| ---------------------- | ------ | --- | ------------------------------------- |
| errors                 | array  | 否   | 仅参数校验类错误返回；其他错误省略或为 null              |
| errors[].field         | string | 是   | 字段路径，如 `courseId`、`items[0].courseId` |
| errors[].reason        | string | 是   | 可展示的失败原因                              |
| errors[].rejectedValue | string | 否   | 脱敏后的非法值；敏感字段不返回                       |

**对外暴露原则**：`errors[]` 仅用于 400/422 参数类错误；500 类错误不返回内部细节。`message` 允许前端直接展示。

### 1.4 鉴权与角色

| 角色  | 标识         | 权限范围                   |
| --- | ---------- | ---------------------- |
| 游客  | `GUEST`    | 注册/登录/浏览上架课程           |
| 学生  | `STUDENT`  | 本人资料、下单、答疑、推荐          |
| 教师  | `TEACHER`  | 本人课程 CRUD、本人课程知识库、FAQ  |
| 运营  | `OPERATOR` | 全课程/知识库/FAQ/质量台        |
| 管理员 | `ADMIN`    | 全部 + 用户/订单管理、高风险操作     |
| 系统  | `INTERNAL` | 业务单体 ↔ ai-service，内部签名 |

- 未认证 → `401`（2001）；角色不足/越权 → `403`（2002）；冻结用户 → `403`（2003）。
- 内部接口校验 `X-Internal-Sign`（见第 2 节），失败 → `401`（2010）。

### 1.5 分页约定

**请求**：`page`（默认 1，≥1）、`pageSize`（默认 10，1–100）。

**深翻页限制**：`page * pageSize <= 10000`，超出返回 `400`（1002）。

**响应**：

```json
{ "records": [], "page": 1, "pageSize": 10, "total": 128, "totalPages": 13 }
```

> 列表接口禁止无 limit 全量返回；排序必须稳定（主排序字段 + 唯一键兜底）。

### 1.6 幂等语义（强化）

| 场景      | 幂等键                           | 行为          |
| ------- | ----------------------------- | ----------- |
| 创建订单    | `Idempotency-Key` 头 + DB 唯一索引 | 见下          |
| 支付回调    | `paymentNo`                   | 回调表唯一 + 状态机 |
| 更新资料/课程 | `version` 乐观锁                 | 版本冲突返回 5001 |
| RAG 入库  | `documentId + contentHash`    | 幂等覆盖/版本化    |
| 埋点上报    | `eventId`                     | 重复丢弃，返回 ack |
| 选课/开通学习（v1.2） | `user_id + course_id` 唯一索引 | 重复/并发调用返回**同一学习档案**（200），不报 409；**不需要** `Idempotency-Key` |
| 学习进度上报（v1.2） | `user_id + chapter_id` 唯一索引 + 服务端单调合并 | 重复/乱序上报只前进不后退；客户端无需传 `version`；返回合并后最新状态 |
| 学习记录（v1.2） | `eventId`（可选）                | 同 `eventId` 只落一条记录，重复 ack |

**Idempotency-Key 冲突语义（强制）**：

- 同 Key + 同请求体（hash 一致）→ 返回**首次结果**（HTTP 状态与首次一致），响应头 `Idempotent-Replay: true`。
- 同 Key + 不同请求体 → `409`（4003）。
- Key 有效期：24h；过期后可复用。
- 并发同 Key：后到请求等待首个完成或返回 `409`（4003）。

### 1.7 限流与响应头

**默认阈值（配置项，可调）**：

| 接口      | 维度      | 阈值      | 算法   |
| ------- | ------- | ------- | ---- |
| 登录      | IP + 账号 | 5 次/分钟  | 滑动窗口 |
| 注册      | IP      | 10 次/小时 | 滑动窗口 |
| 答疑      | 用户      | 20 次/分钟 | 令牌桶  |
| 学习进度上报（v1.2） | 用户      | 120 次/分钟 | 令牌桶  |
| 管理端写操作  | 用户      | 30 次/分钟 | 令牌桶  |
| 内部 chat | 业务单体    | 100 次/秒 | 令牌桶  |

**触发限流返回 `429`（6001）**，响应头：

```
Retry-After: 30
X-RateLimit-Limit: 20
X-RateLimit-Remaining: 0
X-RateLimit-Reset: 1700000000
```

### 1.8 通用请求头

| Header               | 必填      | 说明                |
| -------------------- | ------- | ----------------- |
| Authorization        | 受保护接口必填 | `Bearer <token>`  |
| X-Trace-Id           | 否       | 客户端传入；未传由服务端生成并回传 |
| Idempotency-Key      | 下单必填    | UUID v4           |
| X-Request-Id         | 否       | 请求排查辅助            |
| X-Internal-Sign      | 内部接口必填  | 见第 2 节            |
| X-Internal-Timestamp | 内部接口必填  | 毫秒时间戳             |
| X-Internal-Nonce     | 内部接口必填  | UUID，5 分钟内不可重复    |

### 1.9 时间与时区

- 服务端统一 `Asia/Shanghai`，接口时间一律 ISO-8601 带偏移：`2026-11-30T10:00:00+08:00`。
- 客户端负责本地化展示；服务端不返回本地化字符串。

### 1.10 字段规则总约定

- `tags`：最多 10 个，自动去重（大小写不敏感归一去重），每个 ≤16 字符。
- `interestTags`：同上；存储时归一为小写。
- `sessionId`：由服务端生成 UUID，TTL 30 分钟，客户端只回传不构造。
- `stream`：默认 `false`。
- `courseSnapshot`：下单时冻结，不可变，不随后续课程修改变化。
- **学习模块（v1.2）**：
  - `progressPercent`：整数 0–100；服务端**单调合并**（只增不减），客户端不得回退。
  - `positionSec` / `durationSec`：秒，非负整数；`durationSec` 单次上限 3600，服务端累计并丢弃异常时长。
  - `recordType`：`START`/`PROGRESS`/`COMPLETE`；**完成状态只能由服务端推导**，客户端不可直接写 `COMPLETED`。
  - `eventId`：客户端生成，≤64，用于学习记录去重；可缺省。
  - 课程进度为章节进度的加权口径，计算规则见 §19.5 与 PRD FE-LEARN。

---

## 2. 内部服务签名契约（P0 安全基线）

**适用**：所有 `/internal/v1/**` 接口（业务单体 → ai-service）。

### 2.1 签名串

```
signString = HTTP_METHOD + "\n"
           + PATH + "\n"
           + sortedQueryString + "\n"
           + sha256Hex(requestBody) + "\n"
           + timestamp + "\n"
           + nonce
```

- `PATH`：不含域名与 query 的路径，如 `/internal/v1/chat`。
- `sortedQueryString`：按 key 字典序 `k1=v1&k2=v2`，无 query 为空串。
- `requestBody`：原始字节流；无 body 时为空串的 sha256。
- 签名算法：`HMAC-SHA256(signString, secret)`，输出小写 hex。

### 2.2 请求头

```
X-Internal-Sign: <hex>
X-Internal-Timestamp: <epochMillis>
X-Internal-Nonce: <uuid>
X-Internal-Caller: business-monolith
```

### 2.3 校验规则

| 规则                      | 失败返回        |
| ----------------------- | ----------- |
| 时间戳偏差 > ±5 分钟           | `401`（2010） |
| nonce 5 分钟内重复（Redis 去重） | `401`（2011） |
| 签名不匹配                   | `401`（2010） |
| caller 未授权              | `403`（2012） |

- 密钥来源：环境变量 `INTERNAL_SIGN_SECRET`，禁止入库入日志；支持双密钥轮换（`SECRET`/`SECRET_NEXT`）。
- 失败响应不返回具体失败原因（仅 code/message 通用文案）。

---

## 3. 认证与用户模块（FE-USER）

### 3.1 注册 `POST /api/v1/auth/register`（USER-01，GUEST）

**请求**

| 字段           | 类型       | 必填  | 规则                          |
| ------------ | -------- | --- | --------------------------- |
| username     | string   | 是   | 4–32 位，`^[a-zA-Z0-9_]+$`，唯一 |
| email        | string   | 是   | 邮箱格式，唯一，≤128                |
| password     | string   | 是   | 8–64 位，含大小写+数字              |
| nickname     | string   | 否   | ≤32，默认取 username            |
| major        | string   | 否   | ≤64                         |
| interestTags | string[] | 否   | ≤10，每个 ≤16，去重归一             |

**响应 200**：用户 VO（脱敏，见 3.4）。

**错误**：`1001` 参数非法（含 `errors[]`）；`4001` 用户名/邮箱已存在；`6001` 限流。日志禁止出现明文密码。

### 3.2 登录 `POST /api/v1/auth/login`（USER-01，GUEST）

**请求**：`account`（用户名或邮箱，必填）、`password`（必填）。

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "token": "...", "expiresIn": 7200,
            "user": { "userId": 10001, "nickname": "Alice", "role": "STUDENT" } },
  "traceId": "..." }
```

**错误**：`2001` 账号或密码错误（统一文案）；`2003` 冻结；`6001` 限流（带 `Retry-After`）。

### 3.3 退出 `POST /api/v1/auth/logout`（USER-01，STUDENT+）

删除 Redis 会话，`data: null`。

### 3.4 获取当前用户 `GET /api/v1/users/me`（USER-02，STUDENT+）

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "userId": 10001, "username": "alice2026", "nickname": "Alice",
            "avatarUrl": "...", "email": "al***@example.com", "phone": "138****5678",
            "role": "STUDENT", "major": "计算机科学与技术",
            "interestTags": ["java","ai"], "status": "ACTIVE",
            "updatedAt": "2026-11-30T10:00:00+08:00" },
  "traceId": "..." }
```

> 不含 password/salt/身份证全量；手机号/邮箱脱敏。

### 3.5 更新资料 `PUT /api/v1/users/me`（USER-02，STUDENT+）

**请求**：`nickname`、`avatarUrl`、`major`、`interestTags`、`version`（可选乐观锁）。

**响应 200**：更新后 VO。**错误**：`1001`；`5001` 版本冲突。

### 3.6 冻结/注销用户 `PATCH /api/v1/admin/users/{userId}/status`（USER-04，ADMIN）

**请求**：`status`（`ACTIVE`/`FROZEN`/`CANCELLED`）、`reason`（≤200）、`confirm`（冻结/注销必填 true）。

**响应 200**：变更结果 + `auditId`。写操作落审计（第 13 节）。

**错误**：`2003` 重复冻结；`3001` 不存在；`2002` 无权限；`1001` 未确认。

---

## 4. 课程模块（FE-COURSE）

### 4.1 课程列表 `GET /api/v1/courses`（COURSE-01，GUEST+）

**Query**：`page`、`pageSize`、`category`、`major`、`tags`（逗号分隔）、`difficulty`（`BEGINNER`/`INTERMEDIATE`/`ADVANCED`）、`minPrice`/`maxPrice`（分）、`sort`（`hot`/`new`/`price_asc`/`price_desc`，默认 `hot`）、`keyword`（≤64）。

**响应 200**：分页课程摘要（courseId、title、coverUrl、teacherName、category、major、tags、difficulty、priceCent、studentCount、status）。仅返回上架课程；热门可走 Redis。

### 4.2 课程详情 `GET /api/v1/courses/{courseId}`（COURSE-02，GUEST+）

**响应 200**：课程详情（基础信息、teacher、chapters、documentSummary、status、createdAt）。

**错误**：`3001` 不存在；`3002` 未上架且非教师本人/管理员。

### 4.3 创建课程 `POST /api/v1/courses`（COURSE-04，TEACHER/OPERATOR/ADMIN）

**请求**

| 字段          | 类型       | 必填  | 规则                     |
| ----------- | -------- | --- | ---------------------- |
| title       | string   | 是   | 2–128                  |
| description | string   | 否   | ≤2000                  |
| coverUrl    | string   | 否   | URL，≤512               |
| category    | string   | 是   | 枚举配置                   |
| major       | string   | 否   | ≤64                    |
| tags        | string[] | 否   | ≤10，去重归一               |
| difficulty  | string   | 是   | 枚举                     |
| priceCent   | integer  | 是   | ≥0，≤10_000_000         |
| status      | string   | 否   | `DRAFT`（默认）/`ON_SHELF` |

**响应 201**：课程 VO。**错误**：`1001`；`2002`。

### 4.4 更新课程 `PUT /api/v1/courses/{courseId}`（COURSE-04，TEACHER 本人/OPERATOR/ADMIN）

请求同创建 + `version`。**错误**：`5001` 版本冲突；`2002` 非本人课程。

### 4.5 上下架/软删除 `PATCH /api/v1/courses/{courseId}/status`（COURSE-04）

**请求**：`status`（`DRAFT`/`ON_SHELF`/`OFF_SHELF`）、`reason`、`confirm`（强制下架必填 true）。

> 下架后默认不参与答疑检索；检索侧同步 SLO 见 17.4。

### 4.6 课程绑定知识库 `POST /api/v1/courses/{courseId}/documents`（COURSE-03，TEACHER/OPERATOR）

**请求**：`documentIds`（1–50）、`enableForChat`（bool，默认 true）。

**响应 200**：绑定结果列表。**错误**：`3001`；`2002`。

---

## 5. 订单模块（FE-ORDER）

### 5.1 创建订单 `POST /api/v1/orders`（ORDER-01/02，STUDENT）

**请求头**：`Idempotency-Key` 必填。

**请求**：`courseId`（必填）、`couponId`（可选）、`remark`（≤200）。

**响应 201**

```json
{ "code": 0, "message": "OK",
  "data": { "orderId": 50001, "orderNo": "ORD202611300001", "userId": 10001,
            "courseId": 20001,
            "courseSnapshot": { "title": "Java 后端实战", "priceCent": 9900 },
            "amountCent": 9900, "status": "PENDING_PAYMENT",
            "expireAt": "2026-11-30T10:30:00+08:00",
            "createdAt": "2026-11-30T10:00:00+08:00" },
  "traceId": "..." }
```

**约束与错误**：

- `user_id + course_id + 未完成状态` 唯一约束生效；重复 → `4001`（RED-04 不可擅改）。
- 事务内不调用 AI/远程推荐（ORDER-02）；Redis 防重 + DB 唯一双保险。
- `4003` 同 Key 不同请求体；`3001`/`3002` 课程不存在/未上架；`5001` 已购买。

### 5.2 我的订单 `GET /api/v1/orders`（ORDER-04，STUDENT）

**Query**：`page`、`pageSize`、`status`。仅本人；ADMIN 可按 `userId` 查。

### 5.3 订单详情 `GET /api/v1/orders/{orderId}`（ORDER-04，本人/ADMIN）

**响应 200**：订单详情含 `payment`、`timeline`。金额只传「分」。**错误**：`2002` 越权。

### 5.4 取消订单 `POST /api/v1/orders/{orderId}/cancel`（ORDER-03，本人/ADMIN）

**请求**：`reason`（≤200）。**响应 200**：`status=CANCELLED`。**错误**：`4002` 状态机非法；`2002`。

### 5.5 支付回调 `POST /api/v1/orders/payment/callback`（ORDER-03，INTERNAL/支付方）

**请求头**：`X-Sign`（验签）。

**请求**：`orderNo`、`paymentNo`、`amountCent`、`status`（`SUCCESS`/`FAIL`）、`paidAt`。

**响应 200**：`{ "ack": true }`。

**约束**：

- 验签 + `paymentNo` 幂等；`orderNo/paymentNo` 一致性校验；金额不一致 → `5001` + 告警。
- 回调重试：支付方最多 5 次，间隔 1/5/30/120/600 秒；超过进入人工对账（演进项，接口预留 `X-Retry-Count`）。
- 唯一索引/幂等逻辑变更须人工审批（RED-04）。

### 5.6 退款 `POST /api/v1/admin/orders/{orderId}/refund`（ORDER-03，ADMIN）

**请求**：`amountCent`（≤原额）、`reason`、`confirm`（必填 true）。

**响应 200**：退款单状态。状态机 `PAID → REFUNDING → REFUNDED`；审计 + 二次确认。

---

## 6. AI 答疑模块（FE-AI-CHAT）

### 6.1 课程答疑 `POST /api/v1/ai/chat`（AI-01~06，STUDENT+）

**请求**

| 字段        | 类型      | 必填  | 规则                   |
| --------- | ------- | --- | -------------------- |
| question  | string  | 是   | 1–1000               |
| courseId  | integer | 否   | 指定检索范围               |
| sessionId | string  | 否   | 服务端生成，回传；TTL 30min   |
| stream    | boolean | 否   | 默认 false；true 时走 6.3 |

**响应 200（正常）**

```json
{ "code": 0, "message": "OK",
  "data": { "answer": "...",
            "citations": [ { "documentId": 90001, "chunkId": 900011, "courseId": 20001,
                             "title": "Spring Boot 核心机制.pdf", "similarity": 0.87,
                             "snippet": "..." } ],
            "confidence": 0.82, "fallback": false, "fallbackType": "NONE",
            "model": "qwen-plus", "latencyMs": 1650 },
  "traceId": "..." }
```

**响应 200（低置信兜底，AI-03）**：`fallback=true`、`fallbackType=FAQ`、`citations=[]`、附 `faqs[]`。

**响应 200（熔断降级，AI-04/05）**：`fallback=true`、`fallbackType=OLLAMA`/`FAQ`/`HOT_COURSE`、`circuitState=OPEN`。

**fallbackType 枚举**：`NONE`、`FAQ`、`OLLAMA`、`HOT_COURSE`、`AI_BUSY`。

**错误**：`1001`；`6001` 限流；`7002` AI 完全不可用且兜底失败（应极少）。

### 6.2 会话历史 `GET /api/v1/ai/chat/sessions/{sessionId}/messages`（P1，本人）

分页消息列表，含 question/answer/citations/confidence/fallback。

### 6.3 流式答疑 `POST /api/v1/ai/chat/stream`（AI-07，P1，STUDENT+）

`Content-Type: text/event-stream`。

**事件序列（强制）**：

```
event: meta
data: {"sessionId":"...","traceId":"...","model":"qwen-plus"}

event: token
data: {"delta":"Spring"}

event: token
data: {"delta":" Boot"}

event: citation
data: {"documentId":90001,"chunkId":900011,"similarity":0.87}

event: done
data: {"confidence":0.82,"fallback":false,"traceId":"..."}
```

**约定**：

- 正常结束帧必为 `done`；异常结束为 `error`：
  
  ```
  event: error
  data: {"code":7002,"message":"AI 服务繁忙","traceId":"..."}
  ```
- 心跳：每 15s 发送 `event: ping`，防代理断连。
- 断线重连：客户端带 `Last-Event-ID`（即上一次事件 id），服务端从该事件后继续；若无法续传，返回 `meta` 重放 + 已生成 citation。
- 客户端取消（断开连接）：服务端检测写失败后立即停止模型调用，释放资源；`traceId` 记录取消事件。
- 超时：首 token ≤ 3s，总时长 ≤ 60s，超时发 `error` 帧。

### 6.4 会话创建 `POST /api/v1/ai/chat/sessions`（P1，STUDENT+）

返回 `sessionId`（UUID）+ `expiresAt`。客户端后续请求复用。

---

## 7. 推荐模块（FE-REC）

### 7.1 推荐列表 `GET /api/v1/recommendations`（REC-01~03，STUDENT+）

**Query**：`scene`（`HOME`/`COURSE_DETAIL`/`LEARNING`，必填）、`courseId`（详情页必填）、`limit`（默认 5，≤10）。

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "items": [ { "courseId": 20002, "title": "Spring Cloud 入门",
                         "coverUrl": "...", "priceCent": 12900,
                         "reason": "与你关注的标签「Java、Spring」匹配",
                         "reasonType": "RULE_TAG", "score": 0.76 } ],
            "explainText": "由 AI 生成，仅供学习参考",
            "explainAvailable": true, "fallback": false },
  "traceId": "..." }
```

**reasonType 枚举**：`RULE_TAG`、`RULE_HOT`、`SIMILAR_COURSE`、`ITEM_CF`、`LLM_EXPLAIN`。

> 主响应不依赖 LLM；LLM 失败仅 `explainAvailable=false`，推荐不为空（REC-03）。

> **与学习模块的关系（v1.2）**：`scene=LEARNING` 的召回信号来自学习模块画像（`learning_signals` → `user_learning_profiles`：最近学习课程 / 标签权重 / 累计时长），推荐只**读**画像（`LearningProfileApi`），不反向侵入学习主链路；学习行为写入与聚合规则见 §19.9。冷启动无画像时回退规则（REC-01）。

### 7.2 埋点上报 `POST /api/v1/recommendations/events`（REC-04，STUDENT+）

**请求**

```json
{ "events": [
    { "eventId": "evt-uuid-1", "courseId": 20002, "event": "EXPOSURE",
      "scene": "HOME", "position": 1, "clientTs": "2026-11-30T10:00:00+08:00" },
    { "eventId": "evt-uuid-2", "courseId": 20002, "event": "CLICK",
      "scene": "HOME", "position": 1, "clientTs": "2026-11-30T10:00:05+08:00" }
  ] }
```

| 规则       | 说明                                |
| -------- | --------------------------------- |
| 单批上限     | 100 条                             |
| 幂等       | `eventId` 去重，重复丢弃并返回 ack          |
| 时间容忍     | 客户端时间与服务端偏差 ≤ ±5 分钟，超出记录但不丢弃      |
| event 枚举 | `EXPOSURE`/`CLICK`/`DETAIL_VIEW`  |
| 成对要求     | 允许仅 EXPOSURE；CLICK 建议有对应 EXPOSURE |

**响应 200**：`{ "ack": true, "accepted": 2, "duplicated": 0 }`。

---

## 8. 知识库 / RAG 管理（FE-AI-RAG）

### 8.1 文档入库 `POST /api/v1/admin/rag/ingest`（RAG-01，TEACHER/OPERATOR/ADMIN）

**请求**

| 字段            | 类型      | 必填  | 规则                            |
| ------------- | ------- | --- | ----------------------------- |
| courseId      | integer | 是   | 存在且本人有权                       |
| documentName  | string  | 是   | ≤255                          |
| fileUrl       | string  | 是   | 已上传文件 URL                     |
| fileType      | string  | 是   | `PDF`/`MARKDOWN`/`DOCX`/`TXT` |
| contentHash   | string  | 是   | `sha256:<hex>`                |
| chunkStrategy | object  | 否   | `{size:800, overlap:100}`     |

**响应 202**

```json
{ "code": 0, "message": "OK",
  "data": { "documentId": 90001, "ingestTaskId": "task-90001", "status": "PROCESSING" },
  "traceId": "..." }
```

**异步终态**（任务状态接口）：

| 字段         | 枚举/说明                                                        |
| ---------- | ------------------------------------------------------------ |
| status     | `PROCESSING`/`SUCCESS`/`FAILED`                              |
| failCode   | `PARSE_FAILED`/`EMBEDDING_FAILED`/`TIMEOUT`/`STORAGE_FAILED` |
| chunkCount | 成功时返回                                                        |
| retryable  | bool，是否可重试                                                   |
| version    | 文档版本号（contentHash 变化时递增）                                     |

**重入策略**：同 `documentId + contentHash` → 幂等覆盖；`contentHash` 变化 → 新版本，旧版本标记 `SUPERSEDED`。

### 8.2 任务状态 `GET /api/v1/admin/rag/ingest/{taskId}`（TEACHER/OPERATOR/ADMIN）

返回上表字段；失败 `failCode` 脱敏。

### 8.3 文档列表 `GET /api/v1/admin/rag/documents`（TEACHER/OPERATOR/ADMIN）

**Query**：`courseId`、`status`、`page`、`pageSize`。

### 8.4 删除文档 `DELETE /api/v1/admin/rag/documents/{documentId}`（RAG-04）

软删 + 向量同步删除；**检索侧 SLO 见 17.4**。响应：`{ "documentId": 90001, "deleted": true }`。

### 8.5 检索调试 `POST /api/v1/admin/rag/search`（RAG-02，OPERATOR/ADMIN）

**请求**：`courseId`、`query`（≤500）、`topK`（1–20，默认 5）、`efSearch`（可选，默认配置值）。

**响应 200**：Top-K chunk + 相似度 + 过滤条件回显（`courseId`、`onShelfOnly`）。

---

## 9. FAQ 与 AI 质量台（FE-ADMIN）

### 9.1 低置信 query 列表 `GET /api/v1/admin/ai/quality/low-confidence`（ADMIN-02）

**Query**：`page`、`pageSize`、`from`、`to`、`courseId`、`marked`（bool）。

### 9.2 降级/熔断统计 `GET /api/v1/admin/ai/quality/metrics`（ADMIN-02）

**Query**：`from`、`to`、`granularity`（`hour`/`day`）。

**响应 200**：`chatTotal`、`fallbackCount`、`noCitationCount`、`dashscopeFailureCount`、`circuitOpenCount`、`p95LatencyMs`。

### 9.3 FAQ 新增 `POST /api/v1/admin/ai/faq`（ADMIN-03，OPERATOR/ADMIN）

**请求**：`question`（≤500）、`answer`（≤2000）、`courseId`（可选）。

**响应 201**：`faqId`。变更生效不需重启。

### 9.4 FAQ 查询/更新/删除（ADMIN-03）

- `GET /api/v1/admin/ai/faq?courseId=&page=&pageSize=`
- `PUT /api/v1/admin/ai/faq/{faqId}`
- `DELETE /api/v1/admin/ai/faq/{faqId}`

均需鉴权；写操作审计。

---

## 10. 管理后台（FE-ADMIN）

### 10.1 用户管理 `GET /api/v1/admin/users`（ADMIN-01，ADMIN）

**Query**：`keyword`、`role`、`status`、`page`、`pageSize`。响应脱敏 VO。

### 10.2 订单管理 `GET /api/v1/admin/orders`（ADMIN-01，ADMIN）

**Query**：`userId`、`courseId`、`status`、`from`、`to`、`page`、`pageSize`。

### 10.3 审计日志 `GET /api/v1/admin/audit-logs`（ADMIN-01，ADMIN）

**Query**：`actorId`、`action`、`targetType`、`from`、`to`、`page`、`pageSize`。响应见第 13 节结构。

### 10.4 课程强制下架 `PATCH /api/v1/admin/courses/{courseId}/status`（ADMIN-01，ADMIN）

**请求**：`status`（`OFF_SHELF`）、`reason`、`confirm=true`。

> 二次确认 + 审计；触发 RAG 检索同步（17.4 SLO）。

---

## 11. 内部接口（业务单体 ↔ ai-service）

> 前缀 `/internal/v1`；强制内部签名（第 2 节）；不暴露公网。

### 11.1 内部答疑 `POST /internal/v1/chat`

**请求**

```json
{ "traceId": "...", "userId": 10001, "question": "...", "courseId": 20001,
  "accessibleCourseIds": [20001, 20002], "model": "qwen-plus", "sessionId": "..." }
```

**响应**：同 6.1 的 `data` 结构。**错误**：`7003` pgvector 超时（走兜底）；`7002` 模型不可用（降级结构，不抛裸异常）。

### 11.2 内部推荐重排 `POST /internal/v1/recommend/rerank`

**请求**：`traceId`、`userId`、`scene`、`candidates[]`（courseId/title/score）。

**响应**：Top-5 重排 + 解释；失败/超时仅丢解释，不返回空推荐（REC-03）。

### 11.3 内部健康 `GET /internal/v1/health`

返回 `status`、`components`（dashscope、pgvector、redis）明细；供熔断探测。

---

## 12. 健康检查与可观测（P0 最小集）

### 12.1 健康检查

| 路径                               | 用途   | 说明                              |
| -------------------------------- | ---- | ------------------------------- |
| `GET /actuator/health/liveness`  | 存活探针 | 进程存活即 `UP`                      |
| `GET /actuator/health/readiness` | 就绪探针 | DB/Redis 可用才 `UP`；依赖不可用返回 `503` |
| `GET /actuator/health`           | 聚合   | 保留，运维用                          |

- 组件失败时 readiness 返回 `503`，body 含 `status: DOWN` 与失败组件名（不泄露连接串）。

### 12.2 关键指标（Micrometer，可选接入 Prometheus）

| 指标                             | 类型        | 标签                         |
| ------------------------------ | --------- | -------------------------- |
| `ai_chat_fallback_total`       | counter   | `fallback_type`            |
| `ai_circuit_breaker_state`     | gauge     | `name`（dashscope/business） |
| `rag_search_latency_seconds`   | histogram | `course_id`                |
| `order_create_total`           | counter   | `status`                   |
| `http_server_requests_seconds` | histogram | 框架默认                       |

> 指标接入为可选（PRD 4.1），但命名与语义在此冻结，避免后续漂移。

---

## 13. 审计对象结构（统一）

所有写操作/高风险操作落审计，结构：

| 字段         | 类型     | 说明                                                |
| ---------- | ------ | ------------------------------------------------- |
| auditId    | long   | 审计记录 ID                                           |
| actorId    | long   | 操作者用户 ID                                          |
| actorRole  | string | 角色                                                |
| action     | string | 如 `USER_FREEZE`、`COURSE_OFF_SHELF`、`ORDER_REFUND` |
| targetType | string | `USER`/`COURSE`/`ORDER`/`FAQ`/`DOCUMENT`          |
| targetId   | string | 目标 ID                                             |
| beforeHash | string | 变更前关键字段 hash                                      |
| afterHash  | string | 变更后关键字段 hash                                      |
| result     | string | `SUCCESS`/`FAILED`                                |
| ip         | string | 客户端 IP（脱敏后保留网段）                                   |
| userAgent  | string | 截断 ≤256                                           |
| traceId    | string | 链路 ID                                             |
| createdAt  | string | ISO-8601                                          |

- 审计记录**不可修改**，保留周期 ≥ 180 天；查询仅 ADMIN。

---

## 14. 错误码总表

| 模块  | code | HTTP | 说明                              |
| --- | ---- | ---- | ------------------------------- |
| 通用  | 0    | 200  | 成功                              |
| 通用  | 1001 | 400  | 参数校验失败（含 errors[]）              |
| 通用  | 1002 | 400  | 分页参数非法/深翻页超限                    |
| 通用  | 7001 | 500  | 服务内部异常                          |
| 认证  | 2001 | 401  | 未登录/Token 失效/账号密码错误             |
| 认证  | 2003 | 403  | 用户被冻结                           |
| 认证  | 6001 | 429  | 触发限流（带 Retry-After）             |
| 权限  | 2002 | 403  | 无权限/越权                          |
| 资源  | 3001 | 404  | 资源不存在                           |
| 资源  | 3002 | 404  | 课程未上架                           |
| 学习  | 3003 | 403  | 未购买/未开通学习（LEARNING_NOT_ENTITLED，v1.2） |
| 幂等  | 4001 | 409  | 重复下单/重复提交                       |
| 幂等  | 4003 | 409  | Idempotency-Key 冲突（同 Key 不同请求体） |
| 订单  | 4002 | 409  | 状态机非法流转                         |
| 订单  | 5001 | 422  | 业务校验失败（余额/版本/金额不一致）             |
| 内部  | 2010 | 401  | 内部签名失败/时间戳超窗                    |
| 内部  | 2011 | 401  | nonce 重复                        |
| 内部  | 2012 | 403  | caller 未授权                      |
| AI  | 7002 | 503  | AI 不可用（已降级）                     |
| AI  | 7003 | 503  | 依赖服务超时（pgvector/DashScope）      |

---

## 15. 权限矩阵（摘要）

| 接口             | GUEST | STUDENT | TEACHER | OPERATOR | ADMIN | INTERNAL |
| -------------- | ----- | ------- | ------- | -------- | ----- | -------- |
| 注册/登录          | ✅     | -       | -       | -        | -     | -        |
| 课程浏览           | ✅     | ✅       | ✅       | ✅        | ✅     | -        |
| 课程 CRUD        | -     | -       | ✅(本人)   | ✅        | ✅     | -        |
| 下单/取消          | -     | ✅       | -       | -        | ✅(管理) | -        |
| 支付回调           | -     | -       | -       | -        | -     | ✅        |
| AI 答疑          | -     | ✅       | ✅       | ✅        | ✅     | -        |
| 学习（选课/进度/记录，本人） | -     | ✅       | ✅       | ✅        | ✅     | -        |
| 课程学习概览（P1）     | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| RAG 入库/检索      | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| FAQ/质量台        | -     | -       | -       | ✅        | ✅     | -        |
| 用户/订单管理        | -     | -       | -       | -        | ✅     | -        |
| 内部 chat/rerank | -     | -       | -       | -        | -     | ✅        |

---

## 16. 契约测试要求

- **单一事实源**：OpenAPI 3.1 文件入仓（`docs/openapi/v1.yaml`），CI 校验 Markdown 与 OpenAPI 一致（字段名、必填、枚举）。
- **每个接口最少用例**：1 正常、1 参数错误（校验 errors[]）、1 权限错误（401/403）。
- **重点接口额外用例**：下单幂等冲突（4001/4003）、支付回调重复（幂等）、AI 降级（7002 → fallback 响应）、内部签名失败（2010/2011）、SSE 正常帧序与 error 帧。
- **学习模块额外用例（v1.2）**：进度重复/乱序上报幂等（只前进不后退）、并发完成只计一次、完成状态服务端推导且不可逆、未开通 3003、选课并发幂等、画像 outbox 重放不重复计数、进度上报限流 429/6001。
- **降级链路测试**：模拟 DashScope 超时 → 熔断计数增加 → 返回 `fallbackType=OLLAMA/FAQ` → traceId 可串联（AI-05 证据）。
- **禁止 H2 冒充**：Testcontainers 真实 MySQL/PG/Redis；禁止 `-DskipTests`。

---

## 17. 附录

### 17.1 订单状态机

```
PENDING_PAYMENT → PAID → REFUNDING → REFUNDED
PENDING_PAYMENT → CANCELLED
PENDING_PAYMENT → EXPIRED
```

非法流转 → `4002`。

### 17.2 课程状态

`DRAFT → ON_SHELF ↔ OFF_SHELF`（软下架）。

### 17.3 枚举汇总

| 枚举             | 值                                                                     |
| -------------- | --------------------------------------------------------------------- |
| Role           | `GUEST`/`STUDENT`/`TEACHER`/`OPERATOR`/`ADMIN`/`INTERNAL`             |
| OrderStatus    | `PENDING_PAYMENT`/`PAID`/`CANCELLED`/`EXPIRED`/`REFUNDING`/`REFUNDED` |
| CourseStatus   | `DRAFT`/`ON_SHELF`/`OFF_SHELF`                                        |
| Difficulty     | `BEGINNER`/`INTERMEDIATE`/`ADVANCED`                                  |
| FallbackType   | `NONE`/`FAQ`/`OLLAMA`/`HOT_COURSE`/`AI_BUSY`                          |
| ReasonType     | `RULE_TAG`/`RULE_HOT`/`SIMILAR_COURSE`/`ITEM_CF`/`LLM_EXPLAIN`        |
| IngestStatus   | `PROCESSING`/`SUCCESS`/`FAILED`                                       |
| IngestFailCode | `PARSE_FAILED`/`EMBEDDING_FAILED`/`TIMEOUT`/`STORAGE_FAILED`          |
| RecommendEvent | `EXPOSURE`/`CLICK`/`DETAIL_VIEW`                                      |
| LearnStatus（v1.2） | `NOT_STARTED`/`IN_PROGRESS`/`COMPLETED`                          |
| LearningRecordType（v1.2） | `START`/`PROGRESS`/`COMPLETE`                              |
| LearningSignalType（v1.2，内部） | `ENROLL`/`CHAPTER_START`/`CHAPTER_PROGRESS`/`CHAPTER_COMPLETE`/`COURSE_COMPLETE` |

### 17.4 下架/删除同步 SLO

| 场景   | SLO                    | 验证                     |
| ---- | ---------------------- | ---------------------- |
| 课程下架 | T+5 分钟内检索不可返回该课程 chunk | 集成测试：下架 → 检索 → 断言 0 命中 |
| 文档删除 | T+1 分钟内检索不可返回该文档 chunk | 同上                     |
| 文档重入 | T+10 分钟内新版本可检索         | 任务终态 + 检索验证            |

### 17.5 文件上传规范

| 项            | 规则                                                |
| ------------ | ------------------------------------------------- |
| Content-Type | `multipart/form-data`                             |
| 字段名          | `file`                                            |
| 大小上限         | 50MB                                              |
| 类型白名单        | `pdf`/`md`/`docx`/`txt`                           |
| 存储路径         | `oss://campuslearn/rag/{courseId}/{sha256}.{ext}` |
| 失败 cleanup   | 上传成功但入库失败，保留文件 7 天供重试                             |
| 安全           | 可选病毒扫描（演进项）；类型按扩展名 + magic number 双校验             |

### 17.6 OpenAPI schema 组织建议

```
docs/openapi/
├── v1.yaml                 # 入口，引用 components
├── components/
│   ├── schemas.yaml        # 所有 DTO/VO
│   ├── errors.yaml         # 错误码与错误响应体
│   ├── security.yaml       # 认证与内部签名
│   └── params.yaml         # 公共 query/path 参数
```

Markdown 中字段表与 OpenAPI 对应；CI 做一致性校验，避免漂移。

---

## 18. CHANGELOG

| 版本   | 日期         | 变更                                                                                                                                                           | 类型   |
| ---- | ---------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------ | ---- |
| v1.0 | 2026-11-30 | 初版联调基线                                                                                                                                                       | -    |
| v1.1 | 2026-11-30 | 补齐统一错误响应体 + errors[]、Idempotency-Key 冲突语义、内部签名算法、限流响应头、SSE 帧序列与重连、RAG 异步终态与失败分类、审计结构、向后兼容四条规则、fallbackType 枚举、下架同步 SLO、契约测试要求、健康检查 liveness/readiness、指标命名冻结 | 契约强化 |
| v1.2 | 2026-12-01 | **新增学习模块（§19）**：选课/开通（幂等）、我的学习、学习详情、章节进度（唯一索引 + 服务端单调合并，天然幂等）、学习记录（eventId 去重）、完成状态（服务端推导、不可逆）、继续学习/教师概览（P1）；同步新增错误码 3003、学习枚举、权限矩阵行、进度限流、幂等语义、学习行为画像与推荐关系；OpenAPI 草案独立入仓（`learning-v1.2-draft.yaml`）待实现阶段合并 | 增量 |

---

## 19. 学习模块（FE-LEARN，v1.2 新增）

> **v1.2 新增**：选课/购课后学习、章节进度、学习记录、完成状态；学习行为写入画像供推荐使用。
> 契约详细规格与数据模型见 `docs/spec/M1.7-learning.md`；OpenAPI 草案见 `docs/openapi/learning-v1.2-draft.yaml`（实现阶段合并进 `v1.yaml` 后删除草案）。
> **边界**：学习链路**不调用 `ai-service`**，AI 故障不影响学习；推荐只读学习画像（单向依赖）。学习数据仅本人可见。

### 19.0 模块与实现落位（「模块名 + Impl」命名契约）

> 自 `learning` 模块起，新增模块统一「接口 + 实现」分离：接口 `<模块名>Service`，实现 **`<模块名>ServiceImpl`（模块名 + Impl）**；存量模块不强制重命名。

| 层/角色 | 命名 | 说明 |
| --- | --- | --- |
| 包路径 | `com.campuslearn.learning` | 模块内分层 `controller/service/mapper/entity/dto/vo/converter/domain/api` |
| REST 入口 | `LearningController` | `/api/v1/learning/**`；仅校验与路由，禁止业务逻辑、禁止直接依赖 Mapper |
| Service 接口 | `LearningService` | 模块对外主服务 |
| **Service 实现** | **`LearningServiceImpl`** | 事务边界；返回 VO，不返回 Entity |
| 教师概览（P1） | `CourseLearningOverviewController` / `LearningOverviewService` / `LearningOverviewServiceImpl` | 教师本人课程校验 |
| 领域逻辑 | `LearningProgressMerger` | 纯函数：单调合并/完成推导/进度加权（可单测） |
| 画像 outbox | `LearningSignalPublisher` | 事务内写 `learning_signals` |
| 画像聚合 | `LearningProfileAggregator` | 事务后异步聚合 `user_learning_profiles`（幂等可重放） |
| 被调跨模块 API | `CourseQueryApi`（扩展）、`OrderAccessApi`（新增） | 只经 `course/api`、`order/api` 读课程与支付状态 |
| 对外跨模块 API | `LearningProfileApi` | 供 M3 推荐只读画像 |
| Mapper | `LearningEnrollmentMapper`、`LearningChapterProgressMapper`、`LearningRecordMapper`、`LearningSignalMapper`、`UserLearningProfileMapper` | 只访问本模块表 |

**硬约束**：`learning` 禁止注入/导入 `course`、`order` 的 Mapper/Entity，禁止跨模块 JOIN；Controller 不得依赖 Mapper；Entity 不得出 Controller。

### 19.1 通用约定

- 前缀 `/api/v1/learning`（教师概览例外：`/api/v1/courses/{courseId}/learning/overview`）；鉴权 `Authorization: Bearer <token>`；学习数据**仅本人**。
- 统一响应/分页/时间/错误码沿用 §1.2、§1.3、§1.5、§1.9、§14；金额不涉及。
- 幂等：选课/进度/记录均幂等，但**不要求** `Idempotency-Key`；进度上报限流 120 次/分钟/用户（§1.7）。
- 事务：学习写操作全部本地事务；事务内禁止调用 AI/推荐/HTTP；画像聚合在事务提交后。

### 19.2 选课/开通学习 `POST /api/v1/learning/courses/{courseId}/enroll`（LEARN-01，登录用户本人）

**请求**：无 body；`courseId` 路径参数。

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "enrollmentId": 70001, "courseId": 20001, "courseTitle": "Java 后端实战",
            "entitlementSource": "PURCHASE", "totalChapters": 12,
            "status": "NOT_STARTED", "progressPercent": 0,
            "enrolledAt": "2026-12-01T10:00:00+08:00" },
  "traceId": "..." }
```

**规则**

- 开通资格：存在 `PAID` 订单 **或** 免费课程（`priceCent=0` 且上架）；否则 `403`（3003）。
- 课程不存在 → 3001；免费课未上架 → 3002；**已购但已下架允许开通**（权益优先）。
- 幂等：`UNIQUE(user_id, course_id)`；重复/并发调用返回**同一学习档案**（200，不报 409）；开通时快照章节总数。

**错误**：`1001`/`2001`/`3001`/`3002`/`3003`。

### 19.3 我的学习列表 `GET /api/v1/learning/courses`（LEARN-05，登录用户本人）

**Query**：`page`（默认 1）、`pageSize`（默认 10，1–100）、`status`（`ALL` 默认 / `NOT_STARTED` / `IN_PROGRESS` / `COMPLETED`）。

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "records": [ { "courseId": 20001, "title": "Java 后端实战", "coverUrl": "...",
                           "totalChapters": 12, "completedChapters": 3, "progressPercent": 34,
                           "status": "IN_PROGRESS", "lastChapterId": 30003,
                           "lastChapterTitle": "第 3 章 Spring AOP",
                           "lastStudiedAt": "2026-12-01T10:05:00+08:00",
                           "enrolledAt": "2026-12-01T10:00:00+08:00", "completedAt": null } ],
            "page": 1, "pageSize": 10, "total": 1, "totalPages": 1 },
  "traceId": "..." }
```

**规则**：仅本人档案；排序稳定 `lastStudiedAt DESC, id DESC`（空值最后）；课程标题/封面按批量接口补齐，禁止循环跨模块查询（N+1）。

**错误**：`1001`/`1002`/`2001`。

### 19.4 学习详情 `GET /api/v1/learning/courses/{courseId}`（LEARN-05，登录用户本人且已开通）

**响应 200**：课程级字段 + 逐章进度数组（示例仅示意 1 章，实际返回全部章节）。

```json
{ "code": 0, "message": "OK",
  "data": { "courseId": 20001, "title": "Java 后端实战", "coverUrl": "...",
            "totalChapters": 12, "completedChapters": 3, "progressPercent": 34,
            "status": "IN_PROGRESS", "lastChapterId": 30003,
            "lastStudiedAt": "2026-12-01T10:05:00+08:00", "completedAt": null,
            "chapters": [ { "chapterId": 30001, "title": "第 1 章 环境搭建", "sortOrder": 1,
                            "progressPercent": 100, "status": "COMPLETED", "lastPositionSec": 0,
                            "lastStudiedAt": "2026-12-01T10:02:00+08:00",
                            "completedAt": "2026-12-01T10:02:00+08:00" } ] },
  "traceId": "..." }
```

**规则**：未开通 → 3003；课程不存在 → 3001；已开通的下架课程仍可读（权益优先）；章节新增时未完成者刷新 `totalChapters` 并重算进度，已完成者保持 100。

**错误**：`2001`/`3001`/`3003`。

### 19.5 上报章节进度 `PUT /api/v1/learning/courses/{courseId}/chapters/{chapterId}/progress`（LEARN-02，登录用户本人且已开通）

**请求**

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| progressPercent | integer | 是 | 0–100；服务端只取 `max(旧, 新)`，只增不减 |
| positionSec | integer | 否 | ≥0；播放/阅读位置，后写覆盖（LWW），不参与单调 |
| durationSec | integer | 否 | 0–3600；本次增量学习秒数，服务端累计并截断异常值 |
| eventId | string | 否 | ≤64；学习记录去重键 |
| clientTs | string | 否 | ISO-8601；仅记录/诊断，服务端以接收时间为准 |

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "chapter": { "chapterId": 30003, "progressPercent": 60, "status": "IN_PROGRESS",
                         "lastPositionSec": 320,
                         "lastStudiedAt": "2026-12-01T10:05:00+08:00", "completedAt": null },
            "course": { "courseId": 20001, "completedChapters": 3, "totalChapters": 12,
                        "progressPercent": 34, "status": "IN_PROGRESS", "completedAt": null } },
  "traceId": "..." }
```

**幂等语义（核心）**

1. 百分比单调合并：重复/乱序请求不倒退；返回合并后的最新状态。
2. 状态只前进：`NOT_STARTED → IN_PROGRESS → COMPLETED`；首次达到 100 时置 `COMPLETED` 并记 `completedAt`。
3. 完成推导：**只有观测到「章节 → COMPLETED」迁移的那一次请求**才使课程 `completedChapters + 1`（并发不重复计数）；全部章节完成 → 课程 `COMPLETED + completedAt`，**不可逆**。
4. 课程进度 = 章节百分比加权平均：`min(100, round(Σ章节百分比 / totalChapters))`。
5. 写放大治理：合并后进度/状态无变化且距上次落库 < `learning.progress.min-flush-seconds`（默认 30）→ 不写库、直接返回；学习记录只在落库时写。
6. 副作用（同事务）：章节进度 + 课程档案 + 学习记录（`eventId` 去重）+ 学习信号 outbox；事务提交后异步聚合画像，聚合失败不影响本次响应（可重放）。

**错误**：`1001`（越界/章节不属于该课程）、`2001`、`3001`（课程/章节不存在）、`3003`（未开通）、`6001`（限流）。

### 19.6 学习记录 `GET /api/v1/learning/courses/{courseId}/records`（LEARN-03，登录用户本人且已开通）

**Query**：`page`/`pageSize`、`recordType`（可选 `START`/`PROGRESS`/`COMPLETE`）。

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "records": [ { "recordId": 880001, "chapterId": 30003, "chapterTitle": "第 3 章 Spring AOP",
                           "recordType": "COMPLETE", "progressPercent": 100, "durationSec": 1200,
                           "clientTs": "2026-12-01T10:05:00+08:00",
                           "createdAt": "2026-12-01T10:05:01+08:00" } ],
            "page": 1, "pageSize": 10, "total": 1, "totalPages": 1 },
  "traceId": "..." }
```

**规则**：仅本人该课程；排序 `id DESC`（`createdAt` 同毫秒兜底）；章节标题批量补全，禁止 N+1。

**错误**：`1001`/`1002`/`2001`/`3003`。

### 19.7 继续学习 `GET /api/v1/learning/continue`（LEARN-05，P1，登录用户本人）

**响应 200**：`data: { courseId, title, coverUrl, chapterId, chapterTitle, chapterProgressPercent, courseProgressPercent, lastStudiedAt }`；无学习记录时 `data: null`。

**错误**：`2001`。

### 19.8 课程学习概览 `GET /api/v1/courses/{courseId}/learning/overview`（LEARN-07，P1，TEACHER 本人课程/OPERATOR/ADMIN）

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "courseId": 20001, "learnerCount": 128, "completedLearnerCount": 32,
            "completionRatePercent": 25, "averageProgressPercent": 58,
            "last7dActiveLearnerCount": 41 },
  "traceId": "..." }
```

**规则**：教师只能看本人课程（越权 → 2002）；聚合查询命中 `idx_learning_enrollments_course`；冷门课程返回 0 值。

**错误**：`2001`/`2002`/`3001`。

### 19.9 学习行为画像与推荐（内部契约，非公网接口）

| 项 | 约定 |
| --- | --- |
| 信号产生 | 学习写事务内写 `learning_signals`（outbox）；信号类型 `ENROLL`/`CHAPTER_START`/`CHAPTER_PROGRESS`/`CHAPTER_COMPLETE`/`COURSE_COMPLETE` |
| 聚合 | 事务提交后异步聚合 `user_learning_profiles`（最近课程 ≤20 / 标签权重 / 累计学习秒数 / 完成课程数）；按 `id` 游标 at-least-once、幂等可重放 |
| 读取方 | M3 推荐通过 `LearningProfileApi.profileOf(userId)` 只读；冷启动返回空画像，走 REC-01 规则回退 |
| 约束 | 学习链路不调用推荐/`ai-service`；画像失败不回滚学习；画像不存手机号/邮箱等敏感字段；LLM 仍只做 Top-5 重排解释（REC-03） |

### 19.10 版本与实现说明

- 本契约相对 v1.1 为**纯增量**：新增路径、错误码 3003、枚举（只加值）、权限矩阵行、限流行、幂等语义；不修改既有字段/枚举/错误码含义。
- **OpenAPI 合并**：`docs/openapi/learning-v1.2-draft.yaml` 暂不并入 `v1.yaml`（避免 `OpenApiConsistencyTest` 在未编码时红测）；编码任务完成后合并并删除草案，跑一致性测试转绿。
- 数据模型与 Flyway 迁移见 `docs/spec/M1.7-learning.md` §6（`V7__learning.sql`）。

---

## 20. 一句话冻结原则

**业务闭环可用且不被 AI 拖垮；学习闭环可追溯、进度幂等、完成不可逆且不依赖 AI；AI 答疑有检索、有引用、有阈值、有兜底；每个失败路径都有确定响应、每个内部调用都有签名、每个异步任务都有终态、每个 breaking change 都有版本与公告。**
