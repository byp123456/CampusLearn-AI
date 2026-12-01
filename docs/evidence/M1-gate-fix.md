# M1 / M1.6 门禁修复记录（G5 BLOCK → 修复 → 待 G4/G5 复跑）

> 触发：G5 独立审查（`docs/reviews/M1-review.md`）结论 **BLOCK**（9 阻塞 + 10 重要）；G4 独立验证（`docs/evidence/M1-verification.md`）结论 **FAIL**（F-01）。
> 本文件记录修复内容与本地复验证据；**最终判定以修复提交后 G4/G5 全量复跑为准**。

## 1. 阻塞项修复

| 编号 | 问题 | 修复 | 本地复验 |
| --- | --- | --- | --- |
| F-01 / S-01 | `@PreAuthorize` 拒绝落 500/7001 | `GlobalExceptionHandler` 新增 `AccessDeniedException` → **403/2002**；`DuplicateKeyException` → 409/4001；`MaxUploadSizeExceededException` → 413/1001；新增 probe 单测 | 学生访问 `/admin/users/{id}/role`、`/admin/orders`、`/admin/audit-logs`、`POST /courses`（合法体）均 **403/2002** |
| F-02 | `POST /courses` 返回 200 | `@ResponseStatus(CREATED)` | 教师建课 **201** |
| O-06 | 并发重名 → 500 | 全局 `DuplicateKeyException` → 409/4001 | 契约测试覆盖 |
| S-04 | 上传 >20MB → 500 | `MaxUploadSizeExceededException` → 413/1001 | 契约测试覆盖 |
| R-01 | OrderTxService 零测试 | 新增 `OrderTxServiceTest`（9 用例：金额不一致/非法流转/回调幂等/取消越权/过期条件更新/退款状态机/退款审计同事务/下单快照） | 全绿 |
| R-02 | Testcontainers 声明与实际不符 | 文档纠偏（`docs/00-environment.md`、`docs/decisions.md` D-01）：明确**尚未引入**，列为发布前红色门禁项 | 文档已改 |
| R-03 | 契约测试矩阵缺失 | 新增 `ContractApiTest`（10 用例：注册校验/登录失败/分页上限/资源不存在/缺幂等头/回调验签/未登录上传/匿名管理端 403/审计 403/traceId） | 全绿 |
| R-04 | OpenAPI 缺失 | 新增 `docs/openapi/v1.yaml` + `OpenApiConsistencyTest`（控制器路由 ↔ yaml 双向一致性） | 全绿 |
| G-01 | 决策台账缺失 | `docs/decisions.md` 补齐 D-M1-11..17、M1.6 D-M1-18..22，并修正章节编号 | 已补 |
| G-02 | G4 未执行 | G4 已完成（FAIL）；修复后需**全量复跑** | 待复跑 |

## 2. 重要项（Major）修复

| 编号 | 问题 | 修复 |
| --- | --- | --- |
| T-01 | Redis 调用在 DB 事务内（会话吊销/缓存失效） | 新增 `AfterCommitRunner`：无事务立即执行，有事务注册 `afterCommit`；用于 `UserService`/`UserAdminService`/`CourseCommandService` |
| T-02 | 退款审计不在同事务 | 审计移入 `OrderTxService.refund`（与状态更新同事务）；`RefundService` 只做校验编排 |
| O-02 | 幂等键未绑定用户 | `findReplay(key, hash, userId)` 校验记录 owner，跨用户重放 **4003** |
| O-03 | 幂等记录无清理 | 新增 `IdempotencyPurgeJob`（每日 03:30 清理 24h 过期记录） |
| O-04 | 回调缺 orderNo/paymentNo 一致性 | 已存在 payment 的 orderNo 不匹配 → 5001 |
| S-02 | X-Forwarded-For 可伪造 | `RequestInfo` 默认**不信任** XFF；仅 `app.network.trust-forwarded-for=true`（可信代理）时使用；补伪造测试 |
| S-03 | 上传仅扩展名校验 | 魔数校验：PNG/JPEG/GIF/WEBP/PDF/ZIP(docx/pptx)/文本；Content-Type 由服务端推断；伪造内容 **1001** |
| S-05 | 角色分配未限制 GUEST/INTERNAL | 目标角色仅允许 STUDENT/TEACHER/OPERATOR/ADMIN，否则 1001 |
| D-01 | 课程文档列表无上限 | `LIMIT 100` |
| D-02 | EXPLAIN 口径与 SQL 不一致 | 重新生成 `docs/evidence/M1-explain.md`（14 条实际 SQL，含 V6 新表；修正审计/用户列表结论） |

## 3. 本地复验命令与结果

- `.\mvnw.cmd clean test`：**43 测试类 / 201 tests / 0 fail / 0 skip**
- `.\mvnw.cmd clean package`：BUILD SUCCESS
- 真实 HTTP 复验（本地 profile :18092/:18093，真实 MySQL/Redis/OSS）：
  - 教师建课 **201**（F-02）
  - 学生匿名访问管理端接口 **403/2002**；学生建课（合法体）**403/2002**（F-01）
  - 伪造 PNG（文本内容）**400/1001**；真实 PNG 上传成功且 URL 为 OSS 公网直链（S-03）
  - 幂等键跨用户重放 **409/4003**（O-02）

## 4. 待复跑

- G4：修复提交后全量重跑（后端 4 命令 + 前端 3 命令 + 87 项 E2E）。
- G5：复审修复 diff（重点：异常映射/事务边界/幂等 owner/文件魔数/OpenAPI 一致性）。
- 红色门禁：Testcontainers（Docker）、Redis 7.x、浏览器 E2E —— 显式登记，不阻塞功能门禁但需人类知悉。
