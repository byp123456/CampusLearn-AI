# CampusLearn AI

AI 增强的在线教育/校园服务平台。架构为**模块化单体 + 独立 ai-service**。

- 业务单体 `campuslearn-core`：用户 / 课程 / 订单 / 学习（模块间 Java 接口调用，逻辑隔离）
- AI 服务 `ai-service`：答疑 RAG + 推荐重排（M2 文档/依赖已就绪，工程待 G1 审批后创建）
- 当前状态：M0、M1、M1.5（前端）、M1.6（资料/角色/文件）、M1.7（学习模块）已发布；M1.8 教师学习管理 G4 r2 PASS / G5 r2 APPROVE / G6 门禁通过（G7 经用户 2026-12-02 指示跳过，发布审批延后追认）；**M2 AI 答疑 G4 r2 PASS / G5 r2 APPROVE / G6 门禁通过（2026-12-03）**，真实评测 P 引用 100%（74/74）/ N 兜底 100%（26/26）/ E2E 5/5；业务 **459** / ai-service **256** / 前端 **404 tests** 全绿；OpenAPI v1.4.0（45 路径/53 操作）；**待 G7 人类审批**（语料/P 集抽检、FAQ 9 条口径、风险接受）。

## 模块状态

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| 用户 `user` | ✅ 已实现 | 认证/会话/资料（用户名/邮箱/密码/头像）/角色/冻结注销 |
| 课程 `course` | ✅ 已实现 | 列表/详情/CRUD/上下架/预览文档/章节课时/免费试看/视频/文件上传 |
| 订单 `order` | ✅ 已实现 | 下单幂等/支付回调/取消/退款/状态机/课程销量统计 |
| 学习 `learning` | ✅ 已实现（M1.7） | 选课/开通、章节进度幂等、学习记录、完成状态、学习行为画像（outbox） |
| 教师学习管理（M1.8） | ✅ 编码/G4 r2/G5 r2/G6 完成；G7 跳过待追认 | 章节 CRUD/排序/软删 `force`、试看/视频、学生学习进度、销量/学习人数 |
| AI 答疑 `ai-service`（M2） | ✅ 编码完成，G4 r2 / G5 r2 / G6 通过，待 G7 | RAG 入库/检索/引用/置信度/兜底 + 低置信缓存/质量数据 + Resilience4j 韧性 + admin RAG/FAQ API + 对话流 `/ai` 页；评测 P 引用 100% / N 兜底 100% / E2E 5/5 |
| 推荐与质量运营（M3） | 🚧 G4 r2/G5 r2 通过、G6 门禁通过，待 G7 | 冷启动推荐、行为相似、异步 LLM 解释、埋点、AI 质量台/FAQ 运营（业务 558 / ai 319 / 前端 491 tests；E2E 8/8） |
| 运营后台 `admin` | 🚧 基础 API 已有，UI 部分 P1 | 用户/订单/课程/审计（M1）；RAG/FAQ 管理 API（M2）；质量台/FAQ 管理 UI 未做 |

## 技术栈（版本锁定，见 `AGENTS.md` §2）

Java 21 · Spring Boot 3.3.13 · Maven 3.9.9（走 `mvnw`）· MySQL 8.0 · Redis · MyBatis-Plus（M1 引入）· Flyway（M1 引入）

## 本地环境

| 项 | 值 |
| --- | --- |
| JDK 21 | `D:\JAVA\java\jdk-21_windows-x64_bin\jdk-21.0.12.1` |
| Maven | `D:\JAVA\apache-maven-3.9.9` |
| 环境变量 | `.env.local`（gitignored，含 DB/Redis/密钥） |
| MySQL | `127.0.0.1:3306`，库 `campuslearn` / `campuslearn_test` |
| PostgreSQL + pgvector | `127.0.0.1:5432`（PG 18.7，`D:\PostgreSQL18`），库 `campuslearn_ai` / `campuslearn_ai_test`；pgvector 0.8.7 已启用 |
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

后端**默认 profile = `local`**（`application.yml: spring.profiles.default`），IDEA 直接 Run 或 `java -jar` 即可：

```powershell
# 方式 1：IDEA 直接 Run CampusLearnApplication（无需配置 active profile）
# 方式 2：命令行
java -jar campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar

# 生产/演示关闭模拟支付与开发数据种子：显式指定 prod
java -jar campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar --spring.profiles.active=prod
```

健康检查：`GET /actuator/health/liveness`、`GET /actuator/health/readiness`。

### 支付 → 学习（自动开通）

支付成功（模拟支付或真实回调）后，订单事件会在事务提交后自动创建学习档案，课程立即出现在「我的学习」，无需手动选课；订单详情页同样提供「去学习」入口（幂等，可补偿历史已支付订单）。

### 模拟支付（本地演示，D-FE-04）

