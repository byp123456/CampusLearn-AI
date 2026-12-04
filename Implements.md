# CampusLearn AI 接口契约文档 v1.5.1（冻结候选版）

> 依据《CampusLearn_AI_PRD.md》与各阶段 Spec 生成。  
> 本版定位：**可冻结的前后端联调与验收契约**。v1.1 补齐错误响应体、幂等冲突语义、内部签名算法、SSE 帧序列、限流响应头、RAG 异步终态、审计结构、向后兼容规则与契约测试要求；v1.2 新增学习模块（§19）；**v1.3 回填 M1.6（资料/角色/文件/预览文档）并增量 M1.8（教师学习管理：章节/课时、免费试看、视频、学生学习进度、销量统计）；v1.3.1 为 M1.8 G5 修复轮最小修订（视频直链裁剪、章节统计口径、videoUrl 校验、销量口径、webm/流式上传）；v1.4 为 M2 AI 答疑内部接口增量（§11.4–§11.9）并标注 §6/§8/§9 的 M2 实现状态；v1.5 为 M3 推荐模块 + 内部重排实现状态；v1.5.1 为 M3 质量台（§9.1/§9.2/§11.9）实现状态与 P0 诚实口径**。  
> 本文档以 OpenAPI 3.1 为字段单一事实源（`docs/openapi/v1.yaml`，**当前 v1.5.1**），Markdown 负责业务语义、失败路径与红线映射。
> **v1.3.1 策略**：纯语义回填 + 安全默认修复，不删除/收窄已发布字段、枚举或错误码；路径集合不变（`OpenApiConsistencyTest` 双向校验保持绿）。修复内容见 §18 CHANGELOG 与 `docs/evidence/self-M1.8-fix.md`。  
> **v1.4 策略**：只增不删——仅新增**内部接口**（`/internal/v1/**`，不进入 OpenAPI、不暴露公网）与实现状态标注；**公网路径/字段/枚举/错误码集合不变，无 breaking change、未新增错误码**。OpenAPI v1.4.0 **已同步（T2.9 新增公网 `POST /api/v1/ai/chat`；内部接口仍不进入 OpenAPI）**。
> **v1.5 策略（M3）**：只增不删——补 §7 推荐模块的 **M3 实现状态与口径**、§11.2 内部重排实现状态/请求响应字段/降级语义；公网新增 M3 已冻结的 `GET /api/v1/recommendations`、`POST /api/v1/recommendations/events` 实现状态（路径/字段/枚举沿用既有冻结值，无 breaking change、未新增错误码）；`docs/openapi/v1.yaml` 同步 **v1.5.0**。质量台/FAQ 运营路径（§9）由 M3 T3.7/T3.8 后续任务补充。  
> **v1.5.1 策略（M3 质量台）**：只增不删——§9.1/§9.2 质量台由 **M3 T3.7/T3.8 实现**（业务鉴权后转发内部 §11.9；OPERATOR/ADMIN），补实现状态、响应字段与 **P0 诚实口径**（近似指标 + `note` 说明，D-M3-06）；§11.9.1/§11.9.2 标注 M3 实现状态与数据源；§12.2 追加质量台所用 Micrometer 计数器命名；`docs/openapi/v1.yaml` 同步 **v1.5.1**（新增 2 条公网质量台路径）。内部 `/internal/v1/quality/**` 不进入 OpenAPI；**公网既有路径/字段/枚举/错误码集合不变、未新增错误码**。

---

## 0. 文档信息与变更管理

### 0.1 版本信息

| 项      | 内容                                                    |
| ------ | ----------------------------------------------------- |
| 项目     | CampusLearn AI                                        |
| 文档版本   | v1.5.2（冻结候选；v1.2 学习模块、v1.3 回填 M1.6 + 增量 M1.8、v1.3.1 M1.8 G5 修复轮语义修订、v1.4 M2 AI 答疑内部接口增量、v1.5 M3 推荐模块 + 内部重排实现状态、v1.5.1 M3 质量台实现与口径、v1.5.2 M3 G5 MAJ-01/02 修复：解释异步缓存 + 熔断慢调用阈值语义） |
| 生成日期   | 2026-12-04（v1.5.2 M3 G5 修复轮契约语义修订；v1.5.1 M3 质量台契约回填；v1.5 M3 推荐契约增量同日；v1.4 M2 契约增量 2026-12-02；v1.3.1 M1.8 修复轮修订同日） |
| 本版说明   | v1.5.2 只增不删（**字段/枚举/错误码不变，仅语义与实现说明**）：§7/§7.1 推荐 LLM 解释改为**异步 + Redis 缓存**语义（主响应不等待 LLM；首次 `explainAvailable=false/fallback=false`；异步成功后同参数后续请求 `explainAvailable=true`；`fallback` 收窄为无候选/空结果兜底）；§11.2 内部重排补业务侧**异步预算 3000ms、慢调用阈值 1200ms/50%、CB OPEN 跳过 AI 调用、失败/超时计入 CB 且不写缓存**；§18 CHANGELOG 新增 v1.5.2；OpenAPI v1.5.2 仅描述/版本更新（推荐路径/字段不变）。v1.5.1 与更早内容保持不变 |
| 架构基线   | 模块化单体 + 独立 `ai-service`（模式 B）                         |
| 鉴权方式   | 会话 Token（Redis），`Authorization: Bearer <token>`；内部接口 `X-Internal-*` 签名（§2） |
| 字符集    | UTF-8，`Content-Type: application/json; charset=UTF-8` |
| 金额单位   | 整数「分」（`*Cent`），禁止浮点                                   |
| API 版本 | 路径 `/api/v1`；内部服务 `/internal/v1`（仅业务单体，强制签名）                      |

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

### 3.5 更新资料 `PUT /api/v1/users/me`（USER-02 / M1.6 F14，登录用户）

**请求**（只更新非 `null` 字段）

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| nickname | string | 否 | ≤32 |
| avatarUrl | string | 否 | URL，≤512（先经 `POST /api/v1/files` 上传，bizType=`AVATAR`） |
| major | string | 否 | ≤64 |
| interestTags | string[] | 否 | ≤10，每个 ≤16，去重归一 |
| username | string | 否 | 4–32 位 `^[a-zA-Z0-9_]+$`；修改需 `currentPassword`；唯一 |
| email | string | 否 | 邮箱格式，≤128；修改需 `currentPassword`；唯一 |
| currentPassword | string | 否 | 修改用户名/邮箱/密码时**必填**；错误 → 401/2001 |
| newPassword | string | 否 | 8–64 位含大小写+数字；修改后**吊销全部会话**（需重新登录） |
| version | integer | 否 | 乐观锁；冲突 → 5001 |

**响应 200**：更新后用户 VO（脱敏同 §3.4）。**错误**：`1001`；`2001` 当前密码错误；`4001` 用户名/邮箱已存在；`5001` 版本冲突。

### 3.6 冻结/注销用户 `PATCH /api/v1/admin/users/{userId}/status`（USER-04，ADMIN）

**请求**：`status`（`ACTIVE`/`FROZEN`/`CANCELLED`）、`reason`（≤200）、`confirm`（冻结/注销必填 true）。

**响应 200**：变更结果 + `auditId`。写操作落审计（第 13 节），action：`USER_ACTIVATE`/`USER_FREEZE`/`USER_CANCEL`；冻结/注销即吊销会话（D-M1-22）。

**错误**：`2003` 重复冻结；`3001` 不存在；`2002` 无权限；`1001` 未确认。

### 3.7 修改用户角色 `PATCH /api/v1/admin/users/{userId}/role`（M1.6 F15，ADMIN）

**请求**：`role`（`STUDENT`/`TEACHER`/`OPERATOR`/`ADMIN`，禁止 `GUEST`/`INTERNAL`）、`reason`（≤200）、`confirm`（必填 true）。

**规则**：ADMIN 不能修改自己；变更即吊销目标用户全部会话；写审计 `USER_ROLE_CHANGE`（before/after hash）；角色未变化时幂等返回。

**错误**：`1001` 参数/未确认；`2002` 无权限或修改自己；`3001` 用户不存在。

---

## 4. 课程模块（FE-COURSE）

### 4.1 课程列表 `GET /api/v1/courses`（COURSE-01，GUEST+）

**Query**：`page`、`pageSize`、`category`、`major`、`tags`（逗号分隔）、`difficulty`（`BEGINNER`/`INTERMEDIATE`/`ADVANCED`）、`minPrice`/`maxPrice`（分）、`sort`（`hot`/`new`/`price_asc`/`price_desc`，默认 `hot`）、`keyword`（≤64）。

**响应 200**：分页课程摘要（courseId、title、coverUrl、teacherName、category、major、tags、difficulty、priceCent、studentCount、status）。仅返回上架课程；热门可走 Redis。

### 4.2 课程详情 `GET /api/v1/courses/{courseId}`（COURSE-02，GUEST+）

**响应 200**：课程详情（基础信息、teacherName、章节目录、documentSummary、status、createdAt）。

`chapters[]` 字段：`chapterId`、`title`、`sortOrder`、`videoUrl`、`freePreview`（M1.8 新增；不含已软删除章节）。

> **试看/播放口径（M1.8，v1.3.1 修订 / D-L-18）**：章节 `freePreview=true` 为免费试看，公开详情保留其 `videoUrl`；**非试看章节的 `videoUrl` 对非管理视角（游客 / 学生 / 非本人教师）一律返回 `null`**（服务端安全默认，前端「锁定」仅体验层）。教师本人 / OPERATOR / ADMIN 返回全量 `videoUrl`；**已开通学生通过 `GET /api/v1/learning/courses/{courseId}` 获取全量 videoUrl**（§19.4）。缓存保存完整快照、按调用方视角裁剪，不因缓存泄露。服务端视频签名 URL / 防盗链仍登记为 M4 硬化项（§17.5 演进）。全量课程文档见 §19.10。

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

### 4.6 课程预览文档与免费试看（M1.6，COURSE-05）

> M1 阶段 §4.6 原「课程绑定知识库（documentIds/enableForChat）」**从未实现**，登记到 M2 RAG 阶段重做；M1.6 实际交付的「课程预览文档」覆盖本节。RAG 文档绑定/入库在 M2 契约中另行定义。

#### 4.6.1 添加预览文档 `POST /api/v1/courses/{courseId}/documents`（TEACHER 本人/OPERATOR/ADMIN）

**前置**：先调用 `POST /api/v1/files`（bizType=`COURSE_DOC`）拿到 `fileId`。

**请求**

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| fileId | integer | 是 | 已上传的 COURSE_DOC 文件；教师只能引用本人上传的文件 |
| title | string | 是 | 2–128 |
| sortOrder | integer | 否 | ≥0，默认 0 |
| freePreview | boolean | 否 | 默认 false；true 表示游客/未开通学生可见 |

**响应 200**：`CourseDocumentVO { documentId, fileId, title, url, contentType, sizeBytes, sortOrder, freePreview }`（`url` 为 HTTPS 公开直链）。

