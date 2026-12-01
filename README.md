# CampusLearn AI

AI 增强的在线教育/校园服务平台。架构为**模块化单体 + 独立 ai-service**（当前仅业务单体 M0 底座）。

## 技术栈（版本锁定，见 `AGENTS.md` §2）

Java 21 · Spring Boot 3.3.13 · Maven 3.9.9（走 `mvnw`）· MySQL 8.0 · Redis · MyBatis-Plus（M1 引入）· Flyway（M1 引入）

## 本地环境

| 项 | 值 |
| --- | --- |
| JDK 21 | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1` |
| Maven | `D:\JAVA\apache-maven-3.9.9` |
| 环境变量 | `.env.local`（gitignored，含 DB/Redis/密钥） |
| MySQL | `127.0.0.1:3306`，库 `campuslearn` / `campuslearn_test` |
| Redis | M1 起用本机 3.2.100（D-04），交付基线 7.x |

每条构建命令显式注入 JDK 21：

```powershell
$env:JAVA_HOME='D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1'
$env:Path="$env:JAVA_HOME\bin;D:\JAVA\apache-maven-3.9.9\bin;$env:Path"
```

本机一键注入 JDK 21 与 `.env.local` 环境变量（Maven 使用全局 `~/.m2/settings.xml` 配置的本地仓库，无需重定向）：

```powershell
. .\scripts\mvn-env.ps1
```

## 构建与验证

```powershell
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
```

红线：禁止 `-DskipTests`；集成测试必须真实中间件（禁止 H2）；新增/修改 SQL 附 `EXPLAIN`。

## 运行

```powershell
.\mvnw.cmd -pl campuslearn-core spring-boot:run
```

健康检查：`GET /actuator/health/liveness`、`GET /actuator/health/readiness`。

## 文档

- 项目契约：[AGENTS.md](AGENTS.md)
- 技术选型：[TECH_STACK.md](TECH_STACK.md)
- 需求规格：[CampusLearn_AI_PRD.md](CampusLearn_AI_PRD.md)
- 接口契约：[Implements.md](Implements.md)
- 交付流程：[docs/01-process.md](docs/01-process.md)
- 环境事实：[docs/00-environment.md](docs/00-environment.md)
- M0 Spec / 计划：[docs/spec/M0-core.md](docs/spec/M0-core.md) · [docs/plan/M0-tdd.md](docs/plan/M0-tdd.md)
- M1 Spec / 计划：[docs/spec/M1-business.md](docs/spec/M1-business.md) · [docs/plan/M1-tdd.md](docs/plan/M1-tdd.md)

