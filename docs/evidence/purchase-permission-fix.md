# 购买权限放宽（教师/运营也可买课）修复记录（2026-12-02）

## 1. 问题

用户问“教师不能买课吗”。原实现：
- 契约 §15 权限矩阵：**下单/取消仅 STUDENT / ADMIN(管理)**；
- 前端 `ORDER_ROLES = ['STUDENT','ADMIN']`（checkout/orders/order-detail 路由）；
- 课程详情页购买按钮仅对学生/管理员显示，教师/运营显示“不参与购买”；
- 后端 `OrderCancelService` 直接拒绝 TEACHER/OPERATOR 取消订单。

## 2. 决策（D-L-17）

教师/运营也可以作为**学习者**购买其他课程并学习；下单、取消本人订单、支付后自动开通学习对所有登录角色开放。管理端查看他人订单仍仅 ADMIN。

## 3. 修改

| 层 | 修改 |
| --- | --- |
| 契约 | `Implements.md` §15 权限矩阵：下单/取消 → STUDENT/TEACHER/OPERATOR ✅(本人)、ADMIN ✅(管理) |
| 后端 | `OrderCancelService` 移除 TEACHER/OPERATOR 拒绝（本人订单可取消；ADMIN 任意）；下单/支付/自动开通学习无需改动（原本无角色限制） |
| 前端 | `ORDER_ROLES` 放宽为 STUDENT/TEACHER/OPERATOR/ADMIN；课程详情购买按钮对所有登录角色可见，移除“教师/运营不参与购买”；路由测试同步 |
| 决策 | `docs/decisions.md` D-L-17 |

## 4. 验证

- 后端：**52 类 / 249 tests / 0 fail**（新增 `OrderCancelServiceTest`：教师取消本人订单、管理员任意取消）
- 前端：**52 文件 / 346 tests / 0 fail**，type-check / build 通过
- 真实 HTTP E2E（教师 `teacher_dev`）：
  | 步骤 | 结果 |
  | --- | --- |
  | 教师下单课程 2 | **201**，orderId=26，PENDING_PAYMENT |
  | 教师模拟支付 | **200**，订单 **PAID** |
  | 支付后「我的学习」 | total=2 且包含课程 2（自动开通） |
  | 教师「我的订单」列表 | 200 |
  | 教师下单课程 3 后取消本人订单 | **200**，状态 **CANCELLED** |

## 5. 使用说明

教师账号登录后：课程详情 → 「立即购买」→ 确认下单 → 我的订单 → 模拟支付 → 自动出现在「我的学习」；订单可取消。管理端课程管理仍只针对本人课程。