**错误**：`1001` 参数/文件类型不符；`2002` 非本人课程或非本人上传；`3001` 课程/文件不存在；`4001` 该文档已添加到课程。

#### 4.6.2 预览文档列表 `GET /api/v1/courses/{courseId}/documents`（可见性同课程详情）

- 游客/未开通学生：仅返回 `freePreview=true` 的文档（免费试看）。
- 教师本人/OPERATOR/ADMIN：返回全部文档（含非试看）。
- 响应按 `sortOrder, id` 升序，最多 100 条。

#### 4.6.3 删除预览文档 `DELETE /api/v1/courses/{courseId}/documents/{documentId}`（TEACHER 本人/OPERATOR/ADMIN）

物理删除文档关联（不删除 OSS 文件）。响应 `data: null`。**错误**：`3001` 文档不存在或不属于该课程；`2002` 非本人课程。

### 4.7 章节/课时管理（M1.8，COURSE-06）

> 单层模型：`course_chapters` 即原子学习单元（章节=课时），不引入二级 lessons（D-L-12，M2 演进）。权限：TEACHER 本人课程 / OPERATOR / ADMIN；教师非本人 → 403/2002。

#### 4.7.1 教师端章节列表 `GET /api/v1/courses/{courseId}/chapters/manage?includeDeleted=false`

**响应 200**：`[{ chapterId, title, sortOrder, videoUrl, freePreview, deleted, deletedAt }]`（含软删除项需 `includeDeleted=true`）。

#### 4.7.2 新增章节/课时 `POST /api/v1/courses/{courseId}/chapters`

**请求**：`title`（必填，2–128，M1.8 实际交付为 ≤128）、`sortOrder`（≥0，默认追加到末尾）、`videoUrl`（可选，**≤1024 且必须为 `http(s)://` 开头**；先经 `POST /api/v1/files` 上传 bizType=`COURSE_VIDEO`；空串/缺省表示无视频）、`freePreview`（bool，默认 false）。

**响应 200**：ChapterAdminVO。**错误**：`1001`（含 videoUrl 超长/协议非法）；`2002`；`3001`。

#### 4.7.3 更新章节/课时 `PUT /api/v1/courses/{courseId}/chapters/{chapterId}`

**请求**：同新增字段，均为可选（`null` 表示不修改，空标题忽略；`videoUrl=""` 表示清空视频）。**响应 200**：ChapterAdminVO。**错误**：`1001`（含 videoUrl 超长/协议非法）；`2002`；`3001`。

#### 4.7.4 章节排序 `PATCH /api/v1/courses/{courseId}/chapters/order`

**请求**：`chapterIds`（非空数组，**单次 ≤200 且不得包含重复 id**）——必须与该课程**全部未删除章节**的 id 集合完全一致（数量 + 集合），按数组顺序重排 `sortOrder=1..N`；服务端单条批量 UPDATE 完成。

**响应 200**：`data: null`。**错误**：`1001` 排序列表与章节不一致/含重复 id/超过 200；`2002`。

#### 4.7.5 软删除章节/课时 `DELETE /api/v1/courses/{courseId}/chapters/{chapterId}?force=false`

- 软删除：置 `deleted=true`、`deletedAt`；公开课程详情与管理列表默认不再返回；**已产生的学习进度/完成状态保留且不回退**。
- 若课程已有学习者（`courses.student_count > 0`）且未传 `force=true` → **422/5001**（提示二次确认）。
- **章节集合变化后的统计口径（D-L-19）**：新增/软删除提交后，服务端按课程**当前未删除章节**重算受影响学习档案的 `total_chapters/completed_chapters/progress_percent`（保留 COMPLETED 不降级；软删除不把非完成档案误置 COMPLETED）。学生端详情 / 教师端学生进度列表的 `totalChapters/completedChapters` 均以当前未删除章节为准。
- **响应 200**：`data: null`。**错误**：`5001`（有学习者未传 `force=true`，422）；`2002`；`3001` 章节不存在（含对已软删除章节的重复删除/更新）。

### 4.8 课程销售统计（M1.8，ORDER-05 / D-L-14）

`GET /api/v1/courses/{courseId}/sales/stats`（TEACHER 本人课程/OPERATOR/ADMIN）

**响应 200**

```json
{ "code": 0, "message": "OK",
  "data": { "courseId": 20001, "paidOrderCount": 6, "paidAmountCent": 59400, "refundedOrderCount": 1 },
  "traceId": "..." }
```

**规则（v1.3.1 明确口径 / MIN-05）**：
- `paidOrderCount` / `paidAmountCent`：只统计**当前状态为 `PAID`** 的订单（不含已退款/退款中订单）；
- `refundedOrderCount`：只统计**终态 `REFUNDED`** 的订单（`REFUNDING` 为退款事务内瞬态，不单列）；
- 只读。`courses.student_count` 与学习档案数对齐（V8 校准、种子不写静态人数 D-L-22），开通学习成功后 +1（`CourseStatsApi`），并在事务提交后失效课程详情缓存。

**错误**：`2001`；`2002` 教师非本人课程；`3001` 课程不存在。

---

## 5. 订单模块（FE-ORDER）

### 5.1 创建订单 `POST /api/v1/orders`（ORDER-01/02，登录用户均可；D-L-17）

> **权限（D-L-17，2026-12-02 用户确认）**：`STUDENT`/`TEACHER`/`OPERATOR`/`ADMIN` 均可下单、取消/查看本人订单；教师/运营可作为学习者购买其他课程；ADMIN 管理视角走 §10.2。购买成功后自动开通学习（D-L-11）。

**请求头**：`Idempotency-Key` 必填。

**请求**：`courseId`（必填）、`couponId`（可选；**本期占位，服务端忽略**，优惠券能力未实现）、`remark`（≤200）。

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

### 5.2 我的订单 `GET /api/v1/orders`（ORDER-04，登录用户本人；ADMIN 可按 userId 管理）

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

> **实现状态（M2，v1.4）**：§6.1 为 **P0，由 M2 实现（非流式）**；§6.2 会话历史、§6.3 流式 SSE 为 **P1（M2 不实现，D-M2-08）**。本版仅增加实现状态标注，**不改动已冻结的请求/响应字段、`fallbackType` 枚举与错误码语义**。答疑执行链路：业务单体（鉴权/限流/traceId/降级）→ 内部签名接口 §11.1 → ai-service（检索 → 引用 → 置信度 → 兜底，见 `docs/spec/M2-ai-chat.md` §8.2）。

### 6.1 课程答疑 `POST /api/v1/ai/chat`（AI-01~06，STUDENT+）

> **实现状态（M2）**：**P0，由 M2 实现（非流式）**——请求/响应契约保持本节冻结内容；`stream=true` 仍走 §6.3（P1 未实现）。业务侧在事务外调用内部签名接口 §11.1，降级结构（`fallback=true` + `fallbackType`）不变。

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

> **实现状态（M2）**：**P1，M2 不实现**（多轮会话历史持久化不在 M2 范围；契约保留待后续阶段）。

分页消息列表，含 question/answer/citations/confidence/fallback。

### 6.3 流式答疑 `POST /api/v1/ai/chat/stream`（AI-07，P1，STUDENT+）

> **实现状态（M2）**：**P1，M2 不实现**（AI-07；本版帧序列/心跳/超时契约保持冻结，供后续实现，T2.15）。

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

> **实现状态（M3，v1.5，T3.4–T3.6）**：§7.1/§7.2 均为 **P0，由 M3 业务 `recommend` 模块实现**；路径/请求/响应字段沿用本版冻结值，无 breaking change。核心口径：
> - **只读边界**：只经 `user/api`（`UserProfileApi`：major/interestTags）、`course/api`（`CourseRecommendApi`：on-shelf 候选批量查询）、`learning/api`（`LearningProfileApi` 画像、`LearningAccessApi` 已开通排除）读数据；不写学习/订单数据；推荐只在读路径被调用（学习写链路不调用推荐/AI）。
> - **冷启动（D-M3-02）**：`score = 0.55*tag + 0.25*major + 0.20*hot`；`tag` 为兴趣标签与课程 tags 交并比、`major` 为专业相等、`hot` 为同批候选 `studentCount` min-max 归一（全相同=0）；排除下架/已开通/当前课程；无标签用户直接热门（`RULE_HOT`）；候选不足用热门补齐；稳定排序 score desc → studentCount desc → courseId asc。
> - **行为相似（D-M3-03）**：画像 `recentCourseIds` 的 tags/category + `tagWeights`；`similarity = 0.5*tagOverlap + 0.3*categoryMatch + 0.2*tagWeightNorm`；排除已学/已购/当前；不足 limit 用冷启动补位；理由 `SIMILAR_COURSE`/`RULE_TAG`。
> - **LLM 重排（D-M3-04；v1.5.2 G5 MAJ-01/02 修复）**：规则结果 ≤10 后<b>不同步等待 LLM</b>——主响应只做规则召回 + 读 Redis 解释缓存（key=`recommend:explain:{userId}:{scene}:{courseId|0}:{sha256(排序后 courseId 列表)}`，TTL 默认 300s）；**首次缓存 miss 立即返回规则 items（`explainAvailable=false`、`fallback=false`）并异步提交一次重排**（有界线程池 + Redis SETNX 防抖 10s + 独立熔断 `aiServiceRecommend`，异步预算默认 3000ms）；后台成功且合法（只含候选/无重复/非空）→ 写缓存，后续同 key 请求返回 `explainAvailable=true` + `explainText` 并应用 ranking；失败/超时/熔断/非法 → 只日志、不写缓存，主响应不受影响。`fallback` 语义收窄为**无候选/空结果兜底**（`items=[]` 时 true；解释未就绪/失败不再置 true）。**有候选时 items 永不为空**；Redis 不可用 fail-open 到规则结果（HTTP 200，不 5xx）。
> - **枚举口径**：M3 实际只使用 `reasonType=RULE_TAG/RULE_HOT/SIMILAR_COURSE`；LLM 解释只经 `explainText`，不改 `reasonType`（`ITEM_CF`/`LLM_EXPLAIN` 保留在 §17.3 枚举中，M3 不启用）。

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

> 主响应不依赖 LLM（不等待）；解释为异步生成 + 缓存命中，解释不可用仅 `explainAvailable=false`，推荐不为空（REC-03）。
>
> > **v1.5.2 解释异步缓存语义（G5 MAJ-01 修复）**：首次请求（缓存 miss）在 300ms 级业务耗时内返回规则 items，`explainAvailable=false`、`fallback=false`，同时后台异步提交重排；后台成功后写 Redis 解释缓存，**同参数后续请求**返回 `explainAvailable=true` + `explainText` 并应用缓存 ranking；异步失败/超时/熔断不写缓存、不影响主响应；`fallback=true` 仅出现在无候选/空结果；Redis 不可用 fail-open 到规则结果（不 5xx）。
>
> **M3 实现补充（v1.5）**：`limit` 默认 5、上限 10（>10 收敛为 10，<1 → 1001）；`scene` 只接受 HOME/COURSE_DETAIL/LEARNING（非法 → 1001），COURSE_DETAIL 缺 `courseId` → 1001；未登录 → 401/2001。日志记录 traceId/scene/itemCount/explainAvailable/explainCacheHit/fallback/latencyMs，不打印用户兴趣标签原文与解释全文。

