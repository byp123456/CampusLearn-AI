# M0 底座 — 独立验证证据（G4 门禁）

> 本文件由**独立验证 Agent** 在干净 shell 中独立重跑生成，不采信编码 Agent 的 `docs/evidence/self-M0.md` 结论（该文件仅作对照）。
> 验证口径：`docs/spec/M0-core.md` §5（AC-M0-01～14）、`docs/plan/M0-tdd.md`（T0.1～T0.9）、`AGENTS.md` §7 验证命令与 §5 编码纪律。

- 执行时间：2026-11-30 19:00:43 ～ 19:04（Asia/Shanghai，UTC+08:00）；构建窗口 19:00:43–19:02:01
- 执行人：独立验证 Agent（G4）
- 工作区：`C:\Users\byp\Desktop\CampusLearn AI`
- 代码基线：`master` @ `24263f33bbd09a2983afd3306c2c72cd96b7fe47`（`[AI] test: enforce module boundaries via archunit`），共 7 个提交
- 环境注入：`. .\scripts\mvn-env.ps1`（每条命令使用独立 pwsh 进程，均重新注入）

## 0. 环境事实

| 项 | 实测值 |
| --- | --- |
| JDK | Oracle JDK **21.0.12.1 LTS**；`JAVA_HOME=D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1` |
| Maven | **3.9.9**（Maven Wrapper，`distributionType=bin`）；Maven home 位于工作区 `.mvn-home\wrapper\dists\...` |
| Git | 2.56.0.windows.2 |
| OS | Windows 11 `10.0.22631.0`；PowerShell 7.5.5 |
| Docker | **未安装**：`docker --version` → `The term 'docker' is not recognized as a name of a cmdlet...` |
| 本地仓库 | `C:\Users\byp\Desktop\CAMPUS~1\.m2repo`（工作区短路径，规避空格） |
| 环境偏差 | **无新增偏差**：脚本设置的 `JAVA_HOME` / `MAVEN_USER_HOME` / `MAVEN_OPTS` 与 `docs/00-environment.md` §1.2 完全一致；另确认 wrapper 为 `bin` 版、测试侧 `mockito-extensions/org.mockito.plugins.MockMaker` 内容为 `mock-maker-subclass`，均与 §1.2 记录一致 |

`.\mvnw.cmd -v`（exit code 0）关键回显：

```text
Apache Maven 3.9.9 (8e8579a9e76f7d015ee5ec7bfcdc97d260186937)
Maven home: C:\Users\byp\Desktop\CAMPUS~1\.mvn-home\wrapper\dists\apache-maven-3.9.9-bin\33b4b2b4\apache-maven-3.9.9
Java version: 21.0.12.1, vendor: Oracle Corporation, runtime: D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1
Default locale: zh_CN, platform encoding: UTF-8
OS name: "windows 11", version: "10.0", arch: "amd64", family: "windows"
```

`java -version`（exit code 0）：`java version "21.0.12.1" 2026-08-18 LTS`。

---

## 1. 命令证据

> 顺序按 `docs/plan/M0-tdd.md` §4：`clean compile` → `test` → `verify` → `clean package`。以下命令均在项目根目录执行。

### 1.1 `.\mvnw.cmd clean compile`

- **exit code：0**
- 关键回显：

```text
[INFO] Compiling 15 source files with javac [debug parameters release 21] to target\classes
[INFO] CampusLearn AI ..................................... SUCCESS [  0.139 s]
[INFO] campuslearn-core ................................... SUCCESS [  3.638 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  4.176 s
[INFO] Finished at: 2026-11-30T19:01:10+08:00
```

- 说明：javac 输出一条“注解处理器未显式声明”的警告（控制台中文乱码），非错误，不影响 `BUILD SUCCESS`。

