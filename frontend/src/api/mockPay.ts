import { apiRequest } from './http'
import type { OrderDetail } from './types'

/**
 * local 环境模拟支付（D-FE-04 / Implements.md §5）。
 *
 * 单独成模块：订单详情页只在 `VITE_APP_ENV=local` 的分支里动态导入，
 * 生产构建经 Rollup 常量折叠后不会打包该模块（AC-FE-07「生产构建不含模拟入口」）。
 *
 * 后端 `LocalMockPayController` 仅在 `local` profile 注册，生产环境该路径不存在。
 */
export function mockPayOrder(orderId: number): Promise<OrderDetail> {
  return apiRequest<OrderDetail>({
    url: `/orders/${orderId}/mock-pay`,
    method: 'POST'
  })
}
