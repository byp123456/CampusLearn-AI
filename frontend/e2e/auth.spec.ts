import { test, expect } from './fixtures'

/**
 * 关键路径 1/5：登录（真实 UI + 真实 /api/v1/auth/login）。
 *
 * teacher_dev 为管理端角色（TEACHER ∈ ADMIN_ROLES），登录成功按 `landingPathForRole`
 * 落到 `/admin` → 重定向 `/admin/courses`。
 * 密码从环境变量读取（scripts/mvn-env.ps1 注入），不硬编码、不打日志。
 */
test('登录：teacher_dev 通过登录页登录并按角色落位', async ({ page }) => {
  const password = process.env.DEV_TEACHER_PASSWORD ?? ''
  if (!password) {
    throw new Error('缺少环境变量 DEV_TEACHER_PASSWORD：请先执行 ". .\\scripts\\mvn-env.ps1"')
  }

  await page.goto('/login')
  await expect(page.getByRole('heading', { name: '欢迎回来' })).toBeVisible()

  await page.getByPlaceholder('请输入用户名或邮箱').fill(process.env.E2E_TEACHER_ACCOUNT ?? 'teacher_dev')
  await page.getByPlaceholder('请输入密码').fill(password)
  await page.locator('button.auth-submit').click()

  await expect(page).toHaveURL(/\/admin\/courses/, { timeout: 20_000 })
  await expect(page.locator('.user-meta')).toContainText('教师')
  await expect(page.getByText('登录成功')).toBeVisible()
})
