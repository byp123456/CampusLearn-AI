# M0 底座 — 独立审查报告（G5）

> 审查 Agent：独立上下文（不参与编码/验证），只读审查，**未修改任何代码、配置、测试**；本文件是唯一写入产物。
> 审查基线：`master` @ `24263f3`；变更范围 `git diff 881a210..HEAD`（6 个 `[AI]` 提交，`881a210` 为纯文档基线）。
> 判定标准优先级：`AGENTS.md`（红线/§5/§8）> `Implements.md`（§1.2/§1.3/§1.9/§12.1/§14）> `docs/spec/M0-core.md`（AC-M0-01～14）> `docs/plan/M0-tdd.md`（T0.1～T0.9）。
> 环境特例以 `docs/00-environment.md` 为准（wrapper 重定向、`mock-maker-subclass`、无 Docker 等**不**计为代码缺陷）。
> 证据文件：`docs/evidence/M0-verification.md`（G4，审查期间 19:05 落盘，结论 PASS）与 `docs/evidence/self-M0.md`（编码自测，按约定不作门禁证据）。
> 路径说明：审查过程中工作区发生了**未提交**的文档搬迁（根 `AGENTS.md`/`Implements.md`/`TECH_STACK.md`/`CampusLearn_AI_PRD.md` → `docs/`，`git status` 显示根目录为 `D`、`docs/` 下为 `??`）。本报告对规范文档按**文件名**引用（`AGENTS.md`、`Implements.md`、`TECH_STACK.md`、`CampusLearn_AI_PRD.md`），路径随搬迁等价；代码/构建路径不受影响。

---

## 1. 结论

| 项 | 值 |
| --- | --- |
| 阻断项 | **2**（B-1、B-2） |
| 建议项 | **14**（S-1～S-14，其中 S-9 触及 AC-M0-12 字面判定） |
| AC-M0-01～14 复核 | 未发现与 G4 结论冲突的硬性失败；但 AC-M0-06/07/11 的**证据强度**不足（S-10、B-2），AC-M0-08 的覆盖边界见 S-3 |
| 是否建议通过 M0 门禁 | **不建议按当前状态直接通过**。B-1 建议 M0 内修复（约 3-4 个处理器 + 3-4 个用例）；B-2 可 M0 修，或经人类登记后转 M1 首个任务。二者落定 + G4 全量重跑后可提交人类审批 |

一句话：**M0 的"骨架"质量高于一般首阶段（错误码/响应/traceId 的契约对齐是扎实的），但异常映射只覆盖了"被显式想到"的 5 类异常，Spring MVC 6.1 的标准 4xx 全部会被兜底成 500；时间契约也只有"一个能通过测试的类型"被证明，没有防漂移机制。这两点都会在 M1 第一周变成返工。**

---

## 2. 阻断项

### B-1 Spring MVC 标准 4xx 异常被统一兜底成 `HTTP 500 / code=7001`

- **文件:行**：`campuslearn-core/src/main/java/com/campuslearn/common/exception/GlobalExceptionHandler.java:94-98`（兜底 `@ExceptionHandler(Exception.class)`），缺失分支对照 `:40-92`。
- **问题**：`ExceptionHandlerExceptionResolver` 优先级高于 `DefaultHandlerExceptionResolver`，而本类对 `Exception` 兜底并**固定**返回 `ErrorCode.INTERNAL_ERROR`（500/7001）。于是以下"客户端可修正"的异常全部变成"服务端内部错误"：
  - `org.springframework.web.method.annotation.HandlerMethodValidationException`（Spring Framework 6.1 新增，`extends ResponseStatusException`，输入校验时 `getStatusCode()=400`）——控制器**方法参数上**的约束（`@PathVariable @Min(1)`、`@RequestParam @Size`、`@Valid` 的非 `@RequestBody` 参数）走这条路径，**不是** `MethodArgumentNotValidException`；
  - `MissingRequestHeaderException`（`ServletRequestBindingException` 子类，M1 的 `Idempotency-Key` 缺失即触发）、`MissingPathVariableException`；
  - `HttpRequestMethodNotSupportedException`（405）、`HttpMediaTypeNotSupportedException`（415）、`HttpMediaTypeNotAcceptableException`（406）。
