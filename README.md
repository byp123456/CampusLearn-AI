# CampusLearn AI

AI 增强的在线教育/校园服务平台。架构为**模块化单体 + 独立 ai-service**。

- 业务单体 `campuslearn-core`：用户 / 课程 / 订单 / 学习（模块间 Java 接口调用，逻辑隔离）
- AI 服务 `ai-service`：答疑 RAG + 推荐重排（M2 引入，尚未开始）
- 当前状态：M0 底座、M1 业务闭环、M1.6 资料/权限/文件、M1.7 学习模块（后端 + 前端）已实现；前端 M1.5 学习页已交付。

## 模块状态

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| 用户 `user` | ✅ 已实现 | 认证/会话/资料/角色/冻结注销 |
| 课程 `course` | ✅ 已实现 | 列表/详情/CRUD/上下架/预览文档/文件上传 |
| 订单 `order` | ✅ 已实现 | 下单幂等/支付回调/取消/退款/状态机 |
| 学习 `learning` | ✅ 已实现（M1.7） | 选课/开通、章节进度幂等、学习记录、完成状态、学习行为画像（outbox） |
| AI 答疑 / 推荐 `ai-service` | ⏳ 未开始（M2/M3） | RAG + 引用 + 低置信兜底；LLM 仅推荐重排解释 |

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
- 需求规格：[CampusLearn_AI_PRD.md](CampusLearn_AI_PRD.md)（学习模块见 §4.3 / §6.9）
- 接口契约：[Implements.md](Implements.md)（v1.2；学习模块见 §19）
- 学习模块 Spec：[docs/spec/M1.7-learning.md](docs/spec/M1.7-learning.md) · OpenAPI 草案：[docs/openapi/learning-v1.2-draft.yaml](docs/openapi/learning-v1.2-draft.yaml)
- 交付流程：[docs/01-process.md](docs/01-process.md)
- 环境事实：[docs/00-environment.md](docs/00-environment.md)
- 决策台账：[docs/decisions.md](docs/decisions.md)
- M0 Spec / 计划：[docs/spec/M0-core.md](docs/spec/M0-core.md) · [docs/plan/M0-tdd.md](docs/plan/M0-tdd.md)
- M1 Spec / 计划：[docs/spec/M1-business.md](docs/spec/M1-business.md) · [docs/plan/M1-tdd.md](docs/plan/M1-tdd.md)


