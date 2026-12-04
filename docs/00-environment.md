# CampusLearn AI — 环境审计与工程决策记录

> 本文件是"可执行事实"的单一来源：验证命令用到的工具链路径、中间件端口、已拍板的取舍。
> 每阶段交付前，若本文件与实际不符，先修本文件再继续。

- 审计时间：2026-11-30（初版）；2026-12-02（M1.8 后更新）
- 审计人：Agent（Lead）
- 工作区：`C:\Users\byp\Desktop\CampusLearn AI`
- 当前代码事实：`master` 分支，HEAD 见 `git log -1`；工作区应保持干净；M1/M1.5/M1.6/M1.7 已发布；**M1.8 修复轮 G4 r2 PASS / G5 r2 APPROVE，待 G7 发布审批**；M2 G1 已批准（排期 A）。

## 1. 工具链实况

| 项 | 版本/路径 | 状态 | 备注 |
| --- | --- | --- | --- |
| JDK 21 | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`（21.0.12.1 LTS） | 已安装，非默认 | 系统默认 `java` 为 11.0.16.1，`JAVA_HOME=D:\JAVA\Java` 指向 11 |
| Maven | `D:\JAVA\apache-maven-3.9.9`（3.9.9） | 已安装，未在 PATH | `~/.m2/settings.xml` 已配阿里云镜像 `nexus-aliyun`，本地仓库 `D:/JAVA/apache-maven-3.9.9/repository` |
| Git | 2.56.0.windows.2 | 可用 | 工作区**已 git init**，`master` 分支 |
| Docker | 未安装 | 阻塞 Testcontainers | 仅探测到 `wsl.exe`；无 Docker Desktop / podman |
| Node.js / npm | v20.19.6 | 可用 | 前端 `frontend/` 构建、单测（Vitest）、type-check 使用 |

### 1.1 命令注入约定

不改系统环境变量，每条构建命令显式注入：

```powershell
$env:JAVA_HOME='D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1'
$env:Path="$env:JAVA_HOME\bin;D:\JAVA\apache-maven-3.9.9\bin;$env:Path"
```

项目内统一使用 Maven Wrapper（`./mvnw`），不裸调 `mvn`（AGENTS.md §1）。

### 1.2 构建环境（2026-12-02 更新）

当前 DSH 文件策略为 `workspace-write`（工作区内可读写）；**历史上因沙箱限制产生的绕行配置已全部移除**。

| 项 | 现状 |
| --- | --- |
| Maven 本地仓库 | 全局 `~/.m2/settings.xml` → `D:/JAVA/apache-maven-3.9.9/repository`（含本项目全部依赖） |
| Maven wrapper 发行版缓存 | 默认 `~/.m2/wrapper`（Maven 3.9.9） |
| npm 缓存 | 默认全局缓存（`npm` 自身配置），无需项目内 `.npmrc` 或 `npm_config_cache` |
| 已删除的绕行配置 | 工作区 `.m2repo/`、`.mvn-home/`、`.npm-cache/`、`frontend/.npm-cache/`、`frontend/.npmrc`；`scripts/mvn-env.ps1` 只保留 JDK 21 切换与 `.env.local` 注入；`.gitignore` 同步清理 |
| 曾遇到的问题（已修复） | 全局仓库中 `mybatis-plus-spring-boot3-starter:3.5.19` 的 POM 下载失败被缓存（`.pom.lastUpdated`），导致传递依赖 `mybatis-plus-spring-boot-autoconfigure` 缺失、启动报 `IdentifierGeneratorAutoConfiguration` 不存在。处理：清全局仓库 `*.lastUpdated` 后 `./mvnw -U` 重下，已补齐 |
| Mockito | 测试类路径使用 `mock-maker-subclass`（早期沙箱阻断 self-attach 的遗留，D-07）；不影响业务代码，恢复 inline 需更宽松执行环境 |
| 历史证据说明 | `docs/evidence/M0-verification.md`、`self-M0.md`、`FE-self.md` 中出现的 `.m2repo/.mvn-home/npm_config_cache` 是当时环境记录，保留不修改 |

构建命令：

```powershell
. .\scripts\mvn-env.ps1          # 注入 JDK 21 + .env.local
.\mvnw.cmd clean package         # 后端
cd frontend && npm ci && npm run build   # 前端
```
## 2. 中间件实况

| 组件 | 端口 | 状态 | 备注 |
| --- | --- | --- | --- |
| MySQL 8.0 | 3306 | 运行中 | Windows 服务 `MySQL80`；安装目录 `D:\mysql\mysql-8.0.46-winx64`（`bin\mysql.exe` 可用），配置 `D:\mysql\mysql-8.0.46-winx64\my.ini` |
| Redis | `D:\JAVA\Redis-x64-3.2.100`（3.2.100） | 已就绪（D-04） | 仅 127.0.0.1，M1 测试前启动；交付基线仍为 7.x（M4 复跑） |
| 阿里云 OSS（外部） | — | 已接入（M1.6） | Endpoint `oss-cn-beijing.aliyuncs.com`、Bucket `java-ai-byp-2026-10-2`（公共读、HTTPS）；凭据仅环境变量 |
| PostgreSQL + pgvector | 5432 | **运行中（18.7）+ pgvector 0.8.7** | 安装目录 `D:\PostgreSQL18`，服务 `postgresql-x64-18`（Automatic）；`scram-sha-256`；库 `campuslearn_ai`/`campuslearn_ai_test`，账号 `campuslearn_ai`；`PG_*` 已写入 `.env.local`（RED-02/RED-06） |
| 阿里云 DashScope（外部） | HTTPS 443 | **已连通（2026-12-02 实测）** | Java HttpClient 直连成功：`text-embedding-v3`（1024 维）与 `qwen-plus` 均返回 HTTP 200；密钥来自 User 环境变量 + `.env.local` |
| Docker | — | 未安装 | 影响 Testcontainers 集成测试 |

### 2.1 MySQL 访问现状（已就绪 2026-11-30）

- 客户端：`D:\mysql\mysql-8.0.46-winx64\bin\mysql.exe`；服务端 8.0.46，`utf8mb4_0900_ai_ci`。
- 已建库：`campuslearn`（开发）、`campuslearn_test`（测试），均 `utf8mb4` / `utf8mb4_0900_ai_ci`。
- 应用账号：`campuslearn` / `127.0.0.1:3306`，仅两库 `ALL PRIVILEGES`（D-05）；root 只用于初始化，不写入应用配置（其口令弱，仅本地）。
- 凭据位置：`.env.local`（已 gitignore，不入仓）；当前键名（20 个）：`DB_*`（8）、`REDIS_*`（3）、`PG_URL/PG_TEST_URL/PG_USER/PG_PASSWORD`（4）、`PAYMENT_CALLBACK_SECRET`、`INTERNAL_SIGN_SECRET`、`DASHSCOPE_API_KEY`、`DEV_ADMIN_PASSWORD/DEV_TEACHER_PASSWORD`。OSS `OSS_ACCESS_KEY_ID`/`OSS_ACCESS_KEY_SECRET` 按 RED-06 由本机环境/IDE 环境变量注入（不写入 `.env.local`，值不入仓/文档）。

### 2.2 Redis 本地实例（D-04 已批）

- 版本：`D:\JAVA\Redis-x64-3.2.100`（3.2.100），仅绑 `127.0.0.1:6379`；交付基线仍为 7.x（M4 补跑）。
- 启动：`D:\JAVA\Redis-x64-3.2.100\redis-server.exe --bind 127.0.0.1 --port 6379 --save "" --appendonly no`（M1 集成测试前启动）。
- 已实测支持：`PING/SETEX/SET NX PX/ZADD/EVAL/SADD`；Lua 限流脚本只使用 3.2 兼容命令。
- 风险：无 ACL/TLS、无安全更新；禁止对局域网开放。Spring Boot 3.3 默认 Lettuce 与老版本握手兼容性在 M1 T1.2 实测，异常则切 `client-type=jedis`。

### 2.3 PostgreSQL 18 + pgvector（M2 前置，2026-12-02 已就绪）

- 安装：`D:\PostgreSQL18`（PostgreSQL **18.7**，`bin\psql.exe`/`pg_ctl.exe`/`pg_config.exe` 可用，**未加入 PATH**）。
- 服务：`postgresql-x64-18`（Running, Automatic），端口 5432 已监听；`pg_hba.conf` 对 `127.0.0.1/32` 为 `scram-sha-256`。
- **2026-12-03 会话环境（重启后）**：服务 `postgresql-x64-18` 处于 Stopped，且当前非提权 shell 无法 `Start-Service`（`Cannot open service`）；已用 `D:\PostgreSQL18\bin\pg_ctl.exe -D D:\PostgreSQL18\data -l %TEMP%\pg-start.log start` 以当前用户启动，5432/两库/pgvector 实测可用。**下次重启后需用户以管理员启动服务（或重复 pg_ctl 命令）**；Redis 同样需手动 `D:\JAVA\Redis-x64-3.2.100\redis-server.exe ...` 启动（本次已启动，见 §2.1）。
- **pgvector 0.8.7 已安装并验证**：`campuslearn_ai` / `campuslearn_ai_test` 两库 `CREATE EXTENSION vector` 成功；`SELECT '[1,2,3]'::vector` 通过；`pg_available_extensions` 返回 `vector | 0.8.7`。
- **应用库/账号已创建**：`campuslearn_ai`、`campuslearn_ai_test`（owner `campuslearn_ai`，UTF8）；`.env.local` 已写入 `PG_URL/PG_TEST_URL/PG_USER/PG_PASSWORD`（值不入文档/入仓，RED-06）；RED-02 满足（独立 PG 库，不与业务 MySQL 混用）。
- 重建/换机时的安装来源（备份信息）：社区预编译 Windows 包 pgvector v0.8.7 / pg18（`andreiramani/pgvector_pgsql_windows` release，zip sha256 `7c4ae0e2b2cb1e547779209a34a7d3f05b82fd7912818bf3d7042266eda87e7d`）；或 EDB StackBuilder（`D:\PostgreSQL18\bin\stackbuilder.exe`）。本机无 VS C++/nmake，不推荐源码编译。

### 2.4 本机工具/沙箱限制（M2 实施注意）

- DSH 文件策略：用户已于 2026-12-02 开放 **danger-full-access**，Maven 本地仓库 `D:\JAVA\apache-maven-3.9.9\repository` 可写；M2 首批依赖已预取（见 §6.1）。若后续会话切回 `workspace-write`，新增依赖下载/构建会再次 `AccessDenied`，需重新放宽或先在有权限终端预热。
- Windows Schannel 系工具（`git`、`curl.exe`、.NET `Invoke-WebRequest`）在本会话仍不可靠（`SEC_E_NO_CREDENTIALS`），不要用于 `git clone`/下载二进制；**Java 自带 truststore，HTTPS 正常**（DashScope 实测 200），Maven 下载走 Java。
- Ollama 已安装（`D:\ollama`）但沙箱内启动失败（AppData 日志写入被拒）；作为**可选 fallback**（P1 profile），不阻塞 M2。
- **2026-12-04 本地端口事实**：8080/8081 被用户 IntelliJ 启动的实例占用（非本项目脚本进程）；M3 E2E 使用业务 18080 / ai-service **18081** 完成，全程未触碰 8080/8081。后续本地验证优先使用备用端口或先确认占用者。

## 3. 已拍板的工程决策

### D-01 集成测试策略（2026-11-30，用户确认）

- **决定**：第一阶段及后续集成测试先跑在**本地真实 MySQL 8.0**（3306）的独立测试库上。
- **现状纠偏（G5 R-02）**：工程当前**尚未引入** Testcontainers 依赖/容器测试代码；M1 起各阶段集成与 E2E 全部使用本地真实 MySQL 8.0 + Redis 3.2（`spring.datasource.*` 外部化）。
- **理由**：AGENTS.md 的实质要求是"禁止用 H2 模拟 MySQL/PG"，本地真实 MySQL 8 满足该实质；Docker 缺失是环境限制而非设计取舍。
- **收尾条件**：Docker 就绪后**新增** Testcontainers 依赖与容器化集成测试并补跑 `./mvnw verify`，回填验证记录；在此之前该缺口为**发布前红色门禁项**（显式登记，不以本地 MySQL 替代声明）。
- **风险登记**：本地库与容器的排序规则、时区、版本可能不同（如 `utf8mb4_0900_ai_ci`、`serverTimezone`），集成测试若依赖容器默认值需显式固定。

### D-02 密钥与配置

- 一律环境变量或 `${...}` 占位，禁止硬编码（RED-06）。本地开发用 `.env`/IDE 环境变量，不提交真实值。

### D-03 PRD 开放问题冻结（2026-11-30，用户确认）

| 问题 | 冻结结论 |
| --- | --- |
| 真实支付 | M1 用模拟支付回调，接口预留验签；不对接真实渠道 |
| 前端范围 | **已由 D-FE-01 修订**：交付 Web 前端（学生端 + 管理端）；小程序仅 API 兼容（预留，未排期） |
| 知识库文档格式 | Markdown + PDF 文本层优先 |
| Ollama 兜底 | 可选 profile，不作强依赖 |
| 评测集规模 | 50–200 条，埋点只留必需字段 |

## 4. 待办 / 阻塞项

| 编号 | 事项 | 影响阶段 | 状态 |
| --- | --- | --- | --- |
| B-01 | Docker 缺失 → Testcontainers 无法执行 | 所有集成测试 | 已由 D-01 缓解，**红色门禁项**，最终需补跑容器链路 |
| B-02 | Redis 7.x 无可用实例 | 交付基线复核 | **已缓解**：D-04 批准用本机 3.2.100 开发；M4 前必须 7.x 复跑 |
| B-03 | pgvector / PG 应用库/账号/凭据 | M2 AI 检索 | ✅ **已解决（2026-12-02）**：pgvector 0.8.7 已装并验证；`campuslearn_ai`/`campuslearn_ai_test` 与账号已建；`PG_*` 已写入 `.env.local`（RED-02/RED-06） |
| B-04 | 本地 MySQL 凭据/测试库 | M1 集成测试 | **已解决**（2026-11-30） |
| B-06 | 需求/契约文档已入库 | — | **已完成**（2026-12-02：契约 v1.3.1 + M1.8 修复轮回填；见 §5） |
| B-08 | M1.8 门禁 | M1.8 发布 | **待 G7 发布审批**：G4 r2 PASS WITH RISKS、G5 r2 APPROVE WITH FINDINGS（无 blocking/major）；`docs/evidence/M1.8-gate.md` 列 A-1～A-10 待人类接受；交付包待 G7 后生成 |
| B-09 | M2 `ai-service` 工程与实现 | M2 | ✅ **G6 通过（2026-12-03）**：业务 **459 / ai-service 256 / 前端 404 tests**；评测 Round 6 P 引用 100%/无引用 0/N 兜底 100%；E2E 5/5；开发库 seed 6 文档/63 chunk；**待 G7 人类审批**（人工抽检语料/P 集 + FAQ 9 条口径 + 风险接受，见 `docs/evidence/M2-gate.md`/`M2-g7-checklist.md`） |
| B-10 | 前端 E2E 为手工证据（Playwright 未落地） | 质量门禁 | M4 硬化阶段评估自动化 |
| B-11 | Maven 依赖下载/工作区外写入 | M2 实施/验证 | ✅ **已缓解（2026-12-02）**：用户开放 `danger-full-access`，首批 M2 依赖已预取（见 §6.1） |
| B-12 | **知识库语料为空**（`course_documents` 0 条，种子课程只有章节标题） | M2 RAG/评测 | 🚧 **草案已交付（2026-12-03）**：`docs/kb/` 6 篇语料（751 行）+ FAQ 候选（32 条，9 条待确认）+ 66 条问题草案；**待人类抽检 + T2.10 local seed 脚本入库**；正式链路仍走 OSS 上传 + admin ingest |

## 5. 契约与文档现状（2026-12-02 回填）

- `Implements.md`：**v1.3.1**（§19 学习模块 + §4.6–§4.8 教师学习管理 + M1.8 G5 修复轮语义修订；§3.5/§3.7/§17.5 按实际交付）。
- `docs/openapi/v1.yaml`：**v1.4.0**，**45 路径/53 操作**（新增 AI 答疑 + admin RAG/FAQ 路径，含 `ai` tag；内部 `/internal/v1/**` 不进入 OpenAPI）；`OpenApiConsistencyTest` 双向校验。
- `CampusLearn_AI_PRD.md`：**v1.1**（§4.3 模块总览、§6.9/§6.10 增量需求、§8/§9/§13 已回填）。
- `docs/spec/FE-mvp.md`：**v0.2**（增量页面 F14–F17/AC-FE-13–16）。
- `docs/01-process.md`：阶段状态已按实际发布/待门禁更新；契约回填纳入 G8/门禁清单。
- 尚存缺口：M1.8 G7 审批与交付包（待人类）；M2 已 G1 批准、编码待 M1.8 G7 后开始；M3 Spec 未起草。

## 6. M2 前置完成状态（2026-12-02）

### 6.1 ✅ 已完成（可直接开工）

| 项 | 证据/说明 |
| --- | --- |
| JDK 21 / Maven 3.9.9 / Java HTTPS | Java 可直连外网 HTTPS（DashScope 实测 200） |
| DASHSCOPE_API_KEY | User 环境变量 + `.env.local`；`.env.local` gitignore，仓库跟踪文件中无 `sk-*` 泄露 |
| DashScope 模型权限 | `text-embedding-v3`（1024 维）HTTP 200；`qwen-plus` HTTP 200（`request_id` 可回溯） |
| PostgreSQL + pgvector | 18.7 运行中；pgvector 0.8.7 已装；两库 `CREATE EXTENSION` + `::vector` 验证通过 |
| PG 应用库/账号/凭据 | `campuslearn_ai` / `campuslearn_ai_test` / `campuslearn_ai` 账号；`PG_*` 已入 `.env.local`。**2026-12-02 JDBC 实测**：Java + postgresql-42.7.7 连两库成功，`pgvector=0.8.7`、`[1,2,3]::vector` 通过 |
| Redis / MySQL / OSS | 均运行/已接入（M1–M1.8 使用中） |
| INTERNAL_SIGN_SECRET | `.env.local` 已存在 |
| 契约 | `Implements.md` §6/§8/§11 已冻结；M2 需 v1.4 增量（内部 RAG/FAQ/质量接口，见 M2 Spec §7） |
| 版本兼容 | `spring-ai-alibaba-starter:1.0.0-M6.1` POM 依赖 `spring-boot-starter:3.3.3`（兼容 Boot 3.3.13）；Spring AI `1.0.0-M6`；`DashScopeChatModel`/`DashScopeEmbeddingModel` 类已确认存在 |
| Maven 依赖 | 已 `dependency:get` 成功并缓存：Alibaba starter/core/autoconfigure 1.0.0-M6.1、Spring AI BOM 1.0.0-M6、`spring-ai-pgvector-store-spring-boot-starter:1.0.0-M6`、`resilience4j-spring-boot3:2.2.0`、`postgresql:42.7.7` |
| 沙箱 | 用户开放 `danger-full-access`；Maven 本地仓库可写 |
| 评测集种子 | 用户提供 26 条课程咨询问题（N 集），见 `docs/spec/M2-eval-set.md` |

### 6.2 ⏳ 剩余待办（按顺序）

1. **G1 审批**：✅ **已批准（2026-12-02 用户："批准 M2 + 排期 A"）**——`docs/spec/M2-ai-chat.md` v0.2 + `docs/plan/M2-tdd.md` v0.2 + 决策 D-M2-01~09 均通过。**排期 A**：先收尾 M1.8 门禁（G4 r2/G5 r2 已完成），待 **G7** 后立即开始 M2 编码（T2.0 起）。
2. **M1.8 G7 审批**：G4 r2 PASS WITH RISKS、G5 r2 APPROVE WITH FINDINGS；`docs/evidence/M1.8-gate.md` 的 A-1～A-10 待人类接受；G7 后生成 M1.8 交付包。
3. **语料抽检**：`docs/kb/` 6–12 篇 demo Markdown（T2.10 产出后人类抽检）。
4. **FAQ 运营口径**：N-04/06/07/10/15/19/21/24/25 等涉及承诺的答案需人工确认（T2.12 前）。
5. **评测集抽样**：P 集 74 条生成后人工抽检 30 条；评测报告 G7 前确认。
6. **M2 契约 v1.4**：实现后回填 `Implements.md`/`docs/openapi/v1.yaml`（G8）。

### 6.3 不阻塞 M2 的事项

- Docker/Testcontainers（红色门禁，继续用本机真实 PG/MySQL/Redis）；
- Ollama 本地兜底（P1；沙箱内启动受限，普通终端可再验证）；
- Prometheus/链路追踪（可选）；SSE 流式（P1）；前端 Playwright 自动化（M4）。



