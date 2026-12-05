# M4 故障演练报告（T4.7 / AC-M4-06）

> 依据：`docs/spec/M4-hardening.md` §5.3 / AC-M4-06、`AGENTS.md` §4/§6（AI 降级必须可执行、主站不依赖 AI）、`Implements.md` §6.1/§8.3（AI_BUSY 契约）。
> 方式：`scripts/drill-ai-outage.ps1` **默认全量构建（业务与 ai-service `clean package`，全测试、禁止 skip，本次运行重新构建）+ 真实启动 + 真实停进程/重启 + 真实 HTTP**；真实 MySQL / PG(pgvector) / Redis / DashScope；不 mock、不伪造、不 git commit。
> G5 MAJ-01 修复：本报告记录 `git rev-parse HEAD`、构建起止时间、业务/ai-service 测试数、jar SHA256/大小与端口环境（§1）；默认路径重新构建并断言 jar 构建时间晚于本次运行开始，禁止旧缓存 jar 代表 HEAD。
> G5 MAJ-02 修复：**Redis / DB / DashScope 故障本轮未实测（runbook-only，未验证）**，§8 不再把未测场景写成已验证；Redis 故障的会话/限流 fail-closed 影响面按代码静态分析如实登记，需 G7 书面接受。AC-M4-06 仅 AI 停机/恢复实测通过（部分满足）。

## 1. 执行摘要

| 项 | 值 |
| --- | --- |
| 执行时间 | 2026-12-05 21:09:17 +08:00 → 2026-12-05 21:12:04 +08:00（总耗时 166s） |
| git HEAD | `8f9e1a84758113909c7bbf22738e49fa50724be3`（short `8f9e1a8`；HEAD 提交时间 2026-12-05T20:44:17+08:00） |
| 证据模式 | **FULL_BUILD（本次运行 clean package 全测试重新构建，无缓存 jar 复用）** |
| 工作区源码相对 HEAD | 业务/ai-service/pom 未提交改动 0 条（0 条=构建源码与 HEAD 一致；全部未提交改动 9 条） |
| 业务构建 | `.\mvnw.cmd -pl campuslearn-core clean package（全测试，禁止 skip）`；BUILD SUCCESS=True；耗时 68s；构建窗口 2026-12-05 21:09:21 +08:00 → 2026-12-05 21:10:29 +08:00 |
| 业务测试 | Tests run: 622，Failures: 0，Errors: 0，Skipped: 0 |
| ai-service 构建 | `cd ai-service; .\mvnw.cmd clean package（全测试，禁止 skip）`；BUILD SUCCESS=True；耗时 49s；构建窗口 2026-12-05 21:10:29 +08:00 → 2026-12-05 21:11:18 +08:00 |
| ai-service 测试 | Tests run: 319，Failures: 0，Errors: 0，Skipped: 0 |
| 业务 jar | `C:\Users\byp\Desktop\CampusLearn AI\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar`（60.4 MB，构建于 2026-12-05 21:10:29，sha256=`01ed8bfee74de90505e6c86d8672adc3054a35cfad72cc04ffbdf35cd48d0ed4`） |
| ai-service jar | `C:\Users\byp\Desktop\CampusLearn AI\ai-service\target\ai-service-0.1.0-SNAPSHOT.jar`（95.6 MB，构建于 2026-12-05 21:11:18，sha256=`f491670b78ebc14bff2cb51a74e763a154565dbb3fd2248639299728b1631282`） |
| 构建/HEAD 一致性 | 业务/ai-service jar 均为本次运行构建产物（fresh_build=True）；源码目录相对 HEAD 未改动=True；jar sha256 如上 |
| 服务端口 | ai-service **18081** + 业务单体 **18080**（local profile）；8080/8081 他人实例全程未触碰 |
| 启动耗时 | ai-service 10s；业务单体 9s |
| 演练① AI 停机 | **PASS**（AI_BUSY 全部达标，核心读 200） |
| 演练② 重启恢复 | **PASS**（重启 9s 后答疑恢复） |
| 演练③ Redis/DB/DashScope | **未实测（runbook-only；未验证，见 §8，需 G7 书面接受）** |
| 证据基线 | 本次由工作区源码全量构建（业务 2026-12-05 21:09:21 +08:00 → 2026-12-05 21:10:29 +08:00；ai-service 2026-12-05 21:10:29 +08:00 → 2026-12-05 21:11:18 +08:00）后启动，jar sha256 见上；源码相对 HEAD `8f9e1a8` 未改动=True |
| 日志目录 | `C:\Users\byp\AppData\Local\Temp\m4-drill` |

