import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'

import { test, expect } from './fixtures'
import { ADMIN_STATE } from './auth-state'

/**
 * 关键路径 5/5：管理端 AI 运营（M3 §9）——质量台 + FAQ 管理。
 *
 * admin_dev（ADMIN）可访问；页面只读（不新增/修改/删除 FAQ，避免测试数据写入共享库）。
 * 质量台指标为 P0 近似口径（M3 D-M3-06），页面会固定展示口径提示。
 */
test.use({ storageState: ADMIN_STATE })

const ARTIFACTS_DIR = process.env.E2E_ARTIFACTS_DIR ?? path.join(os.tmpdir(), 'campuslearn-playwright')

test('管理端：AI 质量台与 FAQ 管理可访问并渲染', async ({ page }) => {
  // --- AI 质量台 ---
  await page.goto('/admin/ai/quality')
  await expect(page.getByRole('heading', { name: 'AI 质量台' })).toBeVisible({ timeout: 20_000 })
  await expect(page.getByText('AI 答疑指标')).toBeVisible()
  await expect(page.getByText('低置信 query 列表')).toBeVisible()

  // 低置信表格（有历史数据）或空态（环境无数据）都算页面正常渲染
  const qualityTable = page.locator('[data-test="low-confidence-table"]')
  const qualityEmpty = page.locator('[data-test="quality-empty"]')
  await expect(qualityTable.or(qualityEmpty).first()).toBeVisible({ timeout: 20_000 })

  fs.mkdirSync(path.join(ARTIFACTS_DIR, 'screenshots'), { recursive: true })
  await page.screenshot({
    path: path.join(ARTIFACTS_DIR, 'screenshots', 'admin-ai-quality.png'),
    fullPage: true
  })

  // --- FAQ 管理 ---
  await page.goto('/admin/ai/faq')
  await expect(page.getByRole('heading', { name: 'FAQ 管理' })).toBeVisible({ timeout: 20_000 })
  await expect(page.locator('[data-test="faq-create"]')).toBeVisible()
  const faqTable = page.locator('[data-test="faq-table"]')
  const faqEmpty = page.locator('[data-test="faq-empty"]')
  await expect(faqTable.or(faqEmpty).first()).toBeVisible({ timeout: 20_000 })

  await page.screenshot({
    path: path.join(ARTIFACTS_DIR, 'screenshots', 'admin-ai-faq.png'),
    fullPage: true
  })
})
