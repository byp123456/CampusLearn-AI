# M1 / M1.5 / M1.6 门禁记录（G6）— 待人类发布审批（G7）

> Lead 按 `docs/01-process.md` §4 门禁清单逐项判定。证据只认文件，不认自述。
> 代码基线：`master` @ `2320cc6`（门禁修复提交）；G4/G5 复验基于该提交，文档修正见 `4bc549f`。
> 范围：M1 业务闭环（认证/用户/课程/订单/支付/退款/审计/限流）、M1.5 前端（F1–F9）、M1.6（个人资料/角色权限/OSS 上传/课程文档）。

## 1. 机械门禁清单

| # | 门禁项 | 判定 | 证据 |
| --- | --- | --- | --- |
| 1 | `./mvnw clean compile` 通过 | ✅ | G4 Round 2：exit 0（10.6s） |
| 2 | `./mvnw test` 通过 | ✅ | G4 Round 2：**43 类 / 201 tests / 0 fail / 0 error / 0 skip** |
| 3 | `./mvnw verify` 通过 | ✅ | G4 Round 2：exit 0（201 tests；Testcontainers 未引入，见红色门禁） |
| 4 | `./mvnw clean package` 产物存在 | ✅ | G4 Round 2：BUILD SUCCESS，jar 62,789,502 B |
| 5 | 前端 `type-check/test/build` | ✅ | G4 Round 2：36 文件 / **233 tests**；dist gzip 299,169 B；**0 个 mock-pay** |
| 6 | 新增 public 方法有测试 | ✅（抽样） | 新增 FileService/StorageKeyGenerator/CourseDocumentService/OrderTxService/AuditQueryService 等单测；`ContractApiTest` 10 例；G5 R-3 指出契约矩阵为抽样（残余风险） |
| 7 | 事务/并发/SQL 集成测试 | ⚠️ 部分 | 单测覆盖订单事务路径（OrderTxServiceTest 9 例）+ 真实 HTTP E2E（幂等/唯一索引/回调/退款）；**Testcontainers 未引入**（红色门禁 R-5） |
| 8 | 新增/修改 SQL 附 EXPLAIN | ✅ | `docs/evidence/M1-explain.md`（14 条实际 SQL，G4 复核索引一致；G4 R-2 措辞已修） |
| 9 | 红线自查 RED-01～07 | ✅ | 无 Nacos/Gateway/Feign/Sentinel/Seata；无 ai-service 连业务库；RED-04 经 D-M1-03 批准；无 `-DskipTests`；密钥仅环境变量；无 synchronized 包裹远程调用 |
| 10 | 无硬编码密钥 | ✅ | G4 Round 2 扫描；OSS 凭据来自用户环境变量，未入库/未提交 |
| 11 | `git status` 干净 | ✅（文档提交后） | 门禁文档提交 |
| 12 | 未验证项显式登记 | ✅ | 见 §3 R-5/R-6 |

## 2. 独立验证与审查结论

| 项 | 结论 | 位置 |
| --- | --- | --- |
| **G4 Round 1** | **FAIL**：F-01（`@PreAuthorize` 拒绝→500/7001）等 | `docs/evidence/M1-verification.md` Round 1（375 行版本已覆盖为 Round 2） |
| **G4 Round 2** | **PASS WITH RISKS**：94 项 E2E 有效全通过；F-01 7/7 越权→403/2002、F-02 建课 201、上传/幂等/限流/OSS 全通过；无阻塞 | `docs/evidence/M1-verification.md` Round 2 |
| G5 Round 1 | **BLOCK**：9 blocking + 10 major | `docs/reviews/M1-review.md`（首轮） |
| **G5 Round 2** | **BLOCK（窄口径）**：上轮 9 blocking 均实质推进；新发现唯一代码回归 **N-01**（写接口返回陈旧缓存）+ 契约裁定项（N-03 413 vs 400、R-03/R-04 OpenAPI 深度、N-11 留痕） | `docs/reviews/M1-review.md`（复审轮次 2） |
| **G5 Round 2 后修复** | N-01：新增 `detailFresh` 绕过缓存用于写接口响应 + 回归测试；N-03：上传超限改为 **400/1001**（与 §14 对齐）；N-11：D-M1-21 措辞与 D-M1-08 对齐；G4 R-1..R-4 已修 | 待 G5 Round 3 复核 |

## 3. 残余风险与红色门禁项（人类审批时须确认）

| 编号 | 内容 | 级别 | 处置 |
| --- | --- | --- | --- |
| 红色门禁 R-5a | **Testcontainers 未引入/未执行**（无 Docker；D-01） | 高（交付基线） | 显式登记：Docker 就绪后新增容器化测试并补跑 `./mvnw verify` 回填证据 |
| 红色门禁 R-5b | **Redis 3.2.100**（交付基线 Redis 7.x，D-04） | 中 | 已批准例外；M4 前必须用 7.x 补跑 |
| 红色门禁 R-5c | **浏览器 E2E 未执行**（组件挂载冒烟替代） | 中 | 显式登记；发布前建议人工浏览关键路径 |
| R-6 | 未 E2E 覆盖：过期关单定时、注册限流、强制下架、文档删除、5/20MB 逐档边界、DOCX/PPTX、并发竞争 | 低 | 单测/契约测试部分覆盖；登记后续补测 |
| R-7 | 开发库为共享数据（用户 15/课程 9/订单 14），含 E2E 测试账号 | 中 | 发布前清理/重建干净库并重跑种子与 E2E |
| R-8 | 契约矩阵为抽样（10/23 paths 三例矩阵未全覆盖；OpenAPI 3.1 缺完整 schema/状态码深度校验） | 低 | **G7 需明确接受**（G5 N-04/N-05）：路由一致性已机械校验（`OpenApiConsistencyTest`），深度 schema 校验登记 M4 补齐 |
| N-11 | decisions 台账中 D-M1-11..22 为编码阶段自我登记（用户此前已就 M1/RED-04/M1.6 范围批准） | 低 | **G7 需确认追认**；D-M1-21 措辞已与 D-M1-08 对齐 |
| 发布检查 | 泄露密钥轮换（DB 密码/支付密钥/开发账号口令）、交付包重生成 | 中 | Lead 已提醒；由用户在发布前决定执行时机 |

## 4. 人类发布审批（G7，唯一发布门禁）

请勾选其一：

- ☐ **批准发布 M1/M1.5/M1.6**，同时接受：R-5 红色门禁（Testcontainers/Redis 7.x/浏览器 E2E 延后补跑）、R-6 未覆盖项、R-7 开发库清理与密钥轮换在发布前执行
- ☐ **不批准**，要求先处理指定项：______________________

审批人 / 日期：________________

> 说明：本记录不替人类做发布决定；Lead 已把"是否通过"的证据算好并贴在 §1～§3。

