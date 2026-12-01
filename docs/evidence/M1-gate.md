# M1 / M1.5 / M1.6 门禁记录（G6）— 待人类发布审批（G7）

> Lead 按 `docs/01-process.md` §4 门禁清单逐项判定。证据只认文件，不认自述。
> 代码基线：`master` @ `5a66401`（G5 Round2 修复提交）；本门禁文档提交仅含 N-20 nit（移除未使用 import）+ 证据入库，无功能改动。
> 范围：M1 业务闭环（认证/用户/课程/订单/支付/退款/审计/限流）、M1.5 前端（F1–F9）、M1.6（个人资料/角色权限/OSS 上传/课程文档）。

## 1. 机械门禁清单

| # | 门禁项 | 判定 | 证据 |
| --- | --- | --- | --- |
| 1 | `./mvnw clean compile` 通过 | ✅ | G4 Round 3：exit 0 |
| 2 | `./mvnw test` 通过 | ✅ | G4 Round 3：**43 类 / 202 tests / 0 fail / 0 error / 0 skip**（Lead 提交前复跑一致） |
| 3 | `./mvnw verify` 通过 | ✅ | G4 Round 3：exit 0（202 tests；Testcontainers 未引入见红色门禁 R-5） |
| 4 | `./mvnw clean package` 产物存在 | ✅ | G4 Round 3：jar 62,789,511 B |
| 5 | 前端 `type-check/test/build` | ✅ | G4 Round 3：36 文件 / **233 tests**；dist 74 文件 / 880,971 B / gzip 299,169 B；**0 个 mock-pay**（前端零改动） |
| 6 | 新增 public 方法有测试 | ✅（抽样） | OrderTxServiceTest 9 例、FileService/StorageKeyGenerator/CourseDocument/AuditQueryService/Idempotency 等单测、ContractApiTest 10 例；契约矩阵抽样为 G7 接受项 A-2 |
| 7 | 事务/并发/SQL 集成测试 | ⚠️ 部分 | 单测 + 真实 HTTP E2E（幂等/唯一索引/回调/退款/N-01 缓存专项 9 项）；Testcontainers 未引入（A-1） |
| 8 | 新增/修改 SQL 附 EXPLAIN | ✅ | `docs/evidence/M1-explain.md`（14 条实际 SQL，G4 复核；G4 R-2 措辞已修） |
| 9 | 红线自查 RED-01～07 | ✅ | 无禁用组件；Redis 副作用提交后执行；RED-04 经 D-M1-03 批准；无 `-DskipTests`；密钥仅环境变量 |
| 10 | 无硬编码密钥 | ✅ | G4 Round 2/3 扫描；OSS 凭据来自用户环境变量 |
| 11 | `git status` 干净 | ✅（本提交后） | 证据/门禁文档入库 |
| 12 | 未验证项显式登记 | ✅ | 见 §3（A-1～A-6 / R-5/R-6） |

## 2. 独立验证与审查结论

| 项 | 结论 | 位置 |
| --- | --- | --- |
| G4 Round 1 | **FAIL**（F-01 权限拒绝 500/7001 等） | `docs/evidence/M1-verification.md` |
| G4 Round 2 | PASS WITH RISKS（201 tests，94 项 E2E 有效全通过） | 同上 |
| **G4 Round 3（最终）** | **PASS WITH RISKS**：**202 tests**；N-01 陈旧缓存专项 9 项 PASS、N-03 上传 400/1001 PASS；F-01/F-02/幂等/OSS/限流/退款回归 PASS；无阻塞 | `docs/evidence/M1-verification.md`（复验轮次 3） |
| G5 Round 1 | **BLOCK**（9 blocking + 10 major） | `docs/reviews/M1-review.md`（轮次 1） |
| G5 Round 2 | BLOCK（窄口径）：N-01 代码回归 + N-03 契约裁定 + N-11 留痕 | 同上（轮次 2） |
| **G5 Round 3（最终）** | **APPROVE WITH FINDINGS**：N-01/N-03/N-11 全部核验通过；**无代码 blocking**；仅剩需人类接受项 A-1～A-6 | 同上（轮次 3） |

## 3. G7 需人类接受的发现（勾选项对应）

| 编号 | 内容 | 级别 | G7 处置 |
| --- | --- | --- | --- |
| A-1 | 红色门禁：Testcontainers 未引入（D-01/无 Docker）、Redis 3.2.100（D-04，基线 7.x）、浏览器真实 E2E 未执行 | 高（交付基线） | 接受并在 M4 前补跑/升级（R-5） |
| A-2 | 契约覆盖深度：矩阵 10 例抽样（23 paths 三例未全覆盖）、无真实安全链契约测试、OpenAPI 3.1.0 缺完整 schema/状态码深度与 swagger-parser 校验 | 中 | 接受登记 M4 补齐（R-8 / G5 N-04/N-05） |
| A-3 | 决策追认：`decisions.md` D-M1-11..22 为编码/修复期自我登记 | 低 | G7 追认（N-11） |
| A-4 | 未覆盖 E2E：过期关单定时、强制下架、文档删除、5/20MB 逐档边界、DOCX/PPTX、并发竞争 | 低 | 接受登记（R-6） |
| A-5 | 数据/发布检查：dev 库含 E2E 测试数据需清理/重建重跑种子；泄露密钥轮换；交付包重新生成 | 中 | 发布前由用户决定执行（R-7） |
| A-6 | 证据入库：G4 Round3 报告、G5 Round3 审查、本门禁记录随本提交入库（N-19） | 低 | 本提交完成 |

## 4. 人类发布审批（G7，唯一发布门禁）

请勾选其一：

- ☑ **批准发布 M1 / M1.5 / M1.6**，同时接受 A-1～A-6（含 Testcontainers/Redis 7.x/浏览器 E2E 延后、契约深度抽样、决策追认、未覆盖 E2E 登记、发布前数据清理/密钥轮换/交付包重生成）
- ☐ **不批准**，要求先处理指定项：______________________

审批人 / 日期：用户 / 2026-12-01　　备注：用户在对话中确认"批准发布 M1/M1.5/M1.6"，接受 A-1～A-6。

> 说明：本记录不替人类做发布决定；Lead 已把"是否通过"的证据算好并贴在 §1～§3。
## 5. 发布执行记录（2026-12-01，G7 批准后）

| 项 | 结果 |
| --- | --- |
| 开发库清理 | 删除 E2E 测试账号与订单/支付/历史/幂等/上传文件；最终 users=3（admin_dev/teacher_dev/test）、courses=6（种子）、orders=0、files=0、course_documents=0；课程 version 归零 |
| Redis 限流键 | 清理 ate:* |
| 支付回调密钥 | 已轮换（.env.local，未入库；服务重启后生效） |
| 交付包 | delivery/CampusLearn-AI-M1-20261201.zip（0.71MB，SHA-256 $sha），不含 .env.local/node_modules/target/delivery |
| 待用户执行 | MySQL 应用账号密码轮换（需管理员权限）、开发账号口令轮换（需同步更新 users 表 BCrypt 哈希） |