> **与学习模块的关系（v1.2）**：`scene=LEARNING` 的召回信号来自学习模块画像（`learning_signals` → `user_learning_profiles`：最近学习课程 / 标签权重 / 累计时长），推荐只**读**画像（`LearningProfileApi`），不反向侵入学习主链路；学习行为写入与聚合规则见 §19.11。冷启动无画像时回退规则（REC-01）。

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

> **M3 实现状态（v1.5，T3.5）**：`recommend_events`（业务 MySQL，V12）承载；`event_id` 唯一索引 + 单条多值 `INSERT IGNORE` 实现 eventId 幂等（重复丢弃；`accepted=实际插入数`、`duplicated=提交数-accepted`）；单批 ≤100、eventId 非空 ≤64、scene/event 只接受 §17.3 冻结枚举（非法 → 1001）；`clientTs` 可空、±5 分钟容忍（超出仍记录并 warn，不拒绝）；写失败只日志且仍返回 `ack=true`（P0 允许丢少量埋点，不引入 MQ，D-M3-05 登记）。

---

## 8. 知识库 / RAG 管理（FE-AI-RAG）

> **实现状态（M2，v1.4）**：§8.1–§8.5 全部为 **P0，由 M2 实现**。**对外路径/请求/响应语义不变**；业务侧仅做鉴权、课程归属、文件类型与参数校验、任务编排、失败码脱敏，**实际执行经内部签名接口转发 ai-service**（§11.4–§11.7）。检索/删除/下架同步 SLO 保持 §17.4；内部接口边界见 §11 通用约定（内部成功统一 `200` + `data`，不改变本节对外 `202` 语义）。

### 8.1 文档入库 `POST /api/v1/admin/rag/ingest`（RAG-01，TEACHER/OPERATOR/ADMIN）

> **M2 实现 → 内部映射（v1.4）**：P0 由 M2 实现；业务侧校验后**事务外**调用内部签名接口 **`POST /internal/v1/rag/ingest`（§11.4）**，ai-service 异步执行解析/切分/embedding/pgvector 写入；对外响应仍为 `202` + `ingestTaskId`，幂等/版本化语义与 §11.4 同源（`documentId + contentHash`）。对外 `fileType` 枚举保持本节冻结值（公网枚举如需扩展 PPTX，按 §0.3 只加值随 OpenAPI v1.4.0 同步；内部已支持 DOCX/PPTX，M2 Spec §5/D-M2-04）。

**请求**

| 字段            | 类型      | 必填  | 规则                            |
| ------------- | ------- | --- | ----------------------------- |
| courseId      | integer | 是   | 存在且本人有权                       |
| documentName  | string  | 是   | ≤255                          |
| fileUrl       | string  | 是   | 已上传文件 URL                     |
| fileType      | string  | 是   | `PDF`/`MARKDOWN`/`DOCX`/`TXT` |
| contentHash   | string  | 是   | 64 位小写 hex（sha256 原值，不带前缀） |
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

> **M2 实现 → 内部映射（v1.4）**：P0 由 M2 实现；业务侧转发内部 **`GET /internal/v1/rag/ingest/{taskId}`（§11.5）**；响应字段（status/failCode/retryable/chunkCount/version）与失败码脱敏口径不变。

返回上表字段；失败 `failCode` 脱敏。

### 8.3 文档列表 `GET /api/v1/admin/rag/documents`（TEACHER/OPERATOR/ADMIN）

> **M2 实现 → 内部映射（v1.4）**：P0 由 M2 实现；列表以**业务库课程文档元数据**为准，入库任务态按 taskId 经 §11.5 补齐；M2 不新增内部文档列表接口，不直连 ai-service PG（§11 边界）。

**Query**：`courseId`、`status`、`page`、`pageSize`。

### 8.4 删除文档 `DELETE /api/v1/admin/rag/documents/{documentId}`（RAG-04）

> **M2 实现 → 内部映射（v1.4）**：P0 由 M2 实现；业务侧软删业务文档后，于 **AFTER_COMMIT 异步派发**内部 **`DELETE /internal/v1/rag/documents/{documentId}`（§11.7.1）**（有界线程池 + 短超时，失败仅 warn、无 outbox；T+1min 为**尽力 SLO**，G7 接受）。**删除后再次入库**：业务侧新建 `course_documents` 行（新 `documentId`），不复用 `DELETED` 行（V11）；内部 ingest 仍对 `DELETED` 文档返回 3001。

软删 + 向量同步删除；**检索侧 SLO 见 17.4**。响应：`{ "documentId": 90001, "deleted": true }`。

### 8.5 检索调试 `POST /api/v1/admin/rag/search`（RAG-02，OPERATOR/ADMIN）

> **M2 实现 → 内部映射（v1.4）**：P0 由 M2 实现；业务侧转发内部 **`POST /internal/v1/rag/search`（§11.6）**，`topK`/`efSearch` 语义不变，`onShelfOnly` 过滤回显口径不变（内部默认 `true`）；仅 OPERATOR/ADMIN 可调用。

**请求**：`courseId`、`query`（≤500）、`topK`（1–20，默认 5）、`efSearch`（可选，默认配置值）。

**响应 200**：Top-K chunk + 相似度 + 过滤条件回显（`courseId`、`onShelfOnly`）。

---

## 9. FAQ 与 AI 质量台（FE-ADMIN）

> **实现状态（M2，v1.4）**：§9.1/§9.2 质量台为 **P1**——M2 只做**数据准备**（低置信 `low_confidence_queries` 落库 + 关键指标埋点，见 `docs/spec/M2-ai-chat.md` §8.6），不实现对外质量台可视化；§9.3/§9.4 FAQ 的 **P0 子集**由 M2 实现（运营新增/改/删/查，低置信兜底使用），FAQ 数据存 ai-service，业务侧经内部签名接口 §11.8 转发。**路径/字段语义保持冻结**（本版仅加实现状态标注）。  
> **实现状态（M3 T3.7/T3.8，v1.5.1）**：§9.1/§9.2 已实现——业务 `AiQualityAdminController`（`@PreAuthorize('OPERATOR','ADMIN')`）鉴权后转发 ai-service 内部质量数据接口 §11.9.1/§11.9.2；业务侧不落质量数据、不做二次统计。**不新增「加入 FAQ」接口**：前端以 M2 §9.3 `POST /api/v1/admin/ai/faq` 组合完成（预填低置信 `queryPreview` 为 question + 人工 answer），见 M3 Spec §7.4 / D-M3-06。

### 9.1 低置信 query 列表 `GET /api/v1/admin/ai/quality/low-confidence`（ADMIN-02）

> **实现状态（M2）**：**P1，M2 不实现对外列表**；M2 仅由 ai-service 低置信兜底路径落库（`docs/spec/M2-ai-chat.md` §6.5 `low_confidence_queries`），内部查询接口 §11.9.1 为 P1、字段对齐本节。  
> **实现状态（M3 T3.7/T3.8，v1.5.1）**：**已实现**；OPERATOR/ADMIN 可查，其他角色 403/2002、未登录 401/2001；业务侧参数守门后转发 §11.9.1，字段与内部 records[] 同义。

**Query**：`page`（默认 1，≥1）、`pageSize`（默认 10，1–100）、`page * pageSize ≤ 10000`（§1.5）、`from`/`to`（ISO-8601 带偏移，按 `created_at` 闭区间过滤）、`courseId`（可选，>0）、`fallbackType`（可选，枚举同 §6.1）、`marked`（bool，**P1 未实现**：M2 数据模型不含人工标记字段，本版不返回 marked；登记为 P1 未决项）。

**响应 200 `data`**：分页结构 `records`（按 `id DESC`，字段 `id/traceId/userId/courseId/queryHash/queryPreview/topSimilarity/fallbackType/createdAt`，口径同 §11.9.1）+ `page/pageSize/total/totalPages`。`queryPreview` 只返回脱敏/截断值（≤200，不含 query 明文）；`queryHash` 为原问题 sha256 裸 64 位小写 hex。

**错误**：`1001`（from/to/fallbackType/courseId 非法）；`1002`（分页/深翻页非法）；`2001`/`2002`（鉴权/权限）；内部不可用 `7002`/`7003`（不泄露内部细节）。

### 9.2 降级/熔断统计 `GET /api/v1/admin/ai/quality/metrics`（ADMIN-02）

> **实现状态（M2）**：**P1，M2 不实现对外统计查询**；M2 完成指标埋点（§12.2 命名冻结）与低置信数据准备，内部指标接口 §11.9.2 为 P1、字段与本节的响应字段同名同义。  
> **实现状态（M3 T3.7/T3.8，v1.5.1）**：**已实现**；OPERATOR/ADMIN 可查，字段与内部 §11.9.2 同名同义。

**Query**：`from`、`to`（**必填**，ISO-8601 带偏移，闭区间，from ≤ to；缺失/非法 → `1001`）、`granularity`（`hour`/`day`，默认 `day`；**P0 仅契约兼容**——返回单一汇总、不按时间分桶）。

**响应 200**：`chatTotal`、`fallbackCount`、`noCitationCount`、`dashscopeFailureCount`、`circuitOpenCount`、`p95LatencyMs`，追加 `note`（string，口径说明，只加不删）。

**指标口径（P0 诚实口径，M3 Spec §8 / D-M3-06，响应 `note` 同步返回）**：

| 字段 | 数据源 | 限制 |
| --- | --- | --- |
| `fallbackCount` | `low_confidence_queries` 区间计数 | 仅低置信/检索失败兜底落库的 query（非全部兜底场景） |
| `chatTotal` | Micrometer `ai_chat_total` 计数器 | **自进程启动累计，非历史区间**；含参数校验失败 |
| `noCitationCount` | 恒 0 | M2 已强制「无引用→兜底」，不存在未引用回答被记录 |
| `dashscopeFailureCount` | Micrometer `ai_chat_dashscope_failure_total` 计数器 | 答疑 ChatModel 调用失败（异常/超时/熔断短路）；自启动累计；embedding 检索失败不计入 |
| `circuitOpenCount` | Resilience4j 当前状态采样 | **当前** OPEN 熔断器数量（dashscope-chat/embedding/rerank），非区间累计 |
| `p95LatencyMs` | Micrometer `ai_chat_latency_seconds` 客户端 P95 | 自启动累计、直方图**近似**分位，非严格区间分位；不可得返回 0（本版已发布 P95 分位，可得） |

> 前端质量台必须展示口径 tooltip；G7 接受「近似指标」而非伪造准确 BI。

