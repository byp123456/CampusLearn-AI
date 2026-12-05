# M4 硬化答辩 — TDD 计划（v0.1）

> 依据：`docs/spec/M4-hardening.md` v0.1（待 G1）、PRD §7/§12/§13、`AGENTS.md` §7、`docs/01-process.md` §7 已知例外。
> 状态：**G1 已批准（2026-12-05 用户）**；执行中。Docker/Redis7 不安装（红门禁书面接受），Playwright 浏览器安装失败则红门禁接受；每个任务先失败测试/明确验收；禁止 `-DskipTests`/H2 冒充。

## 1. 写作用域

| 作用域 | 说明 |
| --- | --- |
| `campuslearn-core/pom.xml`、`ai-service/pom.xml` | Testcontainers 依赖/BOM（版本谨慎，不升级既有主版本） |
| `campuslearn-core/src/test/java/**/container/**`、`ai-service/src/test/java/**/container/**` | 容器测试（`container` profile/tag） |
| `frontend/e2e/**`、`frontend/playwright.config.ts`、`frontend/package.json` | Playwright 配置/用例/脚本 |
| `scripts/package-delivery.ps1`、`scripts/perf-*.ps1`、`scripts/drill-*.ps1` | 交付/压测/故障演练脚本 |
| `campuslearn-core/src/main/resources/application*.yml`、`SecurityConfig`/限流/日志配置 | 安全头/限流/脱敏（最小改动） |
| `campuslearn-core/src/main/java/com/campuslearn/common/storage/**` | OSS 签名 URL/防盗链（若 D-M4-04 选择实现） |
| `docs/**`、`delivery/README.md`、`README.md` | M4 Spec/Plan/证据/交付说明/答辩材料 |
| `delivery/*.zip` | 交付包（不入 git） |

**禁止**：改订单唯一索引/幂等（RED-04）；引入 Nacos/Gateway/Feign/Sentinel/Seata/MQ；ai-service 直连业务 MySQL；跳过测试/H2；把密钥写入交付包。

## 2. 任务卡

| 任务 | 内容 | 前置 | 验收 |
| --- | --- | --- | --- |
| **T4.0** | G1 决策登记 + 环境方案（Docker/Redis7/Playwright/OSS/压测工具选择） | G1 | 决策台账更新；环境阻塞明确 |
| **T4.1** | 发布收尾：M1.8/M2/M3 G7 签收记录 + `package-delivery.ps1` + 4 个交付包 + SHA256/清单 | G7 各阶段 | 解压启动说明；包内无密钥/构建产物；README 更新 |
| **T4.2** | Testcontainers：依赖 + `container` profile/tag + MySQL/PG+pgvector/Redis 容器测试（核心读、学习进度幂等、AI 降级/检索） | Docker 可用（或环境阻塞登记） | 容器链路 `mvnw verify -Pcontainer` 通过；无静默 skip |
| **T4.3** | Redis 7.x：安装/启动方案 + 关键集成复跑（token/限流/低置信缓存/Lua 限流） | 环境 | 7.x 下测试通过或限制书面接受 |
| **T4.4** | 安全回归：角色×接口越权矩阵（M2/M3 新接口）、限流（推荐/埋点/质量台/FAQ）、安全头/CORS、日志脱敏抽查、密钥/依赖扫描 | T4.0 | 越权用例全绿；日志无敏感明文；扫描证据 |
| **T4.5** | OSS 视频直链：按 D-M4-04 实现签名 URL 或公共读 + 防盗链说明；契约 §17.5 回填 | D-M4-04 | 播放/下载权限符合选择；契约同步 |
| **T4.6** | 压测：普通读（课程列表/详情/学习）+ AI 答疑/推荐采样；报告（并发/数据量/环境/P50/P95/错误率） | 环境 | 报告归档 `docs/evidence/M4-perf.md`；未达标说明 |
| **T4.7** | 故障演练：AI 停机/慢/熔断、Redis 故障、DB 不可用；降级 runbook | 环境 | `docs/evidence/M4-drills.md`；主站核心 API 不受 AI 影响 |
| **T4.8** | Playwright：`@playwright/test` + chromium；登录→课程→mock-pay→学习→AI→推荐→管理端质量台/FAQ ≥5 条 | 浏览器安装 | `npm run e2e` 通过或环境阻塞登记 |
| **T4.9** | 测试卫生：G4-01（M1.8 契约测试用户唯一/清理）；测试数据初始化/清理脚本 | — | 全量测试重复运行稳定；无残留冲突 |
| **T4.10** | 可观测：metric/health/log/traceId 清单 + 关键链路 trace 演示；可选 Prometheus | — | 文档/证据；不引入强依赖 |
| **T4.11** | 文档/答辩：README、交付 README、演示脚本、答辩提纲、已知限制、G7 接受项清单 | T4.1 | 文档评审通过 |
| **T4.12** | M4 门禁：G4 独立验证 → G5 审查 → G6 → G7 | 全部 P0 | 五条命令/前端/ai verify/E2E/压测/演练证据全绿；无 blocking |
| **T4.13**（P1） | 产品 P1：SSE/多轮/Ollama/教师答疑/NDCG | 另行 G1 | 不阻塞 M4 |
| **T4.14**（P1） | httpOnly Cookie 安全改造 | 另行 G1 | 不阻塞 M4 |

