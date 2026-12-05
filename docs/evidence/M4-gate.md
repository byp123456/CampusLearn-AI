# M4 硬化答辩 — 门禁记录（G6）

> 基线：**产品代码基线 `8f9e1a8`**（G4 独立验证）；文档/打包修复轮在 `8f9e1a8` 之后（最新交付包快照 `7e3587f`）。日期 2026-12-05；记录人 Lead。
> 依据：`docs/spec/M4-hardening.md` v0.1（G1 已批准）、`docs/plan/M4-tdd.md` v0.1、`docs/decisions.md` §3.5（D-M4-01~10）、`docs/01-process.md` §4、`AGENTS.md` §7/§8。
> **结论：G6 门禁通过，提交 M4 G7 人类发布审批；M4 P0 完成，环境型红门禁由用户书面接受。**

## 1. 机械门禁清单

| # | 门禁项 | 判定 | 证据 |
| --- | --- | --- | --- |
| 1 | 业务 `clean compile`/`test`/`verify`/`clean package` | ✅ 全 BUILD SUCCESS；**622 tests**，0 fail/0 error/0 skip（连续 5 轮） | `M4-g4-verification.md` §2 |
| 2 | ai-service `clean verify` | ✅ **319 tests**，0/0/0 | 同上 §3 |
| 3 | 前端 `type-check`/`test`/`build` | ✅ 63 files / 491 tests；build 无 mock-pay | 同上 §4 |
| 4 | Playwright E2E | ✅ **5/5 PASS**（系统 Edge `msedge` channel；chromium 下载阻塞=接受项；真实后端 18080+ai 18081） | 同上 §4；`M4-e2e.md` |
| 5 | 压测/演练证据绑定 HEAD | ✅ perf/drill 两脚本默认全量构建，报告记录 HEAD/622/319/jar SHA；普通读 P50/P95 远低于 300ms；AI 停机降级/恢复通过 | `M4-perf.md`、`M4-drills.md`、`self-M4-g5-fix.md` |
| 6 | 安全回归 | ✅ 新接口限流（推荐/埋点/质量台/FAQ）、安全头、越权矩阵 45 例、日志脱敏、密钥/依赖扫描；G4-01 连续 5 轮全绿 | `self-M4-security.md` |
| 7 | 交付包 | ✅ **4 个 zip**（M1.8/M2/M3 冻结 `ebbafa8`；M4 候选 `7e3587f`，SHA `1ef13858…55887`，938 条目/937 MANIFEST/禁止项 0/密钥 0） | `release-delivery.md`、`delivery/README.md` |
| 8 | 测试基础设施 | ⚠️ **环境红门禁**：Docker/Testcontainers 未安装、Redis 7.x 未安装（用户书面接受；不用 H2/静默 skip） | D-M4-02/03；G7 §C |
| 9 | 性能/故障演练 | ✅ 普通读 P95<300ms；AI 停机/降级/恢复实测；Redis/DB/DashScope 故障 runbook-only（未实测、fail-closed 风险），G7 接受 | `M4-perf.md`、`M4-drills.md` |
| 10 | 可观测 | ✅ health/metric/log/traceId 清单 + 演示路径 | `M4-observability.md` |
| 11 | 文档/答辩 | ✅ 交付 README + 演示脚本 + 答辩提纲 + 发布证据 | `docs/demo/*` |
| 12 | 契约/红线 | ✅ OpenAPI v1.5.2 一致；RED-01~07 未触碰；订单/学习/契约无 M4 误改 | G4/G5 |
| 13 | 人工事项登记 | ✅ G7 清单（环境红门禁、安全残留、AI 非流式 P95、Redis/DB 未实测、包自引用等） | 本文件 §5；`M4-g7-checklist.md` |

## 2. 独立验证/审查历史

| 轮次 | 基线 | 角色 | 结论 | 产物 |
| --- | --- | --- | --- | --- |
| G4 | `8f9e1a8` | 独立验证 | **PASS WITH RISKS**（0 blocking/0 major；622/319/491；Playwright 5/5；压测/演练/交付包/安全通过） | `M4-g4-verification.md` |
| G5 r1 | `8f9e1a8` | 独立审查 | **APPROVE WITH FINDINGS**（0 blocking / 5 major） | `M4-review.md` |
| G5 r1 修复轮 | `9db6497` | 修复 | MAJ-01/02 证据重跑并绑定 HEAD；MAJ-04 M4 zip + 四包；MAJ-05 演示/答辩 | `self-M4-g5-fix.md`、`release-delivery.md` |
| G5 r2 | `9db6497` | 独立复审 | **APPROVE WITH FINDINGS**（r1 5 major 闭环；新 3 major：7001 文档、M4 包终版重打、README/process 旧口径） | `M4-review-r2.md` |
| G5 r2 修复轮 | `7e3587f` | 修复 | 7001 校正；M4 包在终版 HEAD 重打（`1ef13858…`）；README/process 计数更新；交付 README/证据回填 | 本文件 §3；`release-delivery.md` |

## 3. G5 major 闭环