**错误**：`1001`（from/to 必填或非法、from>to、granularity 非法）；`2001`/`2002`；内部不可用 `7002`/`7003`（不泄露内部细节）。

### 9.3 FAQ 新增 `POST /api/v1/admin/ai/faq`（ADMIN-03，OPERATOR/ADMIN）

> **实现状态（M2）**：**P0 子集，由 M2 实现**；业务侧鉴权/审计后转发内部 **`POST /internal/v1/faq`（§11.8.2）**，FAQ 数据存 ai-service PG（`faq_entries`），变更即时生效（低置信兜底读取同一数据源）。

**请求**：`question`（≤500）、`answer`（≤2000）、`courseId`（可选）。

**响应 201**：`faqId`。变更生效不需重启。

### 9.4 FAQ 查询/更新/删除（ADMIN-03）

> **实现状态（M2）**：**P0 子集，由 M2 实现**；查询/更新/删除分别转发内部 FAQ 接口 §11.8.1/§11.8.3/§11.8.4；写操作审计仍由业务侧记录（§13，targetType=`FAQ`）。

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

> 前缀 `/internal/v1`；强制内部签名（第 2 节）；**只被业务单体调用，不暴露公网、不进入 OpenAPI**；成功响应包裹沿用 §1.2，错误体沿用 §1.3，错误码见 §14。
>
> **v1.4 增量（M2）**：新增 §11.4–§11.9（RAG 入库/任务状态/检索/删除与课程状态、FAQ、质量数据）；§11.1–§11.3 语义冻结不变，§11.3 仅**只加不删**地补充健康组件字段。业务语义与数据模型依据 `docs/spec/M2-ai-chat.md` v0.2（§7.2 内部接口、§8 关键机制）。
>
> **内部与公网边界**：公网 `/api/v1/**`（§6/§8/§9）由业务单体鉴权、限流、审计后转发；ai-service 不直接对外，且不连业务 MySQL（RED-03）。
>
> **通用约定（适用于 §11.1–§11.9）**
>
> - **成功响应**：HTTP `200` + §1.2 包裹；异步任务同样 `200` + `data.status=PROCESSING`（对外 §8.1 的 `202` 语义不变）。
> - **签名头**：`X-Internal-Sign` / `X-Internal-Timestamp` / `X-Internal-Nonce` / `X-Internal-Caller: business-monolith`，算法与校验见 §2；失败 `401`（`2010`/`2011`）、`403`（`2012`），**禁止重试**。
> - **traceId**：POST/PUT 请求体 `traceId` 必填，GET/DELETE 无 body 时 `X-Trace-Id` 头必填；响应 `traceId` 与请求一致；ai-service 日志 MDC 含 traceId，不打印用户 query 明文（`queryPreview` 截断 ≤200）。
> - **超时**：业务→ai-service `connect 2s / read 5s`（`docs/spec/M2-ai-chat.md` §8.5 可配）；内部同步接口不执行解析/embedding 长任务，超阈值交异步任务与 §11.5 查询。
> - **重试**：仅幂等 GET 与明确可重试的 `5xx`/`7003`；`1001`/`2010`/`2011`/`2012` 禁止重试。
> - **幂等**：读接口天然幂等；写接口幂等键在各小节声明，重入不产生重复数据。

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

> **实现状态（M3，v1.5，T3.6；v1.5.2 G5 MAJ-01/02 修复）**：ai-service `recommend` 模块实现；只做 Top-5 重排 + 一句解释，**不新增候选**、不读业务主数据（RED-03）；复用 ChatModel，模型名/温度/解释长度配置化（禁止硬编码）。
>
> **请求字段（v1.5 明确，只加不删）**：`traceId`（≤64）、`userId`（>0）、`scene`（HOME/COURSE_DETAIL/LEARNING，非法 → 1001）、`candidates[]`（1–10；元素 `courseId`/`title`/`score`（0–1）/`ruleReason`）。
>
> **响应 data（v1.5 明确，只加不删）**：`ranking`（courseId 数组；非空、无重复、只含请求候选、≤Top-5）、`explanation`（一句解释，可空）、`fallback`（是否兜底）。
>
> **降级语义**：模型异常/超时/熔断（独立实例 `dashscope-rerank`，failureRate 50%/窗口 20/open 30s，**不重试**）/空输出/非法 JSON/ranking 越界或重复 → **HTTP 200 + 原候选顺序 + `explanation=null` + `fallback=true`**，不抛 5xx；业务侧据此保留规则结果（不空推荐/不 5xx，REC-03）。请求级参数非法仍为 400/1001。
>
> **业务侧调用语义（v1.5.2 G5 MAJ-01 修复：异步 + 缓存，主响应不等待）**：业务 `RecommendServiceImpl` 规则召回后**不同步调用本接口**——Redis 解释缓存 miss 时立即返回规则 items 并异步提交一次重排；异步任务使用**有界线程池**（默认 4 线程/队列 64，满则丢弃并 warn）+ Redis SETNX 防抖（默认 10s）+ 后台预算 `async-budget-ms=3000`（超时取消、计入熔断失败、不写缓存）；成功且 ranking 合法（只含候选/无重复/非空）才写缓存（TTL 默认 300s），供同 key 后续请求命中 `explainAvailable=true`；失败/降级只日志、不写缓存、不影响主响应；缓存/Redis 不可用 fail-open 到规则结果。
>
> **业务侧熔断（v1.5.2 G5 MAJ-02 修复：慢而成功也可开闸）**：独立手动 CB `aiServiceRecommend`（failureRate 50%/窗口 20/minCalls 10/open 30s，**另配慢调用阈值 1200ms + 慢调用占比 50%**）；异步远程调用超时（3000ms）与慢调用（>1200ms 的成功调用）均计入 CB；CB OPEN 时不再调用 AI（快速降级、不写缓存），open 30s 后 half-open 探测；与答疑 `aiServiceChat` 完全隔离。ai-service 侧 `dashscope-rerank` 实例同样覆盖慢调用阈值 **1200ms/50%**（default 15s 仅适用于答疑，其真实 P95≈10.2s）。

### 11.3 内部健康 `GET /internal/v1/health`

返回 `status`、`components`（dashscope、pgvector、redis）明细；供熔断探测。v1.4 **只加不删**地补充组件字段（不改变原有健康语义）：

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| status | string | 整体状态枚举：`UP`/`DEGRADED`/`DOWN` |
| components | object | 组件明细；键为组件名，值为 `{status}` 状态对象 |
| components.dashscope.configured | boolean | 是否已配置 DashScope 凭据（`DASHSCOPE_API_KEY` 非空；**不返回密钥值**） |
| components.dashscope.status | string | `UP`/`DEGRADED`/`DOWN`/`UNCONFIGURED`（未配置凭据时） |
| components["postgres.pgvector"].status | string | PG + pgvector 可用性（入库/检索依赖）：`UP`/`DOWN` |
| components.redis.status | string | Redis 可用性（低置信缓存/nonce 去重依赖）：`UP`/`DOWN` |
| components.postgres | object | **v1.4 排障复合字段（只加不删）**：`{status, pgvector}`，与 `postgres.pgvector` 同源；客户端推荐使用 `postgres.pgvector` |
| components.pgvector.status | string | **v1.4 兼容字段**：与 `postgres.pgvector` 同值（保留一个迭代周期，下线走 §0.2 废弃流程） |
| traceId | string | 与请求一致 |

**状态枚举**：`UP`/`DEGRADED`/`DOWN`/`UNCONFIGURED`；组件 `DOWN` 时整体 `status=DOWN`；仅 DashScope 不可用且检索/缓存正常时整体可 `DEGRADED`（答疑走兜底，不拖垮主站）。GET 无 body，签名按空 body 的 sha256 计算（§2.1）。

### 11.4 文档入库（异步）`POST /internal/v1/rag/ingest`

> **调用方/权限**：仅业务单体（INTERNAL，§2 签名）。**异步**：登记后立即返回，解析/切分/embedding/写 pgvector 由 ai-service 后台执行，终态经 §11.5 查询。对应公网 §8.1（对外仍 `202` + `ingestTaskId`，内部成功为 `200` + `data`）。

**请求**

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| documentId | integer(long) | 是 | 业务侧课程文档 ID（`course_documents.document_id`），>0 |
| fileId | integer(long) | 是 | 业务侧文件 ID（`files.id`），>0 |
| courseId | integer(long) | 是 | 课程 ID（检索过滤维度），>0 |
| title | string | 是 | 文档标题，1–255 |
| sourceUrl | string | 是 | OSS HTTPS 公开直链，≤1024，仅 `http(s)://` |
| contentHash | string | 是 | 64 位小写 hex（sha256 原值，不带前缀）；**幂等键** |
| fileType | string | 是 | `PDF`/`MARKDOWN`/`DOCX`/`PPTX`/`TXT`（§17.5 白名单；DOCX/PPTX 走 Tika，D-M2-04） |
| chunkStrategy | object | 否 | `{size, overlap}`：`size` 100–2000 默认 800；`overlap` 0–500 且 `< size` 默认 100 |
| traceId | string | 是 | 全链路追踪 ID，≤64；同时要求 `X-Trace-Id` 头 |

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| taskId | string | 入库任务 ID，≤40；同 `documentId+contentHash` 重复调用返回**原 taskId** |
| status | string | `PROCESSING`/`SUCCESS`/`FAILED`（首次登记通常 `PROCESSING`；幂等重放返回原任务当前状态） |

**幂等/版本化（RAG-01，AC-M2-03）**

1. 同 `documentId + contentHash` 且该 hash 对应版本为 `ACTIVE` → 严格幂等回放：返回原 taskId，不重复登记/执行。
2. 原任务 `FAILED` 且 `retryable=true` → 对原任务**原地重跑**（`taskId`/`version` 不变，`status` 回 `PROCESSING`，完成后重新落定）；`retryable=false` 保持终态，需人工处置。
3. `contentHash` 变化 → 新任务：`version + 1`，新版本成功后才把旧 `ACTIVE` 置 `SUPERSEDED`（旧 chunk 保留供审计，检索只查 `ACTIVE`）；新版本成功前检索仍命中旧 ACTIVE 版本。
4. **回退重新激活（T2.4 回填）**：同 `documentId + contentHash` 命中历史任务、但其版本已被 `SUPERSEDED`（内容回退 A→B→A）→ 仍返回原 taskId，并把该历史版本重新置 `ACTIVE`、当前 `ACTIVE` 版本置 `SUPERSEDED`；不新增 task/version/chunk、不重跑管道。
5. 并发：同 hash 由部分唯一索引 `uk_ingest_tasks_document_hash` 收敛到同一任务；不同 hash 并发由 `pg_advisory_xact_lock(documentId)` 串行分配版本（自动 `version+1`），不把 `5001` 作为常规路径。
6. **重启恢复（T2.4 回填）**：服务启动时把遗留 `PROCESSING` 任务标记为 `FAILED/TIMEOUT/retryable=true`（脱敏文案）；再次同 hash 登记按第 2 条原地重跑，单事务写保证无 half 文档。