- 后端 `local` profile 注册 `POST /api/v1/orders/{orderId}/mock-pay`（复用真实回调+HMAC 验签链路）。
- 前端 `npm run dev`（`.env.development`: `VITE_APP_ENV=local`）在订单详情页显示「模拟支付」按钮（仅 `PENDING_PAYMENT` 订单）。
- 生产构建（`npm run build`）会常量折叠掉该入口，后端 `prod` profile 下该路由不存在（404/3001）。
- 操作流程：课程详情 → 立即购买（生成 PENDING 订单）→ 我的订单 → 订单详情 → 「模拟支付」→ 状态变为 PAID。

## 测试现状

- 后端：**58 个测试类 / 322 tests**（M1.8 G5 修复轮实测：`mvnw clean test` 0 fail / 0 error / 0 skip）；集成测试使用本机真实 MySQL 8 + Redis 3.2（D-01/D-04，Testcontainers 待 Docker）。
- 前端：52 个 `*.spec.ts` / **347 用例**；`npm run type-check && npm run test && npm run build` 全绿。
- 门禁：M1/M1.5/M1.6/M1.7 已 G7 发布；M1.8 G5 修复轮完成（待 G4 r2 全量复跑 + G5 复审 + G7 追认 D-L-18～22）；M2 待 G1 审批（见 `docs/01-process.md` §8）。

## 文档

- 项目契约：[AGENTS.md](AGENTS.md)
- 技术选型：[TECH_STACK.md](TECH_STACK.md)
- 需求规格：[CampusLearn_AI_PRD.md](CampusLearn_AI_PRD.md)（v1.1；学习/教师学习管理见 §4.3 / §6.9 / §6.10）
- 接口契约：[Implements.md](Implements.md)（v1.3.1）· OpenAPI：[docs/openapi/v1.yaml](docs/openapi/v1.yaml)（v1.3.1）
- 学习模块 Spec / 计划：[docs/spec/M1.7-learning.md](docs/spec/M1.7-learning.md) · [docs/plan/M1.7-tdd.md](docs/plan/M1.7-tdd.md)
- M3 推荐与运营 Spec / 计划：[docs/spec/M3-recommend.md](docs/spec/M3-recommend.md) · [docs/plan/M3-tdd.md](docs/plan/M3-tdd.md)（待 G1）
- **M2 AI 答疑 Spec / 计划 / 评测集**：[docs/spec/M2-ai-chat.md](docs/spec/M2-ai-chat.md) · [docs/plan/M2-tdd.md](docs/plan/M2-tdd.md) · [docs/spec/M2-eval-set.md](docs/spec/M2-eval-set.md)（待 G1 审批）
- 教师学习管理 Spec / 计划：[docs/spec/M1.8-teacher-learning.md](docs/spec/M1.8-teacher-learning.md) · [docs/plan/M1.8-tdd.md](docs/plan/M1.8-tdd.md)
- M2 AI 答疑 Spec / 计划 / 评测门禁：[docs/spec/M2-ai-chat.md](docs/spec/M2-ai-chat.md) · [docs/plan/M2-tdd.md](docs/plan/M2-tdd.md) · [docs/evidence/M2-gate.md](docs/evidence/M2-gate.md) · [docs/evidence/M2-g7-checklist.md](docs/evidence/M2-g7-checklist.md)
- 资料/权限/文件 Spec / 计划：[docs/spec/M1.6-profile-role-upload.md](docs/spec/M1.6-profile-role-upload.md) · [docs/plan/M1.6-tdd.md](docs/plan/M1.6-tdd.md)
- 前端 Spec / 计划：[docs/spec/FE-mvp.md](docs/spec/FE-mvp.md) · [docs/plan/FE-tdd.md](docs/plan/FE-tdd.md)
- 交付流程：[docs/01-process.md](docs/01-process.md) · 环境事实：[docs/00-environment.md](docs/00-environment.md) · 决策台账：[docs/decisions.md](docs/decisions.md)
- M0 Spec / 计划：[docs/spec/M0-core.md](docs/spec/M0-core.md) · [docs/plan/M0-tdd.md](docs/plan/M0-tdd.md)
- M1 Spec / 计划：[docs/spec/M1-business.md](docs/spec/M1-business.md) · [docs/plan/M1-tdd.md](docs/plan/M1-tdd.md)

## 双仓库同步

| 仓库 | 地址 | 内容 |
| --- | --- | --- |
| Gitee（`origin`） | <https://gitee.com/byp_hello/campus-learn-ai> | 完整开发历史 |
| GitHub（`github`） | <https://github.com/byp123456/CampusLearn-AI> | 按里程碑切分的干净历史（`main`，作品集视图） |

首次使用先完成一次 GitHub 登录（执行 `git push github main` 会唤起 Git Credential Manager 登录），之后每次提交后执行：

```powershell
.\scripts\push-all.ps1
```

脚本把完整历史推到 Gitee，再把当前代码快照生成一条干净提交追加到 GitHub `main`（自动剔除个人文档 `docs/resume/`，提交信息汇总新增提交标题）。`-DryRun` 只预览不推送，`-SkipGitee` / `-SkipGitHub` 可分别跳过。





