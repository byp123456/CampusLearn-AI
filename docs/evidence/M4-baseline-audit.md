# M4 硬化基线审计（2026-12-05）

> 目的：为 M4 G1 提供当前环境/安全/测试/性能/交付事实，不修改任何代码。
> 基线：HEAD `ebbc8a4`；业务 558 / ai-service 319 / 前端 63 files·491 tests 全绿；M1.8/M2/M3 G6 通过、G7 未签。

## 1. 交付与发布现状

| 项 | 事实 | M4 动作 |
| --- | --- | --- |
| 已发布 | M0、M1、M1.5、M1.6、M1.7（G7 已批准） | 保持 |
| G6 通过待 G7 | M1.8、M2、M3 | 先补 G7 签收，再生成交付包 |
| 交付 zip | 仅 `CampusLearn-AI-M1-20261201.zip`、`CampusLearn-AI-M1.7-20261201.zip` | 新增 M1.8/M2/M3/M4 zip + SHA256/清单 |
| delivery README | 仍描述 M1/M1.7 基线（V1–V7、契约 v1.3） | M4 更新到 V1–V12、契约 v1.5.2、测试基线 |

## 2. 测试基础设施

| 项 | 事实 | 影响 |
| --- | --- | --- |
| Docker | **未安装**（`docker` 命令不存在） | Testcontainers 无法实跑；M4 需用户安装或书面接受红色门禁 |
| Testcontainers 依赖 | `campuslearn-core/pom.xml`、`ai-service/pom.xml` 均无 | M4 T4.2 新增 |
| 集成测试现状 | 使用本机真实 MySQL 8.0.46 / Redis 3.2.100 / PG 18.7+pgvector（D-01/D-04 已批准偏离） | M4 容器 profile 与本地测试并存 |
| G4-01 残留 | M1.8 契约测试依赖真实 MySQL，偶发测试库唯一键冲突（本轮 4 次全量未复现） | M4 T4.9 修复（唯一用户名/清理） |
| 前端 E2E | 无 Playwright；仅有 Vitest 单测 | M4 T4.8 安装/配置/关键路径 |

## 3. 安全基线

| 项 | 事实 | 风险/动作 |
| --- | --- | --- |
| 硬编码密钥扫描 | 跟踪源码/配置 grep `sk-*`/AKIA/明文 password/secret/accessKey → **0 命中** | 保持；交付包再扫 |
| 密钥来源 | `.env.local`（gitignored）+ 环境变量；OSS 密钥来自环境变量 | 交付包不得包含 `.env.local` |
| OSS 访问 | **Bucket 公共读**，`publicUrl()` 直出 HTTPS；视频/文档无签名/防盗链 | M4 决策 D-M4-04：签名 URL 或公共读+防盗链说明 |
| 日志脱敏 | 关键业务日志含 traceId；M2/M3 已做 question hash/preview；`RecommendExplainCache` debug 含缓存 key（user/scene/course 前缀） | M4 T4.4 抽查；debug 默认不输出 |
| 限流 | AI 聊天 6001、学习进度 120/min、管理写有拦截器；**推荐/埋点/质量台/FAQ 新接口未见限流** | M4 T4.4 补限流 |
| 越权矩阵 | M2/M3 接口已按契约做角色校验（G5 通过），但无统一矩阵回归脚本 | M4 T4.4 角色×接口回归 |
| CORS/安全头 | `SecurityConfig` 存在；CORS 白名单来自 `CORS_ALLOWED_ORIGINS`；未见 CSP/X-Content-Type-Options 等安全头 | M4 T4.4 添加最小安全头 |
| SQL 注入 | MyBatis XML 无 `${}` 动态拼接（仅 logback 使用）；参数化查询 | M4 复核 |
| 依赖/版本 | Boot 3.3.13/JDK21 锁定；M2/M3 新增 Resilience4j/Spring AI 已批准 | M4 依赖树审查 |
| Cookie | token 存 localStorage（D-FE-03 已登记 XSS 风险） | httpOnly 改造为 P1（T4.14） |

## 4. 性能基线（已有证据）

| 项 | 实测 | 目标/说明 |
| --- | --- | --- |
| AI 答疑（M2 评测 Round 6） | P50≈7.3s / P95≈11.4s（DashScope qwen-plus） | PRD 原型目标首 token <3s；当前流式 P1 未做，非流式相对慢；M4 压测报告如实记录 |
| 兜底/降级 | E2E 停 ai-service 后 AI_BUSY 响应正常；无 5xx | 满足 AI-04/05 |
| 推荐主响应 | M3 E2E 首次 83–123ms、二次 33ms（异步解释） | 普通读 <300ms 目标内 |
| 普通读接口 | 无系统压测数据 | M4 T4.6 压测（课程列表/详情/学习） |
| EXPLAIN | 已有：students 分页 V9、文档分页、FAQ、低置信、候选查询、事件唯一索引等 | M4 归档索引目录/未覆盖查询 |

## 5. 故障演练现状

| 场景 | 证据 | M4 动作 |
| --- | --- | --- |
| ai-service 停机 | M2/M3 E2E 已验证（AI_BUSY + 主站 200） | 固化为 runbook/脚本 |
| DashScope 慢/熔断 | M2/M3 单测+E2E 已验证（CB OPEN/兜底） | 压测/演练脚本 |
| Redis 故障 | 低置信缓存设计 fail-open；未做真实故障演练 | M4 T4.7 演练 |
| DB 不可用/慢 | 未演练 | M4 T4.7 至少核心读错误语义 |
| 端口占用 | 8080/8081 常被用户 IntelliJ 占用；E2E 备用端口 18080/18081 | 文档/脚本参数化 |

## 6. 文档/答辩

- README/process/decisions/evidence/reviews 较完整；交付 README 过旧；
- 演示脚本、答辩提纲、已知限制清单、交付校验清单缺失；
- 用户 Resume 草稿当前为未提交删除状态（本审计不触碰用户文件）。

## 7. 结论与 M4 建议优先级

1. **P0 必须先解**：G7 签收 + 交付包脚本（决策/人工依赖）；
2. **环境阻塞需用户决策**：Docker（Testcontainers）、Redis 7.x、Playwright 浏览器、OSS 直链策略；
3. **可自动推进**：安全越权/限流/安全头/日志、测试卫生 G4-01、压测脚本、故障演练脚本、文档/答辩材料；
4. **风险**：Docker/Redis7 不可得时保持红色门禁并由 G7 书面接受，不得用 H2/静默 skip 冒充；
5. 本审计不改变代码，M4 编码需 G1 审批。