**错误**：`1001` 参数校验失败（缺字段/contentHash 格式/fileType 不支持/chunkStrategy 越界）；`3001` 资源不存在（同一 documentId 的入库记录已 `DELETED`，需业务侧先确认恢复/重建；或关联版本记录不存在）；`5001` 业务校验失败（罕见并发/状态冲突，可重试）；`2010`/`2011`/`2012` 内部签名失败（§2.3）。

**幂等/异步/超时/traceId**：写接口，以 `documentId+contentHash` 为幂等键；**异步**不阻塞（业务侧 read 超时 5s）；响应 `traceId` 回传；`FAILED` 后由 `retryable` 决定是否重试。

### 11.5 入库任务状态 `GET /internal/v1/rag/ingest/{taskId}`

> **调用方/权限**：仅业务单体（INTERNAL，§2 签名）。只读、幂等；对应公网 §8.2。服务重启后遗留 `PROCESSING` 任务会按 §11.4 第 6 条标记为 `FAILED/TIMEOUT/retryable=true`。

**Path**：`taskId`（string，≤40）。

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| taskId | string | 任务 ID |
| documentId | long | 业务侧文档 ID |
| status | string | `PROCESSING`/`SUCCESS`/`FAILED` |
| failCode | string/null | `FAILED` 时：`PARSE_FAILED`/`EMBEDDING_FAILED`/`TIMEOUT`/`STORAGE_FAILED`；非失败为 `null` |
| retryable | boolean | `FAILED` 时是否可重试；`PROCESSING`/`SUCCESS` 为 `false` |
| chunkCount | integer | `SUCCESS` 时写入，其余 `0` |
| version | integer | 文档版本号（同 documentId 从 1 递增） |
| updatedAt | string | ISO-8601 带偏移（§1.9） |

**行为**：只读；任务 `FAILED` 后若被重试，`status` 回 `PROCESSING`，完成后重新落定 `failCode`/`chunkCount`；终态（SUCCESS 或 `retryable=false` 的 FAILED）不再变化。

**错误**：`1001`（taskId 格式非法）；`3001`（taskId 不存在）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：只读无副作用，可重试；异步任务状态在此汇聚；业务侧 read 5s；`X-Trace-Id` 头透传（GET 无 body）。

### 11.6 检索调试 `POST /internal/v1/rag/search`

> **调用方/权限**：仅业务单体（INTERNAL，§2 签名）。同步只读；对应公网 §8.5（仅 OPERATOR/ADMIN）。内部答疑主链路复用同一检索能力（见 `docs/spec/M2-ai-chat.md` §8.2），内部接口不对外暴露。

**请求**

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| courseId | integer(long) | 是 | 指定课程检索范围，>0（强制课程过滤，禁止跨课程返回） |
| query | string | 是 | 1–500 |
| topK | integer | 否 | 1–20，默认 5（`app.ai.rag.top-k`） |
| efSearch | integer | 否 | 1–1000，默认 40（`app.ai.rag.ef-search`；运行时 `SET hnsw.ef_search`） |
| onShelfOnly | boolean | 否 | 默认 `true`；`true` 时过滤 `onShelf=false` 课程 chunk（§11.7.2 生效） |
| traceId | string | 是 | 同时要求 `X-Trace-Id` 头 |

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| chunks | array | Top-K，按 `similarity` 降序；无命中返回 `[]`（`code=0`） |
| chunks[].chunkId | long | chunk ID |
| chunks[].documentId | long | 业务侧文档 ID |
| chunks[].courseId | long | 课程 ID |
| chunks[].title | string | 文档标题 |
| chunks[].chunkNo | integer | 文档内 chunk 序号（从 0 起） |
| chunks[].content | string | chunk 原文（调试/引用组装用；生产答疑不整段回传前端） |
| chunks[].similarity | number | 余弦相似度（0–1，保留 4 位小数） |

**错误**：`1001` 参数校验失败；`7003` 检索依赖超时（pgvector embedding/检索），调用方按 `docs/spec/M2-ai-chat.md` §8.5 降级；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：只读幂等；同步，业务侧 `connect 2s / read 5s`；响应 `traceId` 回传。

### 11.7 文档删除与课程上架状态同步

#### 11.7.1 文档删除（软删 + 删向量）`DELETE /internal/v1/rag/documents/{documentId}`

> **调用方/权限**：仅业务单体（INTERNAL，§2 签名）。对应公网 §8.4；由业务侧 AFTER_COMMIT **异步派发**（失败 warn、无 outbox），检索侧 T+1min 为**尽力 SLO**（§17.4，G7 接受）。

**Path**：`documentId`（long，>0）。无请求体（签名按空 body 的 sha256，§2.1）。

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| documentId | long | 业务侧文档 ID |
| deleted | boolean | 固定 `true`（幂等） |
| deletedAt | string | ISO-8601 软删时间 |

**行为**：`rag_documents.status=DELETED` + 删除/失效对应 chunk 向量；重复删除 → `200`（幂等，不重复报错）；`SUPERSEDED` 旧版本审计数据不清理。

**错误**：`1001`；`7001` 存储/向量删除失败（可重试）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：幂等写（重复调用同结果）；同步执行，业务侧 read 5s；`X-Trace-Id` 头透传（DELETE 无 body）。

#### 11.7.2 课程上下架状态同步 `POST /internal/v1/rag/course-status`

> **调用方/权限**：仅业务单体（INTERNAL，§2 签名）；业务侧在课程状态变更事务**提交后**调用（§4.5/§10.4）。检索过滤 **T+5min SLO**（§17.4）。

**请求**

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| courseId | integer(long) | 是 | 课程 ID，>0 |
| onShelf | boolean | 是 | `true` 上架 / `false` 下架；`false` 生效后检索不再返回该课程 chunk |
| traceId | string | 是 | 同时要求 `X-Trace-Id` 头 |

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| courseId | long | 课程 ID |
| onShelf | boolean | 生效后的上架状态（回显生效值） |

**行为**：ai-service 维护课程上架标记（PG/Redis，实现自定）；同状态重复调用幂等 `200`；重复/乱序调用**以最后一次为准（LWW）**；重新上架同样经本接口。课程下架后，§11.6 与答疑主链路检索均在 SLO 内过滤该课程。

**错误**：`1001`；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：幂等写（同状态重复调用无副作用）；同步轻量更新，业务侧 read 5s；响应 `traceId` 回传。

### 11.8 FAQ（低置信兜底查询 + 运营维护）

> **调用方/权限**：仅业务单体（INTERNAL，§2 签名）。FAQ 数据存 ai-service PG（`faq_entries`，`docs/spec/M2-ai-chat.md` §6.4），低置信兜底直接读取同一数据源（M2 Spec §8.3 兜底矩阵）；公网入口见 §9.3/§9.4。**M2 P0 子集**。

#### 11.8.1 FAQ 查询 `GET /internal/v1/faq`

**Query**

| 字段 | 类型 | 必填 | 说明 |
| --- | --- | --- | --- |
| courseId | integer(long) | 否 | 课程过滤：兜底模式=课程级→全局回退；运营模式=仅该课程 |
| enabled | boolean | 否 | 仅运营模式生效；缺省=全部（兜底模式强制 `true`） |
| page | integer | 否 | 运营分页模式入口（与 `pageSize` 同传，默认 1） |
| pageSize | integer | 否 | 1–100，默认 10 |
| limit | integer | 否 | 兜底模式返回条数 1–10，默认 5；传 `page` 时忽略 |

**模式**

- **兜底模式**（不传 `page`）：仅 `enabled=true`；`courseId` 缺省时只返回全局（`course_id IS NULL`）；传 `courseId` 时课程级优先，不足时回退全局；最多 `limit` 条；按 `id ASC`。
- **运营模式**（传 `page`）：按传入条件过滤（可含禁用项/跨课程），**不回退全局**；按 `id DESC` 稳定分页，返回分页字段。

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| faqs | array | FAQ 列表 |
| faqs[].faqId | long | FAQ ID |
| faqs[].question | string | ≤500 |
| faqs[].answer | string | ≤2000 |
| faqs[].courseId | long/null | `null`=全局 |
| faqs[].enabled | boolean | 是否启用 |
| faqs[].createdAt / faqs[].updatedAt | string | ISO-8601 |
| page / pageSize / total / totalPages | integer | 仅运营模式返回 |

**兜底规则**：课程级无记录 → 回退全局；全局也为空 → `faqs=[]`，业务侧返回"未找到可靠内容，建议联系教师"（M2 Spec §8.3）；低质量 query 的 Redis 短时缓存使用同一响应结构（M2 Spec §8.4）。

**错误**：`1001`（courseId/limit/pageSize 非法）；`1002`（分页参数非法/深翻页，§1.5）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：只读幂等；同步，read 5s；GET 无 body，`X-Trace-Id` 头必填。

#### 11.8.2 新增 FAQ `POST /internal/v1/faq`

> 公网转发自 §9.3；写操作审计由业务侧记录（§13，targetType=`FAQ`）。

**请求**

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| question | string | 是 | 1–500 |
| answer | string | 是 | 1–2000 |
| courseId | integer(long) | 否 | 缺省/`null`=全局；有值须对应课程（业务侧校验） |
| enabled | boolean | 否 | 默认 `true` |
| traceId | string | 是 | 同时要求 `X-Trace-Id` 头 |

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| faqId | long | 新增 FAQ ID |
| enabled | boolean | 生效启用状态 |
| updatedAt | string | ISO-8601 |

（内部成功统一 `200`；对外 §9.3 仍为 `201`）

**错误**：`1001`（question/answer 超长、courseId 非法）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：非严格幂等（相同问答允许新增多份）；同步，read 5s；成功即时生效（低置信兜底下一次请求即用新数据）；`traceId` 回传。

#### 11.8.3 更新 FAQ `PUT /internal/v1/faq/{faqId}`

**Path**：`faqId`（long，>0）。

**请求**（全量覆盖语义，`courseId` 可为 `null` 表示全局）

| 字段 | 类型 | 必填 | 规则 |
| --- | --- | --- | --- |
| question | string | 是 | 1–500 |
| answer | string | 是 | 1–2000 |
| courseId | integer(long)/null | 是 | `null`=全局 |
| enabled | boolean | 是 | 上下线开关 |
| traceId | string | 是 | 同时要求 `X-Trace-Id` 头 |

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| faqId | long | FAQ ID |
| updatedAt | string | ISO-8601 |

**错误**：`1001`；`3001`（faqId 不存在）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：同值重复更新幂等 `200`；同步即时生效；read 5s；`traceId` 回传。

#### 11.8.4 删除 FAQ `DELETE /internal/v1/faq/{faqId}`

**Path**：`faqId`（long，>0）。无请求体。

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| faqId | long | FAQ ID |
| deleted | boolean | 固定 `true` |

