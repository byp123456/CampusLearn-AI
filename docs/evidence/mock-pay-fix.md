# 模拟支付功能可用性修复记录（2026-12-02）

## 1. 现象

用户反馈“模拟支付功能没有实现”。前端订单详情页（dev 模式，`VITE_APP_ENV=local`）显示按钮，但点击后失败/无响应。

## 2. 根因

- 模拟支付控制器与服务仅 `@Profile("local")` 注册（D-FE-04 设计：生产不暴露）。
- 用户当前后端由 IntelliJ 直接启动（命令行无 `--spring.profiles.active=local`），Spring 未激活 `local` profile
  → `LocalMockPayController` / `LocalMockPaymentService` 未注册 → `POST /orders/{id}/mock-pay` 不存在（404/3001）。
- 前端无法感知后端 profile，按钮仍按 dev 环境显示，形成“按钮在、接口没有”的错觉。

## 3. 修复

| 改动 | 说明 |
| --- | --- |
| `application.yml` 增加 `spring.profiles.default: local` | 本地 IDEA Run / `java -jar` 未显式指定 profile 时默认走 local：模拟支付、开发种子、DEBUG 日志可用；**无需修改 IDE 配置** |
| 新增 `application-prod.yml` | 生产必须显式 `--spring.profiles.active=prod`；此时 `@Profile("local")` 的模拟支付不注册 |
| `LocalMockPaymentService` 启动日志 | local 启动时打印“模拟支付已启用：POST /api/v1/orders/{orderId}/mock-pay” |
| 前端 `OrderDetail.vue` | 模拟支付失败且 code=3001 时提示“模拟支付未启用：请以 local profile 启动后端” |
| README | 补充运行方式、模拟支付操作路径、生产关闭方式；修正 OpenAPI 链接（学习模块已合并进 v1.yaml） |
| `docs/decisions.md` D-FE-04 | 补充默认 profile 便利性说明与生产显式 prod 约束 |

## 4. 验证（真实 HTTP）

| 场景 | 命令/操作 | 结果 |
| --- | --- | --- |
| 默认启动（无 profile） | `java -jar campuslearn-core-*.jar --server.port=18097` | 启动日志出现“模拟支付已启用” |
| 下单 | 学生注册/登录 → `POST /orders {courseId:2}` | **201**，orderId=23，PENDING_PAYMENT |
| 模拟支付 | `POST /orders/23/mock-pay` | **200**，订单状态 **PAID** |
| 生产 profile | `--spring.profiles.active=prod`（18098） | `POST /orders/23/mock-pay` → **404/3001**（未注册，生产安全） |
| 回归 | `mvnw clean test` | 47 类 / **234 tests / 0 fail** |
| 前端 | `npm run type-check/test/build` | 299 tests 全绿；build 成功 |

## 5. 使用方式

1. 重启 IDEA 中的后端（或 `java -jar` 启动，无需加 profile）——新默认 profile 生效。
2. `cd frontend && npm run dev`（`.env.development` 已设 `VITE_APP_ENV=local`）。
3. 流程：课程详情 → 立即购买 → 我的订单 → 订单详情（PENDING_PAYMENT）→ 点击「模拟支付」→ 状态 PAID。

> 若使用 `npm run build` 产物预览，前端为 production 构建，按 AC-FE-07 不包含模拟支付入口；演示请用 `npm run dev`。
