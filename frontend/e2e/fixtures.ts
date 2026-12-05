import { test as base, expect, type Page } from '@playwright/test'

/**
 * E2E 公共 fixture：把页面发出的 `/api/v1/**` 请求透明转发到备用端口上的业务单体。
 *
 * 背景：`vite preview` 只托管静态产物，没有 vite dev 的 `/api` 代理；而本机 8080/8081
 * 被用户 IntelliJ 实例占用不能改 vite.config.ts 的代理目标。这里用 Playwright 的
 * route.fetch 在测试进程内转发（Node 侧无浏览器 CORS 限制），浏览器仍视为同源请求：
 * - 不修改 vite.config.ts / 前端产品代码；
 * - 不改后端 CORS 配置；
 * - 端口/地址可配（E2E_BIZ_BASE_URL，默认 http://127.0.0.1:18080）。
 *
 * 注意：浏览器的同源 POST 也会携带 `Origin` 头；转发到业务端口时后端 CorsFilter 会按
 * CORS 白名单校验（默认只含 5173），因此转发前**剥离 Origin/Host/Content-Length**，
 * 让请求等价于 Node 侧直连（方法/请求体/Authorization 等其余头原样保留）。
 */
export const BIZ_BASE_URL = process.env.E2E_BIZ_BASE_URL ?? 'http://127.0.0.1:18080'

async function installApiProxy(page: Page): Promise<void> {
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request()
    const incoming = new URL(request.url())
    const target = `${BIZ_BASE_URL}${incoming.pathname}${incoming.search}`
    const headers = { ...request.headers() }
    delete headers.origin
    delete headers.host
    delete headers['content-length']
    delete headers['accept-encoding']
    try {
      const response = await route.fetch({
        url: target,
        method: request.method(),
        headers,
        postData: request.postDataBuffer() ?? undefined
      })
      await route.fulfill({ response })
    } catch (error) {
      // 转发失败（业务未启动/连接被拒）直接失败测试，避免误判为前端问题。
      const message = error instanceof Error ? error.message : String(error)
      throw new Error(`E2E API 转发失败：${target} → ${message}（请确认业务单体已启动在 ${BIZ_BASE_URL}）`)
    }
  })
}

export const test = base.extend<{ apiProxy: void }>({
  apiProxy: [
    async ({ page }, use) => {
      await installApiProxy(page)
      await use()
    },
    { auto: true }
  ]
})

export { expect }
