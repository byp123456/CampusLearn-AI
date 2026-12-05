# M3 G7 人类审批清单（功能抽检 + 风险接受）

> 基线：G5 r2 修复后 `HEAD c8a9773`（异步解释缓存 + 慢调用阈值 3000/4000ms）；G6 门禁通过。
> 用途：G7 发布前由人类完成推荐/质量台抽检与风险书面接受。
> 关联：[M3-gate.md](M3-gate.md)、[M3-review-r2.md](../reviews/M3-review-r2.md)、[M3-g4-verification-r2.md](M3-g4-verification-r2.md)、[M3-e2e.md](M3-e2e.md)

## A. 功能抽检（必做）

| # | 端 | 操作/接口 | 期望 | 结论 |
| --- | --- | --- | --- | --- |
| A1 | 课程中心 | 登录后进入 `/courses` | 显示「为你推荐」≤5 条，含理由/价格/封面；点击可跳详情 | ☐ 通过 / ☐ 需修改：______ |
| A2 | 课程详情 | 打开任一课程详情 | 底部「相关课程」≤5 条，不含当前课程；点击可跳转 | ☐ 通过 / ☐ 需修改：______ |
| A3 | 冷启动 | 新注册用户（或清空画像用户）`GET /api/v1/recommendations?scene=HOME&limit=5` | 200、items 非空、reasonType ∈ RULE_TAG/RULE_HOT；无已购/下架 | ☐ 通过 / ☐ 需修改：______ |
| A4 | 行为场景 | 教师/有学习行为用户 `scene=LEARNING` | 200、items 非空、不返回已开通课程；理由合理 | ☐ 通过 / ☐ 需修改：______ |
| A5 | 管理端质量台 | `/admin/ai/quality`（OPERATOR/ADMIN） | 6 指标卡 + 口径提示；低置信列表筛选/分页；「加入 FAQ」弹窗→创建成功 | ☐ 通过 / ☐ 需修改：______ |
| A6 | 管理端 FAQ | `/admin/ai/faq` | 列表/新增/编辑/启停/删除二次确认；非 OPERATOR/ADMIN 不可见 | ☐ 通过 / ☐ 需修改：______ |
| A7 | 权限 | STUDENT 访问 `/api/v1/admin/ai/quality/*` | 403/2002；匿名 401/2001 | ☐ 通过 / ☐ 需修改：______ |

> 可参考真实 E2E 结果：`M3-e2e.md`（8/8 PASS，含 A–H 用例）。

## B. 异步解释 UX 接受（必做）

- 首次 `GET /recommendations`：**不等待模型**（实测 83–123ms），`explainAvailable=false`、`fallback=false`；
- 后台 ~1.8–2.1s 完成重排并写 Redis（TTL 300s）；
- 二次同参数请求（或刷新页面）：~33ms，`explainAvailable=true`、`explainText` 非空；
- LLM 失败/超时/熔断：主响应仍即时返回规则结果，不 5xx、不空推荐。

☐ 接受"首次无解释、二次才有"的异步 UX
☐ 不接受，需改为其他交互（如按钮触发/前端轮询）——说明：________________

## C. 指标与埋点口径接受（必做）

- 质量台指标为**近似口径**：`chatTotal` 自启动累计、`noCitationCount` 恒 0（M2 已强制无引用→兜底）、`p95LatencyMs` 直方图近似、`circuitOpenCount` 当前采样、`dashscopeFailureCount` 仅 ChatModel 失败；前端有口径提示；
- 埋点 `recommend_events`：eventId 幂等，单批 ≤100，写失败可丢少量（无 MQ）；
- 质量/埋点无全量 BI 报表（NDCG/CTR 为 P1）。

☐ 接受近似指标与埋点可丢语义（G7 书面接受）
☐ 不接受，需补齐：________________

## D. 环境与遗留接受（必做）

- 8080/8081 当前被用户 IntelliJ 实例占用；M3 E2E 使用 18080/18081，未触碰用户进程；
- G4-01：M1.8 `TeacherLearningApiContractTest` 依赖真实 MySQL 测试库残留用户，偶发唯一键冲突（本轮 4 次 558 全量未复现；非 M3，M4 处理）；
- E2E 数据残留：冷启动测试用户 FROZEN、`low_confidence_queries` 只增；测试 FAQ/事件已清理；
- 候选池 top-N 召回限制、在途 DashScope 调用不可取消（有界/预算/read timeout/CB 收敛）；
- **M2 G7 仍未签**；M1.8 G7 延后追认；M2/M1.8 交付包未生成。

☐ 接受上述环境/遗留与 M2 G7 后续补签
☐ 不接受，需先处理：________________

## E. 决策追认（必做）

- ☐ 追认 **D-M3-11**（LLM 解释异步缓存、`fallback` 语义收窄、CB 慢调用 3000/4000ms）
- ☐ 追认 **M3 Spec v0.2 / Plan**（异步语义、AC-M3-04 更新）
- ☐ 确认 **D-M3-08**：教师答疑/审核状态机、NDCG/CTR 报表为 P1，不阻塞 M3 发布
- ☐ 确认 M3 P0 范围（推荐+埋点+质量台+FAQ 运营）发布

## F. 审批签字

- 审批人：____________ 日期：____________
- 结论：☐ 批准 M3 发布（接受 A–E） ☐ 需修改后复审
- 意见：____________________________________________


---

## G7 审批记录（2026-12-05）

- 用户批准 M3 发布，接受 M3-g7-checklist A–E 全部风险项（首次无解释异步 UX、候选池 top-N、质量指标近似、埋点可丢、环境红门禁、D-M3-11）。