**行为**：物理删除（数据模型 `faq_entries` 无软删列）；重复删除/不存在 → `3001`，但**状态幂等**（不产生额外副作用，业务侧按"已删除"处理）。

**错误**：`1001`；`3001`（faqId 不存在）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：删除为状态幂等（重复调用不改变数据）；同步，read 5s；`X-Trace-Id` 头透传（DELETE 无 body）。

### 11.9 质量数据（P1；M3 T3.7 已实现）

> **P1**：M2 只完成**数据准备**（`low_confidence_queries` 落库 + 指标埋点，见 `docs/spec/M2-ai-chat.md` §6.5/§8.6），以下内部查询接口**不阻塞 M2 出口**（D-M2-08）；字段与公网 §9.1/§9.2 对齐，供后续质量台直接转发。仅业务单体（INTERNAL，§2 签名）。  
> **实现状态（M3 T3.7，v1.5.1）**：§11.9.1/§11.9.2 **已实现**（ai-service `quality` 包 `QualityController`/`QualityQueryService`/`LowConfidenceQualityRepository`）；公网 §9.1/§9.2 由业务 `AiQualityAdminController` 鉴权后转发本组接口。数据源与近似口径见下两节，响应 `data.note` 返回口径说明（只加不删）。

#### 11.9.1 低置信 query 列表 `GET /internal/v1/quality/low-confidence`（P1；M3 已实现）

**Query**：`page`（默认 1）、`pageSize`（默认 10，1–100）、`from`/`to`（ISO-8601 带偏移；按 `created_at` **闭区间**过滤，均可选）、`courseId`（可选，>0）、`fallbackType`（可选，枚举同 §6.1）。深翻页 `page * pageSize ≤ 10000`（§1.5）。

**响应 200 `data`**

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| records | array | 低置信记录，按 `id DESC`（主键唯一兜底稳定排序） |
| records[].id | long | 记录 ID |
| records[].traceId | string | 全链路 ID |
| records[].userId | long | 提问用户 ID（内部使用，不直接展示） |
| records[].courseId | long/null | 课程 ID |
| records[].queryHash | string | 64 位小写 hex（sha256 原值，不带前缀） |
| records[].queryPreview | string | 脱敏/截断 ≤200 |
| records[].topSimilarity | number | 0–1，保留 4 位小数 |
| records[].fallbackType | string | 枚举同 §6.1（`NONE`/`FAQ`/`OLLAMA`/`HOT_COURSE`/`AI_BUSY`） |
| records[].createdAt | string | ISO-8601 带偏移（Asia/Shanghai） |
| page / pageSize / total / totalPages | integer | 分页（total=0 时 totalPages=0） |

**对齐说明**：§9.1 的 `marked` 为 P1 业务侧人工标记字段（M2 数据模型不含，后续质量台阶段定义），不影响本接口字段；`queryPreview` 只返回脱敏截断值。

**错误**：`1001`（page/pageSize/courseId/fallbackType/from/to 非法、from>to）；`1002`（分页/深翻页非法）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：只读幂等；同步，read 5s；`X-Trace-Id` 头必填（GET 无 body，响应 traceId 与头一致）。

#### 11.9.2 降级/熔断指标 `GET /internal/v1/quality/metrics`（P1；M3 已实现）

**Query**：`from`、`to`（**必填**，ISO-8601 带偏移，闭区间，from ≤ to）、`granularity`（`hour`/`day`，默认 `day`；**P0 仅契约兼容**，返回单一汇总、不按时间分桶）。

**响应 200 `data`**（字段与 §9.2 同名同义，另追加 `note` 口径说明）

| 字段 | 类型 | 说明（数据源/限制，P0 诚实口径） |
| --- | --- | --- |
| chatTotal | integer | Micrometer `ai_chat_total` 计数（**自进程启动累计**，含参数校验失败，非区间） |
| fallbackCount | integer | `low_confidence_queries` 区间计数（仅低置信/检索失败兜底落库的 query） |
| noCitationCount | integer | **恒 0**：M2 已强制「无引用→兜底」，不存在未引用回答被记录 |
| dashscopeFailureCount | integer | Micrometer `ai_chat_dashscope_failure_total`（答疑 ChatModel 失败含异常/超时/熔断短路；自启动累计；embedding 检索失败不计入） |
| circuitOpenCount | integer | 当前 OPEN 状态熔断器数量（**采样快照**，非区间；dashscope-chat/embedding/rerank） |
| p95LatencyMs | integer | `ai_chat_latency_seconds` 客户端 P95（自启动累计、直方图**近似**；不可得为 0，本版已发布 0.95 分位） |
| note | string | 上述口径的中文说明（只加不删；前端质量台 tooltip 展示） |

**错误**：`1001`（from/to 必填或非法、from>to、granularity 非法）；`2010`/`2011`/`2012` 内部签名失败。

**幂等/异步/超时/traceId**：只读幂等；同步，read 5s；`X-Trace-Id` 头必填（GET 无 body）。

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
| `ai_chat_latency_seconds`（M2 已有，v1.5.1 增强） | timer | 无；v1.5.1 起发布 `publishPercentiles(0.95)` 客户端 P95（质量台 §11.9.2 数据源） |
| `ai_chat_total`（v1.5.1 新增） | counter   | 无；答疑进入计数（含参数校验失败），自启动累计（质量台 §11.9.2 `chatTotal`） |
| `ai_chat_dashscope_failure_total`（v1.5.1 新增） | counter | 无；答疑 ChatModel 失败计数（异常/超时/熔断短路），自启动累计（质量台 §11.9.2 `dashscopeFailureCount`） |

> 指标接入为可选（PRD 4.1），但命名与语义在此冻结，避免后续漂移。  
> **v1.5.1 说明（M3 T3.7）**：上述 `ai_chat_*` 指标由 ai-service `AiChatMetrics` 注册（`ChatService.chat` 统一打点：进入 +1、模型失败 +1、finally 记时延）；质量台 §11.9.2 的 `circuitOpenCount` 直接对 Resilience4j `CircuitBreakerRegistry` 做 OPEN 状态采样，不新增 gauge；`p95LatencyMs` 读取 timer 的客户端 0.95 分位（直方图近似、自启动累计，非严格区间分位）。未新增/修改既有指标语义，仅追加。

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

**已实现 action 清单**：`USER_ACTIVATE`/`USER_FREEZE`/`USER_CANCEL`/`USER_ROLE_CHANGE`（M1.6）、`COURSE_CREATE`/`COURSE_UPDATE`/`COURSE_STATUS`、`ORDER_REFUND`。章节/预览文档/学习行为当前不落审计（学习行为有 `learning_signals` 可追溯），是否需要审计在 M4 硬化阶段评估。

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

> **v1.4（M2）不新增错误码**（错误码只加不删）：内部接口 §11.4–§11.9 复用本表既有 `1001`/`1002`/`3001`/`5001`/`7001`/`7003` 与内部签名 `2010`/`2011`/`2012`；§17.3 既有枚举无新增值（§11.3 健康组件状态为内部接口内联枚举，不进 §17.3）。

---

## 15. 权限矩阵（摘要）

| 接口             | GUEST | STUDENT | TEACHER | OPERATOR | ADMIN | INTERNAL |
| -------------- | ----- | ------- | ------- | -------- | ----- | -------- |
| 注册/登录          | ✅     | -       | -       | -        | -     | -        |
| 课程浏览（列表/详情/预览文档） | ✅     | ✅       | ✅       | ✅        | ✅     | -        |
| 课程 CRUD        | -     | -       | ✅(本人)   | ✅        | ✅     | -        |
| 章节/课时管理（M1.8）   | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| 预览文档上传/删除（M1.6） | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| 文件上传（M1.6）      | -     | ✅(AVATAR) | ✅(全类型)  | ✅        | ✅     | -        |
| 下单/取消/我的订单（D-L-17） | -     | ✅(本人)   | ✅(本人)  | ✅(本人)   | ✅(本人/管理) | -        |
| 支付回调           | -     | -       | -       | -        | -     | ✅        |
| 学习（选课/进度/记录/文档，本人） | -     | ✅       | ✅       | ✅        | ✅     | -        |
| 课程学习概览/学生学习进度（P1） | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| 课程销售统计（M1.8）   | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| AI 答疑          | -     | ✅       | ✅       | ✅        | ✅     | -        |
| RAG 入库/检索      | -     | -       | ✅(本人课程) | ✅        | ✅     | -        |
| FAQ/质量台        | -     | -       | -       | ✅        | ✅     | -        |
| 用户/订单管理        | -     | -       | -       | -        | ✅     | -        |
| 内部 chat/rerank/RAG/FAQ/质量数据（M2，§11） | -     | -       | -       | -        | -     | ✅        |

---

## 16. 契约测试要求

- **单一事实源**：OpenAPI 3.1 文件入仓（`docs/openapi/v1.yaml`），CI 校验 Markdown 与 OpenAPI 一致（字段名、必填、枚举）。**内部接口 `/internal/v1/**`（§11）不进入 OpenAPI**，字段以本文档 §11 为事实源；`docs/openapi/v1.yaml` 当前 **v1.5.1**（v1.4.0 已补 M2 公网 AI/RAG/FAQ paths；v1.5.0 补 M3 公网 `GET /api/v1/recommendations`、`POST /api/v1/recommendations/events`；v1.5.1 补 M3 公网 `GET /api/v1/admin/ai/quality/low-confidence`、`GET /api/v1/admin/ai/quality/metrics`），`OpenApiConsistencyTest` 双向校验保持绿；内部接口不参与一致性校验。
- **每个接口最少用例**：1 正常、1 参数错误（校验 errors[]）、1 权限错误（401/403）。
- **重点接口额外用例**：下单幂等冲突（4001/4003）、支付回调重复（幂等）、AI 降级（7002 → fallback 响应）、内部签名失败（2010/2011）、SSE 正常帧序与 error 帧。
- **学习模块额外用例（v1.2）**：进度重复/乱序上报幂等（只前进不后退）、并发完成只计一次、完成状态服务端推导且不可逆、未开通 3003、选课并发幂等、画像 outbox 重放不重复计数、进度上报限流 429/6001。
- **M1.6/M1.8 回填用例（v1.3）**：资料/角色/密码修改（当前密码、唯一性、改密吊销会话）、预览文档试看权限、章节 CRUD/排序/软删除 `force`（有学习者未 force → 5001）、视频上传类型/大小/魔数、学生学习进度与销量统计的教师归属校验（越权 2002）。
- **M2 内部接口用例（v1.4，见 §11）**：
  - **内部签名（AC-M2-07）**：正确签名通过；错签/时间戳超窗 → `401/2010`；nonce 重放 → `401/2011`；caller 未授权 → `403/2012`；失败不重试。
  - **ingest 幂等/版本（AC-M2-03）**：同 `documentId+contentHash` 二次调用返回同 `taskId`；hash 变化 → `version+1`、旧版 `SUPERSEDED`、检索仅命中新版；`FAILED` 任务 `failCode`/`retryable` 正确。
  - **任务状态**：`PROCESSING → SUCCESS/FAILED` 终态；`GET /internal/v1/rag/ingest/{taskId}` 不存在 → `3001`；`chunkCount/version/updatedAt` 正确。
  - **检索过滤（AC-M2-04）**：跨课程不可见；`onShelfOnly=true` 过滤下架课程；文档删除后 T+1min、课程下架后 T+5min 检索不可返回（§17.4）。
  - **FAQ 兜底（AC-M2-02）**：课程级优先→全局回退；无 FAQ → "未找到可靠内容"；`low_confidence_queries` 落库（`traceId`/`queryHash`/`topSimilarity`/`fallbackType`）；同 query 短时重复命中 Redis 低置信缓存（AC-M2-06）。
  - **业务降级（AC-M2-08）**：ai-service 关闭 → `/api/v1/ai/chat` 返回 `200` + fallback（`AI_BUSY`/热门课程），不抛 `5xx`；traceId 业务→内部接口→日志可串联。
