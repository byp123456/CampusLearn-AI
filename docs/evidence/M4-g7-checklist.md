# M4 G7 人类审批清单（发布抽检 + 风险接受）

> 基线：产品代码 `8f9e1a8`（G4 验证）；交付快照 `7e3587f`（M4 候选包 `1ef13858…55887`）。G6 已通过。
> 关联：[M4-gate.md](M4-gate.md)、[M4-review-r2.md](../reviews/M4-review-r2.md)、[M4-g4-verification.md](M4-g4-verification.md)、[release-delivery.md](release-delivery.md)、[delivery/README.md](../../delivery/README.md)

## A. 演示/答辩抽检（必做）

| # | 操作 | 期望 | 结论 |
| --- | --- | --- | --- |
| A1 | 按 `docs/demo/M4-demo-script.md` 走 5–10 分钟演示 | 登录→课程→mock-pay 购买→学习→AI 答疑（引用/兜底）→推荐→管理端质量台/FAQ | ☐ 通过 / ☐ 需修改 |
| A2 | 停 ai-service 再演示 | AI 答疑 200+AI_BUSY、推荐规则结果、核心接口 200；重启恢复 | ☐ 通过 / ☐ 需修改 |
| A3 | 答辩提纲 `docs/demo/M4-defense-outline.md` | 架构/边界/幂等/AI 韧性/推荐/门禁/取舍可讲清 | ☐ 通过 / ☐ 需修改 |

## B. 交付包接受（必做）

- 四个 zip：M1.8 / M2 / M3（冻结 `ebbafa8`，已 G7 发布）+ **M4 候选**（`7e3587f`，2,755,578 B / 938 条目 / SHA256 `1ef13858c92b007f1ca193216b717a948be54d2f94bebc3f0021fc7d71355887`）；
- M4 包已校验：禁止项 0、密钥命中 0、MANIFEST 不一致 0；
- 包内 README 清单表为占位（自引用），权威 SHA/大小以包外 `delivery/README.md` 为本。

☐ 接受 4 个交付包及上述自引用/占位说明
☐ 不接受，问题：________________

## C. 环境红门禁书面接受（必做）

| 项 | 现状 | 接受 |
| --- | --- | --- |
| Docker / Testcontainers | 未安装；无容器 profile/代码（AC-M4-02 偏离 D-M4-02，不用 H2/静默 skip） | ☐ 接受 |
| Redis 7.x | 未安装；交付基线为 3.2.100（D-04 偏离） | ☐ 接受 |
| Playwright chromium | 二进制下载阻塞；改用系统 Microsoft Edge 官方 channel，5/5 PASS | ☐ 接受 |
| OSS 直链 | Bucket 公共读，无签名/防盗链（D-M4-04 降级） | ☐ 接受，或 P1 改签名 URL |

## D. 安全/韧性残余接受（必做）

- httpOnly Cookie 未做（token 存 localStorage，D-FE-03 XSS 风险 P1）；
- CSP 未启用（避免破坏前端；仅最小安全头）；
- RAG 管理读接口未加专用限流（写已 30/min）；
- Redis/DB/DashScope 故障未实测（runbook-only；Redis 故障会话/限流 **fail-closed**，预计 5xx/7001，不能声称推荐仍 200）；
- Spring 自动生成 security password 日志行（O1）、Vitest 高负载 5s flake（O2）。

☐ 接受上述安全/韧性残余与 P1 安排
☐ 不接受，需先处理：________________

## E. 性能/测试口径接受（必做）

- 普通读 P95 <300ms（实测 4–41ms，单机/小样本）；
- AI 答疑真实 P95≈5.4s（非流式口径；PRD 首 token <3s 为流式目标，SSE P1）；
- 无 soak/长时间压测；无 Redis/DB/DashScope 故障实测；
- Playwright 5/5 依赖系统 Edge；chromium 环境阻塞已接受。

☐ 接受性能/测试口径（含单机小样本、无 soak）
☐ 不接受，需补：________________

## F. 门禁/发布范围确认（必做）

- ✅ M1.8 / M2 / M3 已于 2026-12-05 G7 发布（交付包已生成）；
- ✅ M4 G1/G4/G5 r1/r2/G6 完成；G5 r2 三项 new major 已修（7001 文档、M4 包终版重打、README/process 旧口径）；
- M4 P0 发布；P1（SSE/多轮/Ollama/教师答疑/NDCG/httpOnly）不阻塞（D-M4-09）；
- M4 包为 G7 前候选，签收后代表发布。

☐ 确认 M4 发布范围（P0）与 P1 边界
☐ 需调整：________________

## G. 签字

- 审批人：____________ 日期：____________
- 结论：☐ 批准 M4 发布（接受 A–F） ☐ 需修改后复审
- 意见：____________________________________________