### 1.2 `.\mvnw.cmd test`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 43, Failures: 0, Errors: 0, Skipped: 0
[INFO] CampusLearn AI ..................................... SUCCESS [  0.001 s]
[INFO] campuslearn-core ................................... SUCCESS [ 11.895 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  12.314 s
[INFO] Finished at: 2026-11-30T19:01:27+08:00
```

- 14 个测试类逐类计数见 §2；surefire `.txt` 报告 14 个，时间戳为本次运行（19:01:55 起）。
- 日志中的 `ERROR ... unhandled exception, traceId=...` 是“未知异常 → 7001”用例的**预期**日志，不是测试失败。

### 1.3 `.\mvnw.cmd verify`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 43, Failures: 0, Errors: 0, Skipped: 0
[INFO] CampusLearn AI ..................................... SUCCESS [  0.007 s]
[INFO] campuslearn-core ................................... SUCCESS [  9.767 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  10.149 s
[INFO] Finished at: 2026-11-30T19:01:42+08:00
```

- 无 Testcontainers/failsafe 集成测试执行（M0 无此类测试，D-M0-04）；命令中无 `-DskipTests`（见 §3）。
- `verify` 的 `repackage` 步骤将可执行 jar 重新打包（见 §1.4）。

### 1.4 `.\mvnw.cmd clean package`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 43, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] --- spring-boot:3.3.13:repackage (repackage) @ campuslearn-core ---
[INFO] Replacing main artifact ...campuslearn-core-0.1.0-SNAPSHOT.jar with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] The original artifact has been renamed to ...campuslearn-core-0.1.0-SNAPSHOT.jar.original
[INFO] CampusLearn AI ..................................... SUCCESS [  0.134 s]
[INFO] campuslearn-core ................................... SUCCESS [ 13.283 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  13.787 s
[INFO] Finished at: 2026-11-30T19:02:01+08:00
```

### 1.5 产物检查（`campuslearn-core/target/*.jar`）

| 产物 | 字节 | 换算 | 时间 |
| --- | ---: | ---: | --- |
| `campuslearn-core-0.1.0-SNAPSHOT.jar` | 24,298,332 | 23.17 MiB | 2026-11-30 19:02:01 |
| `campuslearn-core-0.1.0-SNAPSHOT.jar.original` | 21,292 | 20.79 KiB | 2026-11-30 19:02:01 |

结论：可执行 Spring Boot jar 已生成；`.original` 为 repackage 前的薄 jar。`target/` 已被 `.gitignore` 忽略。

### 1.6 surefire 报告汇总

```text
REPORT FILES: 14
TOTAL: Tests=43 Failures=0 Errors=0 Skipped=0 Classes=14
```

报告时间：14 份 `.txt` 时间戳为 **19:01:55–19:02:00**，与本次 `clean package` 运行一致（`clean` 已清除旧报告）。逐类明细见 §2。

### 1.7 Git 状态

```text
$ git log --oneline
24263f3 [AI] test: enforce module boundaries via archunit
2ef8243 [AI] feat: enable actuator health and app config
7541e31 [AI] feat: unify exception and validation errors
1747803 [AI] feat: propagate trace id to http and logs
1fc80c0 [AI] feat: add api envelope and error codes
c888dd7 [AI] chore: bootstrap maven skeleton for Java 21
881a210 [AI] docs: add project constitution and PRD

$ git status --short
 M docs/01-process.md
 M docs/decisions.md
```

- 工作区**不干净**：仅 2 个文档被修改，**无**源码、`pom.xml`、配置、测试改动（`git diff --stat`：2 files changed, 11 insertions(+), 9 deletions(-)）。
- 修改内容为 M0 审批状态与决策登记（`docs/01-process.md`、`docs/decisions.md`），属 Lead 的文档维护；详见 §5 观察项 O-1。
- `.env.local` **未被 git 跟踪**：`git ls-files` 无匹配；`git check-ignore -v .env.local` → `.gitignore:16:.env.local`。
- 本证据文件写入后新增未跟踪文件 `docs/evidence/M0-verification.md`（T0.9 待提交产物）。

---

## 2. 测试清单与计数

### 2.1 汇总

| 指标 | 实测 |
| --- | ---: |
| 测试类 | **14** |
| 测试方法总数 | **43** |
| Failures | **0** |
| Errors | **0** |
| Skipped | **0** |
| 磁盘 `src/test/**/*Test.java` 数量 | 14（与 surefire 报告一致） |
| `@Disabled` / `@Ignore` / assumptions | 0（grep 无匹配） |

### 2.2 逐类清单（来源：`campuslearn-core/target/surefire-reports/*.txt`）

| # | 测试类 | 测试数 | 覆盖点（读源码核实） |
| ---: | --- | ---: | --- |
| 1 | `com.campuslearn.architecture.ArchitectureTest` | 8 | controller 不依赖 mapper/entity；service 不依赖 controller；mapper 访问约束；common 不依赖业务模块；user/course/order 不访问他模块持久化 |
| 2 | `com.campuslearn.architecture.ModuleStructureTest` | 1 | 5 个模块包 `package-info.java` 存在 |
| 3 | `com.campuslearn.common.api.ApiResponseTest` | 3 | 成功四字段、失败 `data=null`、`errors[]` 按需序列化 |
| 4 | `com.campuslearn.common.error.ErrorCodeTest` | 2 | 契约 §14 共 19 个错误码 ↔ HTTP 状态逐条断言；code 唯一 |
| 5 | `com.campuslearn.common.exception.BizExceptionTest` | 2 | 携带 `ErrorCode` 与自定义 message |
| 6 | `com.campuslearn.common.exception.GlobalExceptionHandlerTest` | 3 | 400/1001 + `errors[]` 且敏感字段无 `rejectedValue`；BizException→404/3001；未知异常→500/7001 不泄露 |
| 7 | `com.campuslearn.common.trace.TraceContextTest` | 3 | 合法入站复用；非法/缺失生成 16 位小写 hex；MDC 设置/清理 |
| 8 | `com.campuslearn.common.trace.TraceIdFilterTest` | 3 | 响应头、MDC 请求后清理、异常路径清理 |
| 9 | `com.campuslearn.common.util.LogMaskerTest` | 4 | 手机号、邮箱、身份证、自动识别脱敏及边界值 |
| 10 | `com.campuslearn.config.ApplicationContextTest` | 3 | 虚拟线程配置开关、`applicationTaskExecutor` Bean、TraceIdFilter 单实例 |
| 11 | `com.campuslearn.config.AsyncConfigTest` | 2 | 执行器类型（`SimpleAsyncTaskExecutor`）、MDC 跨线程传递 |
| 12 | `com.campuslearn.config.JacksonTimeTest` | 1 | `OffsetDateTime` 序列化为 `2026-11-30T10:00:00+08:00`，不出现 `Z` |
| 13 | `com.campuslearn.health.HealthEndpointTest` | 2 | liveness/readiness 均 200 + `UP` |
| 14 | `com.campuslearn.smoke.ApiSmokeTest` | 6 | 成功响应四字段；traceId 头/体一致；校验 400/1001/3 个错误；Biz 404/3001；未知异常 500/7001；未知路径 404/3001 |

### 2.3 “真断言”抽查（非 `assertTrue(true)`）

| 测试 | 代表性断言 |
| --- | --- |
| `ApiSmokeTest.java:33-53` | `status().isOk()`、`jsonPath("$.code").value(0)`、`jsonPath("$.traceId", matchesPattern("^[0-9a-f]{16}$"))`，并读取 body 的 `traceId` 与响应头 `isEqualTo` 比较 |
| `ErrorCodeTest.java:15-50` | 19 项 `expected` 映射；`ErrorCode.values()` `hasSize(19)`、逐项 `containsKey`、`getHttpStatus()` `isEqualTo`、`defaultMessage` `isNotBlank()` |
| `GlobalExceptionHandlerTest.java:31-46` | `status().isBadRequest()`、`code=1001`、`errors[*].field` 含 `name/email/password`、敏感字段 `rejectedValue` `doesNotExist()` |
| `ArchitectureTest.java:19-65` | 8 条 ArchUnit `ArchRule`（`noClasses().that()...should().dependOnClassesThat()...`），非布尔占位 |
| `LogMaskerTest.java:9-37` | 精确字符串断言，如 `isEqualTo("138****5678")`、`isEqualTo("al***@example.com")` |

补充扫描：`assertTrue(true)` / `assertThat(true)` / `assertFalse(false)` / `Assume.*` / `@Disabled` / `@Ignore` 在 `src/test` 中 **0 匹配**。

---

## 3. 纪律扫描结果

| # | 检查项 | 扫描范围与方法 | 结果 | 结论 |
| ---: | --- | --- | --- | --- |
| 1 | `-DskipTests` / 跳过测试 | 全工作区 grep `skipTests` / `maven.test.skip` / `@Disabled` / `@Ignore` | 13 处命中，全部位于 `AGENTS.md`、`CampusLearn_AI_PRD.md`、`Implements.md`、`README.md`、`docs/spec/`、`docs/plan/`、`docs/01-process.md` 的**禁止/核对说明**；`pom.xml`、`scripts/`、`.mvn/`、`mvnw`、源码中 **0 处**；测试类无 `@Disabled`/`@Ignore` | **通过** |
| 2 | `javax.servlet` / `javax.validation` | `campuslearn-core` 全量（含测试） | **0 处**；代码统一 `jakarta.*` | **通过** |
| 3 | `BeanUtils.copyProperties` | `campuslearn-core` 全量 | **0 处** | **通过** |
| 4 | 空 catch | `src/main` + `src/test` 全部 `catch` 块 | `src/main` **0 个 catch 块**；`src/test` 仅 1 处：`TraceIdFilterTest.java:57` `catch (Exception ignored)`，第 58 行注释说明“异常向上传播是预期行为”，用于验证 MDC 在异常路径被清理，非生产吞异常。**无生产空 catch** | **通过（附注）** |
| 5 | 硬编码密码/密钥 | `src/main`、`pom.xml`、`application*.yml`、`logback-spring.xml`、`scripts/*.ps1` 正则扫描 `password/passwd/secret/api-key/sk-*/AKIA*/ghp_*` | 唯一命中为 `GlobalExceptionHandler.java:37` 的**敏感字段名集合**（`"password","secret"...`，非凭据值）；测试中的 `"123"`、`"db password leaked"` 为夹具；配置文件无 datasource/credential 键；`.env.local` 存在于工作区但 `git ls-files` 无记录、`git check-ignore` 确认被 `.gitignore:16` 忽略 | **通过** |
| 6 | `synchronized` 包裹远程调用 | `campuslearn-core/src/main` grep `synchronized` | **0 处代码**；仅 `AsyncConfig.java:15` 的注释提及 RED-07。M0 无远程调用 | **通过（RED-07 无触发场景）** |
| 7 | 生成物入库 | `git status --short --untracked-files=all`、`.gitignore` | `target/`、`.m2repo/`、`.mvn-home/`、`.env.local` 均被忽略；证据文件写入前工作区仅 2 个文档修改 | **通过**（工作区清洁度见 O-1） |

---

## 4. AC-M0-01～14 判定

| 编号 | 判定 | 证据位置 |
| --- | --- | --- |
| AC-M0-01 构建通过 | **通过** | §1.1：`.\mvnw.cmd clean compile` exit 0，`BUILD SUCCESS` |
| AC-M0-02 单测通过 | **通过** | §1.2、§2：43 tests / Failures 0 / Errors 0 / Skipped 0；14 个测试类清单 |
| AC-M0-03 验证通过 | **通过** | §1.3：`verify` exit 0，43 tests，0 skipped；§3-1 无 `-DskipTests` |
| AC-M0-04 可打包 | **通过** | §1.4、§1.5：`campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar`，24,298,332 bytes |
| AC-M0-05 统一响应 | **通过** | `ApiSmokeTest.java:33-45`（`code/message/data/traceId`，`code=0`）；`ApiResponseTest.java:28-41` |
| AC-M0-06 参数校验 | **通过** | `GlobalExceptionHandlerTest.java:31-46`（400/1001/`errors[]` 字段路径；password/email 无 `rejectedValue`）；`ApiSmokeTest.java:55-63` |
| AC-M0-07 异常映射 | **通过** | `GlobalExceptionHandlerTest.java:48-65`（Biz 404/3001；未知 500/7001，无 `java.`/泄露文案）；`ApiSmokeTest.java:65-78`；实现 `GlobalExceptionHandler.java:82-98` |
| AC-M0-08 traceId 透传 | **通过** | `TraceIdFilterTest.java:21-62`（头、MDC 清理、异常路径）；`ApiSmokeTest.java:33-53`（合法复用、生成 16 位 hex、头=体）；`TraceContext.java:39-49` |
| AC-M0-09 健康检查 | **通过** | `HealthEndpointTest.java:23-35`：liveness/readiness 200 + `UP` |
| AC-M0-10 模块边界 | **通过（附注）** | `ArchitectureTest.java:19-65`（8 条规则全绿）；`ModuleStructureTest.java:18-26`；5 个 `package-info.java` 存在于 `user/course/order/common/config`。附注见 O-2 |
| AC-M0-11 时间格式 | **通过** | `JacksonTimeTest.java:21-29`：断言含 `2026-11-30T10:00:00+08:00`，且不含 `Z` 形式 |
| AC-M0-12 无违规 | **通过（附注）** | §3：无硬编码密钥、无 `javax.servlet/javax.validation`、无 `BeanUtils.copyProperties`、无生产空 catch；测试代码 1 处受控 catch 见 O-3 |
| AC-M0-13 未知路径 | **通过** | `ApiSmokeTest.java:80-86`：`/api/v1/not-exists` → 404 + `code=3001` + `traceId` 非空 |
| AC-M0-14 文档齐备 | **通过** | `README.md:32-49` 含构建/验证/启动/健康检查命令；本文件存在且含命令回显（§1） |

---

## 5. 未通过项与红色门禁项

### 5.1 未通过项

**无。**

### 5.2 红色门禁项（登记，不判通过）

| 项 | 判定 | 原因与处置 |
| --- | --- | --- |
| Testcontainers 集成链路（MySQL/PostgreSQL） | **不适用（红色门禁项登记，M1 起生效）** | M0 无 Testcontainers 测试（`M0-core.md` D-M0-04、B-05）；本机无 Docker（§0）导致容器链路不可执行。M1 首次 DAO 集成测试起必须启用；Docker 就绪后须补跑 `.\mvnw.cmd verify` 并回填证据。**此项不得判为“通过”，仅登记为 M1 红色门禁项。** |
| `ai-service` 独立构建（`cd ai-service && ./mvnw clean verify`） | **不适用** | M0 未引入 `ai-service`（D-M0-01），计划在 M2 作为独立 Maven 工程加入。 |

### 5.3 非阻断观察项（不影响 PASS 判定，供 Lead/审查参考）

| 编号 | 观察 | 影响 / 建议 |
| --- | --- | --- |
| O-1 | 工作区在验证时**不干净**：`docs/01-process.md`、`docs/decisions.md` 已修改未提交（内容为 M0 审批状态/决策登记，无源码） | 不阻断 AC；T0.9 要求“工作区干净”，Lead 提交后满足。建议提交信息按 `[AI] docs: ...` 规范 |
| O-2 | `ArchitectureTest` 有 5 条规则使用 `allowEmptyShould(true)`（M0 无 controller/mapper/entity/service 类，规则空集通过） | 规则文本未放宽，M1 新类落地后自动生效；建议 M1 首次业务类 PR 中确认规则确实拦截违规依赖 |
| O-3 | `TraceIdFilterTest.java:57` 使用 `catch (Exception ignored)`（仅注释，无日志/转换）忽略预期异常 | 属测试代码受控用法，不是生产吞异常；建议改为 `assertThatThrownBy(...)` 显式断言异常类型后再生效，提升测试强度 |
| O-4 | 本证据文件在验证结束时尚未提交（T0.9 待提交产物） | 正常流程：Lead 提交 `docs/evidence/M0-verification.md` 后工作区恢复干净 |
| O-5 | AC-M0-07 测试显式断言了“不含 `java.`”与注入文案，但未单独断言“不含 `SQL` 关键字” | 实现 `GlobalExceptionHandler.java:94-98` 返回固定文案、不拼接异常文本，实际无 SQL 泄露路径；建议 M1 契约测试补齐该负向断言 |

---

## 6. 结论

**PASS**

依据：

1. 四条验证命令（`clean compile`、`test`、`verify`、`clean package`）全部 **exit 0 / BUILD SUCCESS**，命令原文与关键回显见 §1。
2. 测试 **43 个、14 个测试类，Failures=0、Errors=0、Skipped=0**；可执行 jar 已生成（24,298,332 bytes）。
3. AC-M0-01～14 **全部通过**（AC-M0-10/12 附非阻断说明），纪律扫描无阻断违规，测试均为真断言。
4. 无未通过项；Testcontainers 链路按 M0 规格判“不适用”，作为 **M1 起生效的红色门禁项**登记（§5.2），不得视为已通过。

**提交前待办（非阻断）**：Lead 提交 2 个已修改文档与本证据文件；M1 开始前准备 Docker 以补跑 Testcontainers 全链路。

---

## Round 2（G5 修复后）

> 本轮为 G5 审查阻断项 B-1/B-2 修复后的独立验证重跑。Round 1 全部内容保留不动；本文件只追加本节。
> 口径：`docs/spec/M0-core.md` §5（AC-M0-01～16，含新增 15/16）、`AGENTS.md` §5/§7/§8、`docs/plan/M0-tdd.md` §4。
> 不采信 Lead/编码 Agent 自述；每条命令在**独立 pwsh 进程**中重新注入环境后执行。

### R2.0 执行时间与环境

- 执行时间：2026-11-30 19:13:22 ～ 19:23（Asia/Shanghai，UTC+08:00）；四条门禁命令实际执行窗口 **19:13:59–19:14:50**，附加真实容器复核自 **19:20:02** 起
- 执行人：独立验证 Agent（G4 第二轮）
- 工作区：`C:\Users\byp\Desktop\CampusLearn AI`
- 代码基线：`master` @ `a14396eb8320f39298a16ad012e49a6b111b8347`（`[AI] docs: record G4/G5 evidence and gate decisions`），共 **10** 个提交；被验证的修复提交为 `8245b1c`（B-1：协议级 4xx → 1001/400）、`aa1653f`（B-2：时间类型/服务端时区）、`a14396e`（证据与决策归档）
- 环境注入：每条命令前执行 `. .\scripts\mvn-env.ps1`
- 工具链实测：Oracle JDK **21.0.12.1 LTS**；Maven Wrapper **3.9.9**（`distributionType=bin`，Maven home 位于工作区 `.mvn-home`）；Git **2.56.0.windows.2**；Windows 11
- Docker：**未安装**——`docker --version` → `The term 'docker' is not recognized as a name of a cmdlet...`（Testcontainers 仍按红色门禁项处理，见 R2.6）
- 本地仓库：`C:\Users\byp\Desktop\CAMPUS~1\.m2repo`（与 `docs/00-environment.md` §1.2 一致）
- 工作区初始状态：`git status --short --untracked-files=all` **空**、`git diff --stat` **空**（干净基线）

`.\mvnw.cmd -v`（exit 0）关键回显：

```text
Apache Maven 3.9.9 (8e8579a9e76f7d015ee5ec7bfcdc97d260186937)
Maven home: C:\Users\byp\Desktop\CAMPUS~1\.mvn-home\wrapper\dists\apache-maven-3.9.9-bin\33b4b2b4\apache-maven-3.9.9
Java version: 21.0.12.1, vendor: Oracle Corporation, runtime: D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1
OS name: "windows 11", version: "10.0", arch: "amd64", family: "windows"
```

### R2.1 命令证据（命令原文 + 关键回显 + exit code）

#### R2.1.1 `.\mvnw.cmd clean compile`

- **exit code：0**
- 关键回显：

```text
[INFO] --- compiler:3.13.0:compile (default-compile) @ campuslearn-core ---
[INFO] Compiling 17 source files with javac [debug parameters release 21] to target\classes
[INFO] CampusLearn AI ..................................... SUCCESS [  0.139 s]
[INFO] campuslearn-core ................................... SUCCESS [  3.311 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  3.832 s
[INFO] Finished at: 2026-11-30T19:13:59+08:00
```

- 说明：源文件由 Round 1 的 15 个增至 **17** 个（新增 `UnifiedErrorController`、`TimeZoneConfig`）；本轮**不再出现**“注解处理器未显式声明”警告（`aa1653f` 显式配置 `annotationProcessorPaths`）。

#### R2.1.2 `.\mvnw.cmd test`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 53, Failures: 0, Errors: 0, Skipped: 0
[INFO] CampusLearn AI ..................................... SUCCESS [  0.001 s]
[INFO] campuslearn-core ................................... SUCCESS [ 11.811 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  11.992 s
[INFO] Finished at: 2026-11-30T19:14:16+08:00
```

- 日志中的 `ERROR ... unhandled exception, traceId=...` 为“未知异常 → 7001”用例的预期日志；`protocol client error` 日志为 405/415 用例预期输出，均非测试失败。

#### R2.1.3 `.\mvnw.cmd verify`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 53, Failures: 0, Errors: 0, Skipped: 0
[INFO] CampusLearn AI ..................................... SUCCESS [  0.007 s]
[INFO] campuslearn-core ................................... SUCCESS [  9.665 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  9.665 s
[INFO] Finished at: 2026-11-30T19:14:31+08:00
```

- 无 failsafe/Testcontainers 测试执行（M0 无此类测试，D-M0-04）；命令中**无** `-DskipTests`。

#### R2.1.4 `.\mvnw.cmd clean package`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 53, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] --- spring-boot:3.3.13:repackage (repackage) @ campuslearn-core ---
[INFO] Replacing main artifact ...campuslearn-core-0.1.0-SNAPSHOT.jar with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] The original artifact has been renamed to ...campuslearn-core-0.1.0-SNAPSHOT.jar.original
[INFO] BUILD SUCCESS
[INFO] Total time:  14.217 s
[INFO] Finished at: 2026-11-30T19:14:50+08:00
```

#### R2.1.5 产物检查

| 产物 | 字节 | 时间 | 说明 |
| --- | ---: | --- | --- |
| `campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar` | 24,302,721（23.18 MiB） | 2026-11-30 19:14:50 | 可执行 Spring Boot jar |
| `campuslearn-core-0.1.0-SNAPSHOT.jar.original` | 25,277 | 2026-11-30 19:14:49 | repackage 前薄 jar |

- jar 共 **202** 个条目，`BOOT-INF/lib/` 下 **40** 个运行时 jar；`smoke/Probe/MockMaker/mockito/src/test` 命中 **0**（测试专用 `ProbeController` 未进入生产包）。
- 工作区构建后 `git status` 仍为空；`target/`、`.m2repo/`、`.mvn-home/` 均被 `.gitignore` 忽略。

#### R2.1.6 真实容器附加复核（非四条门禁命令，独立执行）

> 触发原因：验证期间（19:15:51）工作区出现 Lead 自述文件 `docs/evidence/M0-lead-http-smoke.md`。按“不信任自述”，G4 自行启动本次 `clean package` 产物做真实 Tomcat 复核，**不采信**该文件结论。

- 命令：`java -jar campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar --server.port=18082`（后台任务；启动日志 `Started CampusLearnApplication in 2.819 seconds`，Tomcat 10.1.42 / port 18082）
- 请求结果（`Invoke-WebRequest`；复核后已停止进程，`Get-Process java` 无残留、18082 无监听）：

| 场景 | HTTP | 响应体 | `X-Trace-Id` 头 | 头=体 |
| --- | ---: | --- | --- | --- |
| `GET /actuator/health/liveness` | 200 | 内容为 `{"status":"UP"}`（`-UseBasicParsing` 按字节回显） | 生成值 | — |
| `GET /actuator/health/readiness` | 200 | 含 `"status":"UP"`（diskSpace/ping 组件明细） | 生成值 | — |
| `GET /api/v1/not-exists` | 404 | `{"code":3001,"message":"资源不存在","data":null,"traceId":"ce12087cfdc04ecb"}` | `ce12087cfdc04ecb` | 是 |
| `GET /error` | 500 | `{"code":7001,"message":"服务内部异常，请稍后重试","data":null,"traceId":"0f7b0607e19b4372"}` | `0f7b0607e19b4372` | 是 |
| `GET /error` + `X-Trace-Id: abcdef1234567890` | 500 | traceId=`abcdef1234567890` | `abcdef1234567890` | 是 |
| `GET /api/v1/not-exists` + `X-Trace-Id: 0123456789abcdef` | 404 | traceId=`0123456789abcdef` | `0123456789abcdef` | 是 |
| `POST /actuator/health/liveness`（405 场景） | 400 | `{"code":1001,"message":"请求方式或内容类型不受支持","data":null,...}` | 生成值 | 是 |

- 结论：真实 Tomcat 下未知路径 3001/404、`/error` 统一体 7001/500、traceId 头体一致、405→1001/400 均成立；与 MockMvc 用例结论一致，并额外覆盖了 405 的真实容器路径。

### R2.2 测试计数（surefire 实测，未预设）

> 来源：`campuslearn-core/target/surefire-reports/*.txt`，时间戳 19:14:43–19:14:50，与本次 `clean package` 一致（`clean` 已清除旧报告）。

| 指标 | 实测 |
| --- | ---: |
| 测试类 | **14** |
| 测试方法总数 | **53** |
| Failures | **0** |
| Errors | **0** |
| Skipped | **0** |
| 磁盘 `src/test/**/*Test.java` 数量 | 14（与报告一致） |
| 对照 Round 1 | 43 → **53**（+10 个用例，测试类数不变） |

逐类明细（surefire `.txt` 逐份解析）：

| # | 测试类 | 测试数 | 失败/错误/跳过 | 本轮变化 |
| ---: | --- | ---: | --- | --- |
| 1 | `com.campuslearn.architecture.ArchitectureTest` | 10 | 0/0/0 | +2（时间类型 ArchUnit 规则） |
| 2 | `com.campuslearn.architecture.ModuleStructureTest` | 1 | 0/0/0 | 不变 |
| 3 | `com.campuslearn.common.api.ApiResponseTest` | 3 | 0/0/0 | 不变 |
| 4 | `com.campuslearn.common.error.ErrorCodeTest` | 2 | 0/0/0 | 不变 |
| 5 | `com.campuslearn.common.exception.BizExceptionTest` | 2 | 0/0/0 | 不变 |
| 6 | `com.campuslearn.common.exception.GlobalExceptionHandlerTest` | 3 | 0/0/0 | 不变 |
| 7 | `com.campuslearn.common.trace.TraceContextTest` | 3 | 0/0/0 | 不变 |
| 8 | `com.campuslearn.common.trace.TraceIdFilterTest` | 4 | 0/0/0 | +1（ERROR dispatch 属性复用；空 catch 改为 `assertThatThrownBy`） |
| 9 | `com.campuslearn.common.util.LogMaskerTest` | 4 | 0/0/0 | 不变 |
| 10 | `com.campuslearn.config.ApplicationContextTest` | 4 | 0/0/0 | +1（默认时区断言） |
| 11 | `com.campuslearn.config.AsyncConfigTest` | 3 | 0/0/0 | +1（真虚拟线程断言） |
| 12 | `com.campuslearn.config.JacksonTimeTest` | 1 | 0/0/0 | 不变 |
| 13 | `com.campuslearn.health.HealthEndpointTest` | 2 | 0/0/0 | 不变 |
| 14 | `com.campuslearn.smoke.ApiSmokeTest` | 11 | 0/0/0 | +5（AC-15 四例 + AC-16 `/error`） |

合计：**53 tests / 0 failures / 0 errors / 0 skipped**。

### R2.3 AC-M0-15/16 新增用例抽查（读源码逐条核对）

#### AC-M0-15 协议级 4xx 不落 500

结论：**通过（附注）**。`campuslearn-core/src/test/java/com/campuslearn/smoke/ApiSmokeTest.java` 中 4 条用例均为 `@SpringBootTest` + MockMvc 端到端，且**同时断言 HTTP 状态与 `code`**：

| 场景 | 用例 | 断言 | 结果 |
| --- | --- | --- | --- |
| 缺请求头 `X-Probe` | `missingHeaderShouldReturn1001WithHeaderField`（:74-80） | `status().isBadRequest()` + `$.code=1001` + `errors[*].field` 含 `X-Probe` | 通过 |
| 路径参数约束 `@Min(1) int id` | `pathVariableConstraintShouldReturn1001`（:82-89） | `status().isBadRequest()` + `$.code=1001` + `errors` 为数组且大小 1 | 通过 |
| 405（GET 路径发 POST） | `unsupportedMethodShouldNotFallThroughTo500`（:91-96） | `status().isBadRequest()` + `$.code=1001` | 通过 |
| 415（`Content-Type: text/plain`） | `unsupportedMediaTypeShouldNotFallThroughTo500`（:98-105） | `status().isBadRequest()` + `$.code=1001` | 通过 |

- 实现侧对应 `GlobalExceptionHandler`：`HandlerMethodValidationException`、`MissingRequestHeaderException`、`HttpRequestMethodNotSupportedException`/`HttpMediaTypeNotSupportedException`/`HttpMediaTypeNotAcceptableException` 均有显式处理器，未落入 `Exception` 兜底；405/415 的 `1001/400` 映射来源为新增决策 D-M0-07（契约未定义该码，需按决策登记理解，不视为改动 §14）。
- 测试运行日志确实出现 `protocol client error ... type=HttpRequestMethodNotSupportedException` 与 `HttpMediaTypeNotSupportedException`，说明走的是新处理器分支，而非恰好 200。
- 真实容器独立复核（R2.1.6）：`POST /actuator/health/liveness` → HTTP 400 + `code=1001` + 统一体，405 在真实 Tomcat 下同样未落 500。
- **覆盖缺口（附注，非阻断）**：路径参数用例的 surefire 日志为 `constraint violation, traceId=..., fields=[id]`，说明该 400/1001 由 `ConstraintViolationException` 处理器（AOP `MethodValidationInterceptor`）承接，而**不是** B-1 新增的 `HandlerMethodValidationException` 处理器。原因是 `ProbeController` 带类级 `@Validated`：对本地 `spring-web-6.1.21.jar` 的 `javap -p -c 'org.springframework.web.method.HandlerMethod$MethodValidationInitializer'` 可见 `checkArguments` 先 `findAnnotation(Validated.class)`，命中即跳过后置参数校验（`ifnonnull 144`），与 Spring 6.1 文档“类级 @Validated → AOP 代理”一致。因此新增的 `handleHandlerMethodValidation` 在本轮**零执行**；406、缺 query 参数、`MethodArgumentTypeMismatchException` 分支也无对应用例（非 AC-15 明列场景）。AC-15 四个明列场景仍全部返回 400/1001，故判“通过（附注）”，覆盖缺口登记 R2-O-7。

#### AC-M0-16 `/error` 统一出口

结论：**通过（附注）**。`ApiSmokeTest.errorEndpointShouldReturnUnifiedBodyWithTraceId`（:132-139）断言：

```java
mockMvc.perform(get("/error"))
        .andExpect(status().isInternalServerError())
        .andExpect(jsonPath("$.code").value(7001))
        .andExpect(jsonPath("$.data").doesNotExist())
        .andExpect(jsonPath("$.traceId").isNotEmpty());
```

- 实现：`UnifiedErrorController`（`@RequestMapping("/error")`，实现 `ErrorController`）按 `ERROR_STATUS_CODE` 映射错误码并返回 `ApiResponse.fail(...)`；`TraceIdFilter.shouldNotFilterErrorDispatch()` 覆写为 `false`，并通过 request attribute 在 ERROR dispatch 复用同一 traceId。
- 框架注册语义已独立核实：对本地 `spring-boot-3.3.13.jar` 执行 `javap -p -c org.springframework.boot.web.servlet.AbstractFilterRegistrationBean`，`determineDispatcherTypes()` 对 `OncePerRequestFilter` 走 `EnumSet.allOf(DispatcherType.class)`（含 REQUEST/ASYNC/ERROR），因此 `TraceIdFilter` 确实参与 ERROR dispatch（字节码证据，非推测）。
- 独立真实容器复核（R2.1.6）：`java -jar ... --server.port=18082` 下 `GET /error` → HTTP 500、body `{"code":7001,"message":"服务内部异常，请稍后重试","data":null,"traceId":"0f7b0607e19b4372"}`，`X-Trace-Id` 响应头与 body 一致；携带 `X-Trace-Id: abcdef1234567890` 时头/体均复用该值。说明统一体与 traceId 在真实 Tomcat 下成立，不只在 MockMvc 下成立。
- 附注（非阻断）：上述仍是**直接请求 `/error`**（REQUEST dispatch），未构造“过滤器层抛异常 → 容器 ERROR dispatch”的真实端到端场景；该路径由 `TraceIdFilter.shouldNotFilterErrorDispatch()=false` + request attribute 复用 + Boot 对 `OncePerRequestFilter` 的 `EnumSet.allOf(DispatcherType.class)` 注册共同保证（字节码证据），端到端复现留待 M1 安全过滤器链落地后补强。

#### 虚拟线程断言（S-8 修复核对）

结论：**真断言，通过**。`AsyncConfigTest.shouldExecuteTasksOnVirtualThreads`（:29-37）：

```java
var executor = (SimpleAsyncTaskExecutor) config.applicationTaskExecutor(config.mdcTaskDecorator());
var future = executor.submit(() -> Thread.currentThread().isVirtual());
assertThat(future.get(5, TimeUnit.SECONDS)).isTrue();
```

- 实现 `AsyncConfig.applicationTaskExecutor`（:46-52）调用 `executor.setVirtualThreads(true)`；若删掉该行，该用例会在任务线程返回 `false` 而失败——与 Round 1 仅断言“Bean 是 `SimpleAsyncTaskExecutor`”不同，**已能区分真虚拟线程与普通线程**。
- `ApplicationContextTest.applicationTaskExecutorShouldBeVirtualThreadExecutor` 仍只断言 Bean 类型（非隔离断言），但虚拟线程的实质断言已由上述用例承担。

#### 时区断言（B-2 修复核对）

结论：**断言存在，但本机不能隔离证明配置生效（附注）**。`ApplicationContextTest.defaultTimeZoneShouldBeAsiaShanghai`（:41-45）断言 `TimeZone.getDefault().toZoneId() == Asia/Shanghai`；实现 `TimeZoneConfig`（:22-25）在 `@PostConstruct` 调用 `TimeZone.setDefault(...)`。

- 附注：本机 OS 时区为 `China Standard Time`（UTC+08:00），且 JVM 未显式设置 `user.timezone`（`java -XshowSettings:properties` 无该属性）。因此该断言在**本机**即使移除 `TimeZoneConfig` 也可能通过，不能单独证明是配置代码生效；`jshell` 因沙箱注册表限制无法运行（`BackingStoreException`），未能取得“无应用时 JVM 默认时区”的独立读数。
- 该限制不否定 AC-M0-11（正向格式断言仍由 `JacksonTimeTest` 通过），但建议 M1 将该断言改为“先把默认时区置为非目标值，再加载上下文断言翻转”，或直接对 `TimeZoneConfig` 做隔离单测。
- B-2 的另一种守卫：`ArchitectureTest`（:66-80）新增 `interfaceModelsMustNotUseLocalDateTime` / `interfaceModelsMustNotUseInstant` 两条 ArchUnit 规则，覆盖 `..dto..`、`..vo..`、`..request..`、`..response..`。M0 尚无这些包的类，规则因 `allowEmptyShould(true)` 在本轮为空集通过，**属 M1 生效门禁，不能视为已在 M0 实证**；`JacksonTimeTest` 仍只正向断言 `OffsetDateTime`，未直接断言 `LocalDateTime`/`Instant` 的序列化输出。

### R2.4 AC-M0-01～16 判定表

| 编号 | 判定 | 本轮证据 |
| --- | --- | --- |
| AC-M0-01 构建通过 | **通过** | R2.1.1：`clean compile` exit 0，`BUILD SUCCESS`，17 源文件 |
| AC-M0-02 单测通过 | **通过** | R2.1.2、R2.2：53 tests / 14 类 / Failures 0 / Errors 0 / Skipped 0 |
| AC-M0-03 验证通过 | **通过** | R2.1.3：`verify` exit 0，53 tests，0 skipped；命令无 `-DskipTests`（R2.5） |
| AC-M0-04 可打包 | **通过** | R2.1.4/5：jar 24,302,721 bytes，`spring-boot:3.3.13:repackage` 成功 |
| AC-M0-05 统一响应 | **通过** | `ApiSmokeTest:36-47`：`code=0`、`message=OK`、`data.pong=true`、`traceId` 匹配 `^[0-9a-f]{16}$` 且头=体 |
| AC-M0-06 参数校验 | **通过** | `ApiSmokeTest:57-72`：400/1001、`errors` 3 项含 name/email/password，password/email 无 `rejectedValue`；`GlobalExceptionHandlerTest` 通过 |
| AC-M0-07 异常映射 | **通过** | `ApiSmokeTest:108-122`：BizException→404/3001；未知异常→500/7001，body 不含 `db password leaked` 与 `java.`；固定文案断言 |
| AC-M0-08 traceId 透传 | **通过** | `ApiSmokeTest:49-55`（入站复用，头=体）、`TraceIdFilterTest` 4 例（生成 16 位 hex、请求后 MDC 空、异常路径清理、ERROR dispatch 属性复用） |
| AC-M0-09 健康检查 | **通过** | `HealthEndpointTest` 2 例：liveness/readiness 200 + `UP` |
| AC-M0-10 模块边界 | **通过** | `ArchitectureTest` 10 条规则全绿；`ModuleStructureTest` 1 例；5 个模块 `package-info.java` 实测存在（user/course/order/common/config） |
| AC-M0-11 时间格式 | **通过（附注）** | `JacksonTimeTest`：`OffsetDateTime` → `2026-11-30T10:00:00+08:00` 且不含 `Z` 形式；`ApplicationContextTest` 默认时区 Asia/Shanghai。附注见 R2.3 时区段落：时区断言在本机不可隔离、ArchUnit 时间规则 M0 空集 |
| AC-M0-12 无违规 | **通过** | R2.5：`javax.*` 0、`BeanUtils.copyProperties` 0、空 catch 0（`src` 中 `catch` 0 处）、硬编码密钥 0；`.env.local` 未被跟踪 |
| AC-M0-13 未知路径 | **通过** | `ApiSmokeTest:124-130`：`/api/v1/not-exists` → 404 + `code=3001` + traceId 非空 |
| AC-M0-14 文档齐备 | **通过** | `README.md:32-49` 含构建/验证/运行/健康检查命令；本证据文件存在并含命令回显（R2.1） |
| AC-M0-15 协议级 4xx 不落 500 | **通过（附注）** | R2.3：缺 header、路径参数约束、405、415 四例均断言 `400 + code=1001`，全部通过；真实 Tomcat 405 复核同为 400/1001（R2.1.6）。附注：路径参数用例实际经 AOP `ConstraintViolationException` 分支（日志 `fields=[id]`），新增 `HandlerMethodValidationException` 处理器零覆盖（R2-O-7） |
| AC-M0-16 `/error` 统一出口 | **通过（附注）** | R2.3：`/error` → 500/7001 + 统一体 + traceId 非空；真实 Tomcat 直接 `/error` 复核头体一致（R2.1.6）；`TraceIdFilter` ERROR dispatch 注册经 Spring Boot 字节码核实。附注：未构造真实容器 ERROR 转发端到端场景 |

未通过项：**无**。

### R2.5 纪律扫描与 Git 状态

| # | 检查项 | 方法/范围 | 实测 | 结论 |
| ---: | --- | --- | --- | --- |
| 1 | `-DskipTests` / 跳过测试 | 全工作区正则 `skipTests`、`maven.test.skip`、`@Disabled`、`@Ignore`、`assumeTrue`、`Assumptions` | 20 行命中，**全部**在 `AGENTS.md`、`CampusLearn_AI_PRD.md`、`Implements.md`、`README.md`、`docs/**` 的禁止/核对说明中；`pom.xml`、`scripts/`、`src/` 中 **0** 处；测试源码无 `@Disabled`/`@Ignore` | **通过** |
| 2 | `javax.servlet` / `javax.validation` | `campuslearn-core` 全量（含测试） | **0 处**；统一 `jakarta.*` | **通过** |
| 3 | `BeanUtils.copyProperties` | `campuslearn-core` 全量 | **0 处** | **通过** |
| 4 | 空 catch | `campuslearn-core/src/main` + `src/test` 正则 `catch\s*\(` | **0 个 catch 块**（`src` 中 `catch` 0 处；Round 1 的 `TraceIdFilterTest` `catch (Exception ignored)` 已被 `assertThatThrownBy(...)` 替换，S-9 闭环） | **通过** |
| 5 | 硬编码密钥 | `src/main`、`application*.yml`、两个 `pom.xml`、`scripts/*.ps1`；扫描 `password/passwd/secret/api-key/token` 赋值、`sk-*`、`AKIA*`、`ghp_*`、`BEGIN ... PRIVATE KEY`、JDBC URL 内嵌 password | **0 处**；`GlobalExceptionHandler` 中唯一出现的是**敏感字段名集合**（非凭据值） | **通过** |
| 6 | `.env.local` 未跟踪 | `git ls-files --error-unmatch .env.local`、`git check-ignore -v .env.local` | 文件存在但 `ls-files` exit 1（未跟踪）；`check-ignore` → `.gitignore:16:.env.local` | **通过** |
| 7 | `synchronized` 包裹远程调用（RED-07） | `campuslearn-core/src/main` 正则 `synchronized` | **1 处，仅注释**（`AsyncConfig.java:15` 说明 RED-07），无代码使用 | **通过（M0 无远程调用）** |
| 8 | 假测试 | `src/test` 扫 `assertTrue(true)`、`assertThat(true)`、`assertFalse(false)`、`Assume.*`、`assertNotNull(null)` | **0 匹配** | **通过** |
| 9 | 生成物/测试代码入库 | `git status --short --untracked-files=all`；生产 jar 条目检查 | 四条命令后工作区仍空（19:15:51 起的外部并发写入见下）；jar 中 smoke/Probe/mockito/src-test 条目 **0**；`target/` 忽略 | **通过** |

Git 状态（验证开始时，即写入本节之前）：

```text
$ git log --oneline
a14396e [AI] docs: record G4/G5 evidence and gate decisions
aa1653f [AI] fix: enforce offset time types and server zone
8245b1c [AI] fix: map protocol 4xx to unified 1001 response
24263f3 [AI] test: enforce module boundaries via archunit
2ef8243 [AI] feat: enable actuator health and app config
7541e31 [AI] feat: unify exception and validation errors
1747803 [AI] feat: propagate trace id to http and logs
1fc80c0 [AI] feat: add api envelope and error codes
c888dd7 [AI] chore: bootstrap maven skeleton for Java 21
881a210 [AI] docs: add project constitution and PRD

$ git status --short --untracked-files=all
（空）

$ git diff --stat
（空）
```

- 工作区在验证开始与四条命令执行后均**干净**（优于 Round 1 的 O-1）。
- 追加本节后（19:23 观察），`git status --short --untracked-files=all` 为：
  - ` M docs/evidence/M0-verification.md`：**G4 唯一写入**，Round 1 内容 **0 删除**（`git diff --numstat` 删除列为 0）；按 T0.9 待 Lead 提交。
  - ` M docs/reviews/M0-review.md`：**外部 G5 复审 Agent 于 19:21:35 追加“复审（G5 Round 2）”**，非 G4 写入；G4 仅只读以识别并发变更，**未采信其结论**，其中“路径参数走 AOP 分支”的覆盖缺口已由 G4 用 surefire 日志 + Spring 字节码独立复核（R2.3/R2-O-7）。
  - `?? docs/evidence/M0-lead-http-smoke.md`：**Lead 于 19:15:51 创建**，非 G4 写入；G4 未采信其结论，另行执行 R2.1.6 独立真实容器复核。
  - **其他外部并发写入（非 G4）**：截至 19:23:25 观察，另有 ` M campuslearn-core/src/main/java/com/campuslearn/common/exception/GlobalExceptionHandler.java`（主代码，+62/−5）、` M .../GlobalExceptionHandlerTest.java`、` M .../ApiSmokeTest.java`、` M .../ProbeController.java`、`?? .../TimeZoneConfigTest.java`、`?? .../ProbeBindRequest.java` 等改动（应为补 G5 Round 2 覆盖缺口）。这些改动出现在本轮四条命令**之后**，G4 **未写入、未编译、未运行、未纳入本轮结论**。
  - 以上文件均待 Lead 按 T0.9 处理/提交；G4 未修改源码/pom/配置/测试，未移动或删除任何文件。

### R2.6 门禁项与非阻断观察

#### 红色门禁项（登记，不判通过）

| 项 | 判定 | 说明 |
| --- | --- | --- |
| Testcontainers 集成链路（MySQL/PostgreSQL） | **不适用（M1 起生效的红色门禁项）** | M0 无 Testcontainers 测试（D-M0-04/B-05）；本机无 Docker（R2.0）。Docker 就绪后必须补跑 `verify` 并回填证据。**不得判为通过。** |
| `ai-service` 独立构建 | **不适用** | M0 未引入 ai-service（D-M0-01），M2 作为独立 Maven 工程加入。 |

#### 非阻断观察项

| 编号 | 观察 | 建议/去向 |
| --- | --- | --- |
| R2-O-1 | 时区断言在本机不可隔离（OS 已是 UTC+08:00，`user.timezone` 未显式设置），且 ArchUnit 时间规则在 M0 为空集 | M1 首个 DTO 落地时改为“非目标时区 → 加载上下文 → 断言翻转”，并确认规则对真实 DTO 生效 |
| R2-O-2 | AC-16 已做端点级 MockMvc + 真实 Tomcat 直接 `/error` 复核，但仍未构造真实容器/过滤器 ERROR dispatch | M1 引入安全过滤器链后补“过滤器抛异常 → `/error` 统一体 + traceId”端到端用例 |
| R2-O-3 | `.gitignore` 仍缺 `.env*` 通配与 `*.pem/*.key/*.p12/*.jks`（S-12 残留） | 当前无泄露（`.env.local` 已忽略）；M1 支付/内部签名密钥落地前补齐 |
| R2-O-4 | 405/415/406 映射为 `1001/400` 属契约留白决策 D-M0-07 | 有效；若后续契约修订，按决策记录同步 |
| R2-O-5 | `ArchitectureTest` 中 **6** 条规则仍 `allowEmptyShould(true)`（M0 无对应类；原 4 条 + 时间类型 2 条） | 与 G5 S-6 一致，M1 有类后应移除空集豁免 |
| R2-O-6 | 真实容器 `GET /actuator/health/readiness` 200 响应含 `diskSpace` 明细（本地路径/容量），因 readiness 组 `show-details: always`；M0 无鉴权且 actuator 直接暴露 | 与契约 §12.1“readiness 失败需含组件名”一致；M1 接 Spring Security/内网暴露后评估改 `when-authorized` 或裁剪 detail |
| R2-O-7 | B-1 新增的 `handleHandlerMethodValidation` 零测试覆盖（路径参数用例实际走 AOP `ConstraintViolationException`，surefire 日志 `fields=[id]`）；406、缺 query 参数、type mismatch 分支亦无用例。`handleMissingParameter`/`handleTypeMismatch` 由原 `handleBadParameter` 拆分而来，仍无直接用例 | 与 `AGENTS.md` §8“新增 public 方法必须有对应单测”相关；建议 M1 增加**不带头 `@Validated`** 的探针触发 `HandlerMethodValidationException`，并补 406/缺参用例，或在 `docs/decisions.md` 明确该分支不适用 |

### R2.7 结论

**PASS**

依据：

1. 四条验证命令（`clean compile` → `test` → `verify` → `clean package`）在干净 shell 中全部 **exit 0 / BUILD SUCCESS**，命令原文与关键回显见 R2.1；失败命令：**无**。
2. 测试 **53 个、14 个测试类，Failures=0、Errors=0、Skipped=0**（较 Round 1 +10 个用例）；AC-15 四个明列场景均返回 400/1001（路径参数经 AOP `ConstraintViolationException` 分支），AC-16 `/error` 统一体通过；`HandlerMethodValidationException` 分支零覆盖见 R2-O-7。
3. AC-M0-01～16 **全部通过**（AC-11/15/16 附非阻断证据强度/覆盖说明），纪律扫描无阻断违规，未发现假断言。
4. 工作区在四条命令执行前后干净（HEAD `a14396e`，10 个提交；之后的外部并发改动见 R2.5 与基线冻结声明）；`.env.local` 未被跟踪；生产 jar 无测试类残留；真实 Tomcat 下 `/error`、未知路径、405 的独立复核结果与 MockMvc 用例一致（R2.1.6）。
5. Testcontainers 与 ai-service 按规格判“不适用”，其中 Testcontainers 作为 **M1 起生效的红色门禁项**登记，不得视为已通过（R2.6）。

**遗留（非阻断）**：R2-O-1～O-7；Lead 提交本证据文件后工作区恢复干净；M1 启动前准备 Docker 以补跑 Testcontainers 全链路。

**基线冻结声明**：本轮 PASS 仅对 `a14396e` 与四条命令执行时的**干净工作区**成立。19:15:51 之后的外部写入（Lead 冒烟证据、G5 Round 2 复审、19:22:50–19:23 的主代码/测试并发改动，含 `GlobalExceptionHandler.java`、`GlobalExceptionHandlerTest.java`、`ApiSmokeTest.java`、`ProbeController.java`、`TimeZoneConfigTest.java`、`ProbeBindRequest.java`）均为**未提交、未验证**的并发改动；其中主代码/测试改动若进入门禁，必须由 G4 在干净 shell 重新全量重跑 `clean compile → test → verify → clean package`，本轮结论不得为其背书。

---

## Round 3（G5 复审后硬化）

> 本轮为 G5 Round 2 复审指出“`HandlerMethodValidationException`/406/缺 query 无测试”后的**最终全量重跑**。Round 1/Round 2 内容保留不动，本文件只追加本节。
> 口径：`docs/spec/M0-core.md` §5（AC-M0-01～17，含新增 15/16/17）、`AGENTS.md` §5/§7/§8、`docs/plan/M0-tdd.md` §4。
> 不采信编码/Lead 自述；四条命令均在**独立 pwsh 进程**中重新注入环境后执行；证据为命令回显 + surefire 报告 + 源码/字节码核对。

### R3.0 执行时间与环境

- 执行时间：2026-11-30 19:24:29 ～ 19:31（Asia/Shanghai，UTC+08:00）；四条门禁命令实际窗口 **19:25:01–19:25:53**；附加真实容器复核自 **19:28:54** 起。
- 执行人：独立验证 Agent（G4 第三轮/最终轮）。
- 工作区：`C:\Users\byp\Desktop\CampusLearn AI`。
- 代码基线：`master` @ `3e445e76d613c05a3d0976fbb2e879c456508538`（`[AI] docs: archive round-2 verification and review`），共 **12** 个提交。
  - Round 2 基线 `a14396e`；其后新增 `78f8e4a`（`[AI] test: close remaining mvc error branches`，6 files，+221/−8）与 `3e445e7`（`[AI] docs: archive round-2 verification and review`，6 files，+454/−5）。
  - `git diff --stat a14396e..HEAD`：12 files changed，675 insertions(+)，13 deletions(−)，范围与本轮验证对象一致（主代码仅 `GlobalExceptionHandler.java`，其余为测试与文档）。
- 工作区初始状态：`git status --short --untracked-files=all` **空**、`git diff --stat` **空**（干净基线）。
- 并发提示：19:30:35–19:31:35（四条命令与真实容器复核之后）出现**外部**文档改写（G5 Round 3 终审与 Lead 文档同步，非 G4），详见 R3.5；代码/测试/pom 无并发改动，构建快照不受影响。
- 环境注入：每条命令前执行 `. .\scripts\mvn-env.ps1`。
- 工具链实测：Oracle JDK **21.0.12.1 LTS**；Maven Wrapper **3.9.9**（`distributionType=bin`，Maven home 在工作区 `.mvn-home`）；Git **2.56.0.windows.2**；Windows 11。
- Docker：**未安装**——`docker --version` → `The term 'docker' is not recognized as a name of a cmdlet...`（Testcontainers 仍按红色门禁项处理，见 R3.6）。
- 本地仓库：`C:\Users\byp\Desktop\CAMPUS~1\.m2repo`（与 `docs/00-environment.md` §1.2 一致）。
- 环境偏差：**无新增偏差**；`JAVA_HOME`/`MAVEN_USER_HOME`/`MAVEN_OPTS` 与 §1.2 完全一致。

`.\mvnw.cmd -v`（exit 0）关键回显：

```text
Apache Maven 3.9.9 (8e8579a9e76f7d015ee5ec7bfcdc97d260186937)
Maven home: C:\Users\byp\Desktop\CAMPUS~1\.mvn-home\wrapper\dists\apache-maven-3.9.9-bin\33b4b2b4\apache-maven-3.9.9
Java version: 21.0.12.1, vendor: Oracle Corporation, runtime: D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1
OS name: "windows 11", version: "10.0", arch: "amd64", family: "windows"
```

### R3.1 命令证据（命令原文 + 关键回显 + exit code）

#### R3.1.1 `.\mvnw.cmd clean compile`

- **exit code：0**
- 关键回显：

```text
[INFO] --- compiler:3.13.0:compile (default-compile) @ campuslearn-core ---
[INFO] Compiling 17 source files with javac [debug parameters release 21] to target\classes
[INFO] CampusLearn AI ..................................... SUCCESS [  0.127 s]
[INFO] campuslearn-core ................................... SUCCESS [  3.268 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  3.735 s
[INFO] Finished at: 2026-11-30T19:25:01+08:00
```

- 说明：源文件 17 个，与 Round 2 一致；`-parameters` 保留参数名（路径参数日志 `fields=[id]` 依赖它）；无“注解处理器未显式声明”警告。

#### R3.1.2 `.\mvnw.cmd test`

- **exit code：0**
- 关键回显：

```text
[INFO] Compiling 18 source files with javac [debug parameters release 21] to target\test-classes
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 0
[INFO] CampusLearn AI ..................................... SUCCESS [  0.001 s]
[INFO] campuslearn-core ................................... SUCCESS [ 11.847 s]
[INFO] BUILD SUCCESS
[INFO] Total time:  12.217 s
[INFO] Finished at: 2026-11-30T19:25:17+08:00
```

- 日志中的 `ERROR ... unhandled exception, traceId=...` 是“未知异常 → 7001”用例的**预期**日志；`WARN ... param validation failed`、`handler method validation failed`、`response status exception`、`not acceptable`、`protocol client error` 均为对应用例的预期分支日志，非测试失败。

#### R3.1.3 `.\mvnw.cmd verify`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 0
[INFO] --- jar:3.4.2:jar (default-jar) @ campuslearn-core ---
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] --- spring-boot:3.3.13:repackage (repackage) @ campuslearn-core ---
[INFO] Replacing main artifact ...campuslearn-core-0.1.0-SNAPSHOT.jar with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] BUILD SUCCESS
[INFO] Total time:  9.949 s
[INFO] Finished at: 2026-11-30T19:25:34+08:00
```

- 无 failsafe/Testcontainers 测试执行（M0 无此类测试，D-M0-04）；命令中**无** `-DskipTests`。

#### R3.1.4 `.\mvnw.cmd clean package`

- **exit code：0**
- 关键回显：

```text
[INFO] Tests run: 60, Failures: 0, Errors: 0, Skipped: 0
[INFO] Building jar: C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar
[INFO] --- spring-boot:3.3.13:repackage (repackage) @ campuslearn-core ---
[INFO] Replacing main artifact ...campuslearn-core-0.1.0-SNAPSHOT.jar with repackaged archive, adding nested dependencies in BOOT-INF/.
[INFO] The original artifact has been renamed to ...campuslearn-core-0.1.0-SNAPSHOT.jar.original
[INFO] BUILD SUCCESS
[INFO] Total time:  14.860 s
[INFO] Finished at: 2026-11-30T19:25:53+08:00
```

#### R3.1.5 产物与 jar 内容检查

| 产物 | 字节 | 换算 | 时间 |
| --- | ---: | ---: | --- |
| `campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar` | 24,303,704 | 23.18 MiB | 2026-11-30 19:25:53 |
| `campuslearn-core-0.1.0-SNAPSHOT.jar.original` | 26,260 | 25.64 KiB | 2026-11-30 19:25:52 |

- `jar tf` 实测：**202** 个条目；`BOOT-INF/lib/` **40** 个运行时 jar；`smoke|Probe|MockMaker|mockito|src/test` 命中 **0**（测试专用 `ProbeController`/`ProbeBindRequest` 未进入生产包）。
- `target/`、`.m2repo/`、`.mvn-home/` 均被 `.gitignore` 忽略。

#### R3.1.6 真实容器附加复核（非四条门禁命令，独立执行）

> 触发原因：本轮新增 406 空体决策 D-M0-09 与 `ResponseStatusException` 映射，需在 MockMvc 之外独立确认；同时再次验证 Round 2 的 `/error`、未知路径结论在当前 HEAD 仍成立。**不采信** `docs/evidence/M0-lead-http-smoke.md` 的自述结论。

- 命令：`java -jar campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar --server.port=18083`（后台运行；`Tomcat started on port 18083`，`Started CampusLearnApplication in 2.789 seconds`，Tomcat 10.1.42）。
- 请求结果（`Invoke-WebRequest -SkipHttpErrorCheck`；复核后已停止进程）：

| 场景 | HTTP | 关键响应 | `X-Trace-Id` 头 |
| --- | ---: | --- | --- |
| `GET /actuator/health/liveness` | 200 | 15 B（`{"status":"UP"}`） | 生成值 |
| `GET /actuator/health/readiness` | 200 | 285 B（含组件明细） | 生成值 |
| `GET /api/v1/not-exists` | 404 | `code=3001`，`traceId=5668c3c69c50445b` | 生成值 |
| `GET /api/v1/not-exists` + `X-Trace-Id: 0123456789abcdef` | 404 | body `traceId=0123456789abcdef` | `0123456789abcdef`，头=体 |
| `GET /error` | 500 | `{"code":7001,"message":"服务内部异常，请稍后重试","data":null,"traceId":"b5781fcac99c44fe"}` | 生成值 |
| `GET /error` + `X-Trace-Id: abcdef1234567890` | 500 | body `traceId=abcdef1234567890` | `abcdef1234567890`，头=体 |
| `POST /actuator/health/liveness`（405 场景） | 400 | `{"code":1001,"message":"请求方式或内容类型不受支持","data":null,...}` | 生成值 |
| `GET /actuator/health/liveness` + `Accept: application/xml`（406 场景） | **406** | **body 长度 0（空体）** | 生成值 |
| `GET /test/probe/ok`（测试探针） | 404 | `code=3001`（探针未进入生产包） | 生成值 |

- 停止后复核：`PORT_18083_LISTENING=False`、`NO_JAVA_PROCESS`，无残留监听/进程。
- 结论：真实 Tomcat 下未知路径 3001/404、`/error` 统一体 7001/500、traceId 头体一致、405→1001/400、**406 空体**均成立；与 MockMvc 用例结论一致。

### R3.2 测试计数（surefire 实测，未预设）

> 来源：`campuslearn-core/target/surefire-reports/*.txt`，15 份报告时间戳 **19:25:45–19:25:52**，与本次 `clean package` 一致（`clean` 已清除旧报告）。

| 指标 | 实测 |
| --- | ---: |
| 测试类 | **15** |
| 测试方法总数 | **60** |
| Failures | **0** |
| Errors | **0** |
| Skipped | **0** |
| 磁盘 `src/test/**/*Test.java` 数量 | 15（与报告一致；另有 3 个测试支撑类 `ProbeController`/`ProbeRequest`/`ProbeBindRequest`，共 18 个测试源文件） |
| 对照 Round 2 | 53 → **60**（+7 个用例；测试类 14 → 15） |
| `@Disabled` / `@Ignore` / assumptions | 0 |

逐类明细（surefire `.txt` 逐份解析）：

| # | 测试类 | 测试数 | 失败/错误/跳过 | 本轮变化 |
| ---: | --- | ---: | --- | --- |
| 1 | `com.campuslearn.architecture.ArchitectureTest` | 10 | 0/0/0 | 不变 |
| 2 | `com.campuslearn.architecture.ModuleStructureTest` | 1 | 0/0/0 | 不变 |
| 3 | `com.campuslearn.common.api.ApiResponseTest` | 3 | 0/0/0 | 不变 |
| 4 | `com.campuslearn.common.error.ErrorCodeTest` | 2 | 0/0/0 | 不变 |
| 5 | `com.campuslearn.common.exception.BizExceptionTest` | 2 | 0/0/0 | 不变 |
| 6 | `com.campuslearn.common.exception.GlobalExceptionHandlerTest` | 4 | 0/0/0 | +1（ConstraintViolation 脱敏） |
| 7 | `com.campuslearn.common.trace.TraceContextTest` | 3 | 0/0/0 | 不变 |
| 8 | `com.campuslearn.common.trace.TraceIdFilterTest` | 4 | 0/0/0 | 不变 |
| 9 | `com.campuslearn.common.util.LogMaskerTest` | 4 | 0/0/0 | 不变 |
| 10 | `com.campuslearn.config.ApplicationContextTest` | 4 | 0/0/0 | 不变 |
| 11 | `com.campuslearn.config.AsyncConfigTest` | 3 | 0/0/0 | 不变 |
| 12 | `com.campuslearn.config.JacksonTimeTest` | 1 | 0/0/0 | 不变 |
| 13 | `com.campuslearn.config.TimeZoneConfigTest` | 2 | 0/0/0 | **新增类**（+2） |
| 14 | `com.campuslearn.health.HealthEndpointTest` | 2 | 0/0/0 | 不变 |
| 15 | `com.campuslearn.smoke.ApiSmokeTest` | 15 | 0/0/0 | +4（缺 query/BindException/ResponseStatusException/406） |

合计：**60 tests / 0 failures / 0 errors / 0 skipped**。

### R3.3 新增分支“真断言”抽查（读源码 + surefire 输出逐条核对）

| # | 分支/用例 | 断言内容 | 运行证据 | 判定 |
| ---: | --- | --- | --- | --- |
| 1 | `HandlerMethodValidationException` / `ApiSmokeTest.pathVariableConstraintShouldReturn1001:113-119` | 400、`code=1001`、`errors` 为数组且大小 1 | `ProbeController` **无类级 `@Validated`**（仅 :26 注释），`path/{id}` 的 `@Min(1)` 走 Spring 6.1 内置方法校验；surefire XML `TEST-...ApiSmokeTest.xml:209`：`handler method validation failed, traceId=..., fields=[id]` | **真执行** |
| 2 | 缺 query / `ApiSmokeTest.missingQueryParameterShouldReturn1001WithField:83-88` | 400、`code=1001`、`errors[*].field` 含 `q` | `GlobalExceptionHandler.handleMissingParameter:129-133` 是 `field=q` 的唯一来源；用例通过 | **真执行** |
| 3 | `BindException` / `ApiSmokeTest.bindValidationErrorShouldReturn1001WithFields:91-97` | 400、`code=1001`、`errors[*].field` 含 `name` | **无 `bind validation failed` 日志**；surefire XML `ApiSmokeTest.xml:71` 仅 `param validation failed, ..., fields=[name]`。Spring 6.1.21 `ModelAttributeMethodProcessor` 字节码（`javap -c`）在绑定校验失败时 `new org.springframework.web.bind.MethodArgumentNotValidException`（该类 `extends BindException`），由更具体的既有 `MethodArgumentNotValidException` 处理器承接 | **行为通过，新 `BindException` 处理器零执行**（R3-O-1） |
| 4 | `ResponseStatusException` / `ApiSmokeTest.responseStatusExceptionShouldPreserveHttpStatusAndMapCode:100-104` | 404、`code=3001` | `ProbeController.statusException:63-66` 抛 `ResponseStatusException(NOT_FOUND)`；XML `ApiSmokeTest.xml:213`：`response status exception, traceId=..., status=404` | **真执行** |
| 5 | 406 / `ApiSmokeTest.notAcceptableShouldReturn406WithoutFallingThroughTo500:107-110` | HTTP 406（不落 500） | `Accept: application/xml`；XML `ApiSmokeTest.xml:217`：`not acceptable, ..., accept=application/json,application/*+json`；`handleNotAcceptable:169-174` 返回 `ResponseEntity.status(406).build()`；真实容器 body 长度 0（R3.1.6） | **真执行**（测试本身只断言状态；空体由真实容器独立证明） |
| 6 | 时区隔离 / `TimeZoneConfigTest:31-44` | 先把 JVM 默认时区设 UTC 并断言为 UTC，再 `new TimeZoneConfig().initDefaultTimeZone()`，断言翻转为 `Asia/Shanghai`；`clockShouldUseServerZone:41-44` 断言 `Clock` 时区 | `@AfterEach` 恢复原时区（:20-28）；不再依赖本机 OS 已是 +08:00 | **真断言/可隔离** |
| 7 | ConstraintViolation 脱敏 / `GlobalExceptionHandlerTest.constraintViolationShouldKeepFieldPathAndMaskSensitiveValue:76-94` | 真实 `Validator` 校验 `ProbeBindRequest(password="abc")` → 2 条 violation；直接调用 `handleConstraintViolation`；400、`code=1001`、`hasSize(2)`、`password` 的 `rejectedValue` 为 `null` | 运行日志 `constraint violation, ..., fields=[name, password]`；断言为对象级真断言 | **真断言** |

补充：

- R2-O-7 的 `HandlerMethodValidationException`、406、缺 query 三项在**行为层面**已闭环；`BindException` 新分支的归属问题见 R3-O-1。
- `ProbeController` 的类级 `@Validated` 已移除（仅注释说明），`ApiSmokeTest` 路径参数用例的 surefire 日志从 Round 2 的 `fields=[id]`（AOP `ConstraintViolationException`）变为 `handler method validation failed ... fields=[id]`，证明新处理器真的被执行。

### R3.4 AC-M0-01～17 判定

| 编号 | 判定 | 本轮证据 |
| --- | --- | --- |
| AC-M0-01 构建通过 | **通过** | R3.1.1：`clean compile` exit 0，17 源文件，`BUILD SUCCESS`（19:25:01） |
| AC-M0-02 单测通过 | **通过** | R3.1.2、R3.2：60 tests / 15 类 / Failures 0 / Errors 0 / Skipped 0 |
| AC-M0-03 验证通过 | **通过** | R3.1.3：`verify` exit 0，60 tests，0 skipped；R3.5-1 无 `-DskipTests` |
| AC-M0-04 可打包 | **通过** | R3.1.4/1.5：`campuslearn-core/target/campuslearn-core-0.1.0-SNAPSHOT.jar`，24,303,704 B；`spring-boot:3.3.13:repackage` 成功 |
| AC-M0-05 统一响应 | **通过** | `ApiSmokeTest:36-47`：`code=0`、`message=OK`、`data.pong=true`、`traceId` 匹配 `^[0-9a-f]{16}$` 且头=体；`ApiResponseTest` |
| AC-M0-06 参数校验 | **通过** | `ApiSmokeTest:58-72`：400/1001、`errors` 3 项含 name/email/password、password/email 无 `rejectedValue`；`GlobalExceptionHandlerTest:40-54,76-94` |
| AC-M0-07 异常映射 | **通过** | `ApiSmokeTest:145-152`：未知异常→500/7001、固定文案、body 不含 `db password leaked`/`java.`；`GlobalExceptionHandlerTest:66-73`；实现固定文案不拼接异常/SQL |
| AC-M0-08 traceId 透传 | **通过** | `ApiSmokeTest:50-55`（入站复用、头=体）、`TraceIdFilterTest` 4 例；真实容器 404/500 响应的 `X-Trace-Id` 头=体（R3.1.6） |
| AC-M0-09 健康检查 | **通过** | `HealthEndpointTest` 2 例；真实容器 liveness/readiness 均 200（R3.1.6） |
| AC-M0-10 模块边界 | **通过（附注）** | `ArchitectureTest` 10 条规则全绿、`ModuleStructureTest` 1 例；5 个模块 `package-info.java` 实测存在；附注：6 条规则 `allowEmptyShould(true)` 在 M0 为空集（R3-O-6） |
| AC-M0-11 时间格式 | **通过（附注）** | `JacksonTimeTest:22-29` 断言 `2026-11-30T10:00:00+08:00` 且不含 `Z` 形式；`TimeZoneConfigTest:31-44` 隔离证明 `TimeZoneConfig` 生效；附注：ArchUnit 时间规则在四包内仍为空集，四包外类型约定登记 D-M0-10/M1 T1.0 |
| AC-M0-12 无违规 | **通过** | R3.5：无硬编码密钥；`javax.servlet/javax.validation` 0；`BeanUtils.copyProperties` 0；空 catch 0；`.env.local` 未被跟踪 |
| AC-M0-13 未知路径 | **通过** | `ApiSmokeTest:155-160`：`/api/v1/not-exists` → 404 + `code=3001` + traceId 非空；真实容器同样 404/3001（R3.1.6） |
| AC-M0-14 文档齐备 | **通过** | `README.md:35-49` 含构建/验证/启动/健康检查命令；本文件存在且 R3.1 含命令回显 |
| AC-M0-15 协议级 4xx 不落 500 | **通过（附注）** | R3.3：缺 header、缺 query、路径参数约束（`HandlerMethodValidationException`，日志 `fields=[id]`）、405、415、`BindException`（行为 400/1001）、`ResponseStatusException`（404/3001）、406（406 空体）均通过；附注：新 `BindException` 处理器零执行（R3-O-1） |
| AC-M0-16 `/error` 统一出口 | **通过（附注）** | `ApiSmokeTest:163-169`：`/error` → 500/7001、`data` 不存在、traceId 非空；真实容器 `/error` 500/7001 + 头体一致（R3.1.6）；附注：未构造真实容器 ERROR dispatch 端到端，已登记 D-M0-10/M1 T1.0（R3-O-4） |
| AC-M0-17 残余项登记 | **通过（登记核实，非代码通过）** | `docs/decisions.md` **D-M0-10**（真实容器 ERROR dispatch、其余绑定异常、四包外时间类型；状态“待人类在 G7 审批确认”）与 `docs/plan/M1-tdd.md` **T1.0**（红/实现/完成判据三项）均已登记；本项只核实“已登记”，不判代码通过（写入期间 D-M0-10 被 Lead 未提交扩展为 R-1～R-5，见 R3.5） |

未通过项：**无**。

### R3.5 纪律扫描与 Git 状态

| # | 检查项 | 方法/范围 | 实测 | 结论 |
| ---: | --- | --- | --- | --- |
| 1 | `-DskipTests` / 跳过测试 | 全工作区正则 `skipTests`、`maven.test.skip`、`@Disabled`、`@Ignore`、`assumeTrue`、`Assumptions` | **23 行命中，全部**在 `AGENTS.md`、`CampusLearn_AI_PRD.md`、`Implements.md`、`README.md`、`docs/**` 的禁止/核对说明中；`pom.xml`、`scripts/`、`src/` 中 **0** 处；测试源码无 `@Disabled`/`@Ignore` | **通过** |
| 2 | `javax.servlet` / `javax.validation` | `campuslearn-core` 全量（含测试） | **0 处**；统一 `jakarta.*` | **通过** |
| 3 | `BeanUtils.copyProperties` | `campuslearn-core` 全量 | **0 处** | **通过** |
| 4 | 空 catch | `campuslearn-core/src/main` + `src/test` 正则 `catch\s*\(` | **0 个 catch 块** | **通过** |
| 5 | 硬编码密钥 | `src/main`、`src/main/resources`、两个 `pom.xml`、`scripts/*.ps1`；扫描 `password/passwd/secret/api-key/token` 赋值、`sk-*`、`AKIA*`、`ghp_*`、`BEGIN ... PRIVATE KEY` | **0 处**；`GlobalExceptionHandler` 中唯一出现的是**敏感字段名集合**（非凭据值） | **通过** |
| 6 | `.env.local` 未跟踪 | `Test-Path`、`git ls-files --error-unmatch .env.local`、`git check-ignore -v` | 文件存在；`ls-files` exit 1（未跟踪）；`check-ignore` → `.gitignore:16:.env.local` | **通过** |
| 7 | `synchronized` 包裹远程调用（RED-07） | `campuslearn-core/src/main` 正则 `synchronized` | **1 处，仅注释**（`AsyncConfig.java:15` 说明 RED-07），无代码使用 | **通过（M0 无远程调用）** |
| 8 | 假测试 | `src/test` 扫 `assertTrue(true)`、`assertThat(true)`、`assertFalse(false)`、`assertNotNull(null)`、`Assume.*` | **0 匹配** | **通过** |
| 9 | 生成物/测试代码入库 | `git status --short --untracked-files=all`、`.gitignore`、jar 条目 | `target/`、`.m2repo/`、`.mvn-home/` 均被忽略；jar 中 smoke/Probe/mockito/src-test 条目 **0** | **通过** |

Git 状态（验证开始时，即写入本节之前）：

```text
$ git log --oneline
3e445e7 [AI] docs: archive round-2 verification and review
78f8e4a [AI] test: close remaining mvc error branches
a14396e [AI] docs: record G4/G5 evidence and gate decisions
aa1653f [AI] fix: enforce offset time types and server zone
8245b1c [AI] fix: map protocol 4xx to unified 1001 response
24263f3 [AI] test: enforce module boundaries via archunit
2ef8243 [AI] feat: enable actuator health and app config
7541e31 [AI] feat: unify exception and validation errors
1747803 [AI] feat: propagate trace id to http and logs
1fc80c0 [AI] feat: add api envelope and error codes
c888dd7 [AI] chore: bootstrap maven skeleton for Java 21
881a210 [AI] docs: add project constitution and PRD

$ git status --short --untracked-files=all
（空）

$ git diff --stat
（空）
```

- 工作区在四条命令执行前后**干净**（HEAD `3e445e7`，12 个提交；19:25:53 与真实容器复核后 19:29:30 实测 `git status` 均为空）；`git diff a14396e..HEAD` 仅有预期的主代码/测试/文档 12 个文件。
- **并发外部写入（非 G4）**：19:30:35–19:31:35（四条命令与真实容器复核之后、本节写入期间）工作区出现 `docs/01-process.md`、`docs/decisions.md`、`docs/evidence/M0-lead-http-smoke.md`、`docs/evidence/self-M0.md`、`docs/plan/M1-tdd.md`、`docs/reviews/M0-review.md`、`docs/spec/M0-core.md` 的未提交修改（G5 Round 3 终审与 Lead 文档同步，见 `M0-review.md` §10）。G4 **未写入、未纳入本轮四条命令结论**；`git status --short -- campuslearn-core pom.xml scripts .mvn` 为空，代码/测试/pom 无并发改动，构建结论不受影响。
- 写入本节后，G4 唯一写入为 `docs/evidence/M0-verification.md`（待 Lead 按 T0.9 提交）；未修改源码/pom/配置/测试，未移动/删除任何文件。因外部文档改动，工作区最终为 7 个外部 `M` + 本文件 `M`（不干净），需 Lead 一并提交。
- Round 2 基线冻结声明中列出的 `78f8e4a` 主代码/测试改动已提交，并在本轮干净 shell 全量重跑，Round 2 的“未验证并发改动”限制**已解除**。

### R3.6 红色门禁项与非阻断观察

#### 红色门禁项（登记，不判通过）

| 项 | 判定 | 说明 |
| --- | --- | --- |
| Testcontainers 集成链路（MySQL/PostgreSQL） | **不适用（M1 起生效的红色门禁项）** | M0 无 Testcontainers 测试（D-M0-04/B-05）；本机无 Docker（R3.0）；`verify` 无 failsafe 执行。Docker 就绪后必须补跑并回填证据。**不得判为通过。** |
| `ai-service` 独立构建 | **不适用** | M0 未引入 ai-service（D-M0-01），M2 作为独立 Maven 工程加入。 |

#### 非阻断观察项

| 编号 | 观察 | 建议/去向 |
| --- | --- | --- |
| R3-O-1 | **新 `BindException` 处理器零执行**：`bindValidationErrorShouldReturn1001WithFields` 的响应确为 400/1001/`field=name`，但 surefire XML 无 `bind validation failed` 日志，只有 `param validation failed ... fields=[name]`；Spring 6.1.21 `ModelAttributeMethodProcessor` 字节码直接 `new MethodArgumentNotValidException`（该类 `extends BindException`），由更具体的既有处理器承接。`GlobalExceptionHandler:65-69` 在本轮**零执行**，当前 Spring 版本下近乎不可达；`AGENTS.md` §8“新增 public 方法必须有单测”对该方法未满足。行为满足 AC-15，但“新增 BindException 分支已覆盖”的表述不成立 | G7 前二选一：删除该死分支，或补直接调用 `handleBindException(new BindException(bindingResult))` 的单测并保留为防御；同时修正覆盖率表述 |
| R3-O-2 | **HEAD `3e445e7`** 的 D-M0-10 写“其余 Spring 绑定异常（MissingPathVariable/MissingServletRequestPart/**BindException 之外**的场景）”，而 `M1-tdd.md` T1.0 写“补齐其余绑定异常场景（MissingPathVariable/MissingServletRequestPart/**BindException 的覆盖确认**）”；两处对 BindException 的表述相反。核对此后（19:30:35）Lead 已在工作区**未提交**改写 D-M0-10 为 R-1～R-5 清单，本项在最新工作区已消除；若按 HEAD 归档口径，提交时需确认该改写一并入库 | G7 前以提交后的 D-M0-10 为准；本节 AC-17 判定基于 HEAD 已登记事实 |
| R3-O-3 | `handleMissingPart`（`MissingServletRequestPartException`）、`handleTypeMismatch`（`MethodArgumentTypeMismatchException`）、`handleUnreadableBody`（`HttpMessageNotReadableException`）仍无直接用例；后两者不在 D-M0-10 的明列清单 | M1 T1.0 补测或显式登记；M1 multipart/`@ModelAttribute` 落地前确认 |
| R3-O-4 | AC-16 已做端点级 MockMvc + 真实 Tomcat 直接 `/error` 复核，但仍未构造“过滤器/容器抛错 → ERROR dispatch → `/error`”的真实端到端 | 已登记 D-M0-10/M1 T1.0；M1 安全过滤器链接入后补用例 |
| R3-O-5 | 测试强度细节：路径参数用例只断言 `errors` 大小 1，未断言 `field=id`（日志已证 `fields=[id]`）；406 用例只断言状态 406，未断言空体（真实容器已证 bodyLen=0） | M1 前补 `jsonPath("$.errors[0].field").value("id")` 与 `content().string("")` 断言，防止回归 |
| R3-O-6 | `ArchitectureTest` 仍有 **6** 条规则 `allowEmptyShould(true)`（:22,27,32,37,74,80），M0 为空集通过；时间守卫仅覆盖 `..dto..`/`..vo..`/`..request..`/`..response..` | 与 G5 S-6 一致；M1 T1.0 在首个 DTO 后收紧并验证非空生效，四包外类型按 D-M0-10 约定 |

### R3.7 结论

**PASS**

依据：

1. 四条验证命令（`clean compile` → `test` → `verify` → `clean package`）在干净 shell 中全部 **exit 0 / BUILD SUCCESS**，命令原文与关键回显见 R3.1；**失败命令：无**。
2. 测试 **60 个、15 个测试类，Failures=0、Errors=0、Skipped=0**（较 Round 2 +7 个用例、+1 个类）；可执行 jar 24,303,704 B；真实 Tomcat 下未知路径、`/error`、405、406 空体、traceId 头体一致均独立复核通过（R3.1.6）。
3. AC-M0-01～17 **全部通过**；其中 AC-15 附注“新 BindException 处理器零执行”（行为仍满足）、AC-16 附注“无真实 ERROR dispatch 端到端”、AC-17 为“登记核实（非代码通过，待人类 G7 确认）”。纪律扫描无阻断违规，未发现假断言。
4. 工作区在四条命令执行前后干净（HEAD `3e445e7`，12 个提交）；`.env.local` 未被跟踪；生产 jar 无测试类残留；G4 唯一写入为本证据文件；写入期间另有外部并发文档改动（G5 Round 3/Lead，见 R3.5），代码/测试/pom 未变，不影响四条命令的 PASS 结论。
5. Testcontainers 与 ai-service 按规格判“不适用”，其中 Testcontainers 作为 **M1 起生效的红色门禁项**登记，不得视为已通过（R3.6）。

**遗留（非阻断）**：R3-O-1～O-6；其中 R3-O-1（`BindException` 死分支/覆盖率表述）建议在人类 G7 发布审批前处理或明确接受；D-M0-10 仍待人类 G7 确认；M1 启动前准备 Docker 以补跑 Testcontainers 全链路。