- **M3 推荐用例（v1.5，见 §7/§11.2）**：推荐列表鉴权（401/2001）、scene/limit 参数校验与 >10 收敛、COURSE_DETAIL 缺 courseId 1001、排除已开通/已购/当前课程、无候选返回空数组 + `fallback=true` 不 5xx；LLM 成功重排（ranking 合法）与失败/超时/熔断降级（items 非空、`fallback=true`、`explainAvailable=false`，600ms 预算）；埋点单批 ≤100、scene/event 枚举校验、eventId 幂等（重复 accepted/duplicated 正确、并发同 eventId 只落 1 条）、clientTs 容忍；内部重排参数 1001 与签名 2010/2011/2012。
- **M3 质量台用例（v1.5.1，见 §9/§11.9）**：
  - **公网（业务 MockMvc）**：低置信列表 200（records 字段透传 + 分页）、筛选参数完整转发（from/to/courseId/fallbackType/page/pageSize）、默认分页（1/10）、参数 1001/1002、指标 6 字段 + `note` 口径、granularity 缺省 day、OPERATOR/ADMIN 可查 / TEACHER 403/2002 / 未登录 401/2001、内部不可用 503/7002·7003（不泄露内部细节）。
  - **内部（ai-service 签名 MockMvc + 真实 PG）**：低置信分页/排序 `id DESC`、courseId·fallbackType·from·to 过滤、ISO-8601 与 4 位小数、参数 1001/深翻页 1002、未签名 2010；指标字段与诚实口径（`fallbackCount` 区间计数、计数器增量、`noCitationCount=0`、`circuitOpenCount` 熔断 OPEN 采样、p95 可读、`note` 说明）；`ChatService` 打点（`ai_chat_total` 进入 +1、`ai_chat_dashscope_failure_total` 仅模型失败 +1）；新增查询附 `EXPLAIN`。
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
| EntitlementSource（v1.2） | `FREE`/`PURCHASE`                                             |
| FileBizType（v1.3） | `AVATAR`/`COURSE_COVER`/`COURSE_DOC`/`COURSE_VIDEO`               |

### 17.4 下架/删除同步 SLO

| 场景   | SLO                    | 验证                     |
| ---- | ---------------------- | ---------------------- |
| 课程下架 | T+5 分钟内检索不可返回该课程 chunk | 集成测试：下架 → 检索 → 断言 0 命中 |
| 文档删除 | T+1 分钟内检索不可返回该文档 chunk | 同上                     |
| 文档重入 | T+10 分钟内新版本可检索         | 任务终态 + 检索验证            |

### 17.5 文件上传规范（M1.6 实际交付口径）

| 项            | 规则                                                |
| ------------ | ------------------------------------------------- |
| Content-Type | `multipart/form-data`                             |
| 字段名          | `file` + `bizType`（必填）                              |
| bizType      | `AVATAR`（任意登录用户）；`COURSE_COVER`/`COURSE_DOC`/`COURSE_VIDEO`（TEACHER 本人课程/OPERATOR/ADMIN） |
| 大小上限         | 图片 ≤5MB；文档 ≤20MB；视频 ≤100MB；服务端 multipart 单文件 110MB / 请求体 120MB |
| 类型白名单        | 图片 `jpg/jpeg/png/webp/gif`；文档 `pdf/md/markdown/docx/pptx/txt`；视频 `mp4/webm` |
| 校验           | 扩展名 + **magic number** 双校验（文本类额外拒绝 NUL 字节），返回可信 Content-Type；**WebM 魔数为 EBML 字节 `1A 45 DF A3`（v1.3.1 修复）** |
| 存储路径         | 阿里云 OSS 公共读：`yy/MM/dd/<uuid>.<ext>`，返回 HTTPS 公开直链 |
| 上传方式         | **视频流式上传**：只读取文件头 512 字节做魔数校验，随后以输入流 + contentLength 交给 OSS（v1.3.1 / D-L-21，禁止 100MB 全量读入内存）；图片/文档仍为小文件 byte[] |
| 引用方式         | 预览文档：`POST /courses/{id}/documents` 引用 `fileId`；章节视频：上传后把 URL 写入 `videoUrl` |
| 失败 cleanup   | 上传成功但未被业务引用的文件暂无自动清理任务（M4 评估）                      |
| 安全           | 病毒扫描、视频防盗链/播放鉴权为演进项（M4 硬化）                       |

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
| v1.2 | 2026-12-01 | **新增学习模块（§19）**：选课/开通（幂等）、我的学习、学习详情、章节进度（唯一索引 + 服务端单调合并，天然幂等）、学习记录（eventId 去重）、完成状态（服务端推导、不可逆）、继续学习/教师概览（P1）；同步新增错误码 3003、学习枚举、权限矩阵行、进度限流、幂等语义、学习行为画像与推荐关系；OpenAPI 草案独立入仓（`learning-v1.2-draft.yaml`），实现阶段已合并进 `v1.yaml` 并删除草案 | 增量 |
| v1.3 | 2026-12-02 | **回填 M1.6 + 增量 M1.8**：§3.5 资料/用户名/邮箱/密码修改、§3.7 角色变更、§4.6 课程预览文档与免费试看、§4.7 章节/课时管理（CRUD/排序/软删除 force）、§4.8 课程销售统计、§19.9 学生学习进度（教师端）、§19.10 学习全量文档；同步 §13 审计 action 清单、§15 权限矩阵（含 D-L-17 购买权限）、§16 测试要求、§17.3 枚举（FileBizType/EntitlementSource）、§17.5 文件上传实际口径；学习模块 OpenAPI 草案已合并入 `v1.yaml`（v1.3.0）并删除草案文件 | 回填 + 增量 |
| v1.3.1 | 2026-12-02 | **M1.8 G5 修复轮语义修订（D-L-18～22）**：§4.2 服务端裁剪非试看章节 videoUrl（教师本人/管理员全量，已开通学生走 §19.4）；§4.7.2/§4.7.3 videoUrl ≤1024 + `http(s)` 校验；§4.7.4 排序去重/≤200/批量更新；§4.7.5 章节数统计口径（当前未删除章节，软删不误完成）；§4.8 销量口径（paid=当前 PAID，refunded=REFUNDED）；§17.5 WebM EBML 魔数 + 视频流式上传；§19.2 支付自动开通 REQUIRES_NEW 语义；§19.4 学习详情返回全量 videoUrl 且课程级统计按当前章节；§19.9 学生进度统计口径 + 非法 status 1001。路径/字段/枚举不变（OpenAPI v1.3.1） | 修复修订 |
| v1.4 | 2026-12-02 | **M2 AI 答疑契约增量（内部接口）**：新增 §11.4 文档入库（异步、`documentId+contentHash` 严格幂等、version+1/旧版 SUPERSEDED）、§11.5 入库任务状态、§11.6 检索调试（topK/efSearch/onShelfOnly 过滤）、§11.7 文档删除/课程上下架状态同步（T+1min/T+5min SLO）、§11.8 FAQ（低置信兜底查询：课程级→全局 + 运营维护）、§11.9 质量数据（P1）；§11 新增内部接口通用约定（统一 `200`+§1.2 包裹、`X-Trace-Id`、超时/重试、内部与公网边界），§11.3 健康补充 `postgres.pgvector`/`redis`/`dashscope.configured` 组件字段（只加不删，保留 `pgvector` 兼容字段）；§6.1/§6.2/§6.3、§8.1–§8.5、§9.1–§9.4 增加 **M2 实现状态** 标注（§6.1 非流式 P0 实现、§6.2/§6.3 P1；§8.1–§8.5 P0 内部转发 ai-service；§9.1/§9.2 P1 数据准备、§9.3/§9.4 FAQ P0 子集）；§14 明确不新增错误码；§16 补 M2 内部接口契约测试；§20 原则补"内部接口全部签名"。**无 breaking change**：公网路径/字段/枚举/错误码集合不变；内部接口不进入 OpenAPI；`docs/openapi/v1.yaml` 同步 **v1.4.0**（T2.9 新增公网 `POST /api/v1/ai/chat`，非流式）；T2.4 回填「回退重新激活 / 重启恢复 / 并发自动版本」实现语义（无 breaking） | 增量（内部/公网 AI 答疑） |
| v1.5 | 2026-12-04 | **M3 推荐模块 + 内部重排实现状态回填（T3.0–T3.6）**：§7 新增 M3 实现状态与口径（冷启动 `0.55 tag + 0.25 major + 0.20 hot`、行为相似 `0.5 tagOverlap + 0.3 category + 0.2 tagWeight`、稳定排序、排除已开通/当前/下架、LLM 600ms 预算 + 独立熔断 `aiServiceRecommend`、失败只丢解释不空推荐；`reasonType` 实际只用 RULE_TAG/RULE_HOT/SIMILAR_COURSE，LLM 解释只经 `explainText`）；§7.1 补 limit/scene/courseId 参数口径；§7.2 补 `recommend_events`（V12）eventId 唯一幂等/单批 ≤100/时间容忍/写失败只日志；§11.2 补内部重排实现状态、请求字段（candidates 含 `ruleReason`）、响应字段（`ranking`/`explanation`/`fallback`）与 200 兜底语义、独立 CB `dashscope-rerank`。**无 breaking change**：公网新增 M3 已冻结的 `GET /api/v1/recommendations`、`POST /api/v1/recommendations/events` 实现（路径/字段/枚举不变、未新增错误码）；`docs/openapi/v1.yaml` 同步 **v1.5.0**；内部接口 `/internal/v1/recommend/rerank` 不进入 OpenAPI；质量台/FAQ 运营（§9）由 T3.7/T3.8 后续补充 | 增量（推荐/埋点/内部重排） |
| v1.5.1 | 2026-12-04 | **M3 质量台实现与口径回填（T3.7/T3.8）**：§9.1/§9.2 标注已实现（业务 `AiQualityAdminController` 仅 OPERATOR/ADMIN，鉴权后转发内部 §11.9；不新增「加入 FAQ」接口，复用 M2 §9.3 组合）；§9.1 补响应分页结构与 records 字段口径（按 `id DESC`、`queryPreview` 脱敏截断、`marked` 仍为 P1 未实现）；§9.2 补 **P0 诚实口径表**（`fallbackCount`=`low_confidence_queries` 区间计数；`chatTotal`/`dashscopeFailureCount` 自启动累计计数器；`noCitationCount` 恒 0；`circuitOpenCount` 快照采样；`p95LatencyMs` 直方图近似）与新增 `note` 字段；§11.9.1/§11.9.2 标注 M3 实现并补数据源、错误码与 ISO-8601/深翻页约束；§12.2 追加 `ai_chat_total`、`ai_chat_dashscope_failure_total` 计数器与 `ai_chat_latency_seconds` P95 分位说明（ChatService 打点）；§16 补 M3 质量台契约用例。**无 breaking change**：公网新增 2 条已冻结质量台路径（OpenAPI **v1.5.1**），既有路径/字段/枚举不变，**未新增错误码**；内部 `/internal/v1/quality/**` 不进入 OpenAPI | 增量（质量台） |
| v1.5.2 | 2026-12-04 | **M3 G5 MAJ-01/02 修复轮语义修订**：§7/§7.1 推荐 LLM 解释改为**异步 + Redis 缓存**（主响应不等待 LLM；首次缓存 miss 返回规则 items 且 `explainAvailable=false/fallback=false`；后台异步重排成功后写缓存、同参数后续请求 `explainAvailable=true` + `explainText`；`fallback` 收窄为无候选/空结果兜底；Redis 不可用 fail-open）；§11.2 内部重排补业务侧异步调用语义（有界线程池 + SETNX 防抖 + 异步预算 3000ms + 成功才写缓存）与熔断语义（独立 CB `aiServiceRecommend` 慢调用阈值 **1200ms/50%**、超时/慢调用计入 CB、OPEN 跳过 AI 调用；ai-service `dashscope-rerank` 慢调用阈值由 default 15s 收紧为 **1200ms/50%**，答疑 `dashscope-chat` 保持 15s）。**无 breaking change**：公网/内部字段、枚举、错误码均不变（OpenAPI **v1.5.2** 仅版本与描述更新；推荐路径/响应结构不变） | 修复修订 |