## 2. 环境与预检

| 项 | 值 |
| --- | --- |
| 机器 | Microsoft Windows 11 家庭中文版；12th Gen Intel(R) Core(TM) i7-12650H；内存 15.7 GB |
| Runtime | PowerShell 7.5.5；java version "21.0.12.1" 2026-08-18 LTS |
| JDK | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`（JDK21 版本锁定） |
| 环境变量 | 已通过 `. .\scripts\mvn-env.ps1` 注入（DEV_TEACHER_PASSWORD / DB_PASSWORD / PG_PASSWORD / INTERNAL_SIGN_SECRET（已注入，不打印）；值不打印） |
| 中间件 | MySQL 3306 / Redis 6379 / PG(pgvector) 5432 均在执行前监听（.NET TcpClient） |
| 8080/8081 | 执行前 8080=LISTENING、8081=LISTENING（他人实例，本脚本全程未触碰） |
| git 快照 | HEAD=`8f9e1a8`（full `8f9e1a84758113909c7bbf22738e49fa50724be3`，提交时间 2026-12-05T20:44:17+08:00）；未提交改动 9 条；业务/ai-service/pom 源码改动 0 条（只读；未 commit） |

## 3. 演练命令与判定口径

```powershell
# 正式证据（默认全量构建 + 全测试；8080/8081 不触碰）
.\scripts\drill-ai-outage.ps1

# 自定义端口/样本/报告路径
.\scripts\drill-ai-outage.ps1 -BizPort 18080 -AiPort 18081 -AiFailSamples 3 -ReportPath docs/evidence/M4-drills.md

