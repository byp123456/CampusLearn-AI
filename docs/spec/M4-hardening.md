# M4 硬化答辩 — 阶段规格（Spec）v0.1

> 依据：`CampusLearn_AI_PRD.md` §7 非功能需求（P95/安全/可测试）、§12 交付前验证、§13 M4 里程碑、`AGENTS.md` §4/§7、`docs/01-process.md` §7 已知例外、M1.8/M2/M3 残余项。
> 状态：**G1 已批准（2026-12-05 用户：批准 M4 默认范围）**；**G7 已批准（2026-12-05 用户：M1.8/M2/M3 一起发布）**；**环境红门禁接受（用户 2026-12-05：不安装 Docker/Redis7；Playwright 浏览器失败则接受）**。前置：M0–M1.7 已发布；M1.8/M2/M3 G6/G7 完成。
> 定位：把"能演示"升级为"可交付、可复现、可答辩"：补测试基础设施、性能/安全证据、故障演练、Playwright E2E、交付包与文档收尾；**不新增业务功能**（P1 产品项另立）。**实现进度（2026-12-05）：T4.1/4/6/7/8/9/10/11 完成；四交付包（M4 候选 `1ef13858…`）已生成；Docker/Redis7/Playwright-chromium 环境红门禁书面接受；业务 622 tests；G4/G5 r1/r2/G6 通过；待 G7。**

- 阶段：M4 硬化答辩（最终里程碑）
- 验证基线：业务五条命令 + `cd ai-service && ./mvnw clean verify` + 前端三命令 + M3 E2E + M4 新增脚本（容器/Playwright/压测/演练）；禁止 `-DskipTests`
- 退出标准：可完整演示"业务不依赖 AI 可用，但 AI 增强体验"；交付包可解压启动；所有红色门禁要么关闭、要么由人类书面接受并登记。

## 1. 当前基线事实（2026-12-05 实测）

| 项 | 现状 | M4 处置 |
| --- | --- | --- |
| 测试规模 | 业务 **558** / ai-service **319** / 前端 **491** tests，全绿 | 保持；新增 M4 测试不回归 |
| G7 发布 | M1.8/M2/M3 均 G6 通过，**G7 未签**；交付包仅 M1/M1.7 | M4 P0 先完成 G7 签收与 M1.8/M2/M3/M4 交付包 |
| Docker/Testcontainers | **Docker 未安装**，工程无 Testcontainers 依赖 | ① 新增 Testcontainers 依赖/容器 profile；② 需用户安装 Docker 才能实跑；③ 未安装期间保持红色门禁并书面接受（禁止 H2 替代） |
| Redis 版本 | 本机 **3.2.100**（D-04 已批准开发偏离），交付基线要求 7.x | 安装/使用 Redis 7.x（Docker 或 Memurai/WSL）复跑验证；未就绪则登记红色门禁 |
| Playwright | 未安装（`frontend/node_modules` 无 `@playwright/test`） | 安装 `@playwright/test` + chromium；关键链路 E2E 自动化 |
| 端口环境 | 8080/8081 常被用户 IntelliJ 实例占用 | 脚本支持备用端口（18080/18081）；文档注明，不 kill 他人进程 |
| OSS | Bucket **公共读**，视频/文档直链公开 | M4 评估/实施签名 URL 或受控访问（契约 §4.2/§17.5 登记为 M4）；至少做视频直链防扩散说明与可配置开关 |
| 日志/密钥 | 跟踪文件无硬编码密钥；日志含 traceId；部分 debug 日志含 key 前缀 | 敏感日志抽查 + 统一脱敏；新增接口限流 |
| 性能证据 | M2 评测 P95≈11.4s（LLM 侧）；M3 推荐主响应 <300ms；无系统压测 | 压测脚本 + 报告（普通读 P95 目标 <300ms；答疑/兜底口径按 PRD §7） |
| 测试库残留 | G4-01：M1.8 契约测试依赖真实 MySQL 且残留用户（偶发唯一键冲突） | M4 P0 修复：测试数据隔离/UUID 用户名/清理 |
| 交付文档 | `delivery/README.md` 仅 M1/M1.7；Resume 草稿被用户删除（未提交） | 补交付 README/发布说明/演示脚本/答辩材料 |

## 2. 目标与出口标准