| 级别/编号 | 状态 | 证据 |
| --- | --- | --- |
| MAJ-01 证据用旧 jar/硬编码 | ✅ 闭环：脚本默认全量构建并记录 HEAD/622/319/jar SHA；fresh 重跑 | `M4-perf.md`、`M4-drills.md`、`self-M4-g5-fix.md` |
| MAJ-02 Redis/DB 故障未测且声明冲突 | ✅ 闭环（诚实化）：删除未证实声明，标 runbook-only/fail-closed；AC-M4-06 部分通过，G7 接受 | `M4-drills.md` §Redis |
| MAJ-03 Testcontainers 未落地 | ✅ G7 签收条件：明确红门禁偏离/AC-M4-02 接受，不用 H2 | D-M4-02；`M4-g7-checklist.md` §C |
| MAJ-04 M4 zip 缺失/基线旧 | ✅ 闭环：四包；M4 包终版重打，SHA/大小/条目/MANIFEST/禁项校验通过 | `release-delivery.md` |
| MAJ-05 演示/答辩缺失、README 旧口径 | ✅ 闭环：演示脚本/答辩提纲/交付 README；README/process 已更新 622/319/491、四包、M4 状态 | `docs/demo/*`、根 `README.md`、`docs/01-process.md` |
| NEW-MAJ-01 错误码 7001 | ✅ 闭环：证据/文档 `9999`→`7001`（INTERNAL_ERROR） | `M4-drills.md`、`self-M4-g5-fix.md` |
| NEW-MAJ-02 M4 包早于修复提交 | ✅ 闭环：M4 包在 `7e3587f` 重打（含 7001/包脚本修复），旧 SHA 作废 | `release-delivery.md` |
| NEW-MAJ-03 README/process 旧口径 | ✅ 闭环：README/process/plan/spec 更新；旧 M1.8/M2 表述收敛 | 根 `README.md`、`docs/01-process.md` |

> G5 r2 其余 minor（O1 Spring security password 日志、O2 Vitest 负载 flake、包自引用占位、RAG 读未限流、AI 非流式 P95 等）归入 G7 接受/后续 P1。

## 4. 测试/质量汇总

| 项 | 结果 |
| --- | --- |
| 业务单体 | **622 tests**（0 fail/0 skip）；G4-01 连续 5 轮全绿 |
| ai-service | **319 tests**（0/0/0） |
| 前端 | **63 files / 491 tests**；Playwright **5/5**（Edge） |
| 普通读性能 | 课程列表 15/21ms、详情 4/15ms、我的学习 10/17ms、推荐 14/20ms（P50/P95） |
| AI 答疑 | 真实 DashScope n=5 P50≈5.27s / P95≈5.45s（非流式口径；如实记录） |
| AI 停机 | 答疑 200+AI_BUSY、推荐 200 规则结果、核心读全 200；重启 9s 恢复 |
| 安全 | 限流/安全头/越权矩阵/日志脱敏/密钥扫描通过 |
| 交付包 | 4 个 zip；M4 候选包 `1ef13858…55887`，938 条目，禁止项 0 |

## 5. 残余风险（G7/G8/M4 P1/后续）

1. **Docker/Testcontainers**：未安装，无容器代码/profile（红门禁偏离 D-M4-02/AC-M4-02；不用 H2）；
2. **Redis 7.x**：未安装，交付基线仍为 3.2.100 偏离（D-04）；
3. **Playwright chromium**：下载阻塞，使用系统 Edge 官方 channel（5/5）；chromium 未安装；
4. **OSS 公共读**：Bucket 公共读、直链无签名/防盗链（D-M4-04 默认降级）；G7 接受或 P1 改签名 URL；
5. **Redis/DB/DashScope 故障**：未实测，仅 runbook；Redis 故障会话/限流 fail-closed（预计 5xx/7001），不构成可用性兜底；
6. **安全 P1**：httpOnly Cookie 未做（D-FE-03 XSS 风险）、CSP 未启用、RAG 管理读未限流；
7. **性能**：AI 非流式 P95≈5.4s（PRD 首 token <3s 为流式目标；流式 P1）；单机/小样本、无 soak；
8. **交付包**：M1.8/M2/M3 包冻结 `ebbafa8` 不含 M4 改动（设计预期）；M4 候选包在 G7 前不代表发布；包内 README 清单表为占位、自引用限制；
9. **测试 minor**：Spring 自动生成 security password 日志行（O1）、Vitest 高负载偶发 5s 超时 flake（O2）；
10. **产品 P1**：SSE/多轮/Ollama/教师答疑/NDCG 报表（D-M4-09 不阻塞）；
11. **M1.8/M2/M3 G7 已签**；M4 G7 待签。

## 6. G7 人类审批清单（详见 `M4-g7-checklist.md`）

| # | 事项 | 要求 |
| --- | --- | --- |
| A | 演示/答辩 | 按 `docs/demo/M4-demo-script.md` 走通；答辩提纲可用 |
| B | 交付包 | 接受 4 个 zip（M4 候选 `1ef13858…`；M1.8/M2/M3 冻结 `ebbafa8`）与 SHA/清单 |
| C | 环境红门禁 | 书面接受 Docker/Testcontainers、Redis 7.x、Playwright chromium、OSS 公共读 |
| D | 安全/韧性残余 | 接受 httpOnly/CSP P1、RAG 读未限流、Redis/DB/DashScope 未实测 fail-closed |
| E | 性能口径 | 接受 AI 非流式 P95≈5.4s、单机小样本、无 soak |
| F | 门禁状态 | M4 G6 通过；M1.8/M2/M3 已发布；M4 发布范围与 P1 边界 |
| G | 签字 | 批准 M4 发布 / 需修改 |

## 7. G7 发布审批（唯一发布门禁）

- ☐ **批准 M4 发布**，并接受 §6 A–F
- ☐ 不批准，要求先处理：______________________
- 审批人 / 日期：
- 意见：

> 本记录不替人类做发布决定；G4/G5 r1/r2、修复轮证据与残余风险已列全。