---

## 19. 学习模块（FE-LEARN，v1.2 新增；v1.3 扩展教师端）

> 选课/购课后学习、章节进度、学习记录、完成状态；学习行为写入画像供推荐使用。
> 契约详细规格与数据模型见 `docs/spec/M1.7-learning.md`；教师侧学习管理（章节/试看/视频/学生进度/销量）见 §4.7/§4.8 与 `docs/spec/M1.8-teacher-learning.md`。OpenAPI 已并入 `docs/openapi/v1.yaml`（v1.3.1）。
> **边界**：学习链路**不调用 `ai-service`**，AI 故障不影响学习；推荐只读学习画像（单向依赖）。学习数据仅本人可见（教师端只读学生学习进度见 §19.9）。

### 19.0 模块与实现落位（「模块名 + Impl」命名契约）

> 自 `learning` 模块起，新增模块统一「接口 + 实现」分离：接口 `<模块名>Service`，实现 **`<模块名>ServiceImpl`（模块名 + Impl）**；存量模块不强制重命名。

| 层/角色 | 命名 | 说明 |
| --- | --- | --- |
| 包路径 | `com.campuslearn.learning` | 模块内分层 `controller/service/mapper/entity/dto/vo/converter/domain/api` |
| REST 入口 | `LearningController` | `/api/v1/learning/**`；仅校验与路由，禁止业务逻辑、禁止直接依赖 Mapper |
| Service 接口 | `LearningService` | 模块对外主服务 |
| **Service 实现** | **`LearningServiceImpl`** | 事务边界；返回 VO，不返回 Entity |
| 教师概览（P1） | `CourseLearningOverviewController` / `LearningOverviewService` / `LearningOverviewServiceImpl` | 课程概览 + 学生学习进度（只读） |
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
- **支付成功自动开通（D-L-11 / v1.3.1 D-L-20）**：订单支付成功在事务内发布 `OrderPaidEvent`，learning 侧 AFTER_COMMIT 监听器调用独立 Bean 的 `REQUIRES_NEW` 新事务完成「档案 + `student_count +1` + outbox 信号」原子写，失败不阻塞支付（catch + 日志，订单详情「去学习」兜底）；重复回调幂等。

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

`chapters[]` 字段：`chapterId`、`title`、`sortOrder`、`progressPercent`、`status`、`lastPositionSec`、`lastStudiedAt`、`completedAt`、`videoUrl`、`freePreview`（M1.8 新增后两者）。

```json
{ "code": 0, "message": "OK",
  "data": { "courseId": 20001, "title": "Java 后端实战", "coverUrl": "...",
            "totalChapters": 12, "completedChapters": 3, "progressPercent": 34,
            "status": "IN_PROGRESS", "lastChapterId": 30003,
            "lastStudiedAt": "2026-12-01T10:05:00+08:00", "completedAt": null,
            "chapters": [ { "chapterId": 30001, "title": "第 1 章 环境搭建", "sortOrder": 1,
                            "progressPercent": 100, "status": "COMPLETED", "lastPositionSec": 0,
                            "lastStudiedAt": "2026-12-01T10:02:00+08:00",
                            "completedAt": "2026-12-01T10:02:00+08:00",
                            "videoUrl": "https://.../yy/MM/dd/<uuid>.mp4", "freePreview": true } ] },
  "traceId": "..." }
```

**规则**：未开通 → 3003；课程不存在 → 3001；已开通的下架课程仍可读（权益优先）；`chapters[]` 返回**全量章节 videoUrl**（含非试看章节，与 §4.2 公开详情裁剪互补，D-L-18）。

**统计口径（v1.3.1 / D-L-19）**：`totalChapters` = 当前未删除章节数；`completedChapters` = 当前未删除章节中已完成数；`progressPercent` = 当前章节进度之和 / 当前章节数（四舍五入，上限 100）。已完成档案保持 `COMPLETED`/100 不降级；章节新增/软删除后由服务端按课程重算快照，软删除不会把非完成档案误置 `COMPLETED`。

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

### 19.9 学生学习进度（教师端）`GET /api/v1/courses/{courseId}/learning/students`（LEARN-09，M1.8，TEACHER 本人课程/OPERATOR/ADMIN）

**Query**：`status`（`ALL` 默认 / `NOT_STARTED` / `IN_PROGRESS` / `COMPLETED`）、`page`/`pageSize`。

**响应 200**：分页 `{ records: [ { userId, nickname, status, progressPercent, completedChapters, totalChapters, lastStudiedAt, enrolledAt } ], page, pageSize, total, totalPages }`

**规则**：只读；教师仅本人课程（越权 → 2002）；昵称批量补齐（禁止 N+1）；只返回该课程已开通学习的学生。`totalChapters/completedChapters/progressPercent` 按**当前未删除章节**统计（D-L-19，一次聚合查询，禁止 N+1）；已完成档案保持 `COMPLETED`；软删除不触发误完成。`status` 传非法值 → **400/1001**（v1.3.1 修复，不再 500/7001）。

**错误**：`1001`（含非法 status）/`1002`/`2001`/`2002`/`3001`。

**分页性能**：按 `(course_id, last_studied_at DESC, id DESC)` 走 `idx_learning_enrollments_course_studied`（V9 迁移，消除 filesort；EXPLAIN 证据见 `docs/evidence/self-M1.8-fix.md`）。

### 19.10 学习全量文档（已开通）`GET /api/v1/learning/courses/{courseId}/documents`（LEARN-10，M1.8，登录用户本人且已开通）

**响应 200**：`[{ documentId, fileId, title, url, contentType, sizeBytes, sortOrder, freePreview }]`（按 `sortOrder, id` 升序）。

**规则**：需已开通学习（未开通 → 3003）；返回**全部**课程文档（含非试看）；与 §4.6.2 公开列表（游客/未开通仅试看）互补。下架课程已开通仍可读（权益优先）。

**错误**：`2001`/`3001`/`3003`。

### 19.11 学习行为画像与推荐（内部契约，非公网接口）

| 项 | 约定 |
| --- | --- |
| 信号产生 | 学习写事务内写 `learning_signals`（outbox）；信号类型 `ENROLL`/`CHAPTER_START`/`CHAPTER_PROGRESS`/`CHAPTER_COMPLETE`/`COURSE_COMPLETE` |
| 聚合 | 事务提交后异步聚合 `user_learning_profiles`（最近课程 ≤20 / 标签权重 / 累计学习秒数 / 完成课程数）；按 `id` 游标 at-least-once、幂等可重放 |
| 读取方 | M3 推荐通过 `LearningProfileApi.profileOf(userId)` 只读；冷启动返回空画像，走 REC-01 规则回退 |
| 约束 | 学习链路不调用推荐/`ai-service`；画像失败不回滚学习；画像不存手机号/邮箱等敏感字段；LLM 仍只做 Top-5 重排解释（REC-03） |

### 19.12 版本与实现说明

- v1.2 相对 v1.1 为**纯增量**：新增路径、错误码 3003、枚举（只加值）、权限矩阵行、限流行、幂等语义；不修改既有字段/枚举/错误码含义。
- v1.3 为**文档回填 + 增量**：§3.5/§3.7/§4.6/§4.7/§4.8/§19.9/§19.10 与 §17.5 按 M1.6/M1.8 实际交付更新；除 §4.6 替换未实现的占位语义外，不破坏已发布契约。
- v1.3.1 为 **M1.8 G5 修复轮语义修订**（D-L-18～22）：§4.2 视频直链裁剪、§4.7 章节校验/统计口径、§4.8 销量口径、§17.5 webm 魔数 + 视频流式上传、§19.2 自动开通 REQUIRES_NEW、§19.4/§19.9 章节统计口径；路径/字段/枚举/错误码集合不变，OpenAPI 升至 v1.3.1。
- **OpenAPI**：学习模块草案已合并入 `docs/openapi/v1.yaml`（v1.3.1）并通过 `OpenApiConsistencyTest`；草案文件已删除。
- 数据模型与 Flyway 迁移见 `docs/spec/M1.7-learning.md` §6（`V7__learning.sql`）与 `docs/spec/M1.8-teacher-learning.md` §3（`V8__teacher_learning_management.sql`、修复轮 `V9__learning_students_paging_index.sql`）。

---

## 20. 一句话冻结原则

**业务闭环可用且不被 AI 拖垮；学习闭环可追溯、进度幂等、完成不可逆且不依赖 AI；AI 答疑有检索、有引用、有阈值、有兜底，且内部接口全部签名（RAG/FAQ/质量数据仅业务单体可调、不暴露公网）；每个失败路径都有确定响应、每个内部调用都有签名、每个异步任务都有终态、每个 breaking change 都有版本与公告。**





