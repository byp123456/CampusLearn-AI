# FE UX Shell 证据

- 日期：2026-12-06
- 范围：全局 token、Shell 响应式导航、课程中心、课程卡片、我的学习、AI 答疑、订单列表、认证页文案
- 设计系统：`docs/design-system/campuslearn-ai/MASTER.md`

## 1. 环境

- Node v20.19.6 / npm 10.8.2
- Playwright 1.65.2 + 系统 Microsoft Edge
- 视觉验证地址：`http://127.0.0.1:5173`

## 2. 门禁回显

```text
$ npm run type-check
> vue-tsc --noEmit
[exit code: 0]

$ npm run test
Test Files  64 passed (64)
Tests       493 passed (493)
[exit code: 0]

$ npm run build
✓ 1691 modules transformed.
dist/assets/index-dkOsj_tJ.js  341.37 kB │ gzip: 122.23 kB
✓ built in 1.10s
[exit code: 0]
```

构建产物总大小：1,107,269 bytes；最大 JS chunk 341,372 bytes。

## 3. 浏览器检查

| 检查项 | 结果 |
| --- | --- |
| 375 / 768 / 1280 / 1440 横向溢出 | 均满足 `scrollWidth === clientWidth` |
| 375 移动导航 | 抽屉可打开，STUDENT 角色显示 4 个入口，链接高度 48px |
| 移动菜单状态 | `aria-expanded` 从 false 切换为 true |
| 抽屉背景滚动 | 打开后 body 使用 `overflow: hidden`，滚轮操作前后 `scrollY` 不变 |
| 抽屉焦点恢复 | 关闭后焦点回到“打开主导航” |
| 减少动效 | `prefers-reduced-motion` 下抽屉过渡为 0s |
| 课程筛选 | 375 宽默认收起，可展开；768 及以上直接展示 |
| 头部重叠 | 390 宽下未检测到头部子元素重叠 |
| 键盘首焦点 | Tab 首次落在“跳到主要内容” |
| 触控尺寸 | 查询、重置、选择框、分页按钮、AI 发送按钮达到 44px |
| 主内容跳转 | 跳转目标保留可见焦点轮廓 |

## 4. 对比度

| 组合 | 对比度 |
| --- | --- |
| muted / page background | 5.90:1 |
| muted / surface | 6.32:1 |
| text / page background | 9.65:1 |
| primary / white | 5.17:1 |
| warning / white | 5.02:1 |
| danger / white | 6.47:1 |

## 5. 静态结果

- 本次修改的页面与组件无新增 hex 字面量。
- `!important` 仍为 0。
- 页面和组件中小于 12px 的声明由 35 处降至 30 处。
- 设计检索候选中的 Claymorphism、Baloo 2、Comic Neue 和儿童教育配色已拒绝，理由记录在 MASTER。
- 新增 `MainLayout.spec.ts` 覆盖移动导航开关、背景滚动锁定和路由变化后自动关闭。

## 6. 未验证项

- Playwright E2E 未运行：业务单体 `127.0.0.1:18080` 当前未监听。
- 管理端长表格、课程详情和学习详情仍保留原有实现，未在本次 Shell 与高频页范围中逐页重做。

## 7. 独立审查

独立只读审查确认接口、路由、三态、横向溢出和敏感信息无新增问题；提出的抽屉滚动锁、主内容焦点、认证页标题层级、reduced-motion、颜色 token、订单文案和导航测试均已修复并复验。