1. **测试基础设施**：Testcontainers（MySQL/PG/Redis）容器链路代码就绪；Docker 可用时 `./mvnw verify` 可跑容器；不可用时红色门禁显式登记并由 G7 接受。
2. **Redis 7.x**：交付基线复跑通过（或明确环境限制 + 人类书面接受）。
3. **安全**：通过密钥/依赖/日志抽查、越权回归、CORS/安全头检查、OSS 直链策略；新增 AI/推荐接口有合理限流。
4. **性能**：提供压测脚本与报告（并发/数据量/环境口径写清）；普通读接口 P95 <300ms；AI 首 token/兜底按 PRD 口径记录（含未达标说明）。
5. **故障演练**：AI 停机/慢响应/熔断、Redis 故障、DB 慢/不可用（至少核心读与 AI 链路）可演示，主站核心 API 不受 AI 故障影响。
6. **E2E 自动化**：Playwright 覆盖登录→课程→购买（mock-pay）→学习→AI 答疑→推荐→管理端质量台/FAQ 的关键路径。
7. **交付**：M1.8/M2/M3/M4 交付 zip + 校验清单（排除密钥/构建产物）；README/启动/演示/答辩脚本齐备。
8. **门禁**：M4 `G4 独立验证 → G5 审查 → G6 → G7` 全过；M2/M3 G7 补签、M1.8 追认完成（或书面接受）。

## 3. 范围

### 3.1 In Scope（M4 P0）

| 域 | 内容 |
| --- | --- |
| 发布收尾 | M1.8/M2/M3 G7 签收；4 个 delivery zip + README/校验清单/发布说明 |
| Testcontainers | 新增测试容器依赖 + `container` profile（MySQL 8/PG 16+pgvector/Redis 7）；容器测试套件（至少核心读、AI 降级、学习进度）；Docker 缺失时 CI 说明 |
| Redis 7.x | 安装/启动方案（Docker/Memurai/WSL 任选）+ 兼容性复跑（D-04 关闭） |
| 安全 | 密钥/依赖/日志抽查；越权回归（角色矩阵）；CORS/安全头；AI/推荐/管理端新接口限流；OSS 视频直链策略（签名 URL 或受控代理，按可行性） |
| 性能 | 压测脚本（k6 或 Java/PowerShell harness）+ 课程列表/详情/学习/AI 答疑/推荐的报告；EXPLAIN 归档 |
| 故障演练 | AI 停机/慢/熔断；Redis 故障；DB 只读/慢；降级 runbook + 证据 |
| Playwright | `@playwright/test` + chromium；关键路径 5–8 条；`npm run e2e`；证据 |
| 测试卫生 | G4-01 修复（测试库隔离/唯一用户名/清理）；测试数据初始化脚本 |
| 可观测 | 关键 metric/health/log 清单；traceId 串联网关；可选 Prometheus（不强依赖） |
| 文档/答辩 | README/交付 README/演示脚本/答辩提纲/已知限制清单 |

### 3.2 Out of Scope / P1（不阻塞 M4）

- 产品 P1：SSE 流式、多轮会话、Ollama 兜底、教师答疑/审核状态机、NDCG/CTR 报表、推荐后台调参；
- 安全 P1：httpOnly Cookie 改造（D-FE-03 已登记 XSS 风险）、完整 WAF/渗透测试；
- 基础设施：K8s/云部署、完整链路追踪（Prometheus/Zipkin 可选）、CI/CD 平台；
- 真实支付渠道、DRM、微服务拆分（PRD Non-goals）。

## 4. 环境与工具决策（M4 需人类确认）

| 项 | 方案 | 需要用户 |
| --- | --- | --- |
| Docker | 安装 Docker Desktop（Windows）→ 跑 Testcontainers/Redis 7 | ✅ 安装（管理员） |
| Redis 7.x | 首选 Docker `redis:7`；次选 Memurai/WSL | ✅ 二选一 |
| Playwright 浏览器 | `npx playwright install chromium`（网络下载 ~100MB） | 可自动；网络失败时用户代理下载 |
| 压测工具 | 首选 k6（单文件安装）；次选 PowerShell/Java harness（无外部依赖） | 可选安装 |
| OSS 签名 URL | 增加私有 Bucket + STS/签名 URL 或保持公共读并书面接受（M4 决策） | ✅ 策略选择 |

## 5. 关键设计

