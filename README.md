# CampusLearn AI

> AI 增强的在线教育 / 校园服务平台：模块化单体业务系统 + 独立 AI 服务（RAG 答疑、可解释推荐、AI 质量运营）。

[![Java](https://img.shields.io/badge/Java-21%20LTS-007396?logo=openjdk&logoColor=white)](#技术栈)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.13-6DB33F?logo=springboot&logoColor=white)](#技术栈)
[![Vue](https://img.shields.io/badge/Vue-3-4FC08D?logo=vuedotjs&logoColor=white)](#技术栈)
[![Tests](https://img.shields.io/badge/tests-622%20%7C%20319%20%7C%20493-success)](#测试与质量)
[![Status](https://img.shields.io/badge/status-M4%20hardening%20·%20G6%20passed-blue)](#里程碑与门禁)

## 项目简介

CampusLearn AI 是一个面向高校场景的在线学习平台，包含课程购买、学习进度、教师课程管理、AI 答疑、推荐与 AI 运营后台。项目按**模块化单体 + 独立 ai-service**实现，强调工程门禁、真实中间件集成测试、AI 引用与降级可执行性。

**核心亮点**

- **RAG 答疑**：检索 → 引用来源 → 置信度判断 → 低置信兜底（FAQ / 热门课程 / AI_BUSY），无引用回答视为不合格；
- **AI 可靠性**：DashScope 超时/熔断/降级，业务主链路不依赖 AI；独立 `ai-service` 不直连业务库；
- **可解释推荐**：冷启动标签/专业/热门规则 → 行为相似 → LLM 仅做异步 Top-5 重排与解释（主响应不阻塞）；
- **学习一致性**：章节进度唯一索引 + 服务端单调合并、完成状态不可逆、画像 outbox 异步聚合；
- **AI 运营闭环**：低置信 query → 质量台 → 加入 FAQ → 兜底命中；
- **前端 UX 优化**：统一设计 token、响应式 Shell、可访问性/对比度/触控尺寸、减少动效与移动端筛选体验（2026-12-06）。

## 功能模块

| 端 | 能力 |
| --- | --- |
| 学生端 | 注册登录、课程中心/筛选/详情、免费试看、购买（mock-pay）、我的学习、章节进度、AI 答疑（`/ai`）、推荐/相关课程、订单 |
| 教师端 | 课程 CRUD/上下架、章节课时 CRUD/排序/软删、试看/视频、RAG 文档管理、FAQ、学生学习进度 |
| 运营/管理端 | 用户/课程/订单/审计、RAG/FAQ 管理、AI 质量台（低置信列表/指标/加入 FAQ） |
| AI 服务 | 内部签名 API、RAG ingest/search、chat 编排、引用/置信度/兜底、异步推荐重排、质量数据与指标 |

## 架构

```mermaid
flowchart LR
  FE[Vue 3 SPA<br/>学生端 · 教师端 · 管理端] -->|/api/v1| BIZ[campuslearn-core<br/>模块化单体]
  BIZ -->|内部 HMAC<br/>/internal/v1| AI[ai-service<br/>RAG · Chat · Recommend · Quality]
  BIZ --> MySQL[(MySQL 8<br/>业务主数据)]
  BIZ --> Redis[(Redis<br/>会话 · 限流 · 缓存)]
  BIZ --> OSS[(阿里云 OSS<br/>课程文件/视频)]
  AI --> PG[(PostgreSQL + pgvector<br/>知识库/FAQ/质量数据)]
  AI --> DS[DashScope<br/>qwen-plus]
```

**边界原则**：业务模块之间只经 `*/api` 接口调用，不跨模块 JOIN/Mapper；`ai-service` 不持有业务主数据；学习写链路不调用 AI/推荐；推荐只读学习画像。

## 技术栈

| 类别 | 选型 |
| --- | --- |
| 后端 | Java 21 LTS · Spring Boot 3.3.13 · MyBatis-Plus · Flyway · Maven Wrapper |
| 数据库/缓存 | MySQL 8.0 · Redis（开发 3.2 / 交付基线 7.x）· PostgreSQL 18 + pgvector 0.8.7 |
| AI | Spring AI Alibaba 1.0.0-M6.1 · Spring AI 1.0.0-M6 · DashScope qwen-plus · Resilience4j 2.2.0 |
| 前端 | Vue 3 · TypeScript · Vite · Element Plus · Pinia · Vitest · Playwright |
| 工程 | 内部 HMAC 签名 · 统一错误体/traceId · JUnit 5 + Mockito · 真实 MySQL/Redis/PG 集成测试 |

## 里程碑与门禁

| 里程碑 | 内容 | 状态 |
| --- | --- | --- |
| M0 / M1 / M1.5 / M1.6 | 底座、业务闭环、前端 MVP、资料/角色/文件 | ✅ 已发布 |
| M1.7 学习模块 | 选课/进度幂等/学习记录/完成状态/画像 outbox | ✅ 已发布 |
| M1.8 教师学习管理 | 章节/试看/视频/学生进度/销量统计 | ✅ 已发布（G7 2026-12-05） |
| M2 AI 答疑 | RAG、引用、置信度兜底、韧性、RAG/FAQ 管理 | ✅ 已发布（G7 2026-12-05） |
| M3 推荐与运营 | 冷启动/行为推荐、异步 LLM 解释、埋点、质量台/FAQ UI | ✅ 已发布（G7 2026-12-05） |
| M4 硬化答辩 | 交付包、安全回归、压测、故障演练、Playwright、可观测 | 🚧 G6 通过，待 G7 发布签收 |

- 契约：`Implements.md` / OpenAPI **v1.5.2**；业务 Flyway **V1–V12**，ai-service Flyway **V1–V3**；
- 详细门禁记录见 [`docs/01-process.md`](docs/01-process.md)、[`docs/evidence/M4-gate.md`](docs/evidence/M4-gate.md)。

## 前端 UX 优化（2026-12）

- 设计系统：[`docs/design-system/campuslearn-ai/MASTER.md`](docs/design-system/campuslearn-ai/MASTER.md)（颜色/字体/间距/组件规范，拒绝 Claymorphism 等不适配风格）；
- 优化方法论/规则/执行清单：[`docs/frontend/`](docs/frontend/)；
- 范围：全局 token、Shell 响应式导航、课程中心/卡片、我的学习、AI 答疑、订单列表、认证页文案；
- 可访问性：`skip link`、抽屉焦点恢复/背景滚动锁、`prefers-reduced-motion`、44px 触控尺寸、对比度 ≥ 4.5:1；
- 证据：[`docs/evidence/FE-ux-shell.md`](docs/evidence/FE-ux-shell.md)（type-check/test 493/build 全绿，375–1440 无横向溢出）；
- 新增测试：`frontend/src/layouts/MainLayout.spec.ts`（移动导航开关/滚动锁/路由切换关闭）。

## 快速开始

前置：JDK 21、Node 20+、MySQL 8、Redis、PostgreSQL 18 + pgvector、可选 DashScope Key；环境变量放 `.env.local`（不入库）。

```powershell
# 1) 注入 JDK 21 与 .env.local
. .\scripts\mvn-env.ps1

# 2) 构建 / 测试业务单体
.\mvnw.cmd clean test
.\mvnw.cmd clean package

# 3) ai-service（独立 Maven 工程，默认 8081）
cd ai-service
.\mvnw.cmd clean verify
.\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local

# 4) 业务单体（默认 local，8080）
java -jar ..\campuslearn-core\target\campuslearn-core-0.1.0-SNAPSHOT.jar

# 5) 前端（Vite 默认 5173）
cd ..\frontend
npm install
npm run dev
```

关键环境变量（仅键名）：`DB_*`、`REDIS_*`、`AI_PG_*`、`INTERNAL_SIGN_SECRET`、`DASHSCOPE_API_KEY`、`OSS_*`、`DEV_*_PASSWORD`；完整清单见 [`docs/00-environment.md`](docs/00-environment.md)。

## 测试与质量

| 套件 | 结果 |
| --- | --- |
| 业务单体（JUnit + 真实 MySQL/Redis） | **622 tests**，0 fail / 0 skip（G4 连续 5 轮） |
| ai-service（真实 PG + MockMvc/签名） | **319 tests**，0 fail / 0 skip |
| 前端（Vitest） | **64 files / 493 tests** |
| 端到端 | M3 E2E 8/8；M4 Playwright **5/5**（系统 Edge channel） |
| 压测/演练 | 普通读 P95 4–41ms；AI 停机：答疑 200+AI_BUSY、推荐规则结果、核心接口 200；重启 9s 恢复 |
| 安全 | 新接口限流、安全头、越权矩阵 45 例、日志脱敏、密钥/依赖扫描 |

**红线**：禁止 `-DskipTests`、禁止 H2 冒充真实中间件、新增/修改 SQL 附 `EXPLAIN`。

环境型红门禁（已由用户书面接受）：Docker/Testcontainers 未安装、Redis 7.x 未安装（开发 3.2）、Playwright chromium 下载阻塞（改用系统 Edge）、OSS 公共读；详见 M4 G7 清单。

## 目录结构

```text
campuslearn-core/     业务单体（user/course/order/learning/recommend/ai + 管理端 API）
ai-service/           独立 AI 服务（chat/rag/recommend/faq/quality + Flyway）
frontend/             Vue 3 SPA（学生端/教师端/管理端 + E2E）
scripts/              环境注入、E2E、压测、故障演练、交付打包、双仓库同步
docs/                 规格/计划/决策/证据/审查/OpenAPI/前端设计系统
delivery/             里程碑交付包（本地生成，不入库）
```

## 文档索引

- 需求：[`CampusLearn_AI_PRD.md`](CampusLearn_AI_PRD.md) · 接口契约：[`Implements.md`](Implements.md) · OpenAPI：[`docs/openapi/v1.yaml`](docs/openapi/v1.yaml)
- 流程与门禁：[`docs/01-process.md`](docs/01-process.md) · 环境：[`docs/00-environment.md`](docs/00-environment.md) · 决策：[`docs/decisions.md`](docs/decisions.md)
- 各阶段 Spec/Plan：`docs/spec/`、`docs/plan/`
- 验证/门禁证据：`docs/evidence/`；独立审查：`docs/reviews/`
- 前端设计系统/优化：[`docs/design-system/`](docs/design-system/)、[`docs/frontend/`](docs/frontend/)

## 双仓库同步

| 仓库 | 地址 | 内容 |
| --- | --- | --- |
| Gitee（`origin`） | <https://gitee.com/byp_hello/campus-learn-ai> | 完整开发历史 |
| GitHub（`github`） | <https://github.com/byp123456/CampusLearn-AI> | 作品集快照（分支 **`master`**，剔除个人文档 `docs/resume/`） |

每次提交后执行：

```powershell
.\scripts\push-all.ps1
```

脚本把完整历史推到 Gitee，并把当前代码树生成一条干净快照提交追加到 GitHub `master`（自动剔除个人文档）。`-DryRun` 只预览不推送，`-SkipGitee` / `-SkipGitHub` 可分别跳过。

## 已知限制 / 后续 P1

- SSE 流式答疑、多轮会话、Ollama 兜底、教师答疑/审核状态机、NDCG/CTR 报表未实现（P1，不阻塞交付）；
- 安全 P1：httpOnly Cookie、完整 CSP、OSS 签名 URL/防盗链；
- 测试环境：Docker/Testcontainers、Redis 7.x 未安装；Redis/DB/DashScope 故障仅 runbook 未实测；
- AI 非流式答疑真实 P95≈5.4s（流式目标另计）；单机/小样本压测，无长时间 soak。

---

> 本项目用于课程设计与求职作品集演示；模拟支付仅本地 `local` profile 可用，生产构建不包含 mock-pay 入口。