# 仅调试：复用已构建 jar（正式证据不得使用）
.\scripts\drill-ai-outage.ps1 -SkipBuild
```

判定口径：

1. AI 停机时 `POST /api/v1/ai/chat` 必须 **HTTP 200**（非 5xx）+ `fallback=true` + `fallbackType=AI_BUSY` + `citations=[]`（AC-M2-08 契约）；
2. AI 停机时推荐 `GET /api/v1/recommendations` 必须 **HTTP 200 + items 非空**（规则结果，REC-03 主响应不依赖 LLM）；
3. AI 停机时核心接口 `GET /api/v1/courses`、`GET /api/v1/courses/{id}`、`GET /api/v1/learning/courses` 必须 **HTTP 200**（主站不依赖 AI）；
4. 重启 ai-service 后签名 `/internal/v1/health` 就绪，且 AI 答疑恢复为正常回答（fallback=false，允许最多 3 次尝试覆盖熔断半开窗口）。

## 4. 基线（服务全在线）

| 项 | 证据 |
| --- | --- |
| 业务健康 | /actuator/health HTTP=200 status=UP |
| AI 答疑（正常） | HTTP=200 code=0 5378ms fallback=False fallbackType=NONE citations=1 confidence=0.66 traceId=`04c6fc32b3944cc1` |
| 推荐（正常） | HTTP=200 items=5 explainAvailable=True fallback=False |
| 核心读（正常） | GET /api/v1/courses HTTP=200 total=10 25ms |

## 5. 演练①：AI 停机（停 ai-service 进程）

操作：`Stop-Process -Id <本脚本启动的 ai-service PID> -Force`（精确按 PID，不触碰 8081 他人实例）→ `Wait-PortClosed` 校验端口关闭 → 真实 HTTP 采样。

### 5.1 AI 答疑降级（期望 200 + AI_BUSY）

| # | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | hotCourses | 期望达标 | traceId |
| ---: | ---: | ---: | ---: | --- | --- | ---: | ---: | --- | --- |
| 1 | 200 | 0 | 38 ms | True | AI_BUSY | 0 | 5 | True | `8ffeb0cf76c54039` |
| 2 | 200 | 0 | 19 ms | True | AI_BUSY | 0 | 5 | True | `b7f0c8edac964162` |
| 3 | 200 | 0 | 21 ms | True | AI_BUSY | 0 | 5 | True | `4b1ceffa1f3b4b1c` |

**结论**：3/3 样本满足「200 + fallback=true + AI_BUSY + citations=[]」，无 5xx。停机窗口 2s；ai-service 端口已关闭=True。

### 5.2 推荐 / 核心接口（期望均 200，主站不受 AI 故障影响）

| 接口 | HTTP | 关键字段 | 结论 |
| --- | ---: | --- | --- |
| GET /api/v1/recommendations?scene=HOME&limit=5 | 200 | items=5；explainAvailable=True；fallback=False；reasonTypes=RULE_HOT,RULE_HOT,RULE_HOT,RULE_HOT,RULE_HOT | **PASS** |
| GET /api/v1/courses?page=1&pageSize=10 | 200 | total=10；15ms | **PASS** |
| GET /api/v1/courses/2 | 200 | title=数据结构与算法（校招强化） | **PASS** |
| GET /api/v1/learning/courses（teacher） | 200 | records=2 | **PASS** |

说明：推荐主响应不依赖 LLM（REC-03）。AI 停机时 `explainAvailable` 可能仍为 **True**——解释文本来自基线段写入的 Redis 解释缓存（TTL 300s，未过期即命中），不代表 AI 可用；缓存过期/未命中则为 False 并 `fallback=true`。两种结果都只影响解释文本，items 仍来自规则召回且非空；`fallback/explainAvailable` 字段按实际返回记录，不伪造。

## 6. 演练②：重启 ai-service 恢复

| 项 | 证据 |
| --- | --- |
| 重启命令 | 同一 jar：`java -jar ai-service-*.jar --spring.profiles.active=local --server.port=18081` |
| 就绪判定 | 签名 GET /internal/v1/health → code=0 且 status≠DOWN |
| 重启耗时 | 9s（新 pid=6168） |
| 验证 | 签名 health 就绪后真实 HTTP 复跑，见下表 |

### 6.1 恢复后 AI 答疑（最多 3 次尝试，覆盖熔断半开窗口）

| 尝试 | HTTP | code | 客户端耗时 | fallback | fallbackType | citations | 正常回答 | traceId |
| ---: | ---: | ---: | ---: | --- | --- | ---: | --- | --- |
| 1 | 200 | 0 | 5307 ms | False | NONE | 1 | True | `3a891d78fa934927` |

**结论**：重启后 1 次尝试内恢复为正常回答（fallback=false），恢复可用性成立。

### 6.2 恢复后推荐 / 核心读

| 接口 | HTTP | 关键字段 | 结论 |
| --- | ---: | --- | --- |
| GET /api/v1/recommendations?scene=HOME&limit=5 | 200 | items=5；explainAvailable=True；fallback=False | **PASS** |
| GET /api/v1/courses | 200 | total=10 | **PASS** |

## 7. traceId 串联证据（业务日志 ↔ ai-service 日志）

同一次请求的 traceId 同时出现在业务单体日志与 ai-service 日志（logback pattern `%X{traceId}`），可据此跨服务串联一次 AI 调用。

**基线（正常答疑）** traceId=`04c6fc32b3944cc1`

业务单体日志：

```text
2026-12-05 21:11:43.629 DEBUG [04c6fc32b3944cc1] o.s.w.s.m.m.a.RequestResponseBodyMethodProcessor - Writing [com.campuslearn.common.api.ApiResponse@40587650]
2026-12-05 21:11:43.636 DEBUG [04c6fc32b3944cc1] o.s.web.servlet.DispatcherServlet - Completed 200 OK
```

ai-service 日志：

```text
2026-12-05T21:11:43.593+08:00 INFO [traceId:04c6fc32b3944cc1] 48820 --- [ai-service] [omcat-handler-2] com.campuslearn.ai.chat.ChatService : chat answered traceId=04c6fc32b3944cc1 queryHash=ecc2a196137ee13eafb973f845e225dcdaa7fcc7f54e95f613654f0cb0f4c999 topK=5 threshold=0.5 topSimilarity=0.6591442816684524 citationCou…
```

**停机（AI_BUSY）** traceId=`8ffeb0cf76c54039`

业务单体日志：

```text
2026-12-05 21:11:44.603 DEBUG [8ffeb0cf76c54039] o.s.w.s.m.m.a.RequestResponseBodyMethodProcessor - Writing [com.campuslearn.common.api.ApiResponse@c378630]
2026-12-05 21:11:44.603 DEBUG [8ffeb0cf76c54039] o.s.web.servlet.DispatcherServlet - Completed 200 OK
```

ai-service 日志：

```text
（无）
```

**恢复（正常答疑）** traceId=`3a891d78fa934927`

业务单体日志：

```text
2026-12-05 21:11:59.916 DEBUG [3a891d78fa934927] o.s.w.s.m.m.a.RequestResponseBodyMethodProcessor - Writing [com.campuslearn.common.api.ApiResponse@7bc15e7f]
2026-12-05 21:11:59.916 DEBUG [3a891d78fa934927] o.s.web.servlet.DispatcherServlet - Completed 200 OK
```

ai-service 日志：

```text
2026-12-05T21:11:59.904+08:00 INFO [traceId:3a891d78fa934927] 6168 --- [ai-service] [omcat-handler-2] com.campuslearn.ai.chat.ChatService : chat answered traceId=3a891d78fa934927 queryHash=ecc2a196137ee13eafb973f845e225dcdaa7fcc7f54e95f613654f0cb0f4c999 topK=5 threshold=0.5 topSimilarity=0.6591442816684524 citationCoun…
```

> 说明：只摘录日志行（已含 traceId 格式），不含密码/Token/密钥；AI_BUSY 由业务侧降级直接返回，不会产生 ai-service 日志（符合预期，证明未调用 ai-service）。

## 8. 演练③：Redis / DB / DashScope 场景 runbook（**未实测、未验证**）

本机 Redis / MySQL / PG 均为共享开发实例（Redis 3.2.100 为 D-04 已批准偏离、交付目标 7.x；MySQL/PG 被用户 IntelliJ 与其他并行验证共用）。**破坏性故障注入会影响用户环境与共享数据，因此本轮不实测**；下表为 runbook 承接，**不是已通过结论**。M2/M3 的 DashScope 单测/E2E 证据可追溯，但**不是本轮 HEAD 8f9e1a8 的重跑结果**，仅作参考。

| 场景 | 本轮实测 | 当前证据状态 |
| --- | --- | --- |
| DR-3A Redis 不可用 | **否（未验证）** | 代码静态分析影响面 + 隔离环境复现/恢复步骤；**不得声称「推荐主响应仍 200」** |
| DR-3B 业务 DB 不可用 | **否（未验证）** | 代码静态分析影响面 + 隔离环境复现/恢复步骤 |
| DR-3C DashScope 慢/熔断 | **否（未验证）** | 代码依据 + M2/M3 历史证据参考（非本轮重跑） |

### DR-3A Redis 不可用（会话鉴权 / 限流 / 推荐解释缓存 / AI 低置信缓存）

- 本轮实测：**否（未实测、未验证）**。原因：本机 Redis 3.2.100 为共享开发实例（D-04 偏离，交付目标 7.x），停机会破坏用户 IntelliJ 会话与并行验证；本轮**未实测、未验证**，仅以 runbook 承接，需 G7 书面接受
- 代码依据（静态核对，未实测）：
  - 会话鉴权：BearerTokenAuthenticationFilter.java:47 → SessionTokenService.java:51-63（Redis GET，异常未在会话层捕获）
  - 限流：RateLimitService.java:59-117 → RedisRateLimiter.java:86-88（Lua 执行异常向上抛出）→ GlobalExceptionHandler.java:260-264（通用 Exception → HTTP 500 / code 7001，fail-closed）
  - AI 答疑限流：AiChatServiceImpl.java:138-147（Redis 判限异常先于 AI 调用抛出 → 500，非 AI_BUSY）
  - 推荐解释缓存：RecommendExplainCache.java:74-125（读/写/防抖锁均 fail-open，仅缓存层）；ai-service 低置信缓存：LowConfidenceCache.java:37（读写异常只 warn，fail-open）
  - ai-service 内部签名 nonce：InternalSignatureFilter.java:156-167（Redis 不可用 → 拒绝内部调用）；ai-service HealthService.java:78（PG 或 Redis DOWN → 整体 DOWN）
- 影响面（代码静态分析，未经实测确认）：
  - 会话鉴权 fail-closed：登录/注册（登录限流在 Redis）以及所有携带 Bearer 的接口预计 5xx（500/7001）或安全链错误；**不能声称「推荐主响应仍 200」**
  - 限流 fail-closed：推荐列表/埋点、管理端写、学习进度、AI 答疑等限流接口在 Redis 故障时预计 500/7001
  - 缓存 fail-open 仅在请求已通过安全链/限流后才有意义；本场景下这些缓存层不是可用性兜底
  - 匿名公开读（如 GET /api/v1/courses、/api/v1/courses/{id}）预计不触达 Redis，仍可能 200（未实测确认）
  - ai-service：Redis DOWN → /internal/v1/health 整体 DOWN（可被编排摘流）；若仅 ai-service 侧 Redis 不可用，内部签名 nonce 存储失败 → 内部调用被拒 → 业务侧预计降级 200 + AI_BUSY（未实测确认）
- 预期行为（**未实测，仅按代码/契约静态推导，不作为通过依据**）：
  - 【未实测，仅按代码静态分析】登录/推荐/AI 答疑/学习进度等已登录接口在 Redis 停机期间预计 HTTP 5xx + 统一错误体（code=7001）+ traceId，不返回伪造数据
  - 【未实测】匿名公开读接口预计仍 200（若其链路不触达 Redis）
  - 【未实测】ai-service 健康检查整体 DOWN，恢复 Redis 后转为 UP
  - 【未实测】恢复 Redis 后同一组接口恢复 200；会话是否需要重新登录取决于 Redis 持久化方式（本机无持久化配置，重启后已有 token 预计失效）
- 复现前提：
  1. 隔离 Redis 实例（独立端口/容器，如 16379），**禁止停共享 6379**
  1. 业务单体与 ai-service 均通过环境变量 REDIS_HOST/REDIS_PORT 指向该隔离实例后重启（两个进程共用该实例时影响面一致；也可分开验证）
  1. 基线：登录 teacher_dev、记录 GET /courses（匿名）、GET /recommendations、POST /ai/chat、GET /learning/courses 的状态码/关键字段/traceId
  1. 仅只读接口验证；故障窗口内不写业务数据；记录执行时间与配置（.env.local 密钥不打印）
- 降级/故障注入与观察步骤（隔离环境）：
  1. 注入：停止隔离 Redis（或 docker stop 该容器），确认 127.0.0.1:<port> 不再监听
  1. 逐项复跑并记录真实 HTTP/业务 code/字段/traceId：POST /api/v1/auth/login；GET /api/v1/courses（匿名）；GET /api/v1/courses/{id}（匿名）；GET /api/v1/recommendations（Bearer）；POST /api/v1/ai/chat（Bearer）；GET /api/v1/learning/courses（Bearer）
  1. 观察业务单体日志（500/7001、Redis 连接异常）与 ai-service /internal/v1/health（签名）的 redis 组件状态
  1. 结论只写实测到的状态码/字段；若与上述预期不一致，以实测为准并修正本 runbook
- 恢复步骤与通过判据：
  1. 恢复：重启隔离 Redis → 等待 ai-service health 转 UP（记录恢复耗时）→ 复跑同一组接口并记录恢复后的状态码/traceId
  1. 通过判据：所有受影响接口的错误响应为统一错误结构 + traceId（不裸抛堆栈、不返回伪造数据）；恢复后基线接口 200；会话失效需重新登录属预期并写入影响面
  1. 收尾：关闭隔离 Redis/进程，校验端口释放；把实测结果补充进本证据文件（未实测前不得标记通过）

### DR-3B 业务 DB（MySQL）不可用 / 只读

- 本轮实测：**否（未实测、未验证）**。原因：MySQL 为共享开发实例，停机/只读会破坏并行验证与其他使用者数据；本轮**未实测、未验证**，仅以 runbook 承接（AC-M4-06 该子项未满足，需 G7 登记）
- 代码依据（静态核对，未实测）：
  - 异常兜底：GlobalExceptionHandler.java:260-264（未显式处理的 DataAccess/连接异常 → HTTP 500 / code 7001）
  - AI 答疑：AiChatServiceImpl.java:120-128（先查学习权益/可访问课程，DB 异常在调用 ai-service 之前抛出 → 500，而非 AI_BUSY）
  - 健康检查：业务 /actuator/health（readiness 反映 DB 组件失败，可用于编排摘流）
  - 边界：ai-service 不直连业务 MySQL（RED-03），其 RAG 检索依赖独立 PG(pgvector)，不受业务 MySQL 影响
- 影响面（代码静态分析，未经实测确认）：
  - 核心读/写（课程列表/详情/学习/订单等）预计 5xx 统一错误体，不得返回 200 伪数据
  - 推荐（规则召回需查课程/画像）与 AI 答疑（权益查询前置）预计 5xx；AI_BUSY 降级只在业务 DB 可用、ai-service 异常时生效
  - 业务 /actuator/health 预计 DOWN/非 UP，可被编排摘流
- 预期行为（**未实测，仅按代码/契约静态推导，不作为通过依据**）：
  - 【未实测，仅按代码静态分析】GET /api/v1/courses、GET /api/v1/courses/{id}、GET /api/v1/recommendations、POST /api/v1/ai/chat 预计 HTTP 5xx + 统一错误体（code=7001）+ traceId，无 200 伪数据
  - 【未实测】readiness 探测失败、组件名可定位（用于摘流）
  - 【未实测】恢复 MySQL 后接口恢复 200
- 复现前提：
  1. 隔离 MySQL 实例/只读副本（独立端口/容器，如 13306），**禁止停共享 3306 或对共享库设 super_read_only**
  1. 业务单体通过 DB_HOST/DB_PORT 指向隔离实例后重启；ai-service 不受业务 DB 影响可保持运行
  1. 基线状态与只读接口清单同 DR-3A；故障窗口不写业务数据
- 降级/故障注入与观察步骤（隔离环境）：
  1. 注入：停止隔离 MySQL 容器（或独立实例断连），确认端口不再监听
  1. 逐项复跑并记录真实 HTTP/code/traceId：GET /api/v1/courses；GET /api/v1/courses/{id}；GET /api/v1/recommendations（Bearer）；POST /api/v1/ai/chat（Bearer）；GET /actuator/health
  1. 检查响应体是否统一错误结构、是否含 traceId、是否有 200 伪数据（禁止）；检查日志是否有堆栈裸抛到客户端
  1. 与预期不一致时以实测为准修正 runbook；不得把静态推断写成已通过
- 恢复步骤与通过判据：
  1. 恢复：重启隔离 MySQL → 等待 /actuator/health 恢复 UP → 复跑同一组接口，记录恢复耗时与结果
  1. 通过判据：故障期错误响应统一且无伪数据；恢复后接口 200；健康检查恢复
  1. 收尾：清理隔离实例；实测结果补充进本证据文件

### DR-3C DashScope 慢/超时/熔断（ai-service 正常但模型不可用）

- 本轮实测：**否（未实测、未验证）**。原因：真实中断 DashScope 需改网络/密钥或注入慢响应，会消耗真实费用并影响本机验证；本轮 M4 **未重测**，仅引用 M2/M3 既有单测/E2E 证据作参考（非本轮 HEAD 8f9e1a8 的实测），需 G7 登记
- 代码依据（静态核对，未实测）：
  - 业务侧：AiChatServiceImpl.java:103-109（AiServiceException/CallNotPermittedException → 200 + fallback=true + fallbackType=AI_BUSY，不 5xx）
  - 业务侧熔断：aiServiceChat 熔断器（failureRate 50%/窗口 20/慢调用 15s），连续失败后 OPEN → 直接 AI_BUSY
  - ai-service 侧：dashscope-chat 熔断 OPEN 后走 FAQ/低置信兜底返回 200 + fallback=true；推荐重排 dashscope-rerank 为独立熔断（REC-03，仅影响 explainAvailable/explainText）
  - 参考：docs/evidence/M2-eval-report.md、M2-e2e.md、M3-e2e.md（历史证据，非本轮 M4 重跑）
- 影响面（代码静态分析，未经实测确认）：
  - 仅影响 AI 答疑质量与推荐解释文本；主站核心读、规则推荐 items 不受影响（REC-03）
  - 业务答疑预计 200 + AI_BUSY + 热门课程（有界降级，不 5xx）
- 预期行为（**未实测，仅按代码/契约静态推导，不作为通过依据**）：
  - 【未实测，代码/既有测试推断】ai-service dashscope-chat 熔断 OPEN：答疑 200 + fallback=true（fallbackType=FAQ/NONE），不 5xx
  - 【未实测】业务侧 aiServiceChat 熔断 OPEN 后 200 + AI_BUSY + 热门课程；推荐 items 非空、explainAvailable=false
  - 【未实测】恢复配置/重启后熔断半开→关闭，答疑恢复 fallback=false
- 复现前提：
  1. 隔离 ai-service 实例（18081，独立于共享环境），使用错误 DASHSCOPE_API_KEY 或把 AI_DASHSCOPE_READ_TIMEOUT_SECONDS 调小（如 1s）
  1. 记录基线（正常答疑/推荐 explainAvailable）与配置项，控制调用次数以限制费用
  1. 不修改共享 .env.local；仅进程级环境变量覆盖
- 降级/故障注入与观察步骤（隔离环境）：
  1. 注入：以错误 key/超时 1s 启动隔离 ai-service，连续调用答疑直至 ai-service /internal/v1/health components.dashscope.circuitState=OPEN
  1. 观察并记录：POST /api/v1/ai/chat 的真实 HTTP/code/fallback/fallbackType/citations/traceId（期望 200+AI_BUSY/S/N，不 5xx）；GET /api/v1/recommendations 的 items/explainAvailable（规则 items 应非空）
  1. 对照业务日志中的熔断状态与 ai-service 日志，确认降级链路可执行而非空 fallback 方法
  1. 未实测前不得把 M2/M3 历史结论当作本轮通过依据
- 恢复步骤与通过判据：
  1. 恢复：还原配置并重启隔离 ai-service → 等待熔断半开/关闭（记录 circuitState 变化与恢复耗时）→ 复跑答疑，确认 fallback=false 且引用正常
  1. 通过判据：故障期无 5xx、有界降级字段真实；恢复后正常回答
  1. 收尾：停止隔离 ai-service，校验 18081 释放；把实测结果补充进本证据文件

Runbook 通用要点：

1. 任何故障注入前先记录基线（核心读/推荐/答疑状态与 traceId），注入后逐项复跑并记录真实状态码/字段，不伪造降级；
2. 恢复后必须复跑同一组请求验证恢复，并记录恢复耗时；失败窗口与影响面写入证据；
3. 生产/共享环境禁止直接停中间件；用隔离实例（独立端口/容器）或配置级模拟（错误密钥、超时调小、熔断强制 OPEN）替代；
4. 故障注入期间禁止写业务数据（避免测试数据污染），只做只读接口验证；
5. 实测前上述场景一律标记「未实测」，不得在答辩/交付材料中表述为已验证或已通过。

### 8.4 未实测场景的已知影响面（需 G7 书面接受）

- **Redis 故障（fail-closed 风险）**：会话鉴权（`BearerTokenAuthenticationFilter` → `SessionTokenService` 读 Redis）与限流（`RateLimitService` → `RedisRateLimiter` Lua）异常均未在业务层捕获，预计由 `GlobalExceptionHandler` 兜底为 HTTP 500 / code 7001；因此注册/登录、推荐列表/埋点、AI 答疑、学习进度等依赖会话或限流的接口在 Redis 故障期间**预计 5xx 而非 200**。推荐解释缓存/低置信缓存的 fail-open 设计只在请求已通过安全链/限流后生效，**不能作为 Redis 故障时的可用性兜底**。
- **DB 不可用**：核心读/推荐/AI 答疑（权益查询前置）预计 5xx 统一错误体；无 200 伪造数据；健康检查摘流。
- **DashScope 慢/熔断**：主站核心读与规则推荐 items 不依赖 LLM（REC-03），答疑走 200 + AI_BUSY 有界降级；该链路在 M2/M3 有历史证据但本轮未在 HEAD 重跑。
- 上述影响面均为代码静态分析结论，**未实测**；需在隔离环境按 §8 步骤补测，或由 G7 明确接受「Redis/DB/DashScope 未实测 + Redis fail-closed 影响面」的残余风险。

## 9. 清理与残留

- 业务端口 18080 已释放=True；ai-service 端口 18081 已释放=True（含演练重启进程，按 PID 全部停止）。
- 8080 执行后监听=True、8081 执行后监听=True（他人实例，未被本脚本停止）。
- 数据残留：本次演练只做只读接口 + AI 答疑；AI 正常/降级调用可能新增 `low_confidence_queries`（低置信/兜底观测数据，属业务预期行为）、推荐曝光可能新增 `recommend_events`；不删除用户/课程/订单数据。
- 端口/进程：不触碰 8080/8081 他人实例；脚本只按 PID 停止自己启动的进程。

## 10. 结论与未决项

- 演练结论：**部分通过（AC-M4-06 部分满足）**：AI 停机实测通过（200+AI_BUSY 降级、主站核心读不受影响），重启后恢复；**Redis/DB/DashScope 故障未实测（runbook-only，未验证）**，不得据此声称这些场景已通过。
- 未决项：Redis 不可用、DB 不可用、DashScope 慢/熔断三个场景**未在本轮实测**，需在隔离环境按 §8 runbook 补测，或由 G7 书面接受未实测范围与残余风险。
- 残余风险（需 G7 书面接受）：
  - Redis 故障时业务侧会话鉴权/限流 fail-closed：已登录接口（登录、推荐、AI 答疑、学习进度等）预计 5xx（500/7001），**不能声称推荐仍 200**；推荐解释缓存/低置信缓存的 fail-open 仅在通过安全链/限流后生效，不构成可用性兜底。
  - Redis 故障未做专项单测（限流 Redis 异常 → 500/7001 语义）——本轮修复未触碰测试/业务代码，该单测或 fail-open 设计决策仍待后续轮次或 G7 登记。
  - 业务 DB 不可用、DashScope 慢/熔断未实测；DashScope 仅可引用 M2/M3 历史证据（非本轮 HEAD 8f9e1a8 重跑）。
  - 本轮实测仅覆盖「AI 进程停机/重启」单一故障模式，样本量小（AI 停机 3 次）；不能外推生产容量/高可用结论。
- 与 T4.6 压测的关系：AI 降级时延/P95 见 `docs/evidence/M4-perf.md` 第 5 节；本报告聚焦可用性与恢复。

## 11. 证据位置

- 运行日志：`C:\Users\byp\AppData\Local\Temp\m4-drill\drill-20261205-210917.log`
- 构建日志：业务 `C:\Users\byp\AppData\Local\Temp\m4-drill\build-business-20261205-210917.log`；ai-service `C:\Users\byp\AppData\Local\Temp\m4-drill\build-ai-service-20261205-210917.log`
- 服务日志：业务 `C:\Users\byp\AppData\Local\Temp\m4-drill\business-20261205-210917.out.log`；ai-service `C:\Users\byp\AppData\Local\Temp\m4-drill\ai-service-20261205-210917.out.log`；ai-service 重启 `C:\Users\byp\AppData\Local\Temp\m4-drill\ai-service-recover-20261205-210917.out.log`
- 报告：`C:\Users\byp\Desktop\CampusLearn AI\docs\evidence\M4-drills.md`

## 12. 复现命令

```powershell
.\scripts\drill-ai-outage.ps1
```

