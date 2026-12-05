import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'

import { test, expect } from './fixtures'
import { TEACHER_STATE } from './auth-state'

/**
 * 关键路径 4/5：AI 答疑（M2）——真实 `POST /api/v1/ai/chat` → ai-service → 检索 → DashScope。
 *
 * 判定口径（M2 契约 §6.1）：
 * - 必须返回结构化气泡（HTTP 200）：置信度标签始终存在；
 * - 正常回答 → 引用来源（标题/相似度/片段）；低置信/服务繁忙 → 兜底提示（FAQ / AI_BUSY / 热门课程）；
 * - 两种结果都算可用（不断言必须命中引用，避免 DashScope 波动导致假红）。
 *
 * 说明：本用例会真实消耗一次 DashScope 调用（控制成本：5 条关键路径中仅此 1 条调真实模型）。
 */
test.use({ storageState: TEACHER_STATE })

const ARTIFACTS_DIR = process.env.E2E_ARTIFACTS_DIR ?? path.join(os.tmpdir(), 'campuslearn-playwright')
const AI_QUESTION = '二叉树的层序遍历如何实现？'

test('AI 答疑：提交问题返回结构化回答（引用或兜底，均非白屏）', async ({ page }) => {
  await page.goto('/ai')
  await expect(page.getByRole('heading', { name: 'AI 答疑' })).toBeVisible()
  await expect(page.locator('[data-test="ai-welcome"]')).toBeVisible()

  const input = page.locator('[data-test="ai-question"]')
  await expect(input).toBeVisible()
  await input.fill(AI_QUESTION)
  await expect(input).toHaveValue(AI_QUESTION)

  await page.locator('.composer-send').click()

  // 发送后立即出现用户气泡 + loading 气泡
  await expect(page.locator('[data-test="ai-user-question"]').last()).toContainText('二叉树的层序遍历')
  await expect(page.locator('[data-test="ai-loading"]')).toBeVisible()

  // 真实 DashScope 非流式回答：P50≈7s / P95≈12s，留 60s 余量
  const bubble = page.locator('[data-test="ai-answer-bubble"]').last()
  await expect(bubble).toBeVisible({ timeout: 60_000 })
  await expect(bubble.locator('.bubble-role')).toHaveText('AI 回答')
  await expect(bubble.locator('.bubble-tags')).toContainText('置信度')

  const bodyText = (await bubble.innerText()).trim()
  expect(bodyText.length).toBeGreaterThan(0)
  // 正常回答含「引用来源（n）」；兜底含 fallback 提示 / FAQ / 未找到可靠内容
  expect(bodyText).toMatch(/引用来源|FAQ|未找到可靠内容|当前繁忙|热门课程|暂无可靠/)

  // 回答气泡内至少有一个文本载体（正常答案 / 空答案提示）或兜底提示
  const hasAnswerText = await bubble.locator('[data-test="ai-answer"]').count()
  const hasFallback = await bubble.locator('[data-test="ai-fallback-notice"]').count()
  const hasEmptyHint = await bubble.locator('[data-test="ai-empty-answer"]').count()
  expect(hasAnswerText + hasFallback + hasEmptyHint).toBeGreaterThan(0)

  fs.mkdirSync(path.join(ARTIFACTS_DIR, 'screenshots'), { recursive: true })
  await page.screenshot({
    path: path.join(ARTIFACTS_DIR, 'screenshots', 'ai-answer.png'),
    fullPage: true
  })
})
