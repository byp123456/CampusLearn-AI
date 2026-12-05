import { defineConfig, devices } from '@playwright/test'
import os from 'node:os'
import path from 'node:path'

/**
 * M4 T4.8 Playwright E2E 配置（docs/spec/M4-hardening.md §5.4 / AC-M4-07）。
 *
 * 关键约束（本机环境，见 docs/evidence/M4-e2e.md）：
 * - 8080/8081 常被用户 IntelliJ 实例占用：E2E 使用备用端口，业务 18080、前端 14173；
 *   前端 `vite preview` 托管 `npm run build` 产物，页面同源 `/api/v1` 请求由 e2e/fixtures.ts
 *   拦截并转发到业务 18080（避免改 vite.config.ts 的代理，也不引入跨域/CORS 差异）；
 * - Playwright chromium 浏览器二进制下载在本机网络受阻（BLOCKED BY ENV，见证据文档）；
 *   默认使用系统 Microsoft Edge 的 Playwright 官方 channel（msedge）执行；
 *   一旦 `npx playwright install chromium` 成功，可用 E2E_BROWSER_CHANNEL=chromium 切回 chromium；
 * - 登录接口限流 5 次/分钟/IP：globalSetup 只登录 2 次（teacher/admin），用例复用 storageState；
 * - 产物（截图/trace/HTML 报告）默认写系统临时目录，避免污染仓库；
 *   可用 E2E_ARTIFACTS_DIR 覆盖。
 */

const FRONTEND_PORT = Number(process.env.E2E_FRONTEND_PORT ?? 14173)
const FRONTEND_URL = process.env.E2E_FRONTEND_URL ?? `http://127.0.0.1:${FRONTEND_PORT}`
const ARTIFACTS_DIR = process.env.E2E_ARTIFACTS_DIR ?? path.join(os.tmpdir(), 'campuslearn-playwright')
const BROWSER_CHANNEL = (process.env.E2E_BROWSER_CHANNEL ?? 'msedge').trim()

export default defineConfig({
  testDir: './e2e',
  // AI 答疑真实调用 DashScope（P50≈7s、P95≈12s），单条用例留足余量。
  timeout: 120_000,
  expect: { timeout: 20_000 },
  fullyParallel: false,
  // 串行：共享同一后端与同一登录用户，避免写操作/登录限流互相干扰（关键路径无数据写）。
  workers: 1,
  retries: 0,
  forbidOnly: true,
  reporter: [
    ['list'],
    ['html', { outputFolder: path.join(ARTIFACTS_DIR, 'playwright-report'), open: 'never' }]
  ],
  outputDir: path.join(ARTIFACTS_DIR, 'test-results'),
  globalSetup: './e2e/global-setup.ts',
  use: {
    baseURL: FRONTEND_URL,
    // chromium 下载失败时用系统 Edge（Playwright 官方 channel，版本 158+ 实测可启动）；
    // E2E_BROWSER_CHANNEL=chromium 时改为 Playwright 自带 chromium。
    ...(BROWSER_CHANNEL === 'chromium' ? {} : { channel: BROWSER_CHANNEL }),
    headless: true,
    viewport: { width: 1440, height: 900 },
    locale: 'zh-CN',
    actionTimeout: 20_000,
    navigationTimeout: 30_000,
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
    video: 'off'
  },
  projects: [
    {
      name: 'chromium-e2e',
      use: { ...devices['Desktop Chrome'], viewport: { width: 1440, height: 900 } }
    }
  ],
  webServer: {
    // 每次都先构建（vue-tsc 类型检查 + vite build），保证 E2E 跑在当前源码产物上；
    // 再以 preview 托管 dist（生产构建；本用例集不依赖 mock-pay 入口）。
    command: `npm run build && npm run preview -- --port ${FRONTEND_PORT} --strictPort`,
    url: FRONTEND_URL,
    reuseExistingServer: true,
    timeout: 240_000
  }
})