- **证据**：
  - 源码只有 6 个具名 handler 方法（`MethodArgumentNotValid`/`ConstraintViolation`/`HttpMessageNotReadable`/`MissingServletRequestParameter`+`MethodArgumentTypeMismatch`/`BizException`/`NoHandlerFound`+`NoResourceFound`），上述异常无任何 `@ExceptionHandler`；
  - Spring 6.1 `HandlerMethodValidationException` 类文档：`ErrorResponseException.getStatusCode() is 400 for input validation errors`（[Spring Framework 6.1.21 javadoc](https://docs.spring.io/spring-framework/docs/6.1.x/javadoc-api/org/springframework/web/method/annotation/HandlerMethodValidationException.html)）；
  - M0 的 43 个测试（`target/surefire-reports` 汇总 `tests=43`，见 §6 未验证声明）无一覆盖 405/415/缺 header/路径参数约束，所以 CI 全绿**不能**证明这条链路正确。
- **影响**：M1 按 AGENTS §3.1 在 Controller 用 JSR-380 校验 path/query 参数、按契约 §1.6 要求 `Idempotency-Key` 头后，参数类错误会返回 500/7001，直接违反 §1.3（`errors[]` 仅用于 400/422 参数类错误）与 §14（1001↔400），并污染 5xx 指标。
- **修复建议**：
  1. 新增 `@ExceptionHandler(HandlerMethodValidationException.class)` → `1001/400` + `errors[]`（遍历 `getAllValidationResults()`，`field` 用参数名/`ParameterValidationResult` 的路径，敏感参数不返回 `rejectedValue`）；
  2. 新增 `@ExceptionHandler(ServletRequestBindingException.class)` → `1001/400` + `errors[]`（`MissingRequestHeaderException#getHeaderName()` 等）；
  3. 为 405/415/406/`ResponseStatusException` 显式保留状态码（契约 §14 未定义这些 code，需在 `docs/decisions.md` 登记映射；建议不要把它们塞进 3001/1001，而是保持 405/415 并给外层统一体，code 走契约新增条目，属**契约变更须人工审批**）；
  4. 补用例：`POST /api/v1/courses/abc`、缺 `Idempotency-Key`、`GET` 访问 `POST` 路径、`Content-Type: text/plain`。

### B-2 时间契约只有 `OffsetDateTime` 被证明；`LocalDateTime`/`Instant` 会静默违反 §1.9

- **文件:行**：`campuslearn-core/src/main/resources/application.yml:7-10`、`campuslearn-core/src/test/java/com/campuslearn/config/JacksonTimeTest.java:21-29`、`Implements.md` §1.9 / AC-M0-11。
- **问题**：`spring.jackson.time-zone: Asia/Shanghai` 只作用于 `java.util.Date`/`Calendar`，**对 JSR-310 类型无效**；`write-dates-as-timestamps: false` 只保证"不是数字时间戳"，不保证"带偏移"。按 Jackson JSR-310 的默认序列化行为：`OffsetDateTime` → `+08:00`（测试恰好只测这一种）；`LocalDateTime` → `2026-11-30T10:00:00`（**无偏移**，确定违反 §1.9）；`Instant` → `...Z`（按 §1.9"一律带偏移"的严格读法违规，按 AC-M0-11"除非 UTC"可辩）。M0 没有任何机制（测试/ArchUnit/自定义序列化器）阻止 M1 DTO 使用 `LocalDateTime`——而这正是国内项目最常见的写法。
- **证据**：`JacksonTimeTest` 的 payload 只有 `record TimePayload(OffsetDateTime time)`；全仓无 `@JsonFormat`、无 `JavaTimeModule` 定制、无 DTO 时间类型约定；`README`/`docs` 也未写"M1 DTO 只能用 `OffsetDateTime`"。
- **影响**：M1 的 `createdAt/updatedAt/expireAt` 一旦用 `LocalDateTime`，契约 §1.9 与 AC-M0-11 直接失效，且**没有任何测试会红**；契约测试（M1 起）会在最晚的联调阶段才暴露，届时改动面是全部 DTO。
- **修复建议（任选其一，建议①+③）**：
  1. 在 `README`/`docs/decisions.md` 固化"DTO/VO 时间字段只允许 `OffsetDateTime`"，并加 ArchUnit 规则禁止 `..dto..`/`..vo..` 包出现 `java.time.LocalDateTime`/`Instant`（可机械执行，和本项目风格一致）；
  2. 或注册 `JavaTimeModule` + 自定义 `LocalDateTime` 序列化器固定输出 `+08:00`（需明确存储语义、避免 DST 歧义）；
  3. 无论选哪种，`JacksonTimeTest` 补 `LocalDateTime`/`Instant`/`java.util.Date` 三类的**实际输出断言**，把契约写进测试而不是注释。
  4. 附带：`spring.jackson.time-zone` 不改变 JVM 默认时区，`LocalDateTime.now()`/MySQL session 时区在 CI 容器（通常 UTC）会与本地（+08:00）不同——建议启动参数固定 `-Duser.timezone=Asia/Shanghai` 或在配置类 `TimeZone.setDefault`，否则 AC-M0-11 只在"本机"成立（见 S-2）。

---

## 3. 建议项（可下阶段处理，但请登记去向）

**S-1 `spring.mvc.throw-exception-if-no-handler-found` 是已废弃的死配置**（`application.yml:12`，结论按任务要求联网查证）
- 依据：Spring Boot 3.3.13 `WebMvcProperties#isThrowExceptionIfNoHandlerFound()` 标注 `@Deprecated(since="3.2.0", forRemoval=true)` 与 `@DeprecatedConfigurationProperty(reason="DispatcherServlet property is deprecated for removal and should no longer need to be configured")`（[Boot 3.3.13 javadoc](https://docs.spring.io/spring-boot/3.3/api/java/org/springframework/boot/autoconfigure/web/servlet/WebMvcProperties.html)）；Spring Framework 6.1 `DispatcherServlet#setThrowExceptionIfNoHandlerFound` 已 `@Deprecated(forRemoval=true)`，javadoc 明确"as of 6.1 this property is set to true by default, and should not need to be customized"（[Framework 6.1 javadoc](https://docs.spring.io/spring-framework/docs/6.1.x/javadoc-api/org/springframework/web/servlet/DispatcherServlet.html)）；Boot 3.3.13 的 `DispatcherServletAutoConfiguration` 仍调用该 deprecated setter（[3.3.13 源码](https://raw.githubusercontent.com/spring-projects/spring-boot/v3.3.13/spring-boot-project/spring-boot-autoconfigure/src/main/java/org/springframework/boot/autoconfigure/web/servlet/DispatcherServletAutoConfiguration.java)），所以"行为没坏"，只是**这行配置对 3001 没有任何贡献**。
- 结论：`/api/v1/not-exists → 3001` 的真实来源是"Framework 6.1 默认抛 `NoHandlerFoundException`"+"`@ExceptionHandler` 捕获"，不是这行 YAML。建议删除（Boot 4 移除后配置项会变成未知属性）；若保留，补注释"deprecated，待清理"。

**S-2 服务端时区没有真正固定**（`application.yml:8`、`JacksonTimeTest.java`）
- `spring.jackson.time-zone` 只影响 Jackson 的 Date/Calendar 渲染；JVM 默认时区、`LocalDateTime.now()`、未来 JDBC 会话时区均不受控。本机 OS 时区为 +08:00 掩盖了这一点，CI 容器 UTC 会不同。建议 M1 前固定 `-Duser.timezone=Asia/Shanghai`（`.mvn/jvm.config` 或启动脚本），并在 `docs/00-environment.md` 登记"测试依赖本机时区"的风险。

**S-3 过滤器层/`/error` 路径不受统一响应与 traceId 覆盖**（`ApiResponse.java:41-61`、`TraceContext.java:24-26`、`TraceIdFilter.java:19-34`）
- `ApiResponse` 在 MDC 为空时会序列化 `"traceId": null`，而 §1.2 把 `traceId` 标为必填；`OncePerRequestFilter` 默认 `shouldNotFilterErrorDispatch()=true`，异常逃出 DispatcherServlet（M1 的 Spring Security 过滤器链 401/403 是最典型场景）时，响应会落到 `BasicErrorController` 的默认 JSON——既无统一体也无 traceId。
- 建议：①`ApiResponse` 构造时对 traceId 兜底（缺失即生成并回写 MDC，或直接禁止 null）；②M1 用 `AuthenticationEntryPoint`/`AccessDeniedHandler` 产出统一体，并覆写 `/error`（或 `server.error.*`）保证过滤器层错误同构；③补一个"过滤器层异常 → 统一体"的测试。

**S-4 `ConstraintViolationException` 分支丢失字段路径前缀**（`GlobalExceptionHandler.java:59,139-142`）
- `lastPathNode()` 把 `items[0].courseId` 压成 `courseId`，与 §1.3"`field` 是字段路径，如 `items[0].courseId`"不符；M1 的列表校验会用到。建议只去方法名前缀、保留属性路径。

**S-5 部分参数错误没有 `errors[]`**（`GlobalExceptionHandler.java:70-80`）
- `HttpMessageNotReadableException`、`MissingServletRequestParameterException`、`MethodArgumentTypeMismatchException` 均返回 `1001` 但 `errors=null`；AC-M0-06 要求"`errors[]` 含字段路径"。建议至少补 `field`（`#getParameterName()`/`#getName()`/`#getParameter()`）与 `reason`。

**S-6 ArchUnit 规则的"空集"与语义隐患**（`ArchitectureTest.java:20-37`）
- 4 条规则（不是验证证据 O-2 写的 5 条，建议顺手修正 `M0-verification.md:252`）带 `allowEmptyShould(true)`；它只放宽"无类可检"，M1 有类后违规**会被**拦截，不会掩盖违规。真正风险是：M1 若把 Controller/Mapper 放进 `..web..`/`..dao..` 等非 `..controller..`/`..mapper..` 命名包，规则永远空跑且无人发现。
- `mappersMayOnlyBeAccessedBySameModuleServices`（`:34-37`）名称说"同模块"，规则实际允许**任意** `..service..` 访问；跨模块靠 user/course/order 三条补充规则兜住，**新增模块（M1 之外）不受保护**；允许 `..config..` 访问 mapper 也未说明理由。
- 建议：M1 首个业务类提交时删除 `allowEmptyShould`（默认 false，空集即失败，正好当哨兵）+ 增加"每个层级包至少 N 个类"的存在性断言；规则改名并写明 `config` 豁免理由；新模块规则按模块清单生成。

**S-7 `mock-maker-subclass` 全仓生效，M1 会撞 final/record/mockStatic**（`campuslearn-core/src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker:1`）
- 该文件只有一行 `mock-maker-subclass`，对**所有机器/CI**的整个测试类路径生效（Mockito 5 默认是 inline）。subclass mock maker 不能 mock `final` 类/final 方法/`record`，也没有 `mockStatic`；M1 若要对 record DTO 或 final 第三方类打桩，会直接 `MockitoException`，或被迫写更弱的测试。
- 建议：不要把沙箱绕过提交成全局默认。改为环境侧开关（如 `.mvn/maven.config` 或 `MAVEN_OPTS=-Djdk.attach.allowAttachSelf=true`；Sandbox 的 TLS/attach 偏差已在 `00-environment.md` §1.2 登记），或用 Maven profile + 构建插件只在本地 profile 提供该文件；至少加一条"final 类 mock 自检"并把不可用范围写进 `00-environment.md`。

**S-8 虚拟线程只有"配置为 true"，没有一条断言证明线程真是虚拟线程**（`ApplicationContextTest.java:24-34`、`AsyncConfigTest.java:21-27`、`AsyncConfig.java:46-52`）
- `virtualThreadsShouldBeEnabledByConfiguration` 只断言配置项；两个 `instanceof SimpleAsyncTaskExecutor` 断言在 `setVirtualThreads(false)` 时同样成立——删掉 `setVirtualThreads(true)` 不会让任何测试变红（测试名 `...ShouldBeVirtualThreadExecutor` 与断言不符）。
- 另：`applicationTaskExecutor` 的 `@Bean` 返回类型声明为 `Executor`。用 `javap` 对本地 `spring-aop-6.1.21.jar` 做字节码检查确认：Spring 6.1.21 `AsyncExecutionAspectSupport#getDefaultExecutor` 只按 `TaskExecutor` 类型或名为 `taskExecutor` 的 Bean 查找（无"按 Executor 类型兜底"分支），当前能命中依赖的是"单例已实例化"的隐式行为；M1 若加 `@EnableScheduling` 等引入第二个 `TaskExecutor`，`@Async` 的执行器解析会变脆。
- 建议：提交任务后断言 `Thread.currentThread().isVirtual()`；Bean 返回类型改成 `AsyncTaskExecutor`（或实现 `AsyncConfigurer#getAsyncExecutor`）；M1 加 `@EnableAsync` 后补"`@Async` 方法内 traceId 非空"的测试（当前全仓 `@EnableAsync`/`@Async` 0 处，`AsyncConfig` 的异步承诺尚未被真实链路验证）。

**S-9 `TraceIdFilterTest.java:57-59` 的 `catch (Exception ignored)` 按 AC-M0-12 字面不合格**
- 这是测试代码里唯一一处"空 catch"（只有注释，无日志/无转换），且会顺带掩盖过滤器自身抛出的异常。建议改为 `assertThatThrownBy(() -> filter.doFilter(...)).isInstanceOf(IllegalStateException.class)`，再断言 MDC 为空——一行改动即可让 AC-M0-12 无争议。若人类判定"测试专用可豁免"，请在 `docs/decisions.md` 留一条例外记录，避免门禁口径漂移（G4 已把它记为 O-3）。

**S-10 冒烟测试对 AC-M0-06/07 的证据强度不足**（`ApiSmokeTest.java:55-63,72-78`）
- 校验用例只断言 `errors` 数量为 3，没有断言"password/email 的 `rejectedValue` 不出现"（该断言只在 standalone MockMvc 的 `GlobalExceptionHandlerTest` 里）；未知异常用例只否定了一个特定字符串 `db password leaked`，没有按 AC-M0-07 否定 `java.`/`SQL`/堆栈（`java.` 的否定也只在 standalone 测试里）。建议把这两条负向断言前移到 `@SpringBootTest` 冒烟用例（真实序列化器/过滤器链），并补一条 `items[0].courseId` 形态的嵌套字段路径用例。

**S-11 机器特有路径进了仓库**（`scripts/mvn-env.ps1:10-11,17,20`、`README.md:12-14`）
- 脚本硬编码 `D:\JAVA\...` 与 `C:\Users\byp\Desktop\CAMPUS~1`（8.3 短路径，依赖 Windows 短名生成与目录名），README 同样写死本机路径；换机器/改目录即失效，且短路径失效时报错难懂。
- 建议：JDK/Maven 从 `$env:JAVA_HOME`/`MAVEN_HOME` 读取（缺省时提示看 `docs/00-environment.md`），工作区根用 `$PSScriptRoot\..` 推导，覆盖值放 `.env.local`（已 gitignore）；README 只保留"见 00-environment.md §1.2"。另：`README.md:7` 把 Flyway 写成既定，但 `decisions.md` D-M1-06 仍是待审批，建议改为"（M1 拟引入，待审批）"。

**S-12 构建/仓库卫生**
- **缺 `.gitattributes` + 实测 `core.autocrlf=true`**：`git ls-files --eol` 显示 `mvnw` 索引为 LF，但任何 Windows 全新 clone 会 checkout 成 CRLF，`./mvnw`（Git Bash/WSL/CI）会 `bad interpreter`。建议：`mvnw text eol=lf`、`mvnw.cmd text eol=crlf`、`*.jar binary`。
- `.editorconfig:3-8` 全局 `end_of_line = lf`，`[*.{...,cmd}]` 只设缩进；`mvnw.cmd` 现为 CRLF，编辑器按 editorconfig 改写会破坏 `.cmd` 解析。建议加 `[*.cmd] end_of_line = crlf`。
- `pom.xml` 未配 `maven-enforcer-plugin`（本机默认 `java` 是 11，裸 `mvn` 只会报 `release 21 not supported`）与 `maven-compiler-plugin` 的 `annotationProcessorPaths`（G4 已记录 javac"注解处理器未显式声明"警告）。建议 enforcer 锁 `[21,)`、显式声明 Lombok 处理路径。
- `.gitignore` 缺 `.env*` 通配（现仅 `.env`/`.env.local`/`.env.*.local`，`.env.production`/`.env.dev` 会进仓）与 `*.pem|*.key|*.p12|*.jks`；M1 起有支付/内部签名密钥（D-02）。
- **Maven wrapper jar 入库是合理的**：已核对 SHA-1 `9a69c85449c23142f028e4566fa153e9fafe7a56` 与 Maven Central `maven-wrapper-3.3.4.jar` 完全一致（[中央库 .sha1](https://repo.maven.apache.org/maven2/org/apache/maven/wrapper/maven-wrapper/3.3.4/maven-wrapper-3.3.4.jar.sha1)），`.gitignore` 用 `*.jar` + `!.mvn/wrapper/maven-wrapper.jar` 豁免的写法正确；`distributionType=bin`、Maven 3.9.9 符合 §1。此项**无需改动**，仅记录核实过程。

**S-13 日志与健康检查配置隐患**（`application.yml:26-35`、`logback-spring.xml:5-6`）
- `com.campuslearn: DEBUG` 写在**基础** `application.yml`（生产也 DEBUG，且 DEBUG 最容易打印请求体/敏感值）；建议移入 `application-local.yml` 或 `dev` profile。
- `management.endpoint.health.show-details: never` 与契约 §12.1"readiness body 含 `status: DOWN` 与失败组件名"冲突（M1 接 DB/Redis 后无法定位）；建议 M1 改 `show-details: when-authorized`/`always`（actuator 只内网暴露）或 `show-components`。
- `logback-spring.xml` 未 `<include resource="org/springframework/boot/logging/logback/defaults.xml"/>`，等于整体覆盖 Boot 默认日志配置（`logging.file.*`/`logging.pattern.*` 失效）；控制台单 appender 当前可接受，M1 加文件/采集前建议补 defaults 并保留 `%X{traceId:-}`。

**S-14 文档与过程一致性（不阻断，但门禁证据要对得上）**
- 6 个提交**全部没有正文**（`git log --format=%B` 为空），`AGENTS.md` §8 要求"正文说明 what 和 why"。
- TDD 纪律"先提交失败测试（红）"在历史中无证据（测试与实现同一 commit）；`M0-tdd.md` §3.1 的承诺无法由 git 复核。
- `docs/01-process.md:97` 写"8 commits"；实际 `881a210..HEAD` 6 个、含基线 7 个（G4 也写 7 个）。
- `docs/spec/M0-core.md` §9 审批块仍为空、§2 的 D-M0-* 仍"待审批"，而 `docs/decisions.md` 已记"已批准"——两处状态不一致。
- `M0-tdd.md:88` 要求 `UnknownPathTest`，实际无此类（覆盖在 `ApiSmokeTest.unknownPathShouldReturnUnified3001`）；`self-M0.md:65` 残留占位行 `need not`；`M0-verification.md:252` 的 `allowEmptyShould` 计数为 5（实为 4）。
- 当前工作区**不干净且仍在变动**：2 个文档已修改未提交（`01-process.md`、`decisions.md`），4 个规范文档正在从根目录搬迁到 `docs/`（`D`/`??` 成对出现），另有未提交的 `docs/evidence/M0-verification.md` 与本审查文件；T0.9"工作区干净"尚未满足（G4 已登记 O-1）。搬迁与证据提交建议合成一个 `[AI] docs: ...` 提交，避免门禁基线漂移。

---

## 4. 红线 RED-01～07 逐条（按依赖树/代码/产物证据，不照抄 Spec 自查表）

| 红线 | 结论 | 证据 |
| --- | --- | --- |
| RED-01 不引入 Nacos/Gateway/OpenFeign/Sentinel/Seata | **未触碰** | 直接依赖只有 `web/validation/actuator/lombok`（`campuslearn-core/pom.xml:18-49`）；可执行 jar `BOOT-INF/lib` 40 个 jar 实测无上述任一组件 |
| RED-02 MySQL 与 pgvector 不合并 | **未触碰（M0 无数据库）** | `application.yml` 无 `spring.datasource.*`；jar 内无 JDBC 驱动/MySQL/PG 客户端 |
| RED-03 ai-service 不直连业务 MySQL | **不适用** | 无 `ai-service`（D-M0-01） |
| RED-04 不擅改订单唯一索引/幂等 | **不适用** | 无订单代码（仅 `order/package-info.java`）；提醒：`decisions.md` D-M1-03 标"高—RED-04 必须专项审批"，未批不得实施 |
| RED-05 不跳过/删除测试 | **遵守** | 全仓无 `-DskipTests`/`maven.test.skip`/`@Disabled`/`@Ignore`；surefire 实测 43 tests / 0 fail / 0 error / 0 skip；`verify` 未跳过（G4 §1.3） |
| RED-06 不硬编码密钥 | **遵守** | 配置无凭据键；唯一"password/secret"命中是 `GlobalExceptionHandler.java:36-38` 的**字段名**集合；`.env.local` 未被跟踪（`git check-ignore` 命中 `.gitignore:16`） |
| RED-07 synchronized 内远程调用 | **未触碰** | 主代码 `synchronized` 0 处（仅 `AsyncConfig.java:15` 注释）；M0 无远程调用 |

---

## 5. 已核实无问题的重点（含证据）

1. **错误码与契约 §14 逐行一致**：19 个枚举项与 §14 全 19 行 code/HTTP 完全对齐（`ErrorCode.java:14-39`）；`ErrorCodeTest` 用 19 项映射 + `hasSize(19)` + 唯一性构成双向覆盖，无法"自造 code"或漏项。
2. **统一响应结构正确**：`code/message/data/traceId` 四字段、`code=0`、`message="OK"`、失败 `data=null`、`errors` 仅校验类且 `NON_NULL` 省略（`ApiResponse.java:18-61`、`FieldErrorItem.java:12-13`；`ApiSmokeTest:33-45`、`ApiResponseTest`）。
3. **敏感字段 `rejectedValue` 确实不返回**：`password/email` 命中敏感词表即置 null（`GlobalExceptionHandler.java:36-38,113-118`），测试用 `jsonPath(...).doesNotExist()` 实测通过（`GlobalExceptionHandlerTest:44-45`）。
4. **未知异常不泄露内部细节**：固定文案、不拼接 `ex.getMessage()`；`GlobalExceptionHandlerTest:57-65` 断言无 `db password leaked`、无 `java.`。
5. **未知路径走统一体**：`/api/v1/not-exists` → 404/3001/traceId 非空（`ApiSmokeTest:80-86`）；`spring.web.resources.add-mappings:false` 使静态资源也让位给异常处理器（`application.yml:13-15`）。
6. **traceId 四段链路完整**：入站 Header 复用或在非法/缺失时生成 16 位小写 hex → MDC → 响应头 → 响应体，三者一致；请求结束（含异常路径）清理 MDC（`TraceContext.java:18,39-49`、`TraceIdFilter.java:26-33`、`TraceIdFilterTest:21-62`、`ApiSmokeTest:47-53`）。
7. **MDC 异步传递实现本身无共享可变状态**：提交时 `getCopyOfContextMap` 快照、执行时 set、`finally` clear；测试还断言提交线程上下文不被污染（`AsyncConfig.java:24-41`、`AsyncConfigTest:29-42`）——注意其**生效范围**受 S-8 限制。
8. **模块边界方向正确**：`common` 只 import `common.*`（`git grep '^import com.campuslearn'` 实测）；`commonMustNotDependOnBusinessModules` 无 `allowEmptyShould` 且规则非空；5 个 `package-info.java` 均存在；测试专用 `ProbeController` 在 `src/test/java`，实测可执行 jar 的 `BOOT-INF/classes` 中 **0** 个 `smoke/Probe/MockMaker` 条目。
9. **依赖面干净、产物可打包**：jar 内 40 个运行时 jar 无 MyBatis/Redis/Spring AI/Resilience4j/Testcontainers（与 D-M0-03 一致）；Boot 3.3.13、Java 21 release、wrapper 3.3.4(bin)+Maven 3.9.9 均为锁定值。
10. **测试计数口径一致**：surefire 报告 14 个类、43 个测试、0 fail/0 error/0 skip，与 `self-M0.md`、`M0-verification.md` 的计数**逐类一致**（我按 `TEST-*.xml` 逐类求和核对）；全仓无 `@Disabled`/`@Ignore`/`assumeTrue`。
11. **健康检查最小可用**：`probes.enabled=true`，liveness/readiness 均 200 `UP`（`application.yml:26-30`、`HealthEndpointTest`）。

---

## 6. 我没有验证的项（显式声明）

- **未自行重跑构建**：只读审查，未执行 `clean compile/test/verify/package`。文中"43 tests/0 fail"来自 `target/surefire-reports/*.xml`（时间戳 2026-11-30 19:01-19:02，与 G4 本轮运行吻合），属**验证 Agent 的产物**，不是我的独立运行。
- **未启动应用发真实 HTTP 请求**：MockMvc 与真实 Tomcat 在 404 转发、traceId 响应头、`/error` 落点上存在差异；B-1 中"5xx 化"结论来自框架源码/文档与 resolver 顺序，未做真实请求复现。
- **未执行 `mvn dependency:tree`**：RED-01/02/03 与 D-M0-03 的依赖证据来自"可执行 jar 内 lib 列表 + 直接 POM 依赖"，未逐项核对 compile-scope 传递树（如 `web` 传递的 `spring-boot-starter-json` 等）。
- **未在干净 clone/CI 验证 CRLF 问题**：S-12 的 `mvnw` CRLF 风险由 `git ls-files --eol` + `core.autocrlf=true` 推断，未实际 clone 复现。
- **未验证 MySQL/Redis/PostgreSQL/Testcontainers/Prometheus/OpenAPI**：M0 不涉及（D-M0-03/04、D-01、D-04），G4 已把 Testcontainers 登记为 M1 红色门禁项。
- **未验证 M1 范围**：`docs/spec/M1-business.md`、`docs/plan/M1-tdd.md`、`docs/decisions.md` §3（D-M1-01～10）我只做了与本报告相关的交叉引用，未做 M1 规格审查。
- **未验证运行期日志实际脱敏效果**：只审了 `LogMasker` 与日志 pattern；M0 没有任何"记录用户输入"的日志点，无法从运行日志取证。

---

## 7. 环境特例免责（避免把环境偏差误报）

- `.mvn`/本地仓库重定向、wrapper `bin` 版、`mock-maker-subclass`：`docs/00-environment.md` §1.2 已登记，属本机沙箱偏差，**不作为代码缺陷**；但 `mock-maker-subclass` 的 M1 副作用见 S-7。
- `allowEmptyShould(true)`：M0 无 controller/mapper 类，属已知空集处理，**不判违规**；M1 生效风险见 S-6。
- 无 Docker → Testcontainers 不执行：按 D-M0-04/B-05 判"不适用/红色门禁项登记"，G4 §5.2 已按此处理，我同意该判定。
- 本机默认 `java` 为 11、Maven 未入 PATH：`scripts/mvn-env.ps1` 已覆盖，属环境事实；其"机器路径入库"问题见 S-11。

---

## 8. 给 Lead 的最小修复顺序

1. **B-1**：`GlobalExceptionHandler` 增补 4 类处理器 + `ApiSmokeTest` 增 4 条用例（含 405/415/缺 header/路径参数约束），这是唯一"不修就会在 M1 立刻返工"的代码缺陷。
2. **B-2 二选一**：M0 内加"时间类型约定 + 测试/ArchUnit 守卫"，或在 `docs/decisions.md` 登记"转 M1 首个任务（T1.0）"并写入 M1 计划；无论哪种，必须让 AC-M0-11 从"一个类型通过"变成"契约可机械检查"。
3. **顺手同文件修**：S-4、S-5、S-9、S-10（都在异常/测试层，改动小、收益直接）。
4. **其余 S-* 转 M1/M2 待办**，在 `docs/decisions.md` 或 M1 计划中登记编号，避免"建议项静默消失"。
5. 任何修复后按 `docs/01-process.md` §6 由 G4 **全量重跑**五条命令，再更新本报告结论。

> 本报告只给建议；M0 是否通过由人类决定（`docs/01-process.md` G7 是唯一发布门禁）。

---

## 9. 复审（G5 Round 2）

> 复审 Agent：独立上下文（只读；本次唯一写入本文件）。复审时间：2026-11-30 19:13–19:21（Asia/Shanghai）。
> 复审基线：`master` @ `a14396eb8320f39298a16ad012e49a6b111b8347`（`a14396e`，2026-11-30 19:13:00 +08:00）；复审对象为 `8245b1c`、`aa1653f`、`a14396e` 及当前 HEAD 源码/测试。
> 证据来源：源码与字节码静态核对；`docs/evidence/M0-verification.md` Round 2（G4，19:17:56 落盘，**审查期间未提交**，见 R2.1–R2.7）；`campuslearn-core/target/surefire-reports`（19:14:43–19:14:50）。**未重跑构建**（按任务要求）；G4 R2 是独立验证产物，不是本报告自跑。
> 说明：`M0-verification.md` 当前是工作区修改（G4 追加 Round 2），`docs/evidence/M0-lead-http-smoke.md` 是未跟踪文件；本报告只读引用，未修改。

### 9.1 B-1 闭环结论：**部分闭环**

G4 R2 的独立命令证据为 `clean compile` / `test` / `verify` / `clean package` 全部 exit 0，53 tests / 0 failures / 0 errors / 0 skipped（`M0-verification.md` R2.1–R2.2）。但按“每条分支是否有真实测试”逐项核对，B-1 不能判完全闭环：

| # | 分支 | 处理器 | 测试/实测证据 | 判定 |
| ---: | --- | --- | --- | --- |
| 1 | 405 `HttpRequestMethodNotSupportedException` | `GlobalExceptionHandler:132-138` | `ApiSmokeTest:92-96` 断言 400 + 1001；surefire 日志出现 `protocol client error ... type=HttpRequestMethodNotSupportedException` | **闭环** |
| 2 | 415 `HttpMediaTypeNotSupportedException` | 同上 | `ApiSmokeTest:98-105` 断言 400 + 1001；surefire 日志出现 `type=HttpMediaTypeNotSupportedException` | **闭环** |
| 3 | 406 `HttpMediaTypeNotAcceptableException` | 同上（同一处理器内） | **无任何用例**：`git grep` 在测试中无 `406`/`Accept`/`NotAcceptable`；也没有返回非 JSON 的探针 | **未覆盖** |
| 4 | 缺请求头 `MissingRequestHeaderException` | `GlobalExceptionHandler:117-121` | `ApiSmokeTest:74-80` 断言 400 + 1001 + `errors[*].field` 含 `X-Probe` | **闭环** |
| 5 | 缺 query 参数 `MissingServletRequestParameterException` | `GlobalExceptionHandler:111-115` | **无任何用例**：测试中无 `@RequestParam` 探针、无 `MissingServletRequestParameter` 引用；处理器是新增 public 方法但没有单测 | **未覆盖** |
| 6 | 路径参数约束 | `ConstraintViolationException` 处理器 `:88-103`；新增 `HandlerMethodValidationException` 处理器 `:73-86` | `ApiSmokeTest:82-89` 断言 400 + 1001 + `errors` 大小 1，**通过**；但 surefire 日志是 `constraint violation, traceId=..., fields=[id]`，不是 `handler method validation` | **闭环（仅 AOP/ConstraintViolation 分支）** |
| 7 | `HandlerMethodValidationException` | `GlobalExceptionHandler:73-86` | **零测试覆盖**。`ProbeController:23` 的**类级 `@Validated`** 使 Spring 6.1 内置方法校验关闭，改由 AOP `MethodValidationInterceptor` 抛 `ConstraintViolationException`；Spring 官方 [Validation 文档](https://docs.spring.io/spring-framework/reference/web/webmvc/mvc-controller/ann-validation.html) 明确“class level @Validated → AOP proxy；要使用 6.1 内置方法校验必须去掉类级 @Validated”。字节码核对 `spring-web-6.1.21.jar` 的 `HandlerMethod$MethodValidationInitializer.checkArguments`：先 `AnnotationUtils.findAnnotation(beanType, Validated.class)`，命中即返回 false。因此第 6 项不能证明该处理器 | **未闭环** |
| 8 | 异常优先级：`Exception` 兜底不抢先 | `:152-156` 兜底；具名处理器在 `:54-150` | Spring 按异常类型最具体匹配；405/415 日志、缺 header 用例、Biz/未知异常用例均证明具名处理器先命中；未发现重复 `@ExceptionHandler` 类型或冲突 | **成立** |
| 9 | `/error` 统一出口 | `UnifiedErrorController:20-40` | `ApiSmokeTest:132-139` 是**直接 GET `/error`**（REQUEST dispatch），断言 500/7001/统一体/traceId 非空；G4 R2 判 AC-16“通过（附注）”，明确未构造真实容器 ERROR dispatch（R2-O-2） | **代码成立，证据仅端点级** |
| 10 | ERROR dispatch traceId 复用 | `TraceIdFilter:31-43,46-48`；request attribute | 实现思路正确：REQUEST 阶段写 `REQUEST_ATTRIBUTE`，ERROR dispatch 复用它；Boot 3.3.13 `AbstractFilterRegistrationBean.determineDispatcherTypes()` 对 `OncePerRequestFilter` 返回 `EnumSet.allOf(DispatcherType.class)`（含 ERROR，G4 R2:442 亦已核实）。但 `TraceIdFilterTest:50-61` 只是**手工 pre-set attribute**，没有 `DispatcherType.ERROR`，也未走真实 `sendError`/容器转发 | **代码成立，测试未证明** |
| 11 | 其他标准绑定异常 | 未处理 | `MissingPathVariableException`、`MissingServletRequestPartException`（multipart）、普通 `BindException`、`ResponseStatusException` 仍会落到 `Exception` → 500/7001；M0 无触发点，但 M1/M2 使用 `@RequestPart`/`@ModelAttribute` 时会复发 | **缺口（非本次 AC 明列）** |

**B-1 结论：部分闭环。** 405/415/缺 header/路径参数约束（ConstraintViolation 分支）四条核心链路有真实测试并通过；`HandlerMethodValidationException`、406、缺 query 参数三条没有测试；`/error` 与 ERROR dispatch 只有端点级/属性级证据，没有真实容器 ERROR 转发复现。此外，新处理器中的 `handleHandlerMethodValidation`、`handleMissingParameter`、`handleTypeMismatch` 是新增 public 方法但没有对应单测，与 `AGENTS.md` §8“新增 public 方法必须有对应单测”不符。

**建议补测（最小集）**：
1. 增加一个**不带类级 `@Validated`** 的探针方法（如 `@RequestParam @Min(1) int page` 或 `@PathVariable @Min(1)`），触发并断言 `HandlerMethodValidationException` → 400/1001；若项目约定 Controller 一律类级 `@Validated`，则应在 `docs/decisions.md` 明确该分支不适用，避免“写了处理器但永远不执行”。
2. 增加缺 query 参数用例与 406（`Accept: application/xml` 或 `application/vnd.unknown`）用例，至少断言不落 500。
3. 用 `MockMvc` 的 `dispatcherType(DispatcherType.ERROR)` + `ERROR_STATUS_CODE` 请求属性，或真实容器 `sendError` 场景，补 `/error` 的 404/401/403/500 状态映射与 traceId 复用；直接 GET `/error` 不够。
4. 路径参数用例补 `field=id` 断言；嵌套字段路径补 `items[0].courseId` 形态用例（当前只断言数组大小）。
5. 若 M1 会使用 multipart/`@ModelAttribute`，补 `ServletRequestBindingException`/`BindException` 的映射或登记为 M1 任务。

### 9.2 B-2 闭环结论：**部分闭环**

| 检查项 | 结论 | 证据 |
| --- | --- | --- |
| `TimeZoneConfig` 效果 | **代码存在，未被隔离证明** | `TimeZoneConfig:22-30` 在 `@PostConstruct` 执行 `TimeZone.setDefault(Asia/Shanghai)` 并暴露 `Clock`；`ApplicationContextTest:41-45` 断言默认时区。但本机 OS 已是 UTC+08:00，即使删掉 `TimeZoneConfig` 该断言也会通过；G4 R2-O-1 已确认“本机不能隔离证明配置生效”。`Clock` 无测试，全局默认时区也没有恢复/隔离。 |
| ArchUnit 2 条规则 | **当前空集；M1 首个 DTO 后仅“条件性”生效** | `ArchitectureTest:70-80` 禁止 `..dto..`/`..vo..`/`..request..`/`..response..` 依赖 `LocalDateTime`/`Instant`，两条规则都带 `allowEmptyShould(true)`。当前 main 源码没有这些包的类（`git grep` 只命中规则自身），因此 10 条 ArchUnit 测试虽全绿，实际是空集通过。M1 T1.7/T1.10 明确使用 `.../user/dto/**`、`.../course/dto/**`，按计划首个 DTO 会落入匹配包，但没有任何机制保证“首个 DTO 一定在这四个包”，也没有负向测试证明规则能拦截违规；T1.0 只是计划承诺（`M1-tdd.md:40-42`），尚未执行。 |
| 删除 `spring.mvc.throw-exception-if-no-handler-found` 后未知路径 3001 | **成立** | `application.yml` 已无该属性（`git grep` 无命中）；`ApiSmokeTest:124-130` 在 G4 R2 通过，G4 R2 AC-M0-13 判通过；Lead 的真实容器 HTTP 冒烟（未跟踪 `M0-lead-http-smoke.md`）也得到 404 + 3001。未知路径不再依赖已废弃配置。 |
| `LocalDateTime`/`Instant` 静默通过缺口 | **仍有** | 规则只覆盖四个包名：`..controller..` 返回类型、`..api..`/`..model..` 内联 record、`..common..` DTO 等不在覆盖范围；`java.util.Date`/`ZonedDateTime` 未被约束；`JacksonTimeTest` 仍只测 `OffsetDateTime`，没有对 `LocalDateTime`/`Instant` 的实际输出断言；也没有 ArchUnit 负向测试（例如放一个违规 fixture 期望规则失败）。G4 R2-O-1/O-5 与 `M0-verification.md:460-464` 已记录这些证据强度问题。 |

**B-2 结论：部分闭环。** `TimeZoneConfig` 与两条 ArchUnit 规则是有效方向，M1 T1.0 也已登记（`M1-tdd.md:35-42`），但 M0 阶段没有证明规则非空生效，也没有隔离证明时区配置；仍有 `LocalDateTime`/`Instant` 在四包之外静默通过的缺口。T1.0 的完成判据“两项守卫有真实覆盖”必须落实到：**首个 DTO 后移除/收紧 `allowEmptyShould`（或加存在性断言）+ 至少一条违规 fixture 负向用例 + 一条非 `OffsetDateTime` 的正/负序列化用例 + 在非 +08:00 环境（如 `-Duser.timezone=UTC`）验证 `TimeZoneConfig` 翻转**。

### 9.3 新问题与修复副作用核对

**新阻断：无新增独立代码阻断项。** B-1/B-2 本身仍未完全闭环（见上），不另立新编号；以下为需要登记的建议/残余。

| 检查项 | 结论 | 证据/说明 |
| --- | --- | --- |
| 重复/冲突处理器 | **无** | 每个异常类型只有一条具名处理器；`Exception` 兜底在末尾；405/415/缺 header 日志证明具名处理器先命中；未发现同一异常类型被两个方法声明。 |
| `/error` 与 404 处理冲突 | **未发现冲突** | `NoHandlerFoundException`/`NoResourceFoundException` 由 `:147-150` 处理，未知路径仍 3001；`UnifiedErrorController` 实现 `ErrorController`，按 Boot 自动配置应替代 `BasicErrorController`，没有重复 `/error` 映射迹象。直接 GET `/error` 返回 500/7001 是端点语义，不是 404 冲突。 |
| `show-details` 与契约 §12.1 | **部分满足，未验证 DOWN 输出** | `application.yml:26-32` 顶层 `show-details: never`，readiness 组 `show-details: always`；按 Boot 3.3 组级属性语义应只对 readiness 组展示组件。M0 无 DB/Redis 组件，无法验证“DOWN 时 body 含失败组件名”；M1 接依赖后必须补 503/DOWN 用例。另注意 `always` 会让 readiness 对未授权访问暴露组件名，M1 应确保 actuator 仅内网/运维访问。 |
| `pom` 的 `${lombok.version}` | **可解析，无问题** | `spring-boot-starter-parent:3.3.13` 继承的 `spring-boot-dependencies` 定义 `<lombok.version>1.18.38</lombok.version>`（本地仓库 POM 实测）；G4 R2 的 `clean compile` 17 源文件成功，且 Round 1 的“注解处理器未显式声明”警告消失。 |
| `.gitattributes` 对 wrapper 的影响 | **未破坏 wrapper** | `git check-attr`/`git ls-files --eol`：`mvnw` 为 `text eol=lf`，`mvnw.cmd` 为 `text eol=crlf`，`.mvn/wrapper/maven-wrapper.jar` 被 Git 识别为 `-text`（二进制，自动检测）。建议补显式 `*.jar binary` 与 `.editorconfig` 的 `[*.cmd] end_of_line = crlf`（见 S-12）。 |
| `UnifiedErrorController` 是否泄露内部信息 | **不泄露** | `:32-40` 只按状态码返回固定 `ErrorCode` 默认文案，不拼接异常 message/堆栈/路径；`ERROR_STATUS_CODE` 来自容器属性，不是客户端直接可控。**但**状态码 → code 的映射对 405/422 等不够精确（见 N-2），属一致性而非泄露问题。 |
| 新处理器是否覆盖 `ServletRequestBindingException` 全族 | **否** | 仅处理 `MissingRequestHeaderException`；`MissingPathVariableException`/`MissingServletRequestPartException` 仍是 `Exception` → 500；M0 无触发点，M1/M2 若用 multipart 会暴露（N-3）。 |

**新建议**：

| 编号 | 级别 | 内容 | 去向 |
| --- | --- | --- | --- |
| N-1 | 中 | `HandlerMethodValidationException` 处理器零覆盖，且字段名只取 `getMethodParameter().getParameterName()`；若用于 `@Valid` 嵌套对象，会丢失 `items[0].courseId` 这类字段路径（契约 §1.3）。建议用 `ParameterErrors#getFieldErrors()` 或等价方式保留字段路径，并补非 `@Validated` 探针 | M0 补测，或登记 M1 T1.0 |
| N-2 | 低 | `UnifiedErrorController.mapStatus`：405 保留 405 但 code=1001，422 映射 1001 而非 5001；与 D-M0-07“1001↔400”及 §14“5001↔422”不完全一致。建议显式映射 400/401/403/404/405/422/429/5xx，或明确只用于容器兜底并记录例外 | M0 小修 + 测试 |
| N-3 | 中 | 标准绑定异常仍有 500 缺口（`MissingPathVariableException`、`MissingServletRequestPartException`、普通 `BindException`、`ResponseStatusException`）；M0 无触发点，但 M1 的 multipart/`@ModelAttribute` 可能触发 | 登记 M1 任务或补处理器 |
| N-4 | 低 | `TimeZoneConfig` 的测试在本机不可隔离（OS 已是 +08:00），`Clock` 无测试；`allowEmptyShould(true)` 使时间规则当前空集。建议 T1.0 用 `-Duser.timezone=UTC`/测试内先设非目标时区再加载上下文，并做负向 fixture | M1 T1.0 |
| N-5 | 低 | 文档计数仍不一致：`01-process.md:97` 写 8 commits/`24263f3`，实际 10 commits/`a14396e`；`self-M0.md` 仍写 43 tests；`spec/M0-core.md` §2 D-M0-01～06 仍“待审批”；G4 R2-O-5 写 5 条 `allowEmptyShould`，实际 6 条（4 架构 + 2 时间） | 归档修正（S-14 残余） |

### 9.4 上轮 14 条建议状态

| 编号 | 状态 | 本轮依据/去向 |
| --- | --- | --- |
| S-1 `spring.mvc.throw-exception-if-no-handler-found` 死配置 | **已修** | `application.yml` 已删除；`ApiSmokeTest:124-130` 未知路径 3001 通过；G4 R2 AC-13。 |
| S-2 服务端时区未真正固定 | **已修（测试强度附注）** | `TimeZoneConfig` 设置 JVM 默认时区；`ApplicationContextTest:41-45` 有断言；但 G4 R2-O-1 证明本机不能隔离，M1 需换环境验证。 |
| S-3 过滤器层/`/error` 不受统一体与 traceId 覆盖 | **部分修 → M1** | `UnifiedErrorController` 补了容器/过滤器出口；`ApiResponse` 仍可能在 MDC 为空时序列化 `traceId=null`；没有真实过滤器异常用例；M1 `AuthenticationEntryPoint`/`AccessDeniedHandler` 仍必须补。 |
| S-4 `ConstraintViolationException` 丢失字段路径前缀 | **已修（测试待补）** | `GlobalExceptionHandler:197-203` 改为 `stripMethodPrefix`，保留嵌套路径；但没有 `items[0].courseId` 形态测试，且 `@Valid` 参数可能带 `request.` 前缀，需 M1 首份 DTO 确认。 |
| S-5 部分参数错误没有 `errors[]` | **部分修** | `MissingServletRequestParameter`/`MissingRequestHeader`/`MethodArgumentTypeMismatch` 已补 `errors[]`；`HttpMessageNotReadableException` 仍返回无 `errors`（`GlobalExceptionHandler:105-109`）。 |
| S-6 ArchUnit 空集/语义隐患 | **仍建议** | 6 条 `allowEmptyShould(true)`（`:22,27,32,37,74,80`）仍在；无“每层至少 N 个类”存在性断言；`mappersMayOnlyBeAccessedBySameModuleServices` 语义未改；G4 R2-O-5 计数 5 有误。 |
| S-7 `mock-maker-subclass` 全局生效 | **转 M1 T1.0** | `D-07` 已登记；`M1-tdd.md:35-42` T1.0 ① 要求评估恢复 inline；当前文件未改动。 |
| S-8 虚拟线程没有真断言 | **部分修** | `AsyncConfigTest:29-37` 已用 `Thread.currentThread().isVirtual()` 真断言，并补 traceId 传播；但 `AsyncConfig:46-52` 的 `@Bean` 返回类型仍是 `Executor`，`@EnableAsync`/`@Async` 全仓仍为 0，M1 需按建议改 `AsyncTaskExecutor` 或 `AsyncConfigurer`。 |
| S-9 `TraceIdFilterTest` 空 catch | **已修** | `TraceIdFilterTest:64-73` 改为 `assertThatThrownBy`；G4 R2 纪律扫描确认全仓 catch 0 处（S-9 闭环）。 |
| S-10 冒烟对 AC-M0-06/07 证据不足 | **部分修** | `ApiSmokeTest:69-70` 已断言 password/email 无 `rejectedValue`，`:120-121` 已否定 `db password leaked`/`java.`（负向断言前移）；仍缺 `items[0].courseId` 嵌套路径用例，`SQL` 关键字也未单独断言。 |
| S-11 机器特有路径进仓库 | **转 M1 T1.0** | `scripts/mvn-env.ps1` 与 `README.md` 仍硬编码 `D:\JAVA`/`CAMPUS~1`；T1.0 ③ 已明确改为环境变量/文档化。 |
| S-12 构建/仓库卫生 | **部分修** | 已加 `.gitattributes`（`mvnw` LF、`*.cmd`/`*.bat` CRLF）与 `annotationProcessorPaths`；仍缺 `maven-enforcer-plugin`、`.gitignore` 的 `.env*`/`*.pem|*.key|*.p12|*.jks`、`.editorconfig` 的 `[*.cmd] end_of_line = crlf`、显式 `*.jar binary`；wrapper jar 的 SHA-1 核实结论不变。 |
| S-13 日志与健康检查配置 | **部分修** | `com.campuslearn: DEBUG` 已移除；readiness 组 `show-details: always` 已加；`logback-spring.xml` 仍未 include Boot `defaults.xml`，顶层 `show-details: never` 保留，DOWN 组件名未验证。 |
| S-14 文档与过程一致性 | **部分修** | 新 3 个 commit 有正文；`spec/M0-core.md` §9 已填；但 `01-process.md:97` 仍写 8 commits/`24263f3`，`self-M0.md` 仍 43 tests，`spec/M0-core.md` §2 D-M0-01～06 仍“待审批”，`M0-tdd.md` 要求的独立 `UnknownPathTest` 仍以 `ApiSmokeTest` 覆盖，G4 R2-O-5 的 `allowEmptyShould` 计数 5 与源码 6 不符。 |

**统计：已修 4 条（S-1、S-2、S-4、S-9）；部分修 7 条（S-3、S-5、S-8、S-10、S-12、S-13、S-14）；转 M1 T1.0 2 条（S-7、S-11）；仍建议 1 条（S-6）。合计 14 条。**

### 9.5 复审结论

| 项 | 结论 |
| --- | --- |
| B-1 | **部分闭环**：405/415/缺 header/路径参数约束（ConstraintViolation 分支）实测通过；`HandlerMethodValidationException`、406、缺 query 无测试；`/error`/ERROR dispatch 仅端点/属性级证据；部分标准绑定异常仍 500。 |
| B-2 | **部分闭环**：`TimeZoneConfig` 与 ArchUnit 规则已落地，但时区测试不可隔离、两条规则当前空集、`allowEmptyShould` 未收紧、四包外的 `LocalDateTime`/`Instant` 仍可静默通过；未知路径 3001 已由 G4 R2 证明。 |
| 阻断项是否清零 | **否（0/2 完全闭环）**；无新增独立代码阻断项。 |
| 是否建议进入人类发布审批 | **不建议无条件进入**。建议先补 9.1 的最小测试集（约 1–2 小时）并由 G4 再跑一次；若人类决定把 B-1/B-2 残余明确转 M1 T1.0，则可在 `docs/decisions.md` 登记后进入审批，但需接受“`HandlerMethodValidationException`/406/缺 query 无 M0 测试”的条件。若按严格门禁，当前状态应视为 **未清零**。 |
| 本次写入 | 仅 `docs/reviews/M0-review.md`（本节）；未修改源码/pom/配置/测试，未移动/删除文件，未重跑构建。 |

> 本节保留第 1～8 节原结论不变；复审基线由 `24263f3` 更新为 `a14396e`，M0 是否通过仍由人类按 `docs/01-process.md` G7 决定。
