import { test, expect } from './fixtures'
import { TEACHER_STATE } from './auth-state'

/**
 * 关键路径 2/5：课程列表 → 课程详情（真实课程数据）。
 *
 * 复用 globalSetup 生成的 teacher 登录态；所有 /api/v1 请求由 fixtures.ts 转发到业务 18080。
 */
test.use({ storageState: TEACHER_STATE })

test('课程列表 → 详情：真实数据渲染，标题一致且无错误态', async ({ page }) => {
  await page.goto('/courses')
  await expect(page.getByRole('heading', { name: '找到下一门想学的课' })).toBeVisible()
  await expect(page.locator('.result-bar')).toContainText('共')

  const cards = page.locator('.course-card')
  await expect(cards.first()).toBeVisible({ timeout: 20_000 })
  expect(await cards.count()).toBeGreaterThan(0)

  const firstTitle = (await cards.first().locator('.course-title').innerText()).trim()
  expect(firstTitle.length).toBeGreaterThan(0)

  // 点击卡片进入详情（真实路由 /courses/{id} + 详情接口）
  await cards.first().click()
  await expect(page).toHaveURL(/\/courses\/\d+/)
  await expect(page.locator('.detail-title')).toHaveText(firstTitle)
  await expect(page.getByRole('heading', { name: '课程简介' })).toBeVisible()
  // 登录用户可见学习入口与章节结构（不实际下单/报名，避免测试数据写入）
  await expect(page.locator('[data-test="learning-entry"]')).toBeVisible({ timeout: 20_000 })
  await expect(page.locator('[data-test="course-chapters"]')).toBeVisible()
})
