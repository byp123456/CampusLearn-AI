import type { LocationQuery, LocationQueryRaw } from 'vue-router'

import type { OrderListParams, OrderStatus } from '@/api/types'
import { parseOrderStatus } from '@/config/orderOptions'
import { buildPageQuery, parsePageQuery, readFirstQueryValue } from '@/utils/pagination'

/**
 * 订单列表 URL ↔ 查询状态映射（F7）。
 *
 * 与课程列表一致：筛选/分页同步到 URL（FE-mvp §5.5），默认值省略。
 */

export interface OrderListQueryState {
  status: OrderStatus | ''
  page: number
  pageSize: number
}

export function createDefaultOrderQuery(): OrderListQueryState {
  return { status: '', page: 1, pageSize: 10 }
}

export function parseOrderQuery(query: LocationQuery): OrderListQueryState {
  const status = parseOrderStatus(readFirstQueryValue(query.status))
  const paging = parsePageQuery({ page: query.page, pageSize: query.pageSize })
  return { status: status ?? '', ...paging }
}

export function buildOrderQuery(state: OrderListQueryState): LocationQueryRaw {
  const query: LocationQueryRaw = {}
  if (state.status) {
    query.status = state.status
  }
  return { ...query, ...buildPageQuery(state) }
}

/** 构造 `GET /api/v1/orders` 参数（空筛选不传）。 */
export function buildOrderApiParams(state: OrderListQueryState): OrderListParams {
  const paging = parsePageQuery({ page: state.page, pageSize: state.pageSize })
  return {
    page: paging.page,
    pageSize: paging.pageSize,
    status: state.status || undefined
  }
}
