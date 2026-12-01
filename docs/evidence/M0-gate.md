# M0 门禁记录（G6）— 待人类发布审批（G7）

> Lead 按 `docs/01-process.md` §4 门禁清单逐项判定。证据只认文件，不认自述。
> 代码基线：`master` @ `3e445e7`（12 个提交，60 tests）；本文件所在提交为门禁文档提交，**不含代码改动**。

## 1. 机械门禁清单

| # | 门禁项 | 判定 | 证据 |
| --- | --- | --- | --- |
| 1 | `./mvnw clean compile` 通过 | ✅ | `M0-verification.md` R3.1（exit 0，17 源文件） |
| 2 | `./mvnw test` 通过 | ✅ | R3.1；**15 类 / 60 tests / 0 fail / 0 error / 0 skip** |
| 3 | `./mvnw verify` 通过 | ✅ | R3.1（exit 0，无 `-DskipTests`） |
| 4 | `./mvnw clean package` 产物存在 | ✅ | R3.1，jar 24,303,704 B，202 entries / 40 libs / 0 测试类 |
| 5 | ai-service 独立构建 | N/A | M2 才引入（D-M0-01） |
| 6 | 新增 public 方法有测试 | ⚠️ 1 项例外 | `handleBindException` 在当前 Spring 版本零执行（R3-O-1），已登记 D-M0-10 ⑥，转 M1 T1.0 删除或补直调单测 |
| 7 | 事务/并发/SQL/降级集成测试 | N/A | M0 无事务/SQL/AI |
| 8 | 新增 SQL 附 EXPLAIN | N/A | M0 无 SQL |
| 9 | 红线自查 RED-01～07 | ✅ 未触碰 | 见 `M0-core.md` §6；R3.5 扫描无 `javax.`/BeanUtils/空 catch/硬编码密钥/skipTests |
| 10 | 无 `-DskipTests` | ✅ | R3.5 全仓扫描，仅文档中的"禁止"说明命中 |
| 11 | 无硬编码密钥、`.env.local` 未跟踪 | ✅ | R3.5；`git check-ignore` 命中 `.gitignore:16` |
| 12 | `git status` 干净 | ✅（提交后） | 本提交即门禁文档提交；此前 R3 前后均干净 |
| 13 | 未验证项显式登记 | ✅ | 见 §3 与 D-M0-10 |
| 14 | 测试覆盖审计结论 | ✅ | G5 R3：B-1 闭环（M0 可达范围）、B-2 部分闭环（残余三处登记）、无新增代码阻断 |

## 2. 自动化测试与审查结论

| 项 | 结论 | 位置 |
| --- | --- | --- |
| G4 Round 1 | PASS（43 tests，基线 c888dd7..24263f3） | `M0-verification.md` Round 1 |
| G4 Round 2 | PASS（53 tests，基线 a14396e） | Round 2 |
| G4 Round 3 | **PASS（60 tests，基线 3e445e7）** | Round 3；含真实 Tomcat 复核（未知路径 3001、`/error` 7001、405、406 空体、traceId 头体一致） |
| G5 Round 1 | 阻断 2 / 建议 14 | `M0-review.md` §1–8 |
| G5 Round 2 | B-1/B-2 部分闭环 | §9 |
| G5 Round 3 | **B-1 闭环（M0 可达范围）、B-2 部分闭环（残余登记）、无新增代码阻断** | §10；建议"人类接受 D-M0-10 残余后通过" |

## 3. 残余与红色门禁项（人类审批时须确认）

| 编号 | 内容 | 级别 | 处置 |
| --- | --- | --- | --- |
| 红色门禁 | **Testcontainers 全链路未执行**（无 Docker）；`verify` 仅跑单测 | 高（交付基线） | 显式登记，**Docker 就绪后必须补跑并回填证据**；M1 起生效 |
| D-M0-10 R-1 | 真实容器/过滤器 ERROR dispatch 端到端未构造；`UnifiedErrorController` 缺 422 映射、405 状态口径待对齐 | 中 | M1 T1.0 ④ |
| D-M0-10 R-2 | `MaxUploadSizeExceededException`/`MultipartException`/`MissingPathVariable`/`MissingRequestCookie`/`ErrorResponseException`/`AsyncRequestTimeout` 未处理（M1 上传必经） | 中 | M1 T1.0 ⑤ |
| D-M0-10 R-3 | 时间守卫 ArchUnit 空集、四包外类型、`LocalDateTime`/`Instant` 序列化断言缺失（须等首个真实 DTO） | 中 | M1 T1.0 ② |
| D-M0-10 R-4 | 错误响应内容协商边界（`Accept` 不可满足时）未测 | 低 | M1 T1.0/T1.21 |
| D-M0-10 R-5 | HMVE 嵌套字段路径、`MissingServletRequestPart` 零测试、406 空体/traceId 断言、`bind` 脱敏断言真空 | 低 | M1 T1.0 ⑦ |
| R3-O-1 | `BindException` 处理器当前不可达（行为已由 MANVE 分支满足）；**不满足"新增 public 方法必须有单测"** | 低 | M1 T1.0 ⑥：删除或补直调单测 |
| R3-O-3/O-5 | `handleTypeMismatch`/`handleUnreadableBody` 无直接用例；路径参数 `field=id`、406 空体断言强度 | 低 | M1 T1.0 ⑦ |

## 4. 人类发布审批（G7，唯一发布门禁）

请勾选其一：

- ☑ **批准发布 M0**，同时**接受 D-M0-10 残余转 M1 T1.0**（含 R3-O-1 的 public 方法测试例外、Testcontainers 红色门禁）
- ☐ **不批准**，要求先处理指定项：______________________

审批人 / 日期：用户 / 2026-11-30　　备注：用户回复"全部批准：M0 发布 + M1 后端 + 前端"；RED-04 D-M1-03 另行批准。

> 说明：本记录不替人类做发布决定；Lead 已把"是否通过"的证据算好并贴在 §1～§3。

