# 支付成功 → 学习页展示修复记录（2026-12-02）

## 1. 现象

用户反馈：支付成功的课程没有展示在学生学习页面。

## 2. 根因

- 学习模块的“我的学习”只展示 `learning_enrollments`（学习档案）；
- 原设计 D-L-01 为“**enroll 时**校验已支付订单并开通”，支付成功本身**不会创建学习档案**；
- 前端支付完成后也没有自动触发 enroll（订单详情仅展示状态），用户不点课程详情页的“开始学习”就不会出现 → 看起来“支付了但学习页没有”。

## 3. 修复（后端事件驱动自动开通 + 前端兜底入口）

| 改动 | 说明 |
| --- | --- |
| 新增 `order/api/OrderPaidEvent` | 订单支付成功领域事件（orderId/userId/courseId） |
| `OrderTxService.markPaid` | 支付入账成功（及幂等回调已 PAID）时在**事务内发布事件**；不阻塞支付主链路 |
| 新增 `learning/listener/PaymentEnrollmentListener` | `@TransactionalEventListener(AFTER_COMMIT)` 消费事件 → 调用 `LearningService.grantPurchase` 自动创建 PURCHASE 学习档案（幂等，重复回调/重复事件不重复建）；失败仅记录日志，不影响支付 |
| `LearningService.grantPurchase` | 无需登录上下文；章节数快照、ENROLL 画像信号、事务后聚合（复用既有逻辑） |
| 前端 `OrderDetail.vue` | 已支付（PAID）订单显示「去学习」按钮：调用 enroll（幂等）→ 跳转学习详情；兜底补偿修复前已支付的历史订单 |
| 文档 | D-L-11 决策、Spec D-L-01 补充 |

## 4. 验证

### 自动化
- 后端：**48 类 / 236 tests / 0 fail**（新增 `PaymentAutoEnrollTest`：支付后自动建档、重复回调幂等；`OrderTxServiceTest` 断言发布事件）
- 前端：44 文件 / **300 tests / 0 fail**（新增“已支付订单去学习：enroll 后跳转学习详情”用例）；type-check / build 全绿

### 真实 HTTP E2E（默认 local profile，端口 18099）
| 步骤 | 结果 |
| --- | --- |
| 新学生注册/登录 → `GET /learning/courses` | `total=0`（支付前无学习） |
| 下单课程 2 → `POST /orders/{id}/mock-pay` | 200，订单 **PAID** |
| 支付后 `GET /learning/courses` | **total=1**，courseId=2「数据结构与算法（校招强化）」status=NOT_STARTED（**无需手动选课**） |
| `GET /learning/courses/2` | 200，章节 5 |
| 启动日志 | `支付成功自动开通学习 userId=25 courseId=2 orderId=24` |

## 5. 使用说明

1. 重启后端（新代码生效）；
2. 学生端：课程 → 立即购买 → 我的订单 → 模拟支付 → 成功后「我的学习」立即出现该课程；订单详情也可直接点「去学习」；
3. 修复前已完成支付的订单：进入订单详情点「去学习」即可补开通（服务端 enroll 幂等）。
