import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'

import { test, expect } from './fixtures'
import { TEACHER_STATE } from './auth-state'

/**
 * 关键路径 3/5：推荐区块（M3 T3.9）——课程中心「为你推荐」+ 课程详情「相关课程」。
 *
 * 断言：区块渲染、items 非空、推荐理由非空、点击可进入详情；不校验 LLM 解释是否命中
 * （异步旁路，AI 停机时 explainAvailable=false 属预期，见 M4-drills）。
 */
test.use({ storageState: TEACHER_STATE })

const ARTIFACTS_DIR = process.env.E2E_ARTIFACTS_DIR ?? path.join(os.tmpdir(), 'campuslearn-playwright')

test('推荐区块：为你推荐（HOME）与相关课程（详情）渲染', async ({ page }) => {
  await page.goto('/courses')
  const homeSection = page.locator('[data-test="recommend-section"]').first()
  await expect(homeSection).toBeVisible({ timeout: 20_000 })
  await expect(homeSection.getByRole('heading', { name: '为你推荐' })).toBeVisible()

  const homeItems = homeSection.locator('[data-test="recommend-item"]')
  await expect(homeItems.first()).toBeVisible()
  expect(await homeItems.count()).toBeGreaterThan(0)
  await expect(homeItems.first().locator('.recommend-reason-text')).not.toBeEmpty()
  await expect(homeItems.first().locator('.recommend-item-title')).not.toBeEmpty()

  // 点击推荐卡片 → 进入课程详情 → 详情页「相关课程」
  await homeItems.first().click()
  await expect(page).toHaveURL(/\/courses\/\d+/)
  await expect(page.locator('.detail-title')).toBeVisible()

  const detailSection = page.locator('[data-test="recommend-section"]').first()
  await expect(detailSection).toBeVisible({ timeout: 20_000 })
  await expect(detailSection.getByRole('heading', { name: '相关课程' })).toBeVisible()
  expect(await detailSection.locator('[data-test="recommend-item"]').count()).toBeGreaterThan(0)

  fs.mkdirSync(path.join(ARTIFACTS_DIR, 'screenshots'), { recursive: true })
  await page.screenshot({
    path: path.join(ARTIFACTS_DIR, 'screenshots', 'recommend-detail.png'),
    fullPage: true
  })
})