### 5.1 Testcontainers 策略
- `campuslearn-core/pom.xml` 增加 `org.testcontainers:mysql/junit-jupiter`（test scope，版本由 Boot BOM/Testcontainers BOM 管理）；`ai-service` 增加 `postgresql` Testcontainer（带 pgvector 镜像）。
- 新增 `container` Maven profile 或 JUnit tag：默认 `mvnw test` 继续用本机真实中间件（现基线），容器测试显式 `-Pcontainer` 或 `-Dgroups=container` 运行；**不得用 `@Disabled` 静默跳过**，Docker 未安装时执行给出明确环境错误（`@Testcontainers(disabledWithoutDocker=false)`）。
- 目标：至少 3 类容器测试（业务读写、学习进度幂等、ai-service PG+pgvector 检索/答疑降级）。

### 5.2 安全硬化
- **越权矩阵回归**：按 `Implements.md` §15 生成角色×接口测试（至少新增 M2/M3 接口：AI 聊天、RAG/FAQ 管理、质量台、推荐/埋点）。
- **限流**：推荐/埋点/质量台/FAQ 管理复用现有 Redis 限流组件；AI 聊天已有 6001；阈值可配。
- **安全头/CORS**：CSP/X-Content-Type-Options/Referrer-Policy 等最小集（不改前端 CSP 导致构建失败）；CORS 白名单来自环境。
- **日志脱敏**：question 只存 hash/preview；token/password/secret/手机号/邮箱不打印；抽查 + 测试。
- **OSS 直链**：按 G7 选择实现签名 URL（`STS`/`generatePresignedUrl`）或保持公共读 + 防盗链/Referer 说明；契约 §17.5 回填。
- **依赖/密钥扫描**：`mvn dependency:tree` 审查、无 `sk-*`/密码入库、gitignore 校验。

### 5.3 性能与故障演练
- 压测脚本：课程列表/详情/我的学习（普通读）→ 目标 P95 <300ms；AI 答疑/推荐在限流下采样；记录并发、数据量、机器配置。
- 故障演练：停 ai-service（推荐/答疑降级）、Redis 不可用（低置信缓存 fail-open、限流降级）、DB 慢/不可用（核心接口错误语义）→ 证据 + runbook。
- 不引入 MQ/Prometheus 作为强依赖（AGENTS Non-goals）。

### 5.4 Playwright E2E
- 关键路径：登录 → 课程列表/详情 → mock-pay 购买 → 我的学习/进度 → `/ai` 答疑（引用/兜底）→ 推荐区块 → 管理端质量台/FAQ。
- 使用独立浏览器上下文；测试数据可重复（唯一用户名）；失败截图/trace；`npm run e2e` 脚本与 README 说明。

## 6. 交付包与发布

- `scripts/package-delivery.ps1`（或复用现有脚本）生成 `delivery/CampusLearn-AI-<milestone>-<date>.zip`：
  - 包含：`campuslearn-core`、`ai-service`、`frontend`、`docs`、`scripts`、`Implements.md`/`README.md`/`TECH_STACK.md`/`AGENTS.md`/`PRD`、delivery README/校验清单；
  - 排除：`.env.local`、`target/`、`node_modules/`、`dist/`、logs、临时文件、delivery 自身；
  - 生成 SHA256 + 文件清单；解压启动说明（环境变量模板）。
- 发布说明：里程碑、已知限制、G7 接受项、演示脚本、回滚/重建步骤。
- G7 签收顺序：M1.8 → M2 → M3 → M4（可由用户合并审批，但记录分阶段接受项）。

## 7. 验收标准（AC-M4，机械可验证）

| 编号 | 验收项 | 判据 |
| --- | --- | --- |
| AC-M4-01 | 基础验证 | 业务 558+ / ai 319+ / 前端 491+ tests 全绿；无 skip/H2 |
| AC-M4-02 | Testcontainers | 容器测试代码/profile 就绪；Docker 可用时实跑通过；不可用时红色门禁登记 + G7 接受 |
| AC-M4-03 | Redis 7.x | 7.x 实例复跑关键集成（或明确环境限制书面接受） |
| AC-M4-04 | 安全回归 | 角色矩阵/越权用例通过；无密钥硬编码；日志抽查无敏感明文；新接口有限流 |
| AC-M4-05 | 性能报告 | 普通读 P95 <300ms（原型规模，记录口径）；AI/推荐记录实测与未达标说明 |
| AC-M4-06 | 故障演练 | AI 停机/慢、Redis 故障、DB 不可用场景可执行；主站核心 API 不受 AI 故障影响；runbook |
| AC-M4-07 | Playwright | 关键路径 ≥5 条自动化通过（或记录环境阻塞并由 G7 接受） |
| AC-M4-08 | 测试卫生 | G4-01 修复；测试数据可重复/可清理 |
| AC-M4-09 | 可观测 | metric/health/log/traceId 清单；关键链路 trace 可查 |
| AC-M4-10 | 交付包 | 4 个 zip + SHA256/清单 + 解压启动说明；不含密钥/构建产物 |
| AC-M4-11 | 文档/答辩 | README/交付 README/演示脚本/答辩提纲/已知限制齐全 |
| AC-M4-12 | 门禁 | G4/G5/G6/G7 全过；M1.8/M2/M3 G7 补签 |