## 3. 依赖图

```text
G1 → T4.0 → T4.2/T4.3/T4.8（环境相关）
              ↘ T4.4 → T4.5
        T4.1（需 G7）→ T4.11
        T4.6/T4.7 → T4.12（G4→G5→G6→G7）
        T4.9/T4.10 并行
```

## 4. 验证命令

```powershell
.\mvnw.cmd clean compile
.\mvnw.cmd test
.\mvnw.cmd verify
.\mvnw.cmd clean package
cd ai-service; .\mvnw.cmd clean verify
cd frontend; npm run type-check; npm run test; npm run build
# M4 新增（环境可用时）
.\mvnw.cmd verify -Pcontainer
cd frontend; npm run e2e
.\scripts\perf-smoke.ps1
.\scripts\drill-ai-outage.ps1
```

## 5. 门禁映射

| 门禁 | 证据 |
| --- | --- |
| G1 | 本计划 + M4 Spec + D-M4-01~10 |
| G2 | 本文件 |
| G3 | 每任务测试/脚本回显 `docs/evidence/self-M4*.md` |
| G4 | 独立 Agent 干净 shell 全量 + M4 脚本：`docs/evidence/M4-g4-verification.md` |
| G5 | 独立审查 `docs/reviews/M4-review.md`（事务→边界→N+1/索引→AI 降级→安全→测试） |
| G6 | 门禁清单 `docs/evidence/M4-gate.md` |
| G7 | 人类发布审批 `docs/evidence/M4-g7-checklist.md` |
| G8 | 契约/README/交付文档/决策回填 |

## 6. 风险与回退

| 风险 | 触发 | 处置 |
| --- | --- | --- |
| Docker 不可用 | 用户未安装 | Testcontainers 代码/profile 就绪但实跑阻塞 → G7 书面接受红色门禁；**不用 H2** |
| Redis 7.x 不可得 | 环境/网络 | Docker/Memurai/WSL 任选；仍不可得则 3.2 偏离书面接受 |
| Playwright 浏览器下载失败 | 网络 | 记录阻塞，G7 接受；保留手工 E2E 证据 |
| OSS 签名改造成本高 | 配置/权限 | 保持公共读 + 防盗链说明，G7 接受 |
| 压测/演练影响真实环境 | 误操作 | 使用独立测试库/备用端口；不触碰用户 8080/8081 |
| 交付包泄漏密钥 | 打包规则错误 | 清单硬编码排除 `.env.local`；解压后扫描 `sk-*`/密码 |
| P1 范围蔓延 | 临时加需求 | D-M4-09 明确不阻塞；新增需 G1 |

## 7. 执行状态（滚动更新）

| 任务 | 状态 | 证据 |
| --- | --- | --- |
| Spec/Plan | ✅ G1 已批准（2026-12-05 用户） | 本文件 + `M4-hardening.md` + `M4-baseline-audit.md` |
| T4.1 交付包/发布文档 | ✅ 完成：M1.8/M2/M3 三个 zip + SHA256/MANIFEST + delivery README | `docs/evidence/release-delivery.md` |
| T4.2 Testcontainers / T4.3 Redis7 | ⏸ **环境红门禁**（用户不安装 Docker/Redis7，G7 接受；不用 H2 冒充） | M4 Spec / D-M4-02/03 |
| T4.4 安全回归 | ✅ 完成：限流、安全头、越权矩阵、日志脱敏；业务 622 tests | `docs/evidence/self-M4-security.md` |
| T4.5 OSS 直链 | ⏸ 按 D-M4-04 默认：保持公共读 + 文档说明（安全风险 G7 接受，P1 可改签名 URL） | M4 Spec |
| T4.6 压测 | ✅ 完成：普通读 P95<300ms（14/23ms 等），AI 答疑实测记录 | `docs/evidence/M4-perf.md` |
| T4.7 故障演练 | ✅ 完成：AI 停机/恢复、降级、核心接口可用 | `docs/evidence/M4-drills.md` |
| T4.8 Playwright | ✅ 完成：chromium 环境阻塞，改用系统 Edge channel，5/5 PASS | `docs/evidence/M4-e2e.md` |
| T4.9 测试卫生 G4-01 | ✅ 完成：UUID 用户名+清理，连续 5 轮 622 tests 全绿 | `self-M4-security.md` |
| T4.10 可观测清单 | ✅ 完成 | `docs/evidence/M4-observability.md` |
| T4.11 文档/答辩 | ✅ 完成：交付 README + 演示脚本 + 答辩提纲 | `docs/demo/M4-demo-script.md`、`M4-defense-outline.md` |
| T4.12 M4 门禁 | ✅ G4 PASS WITH RISKS；G5 r1/r2 APPROVE WITH FINDINGS（8 major 均闭环，MAJ-03 红门禁 G7 接受）；✅ **G6 通过**；⏳ **G7 待人类** | `M4-gate.md`、`M4-g7-checklist.md`、`M4-g4-verification.md`、`M4-review.md`、`M4-review-r2.md` |
| P1（T4.13/T4.14） | ⏸ 另行 G1 | — |
