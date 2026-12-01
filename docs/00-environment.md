# CampusLearn AI — 环境审计与工程决策记录

> 本文件是"可执行事实"的单一来源：验证命令用到的工具链路径、中间件端口、已拍板的取舍。
> 每阶段交付前，若本文件与实际不符，先修本文件再继续。

- 审计时间：2026-11-30
- 审计人：Agent（Lead）
- 工作区：`C:\Users\byp\Desktop\CampusLearn AI`

## 1. 工具链实况

| 项 | 版本/路径 | 状态 | 备注 |
| --- | --- | --- | --- |
| JDK 21 | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1`（21.0.12.1 LTS） | 已安装，非默认 | 系统默认 `java` 为 11.0.16.1，`JAVA_HOME=D:\JAVA\Java` 指向 11 |
| Maven | `D:\JAVA\apache-maven-3.9.9`（3.9.9） | 已安装，未在 PATH | `~/.m2/settings.xml` 已配阿里云镜像 `nexus-aliyun`，本地仓库 `D:/JAVA/apache-maven-3.9.9/repository` |
| Git | 2.56.0.windows.2 | 可用 | 工作区尚未 `git init`（以阶段文档为准） |
| Docker | 未安装 | 阻塞 Testcontainers | 仅探测到 `wsl.exe`；无 Docker Desktop / podman |
| Node.js | v20.19.6 | 可用 | 与本项目后端无直接关系 |

### 1.1 命令注入约定

不改系统环境变量，每条构建命令显式注入：

```powershell
$env:JAVA_HOME='D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1'
$env:Path="$env:JAVA_HOME\bin;D:\JAVA\apache-maven-3.9.9\bin;$env:Path"
```

项目内统一使用 Maven Wrapper（`./mvnw`），不裸调 `mvn`（AGENTS.md §1）。

### 1.2 构建环境（2026-11-30 22:00 更新）

当前 DSH 文件策略为 `danger-full-access`，工作区外可读写；**历史上因沙箱限制产生的绕行配置已全部移除**。

| 项 | 现状 |
| --- | --- |
| Maven 本地仓库 | 全局 `~/.m2/settings.xml` → `D:/JAVA/apache-maven-3.9.9/repository`（含本项目全部依赖） |
| Maven wrapper 发行版缓存 | 默认 `~/.m2/wrapper`（Maven 3.9.9） |
| npm 缓存 | 默认全局缓存（`npm` 自身配置），无需项目内 `.npmrc` 或 `npm_config_cache` |
| 已删除的绕行配置 | 工作区 `.m2repo/`、`.mvn-home/`、`.npm-cache/`、`frontend/.npm-cache/`、`frontend/.npmrc`；`scripts/mvn-env.ps1` 只保留 JDK 21 切换与 `.env.local` 注入；`.gitignore` 同步清理 |
| 曾遇到的问题（已修复） | 全局仓库中 `mybatis-plus-spring-boot3-starter:3.5.19` 的 POM 下载失败被缓存（`.pom.lastUpdated`），导致传递依赖 `mybatis-plus-spring-boot-autoconfigure` 缺失、启动报 `IdentifierGeneratorAutoConfiguration` 不存在。处理：清全局仓库 `*.lastUpdated` 后 `./mvnw -U` 重下，已补齐 |
| Mockito | 测试类路径使用 `mock-maker-subclass`（早期沙箱阻断 self-attach 的遗留）；不影响业务代码，M1 T1.0 再评估恢复 inline |
| 历史证据说明 | `docs/evidence/M0-verification.md`、`self-M0.md`、`FE-self.md` 中出现的 `.m2repo/.mvn-home/npm_config_cache` 是当时环境记录，保留不修改 |

构建命令：`. .\scripts\mvn-env.ps1` → `.\mvnw.cmd clean package`；前端：`cd frontend && npm ci && npm run dev`。
## 2. 中间件实况

| 组件 | 端口 | 状态 | 备注 |
| --- | --- | --- | --- |
| MySQL 8.0 | 3306 | 运行中 | Windows 服务 `MySQL80`；安装目录 `D:\mysql\mysql-8.0.46-winx64`（`bin\mysql.exe` 可用），配置 `D:\mysql\mysql-8.0.46-winx64\my.ini` |
| Redis | `D:\JAVA\Redis-x64-3.2.100`（3.2.100） | 已就绪（D-04） | 仅 127.0.0.1，M1 测试前启动；交付基线仍为 7.x（M4 复跑） |
| PostgreSQL + pgvector | 5432 | 未安装 | 未探测到 `psql`/`pg_ctl`；AI 阶段（phase）前必须解决 |
| Docker | — | 未安装 | 影响 Testcontainers 集成测试 |

### 2.1 MySQL 访问现状（已就绪 2026-11-30）

- 客户端：`D:\mysql\mysql-8.0.46-winx64\bin\mysql.exe`；服务端 8.0.46，`utf8mb4_0900_ai_ci`。
- 已建库：`campuslearn`（开发）、`campuslearn_test`（测试），均 `utf8mb4` / `utf8mb4_0900_ai_ci`。
- 应用账号：`campuslearn` / `127.0.0.1:3306`，仅两库 `ALL PRIVILEGES`（D-05）；root 只用于初始化，不写入应用配置（其口令弱，仅本地）。
- 凭据位置：`.env.local`（已 gitignore，不入仓）；字段 `DB_URL/DB_TEST_URL/DB_USER/DB_PASSWORD/REDIS_*/PAYMENT_CALLBACK_SECRET/INTERNAL_SIGN_SECRET`。

### 2.2 Redis 本地实例（D-04 已批）

- 版本：`D:\JAVA\Redis-x64-3.2.100`（3.2.100），仅绑 `127.0.0.1:6379`；交付基线仍为 7.x（M4 补跑）。
- 启动：`D:\JAVA\Redis-x64-3.2.100\redis-server.exe --bind 127.0.0.1 --port 6379 --save "" --appendonly no`（M1 集成测试前启动）。
- 已实测支持：`PING/SETEX/SET NX PX/ZADD/EVAL/SADD`；Lua 限流脚本只使用 3.2 兼容命令。
- 风险：无 ACL/TLS、无安全更新；禁止对局域网开放。Spring Boot 3.3 默认 Lettuce 与老版本握手兼容性在 M1 T1.2 实测，异常则切 `client-type=jedis`。

## 3. 已拍板的工程决策

### D-01 集成测试策略（2026-11-30，用户确认）

- **决定**：第一阶段及后续集成测试先跑在**本地真实 MySQL 8.0**（3306）的独立测试库上。
- **现状纠偏（G5 R-02）**：工程当前**尚未引入** Testcontainers 依赖/容器测试代码；M1 集成与 E2E 全部使用本地真实 MySQL 8.0 + Redis 3.2（`spring.datasource.*` 外部化）。
- **理由**：AGENTS.md 的实质要求是"禁止用 H2 模拟 MySQL/PG"，本地真实 MySQL 8 满足该实质；Docker 缺失是环境限制而非设计取舍。
- **收尾条件**：Docker 就绪后**新增** Testcontainers 依赖与容器化集成测试并补跑 `./mvnw verify`，回填验证记录；在此之前该缺口为**发布前红色门禁项**（显式登记，不以本地 MySQL 替代声明）。
- **风险登记**：本地库与容器的排序规则、时区、版本可能不同（如 `utf8mb4_0900_ai_ci`、`serverTimezone`），集成测试若依赖容器默认值需显式固定。

### D-02 密钥与配置

- 一律环境变量或 `${...}` 占位，禁止硬编码（RED-06）。本地开发用 `.env`/IDE 环境变量，不提交真实值。

### D-03 PRD 开放问题冻结（2026-11-30，用户确认）

| 问题 | 冻结结论 |
| --- | --- |
| 真实支付 | M1 用模拟支付回调，接口预留验签；不对接真实渠道 |
| 前端范围 | 本期后端 API 为主，不做前端/管理端页面 |
| 知识库文档格式 | Markdown + PDF 文本层优先 |
| Ollama 兜底 | 可选 profile，不作强依赖 |
| 评测集规模 | 50–200 条，埋点只留必需字段 |

## 4. 待办 / 阻塞项

| 编号 | 事项 | 影响阶段 | 状态 |
| --- | --- | --- | --- |
| B-01 | Docker 缺失 → Testcontainers 无法执行 | 所有集成测试 | 已由 D-01 缓解，最终需补跑 |
| B-02 | Redis 7.x 无可用实例 | M1 缓存/会话 | **已缓解**：D-04 批准用本机 3.2.100 开发；M4 前必须 7.x 复跑 |
| B-03 | PostgreSQL + pgvector 未安装 | ai-service 阶段 | 待解决（M2 前，必须独立实例） |
| B-04 | 本地 MySQL 凭据/测试库 | M1 集成测试 | **已解决**：root 提供，专用账号 `campuslearn` 已建，两库就绪 |
| B-05 | PostgreSQL + pgvector 未安装 | M2 | 待解决（Redis 部分已由 D-04 缓解） |
| B-06 | 需求/契约文档已入库 | — | 已完成 |
| B-07 | MySQL 测试库/专用账号 | M1 | **已解决**（2026-11-30） |