## 8. 测试策略

- 现有单测/集成保持；M4 新增：容器 profile 测试、安全越权/日志/限流、Playwright E2E、压测脚本、故障演练脚本。
- 禁止：用 H2 冒充；删除/跳过既有测试；伪造压测/安全证据。
- 新增/修改查询附 `EXPLAIN`（M4 若修改 SQL）；新增 public 方法有单测。

## 9. 红线自查

| 红线 | 落点 |
| --- | --- |
| RED-01 | 不引入 Nacos/Gateway/Feign/Sentinel/Seata；不把 Prometheus 作为强依赖 |
| RED-02/03 | ai-service 不连业务 MySQL；PG 独立 |
| RED-04 | 不改订单唯一索引/幂等 |
| RED-05 | 不跳过测试；容器不可用显式失败/登记，不静默 skip |
| RED-06 | 密钥仅环境变量；交付包不含 `.env.local` |
| RED-07 | 不在 synchronized 内远程调用 |

## 10. 依赖、排期与人工事项

| 项 | 内容 |
| --- | --- |
| 前置 | M2/M3 G7 签收（可并行做 M4 非发布项）；Docker/Redis7 安装决策；OSS 策略选择 |
| 排期建议 | G1 0.5d → 测试基础设施 1d → Playwright 1d → 安全回归/限流 1d → 压测/演练 1d → 交付脚本/文档 1d → G4/G5/G6/G7 1d |
| 人工事项 | ① G1 审批 M4 范围/决策；② 安装 Docker（或书面接受 Testcontainers 红门禁）；③ Redis 7.x 方案选择；④ OSS 直链策略选择；⑤ M1.8/M2/M3 G7 签收；⑥ M4 G7 发布审批 |

## 11. 待审批决策（同步 `docs/decisions.md` §3.5）

| 编号 | 决策 | 默认值 |
| --- | --- | --- |
| D-M4-01 | 发布收尾：G7 签收后生成 M1.8/M2/M3/M4 四个交付包（先 M1.8→M2→M3→M4），README/清单/SHA256 | 默认 |
| D-M4-02 | Testcontainers：加依赖 + `container` profile；Docker 未装时显式红色门禁、G7 书面接受，不用 H2 替代 | 默认 |
| D-M4-03 | Redis 7.x：Docker `redis:7` 优先（用户安装 Docker）；否则 Memurai/WSL；再不济书面接受 3.2 偏离 | 默认 |
| D-M4-04 | OSS 直链：优先私有 Bucket + 签名 URL；若配置成本高则保持公共读 + 防盗链说明并由 G7 接受 | 默认 |
| D-M4-05 | 性能工具：优先 k6（单文件）；无网络/安装限制时用 Java/PowerShell harness；报告含并发/数据量/环境 | 默认 |
| D-M4-06 | Playwright：每阶段关键路径 ≥5 条；chromium 安装失败时记录环境阻塞并由 G7 接受 | 默认 |
| D-M4-07 | 安全范围：越权/限流/安全头/日志/依赖扫描；httpOnly Cookie 改造留 P1（D-FE-03 风险已登记） | 默认 |
| D-M4-08 | 测试卫生：修复 G4-01（唯一用户名/测试库清理）；不在产品代码加测试专用分支 | 默认 |
| D-M4-09 | P1 边界：SSE/多轮/Ollama/教师答疑/NDCG 报表不阻塞 M4；如需做需另立 G1 | 默认 |
| D-M4-10 | M4 出口：AC-M4-01~12 通过；红门禁（Docker/Redis7/OSS/Playwright 环境限制）由 G7 书面接受 | 默认 |

## 12. 变更记录

| 版本 | 日期 | 变更 | 审批 |
| --- | --- | --- | --- |
| v0.1 | 2026-12-05 | 初稿：M4 范围（交付/Testcontainers/Redis7/安全/性能/演练/Playwright/文档）、AC、决策 | 待 G1 |
