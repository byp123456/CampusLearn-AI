import { describe, expect, it } from 'vitest'
import type { LocationQuery } from 'vue-router'

import { buildOrderApiParams, buildOrderQuery, createDefaultOrderQuery, parseOrderQuery } from './orderQuery'

function queryOf(values: Record<string, unknown>): LocationQuery {
  return values as unknown as LocationQuery
}

describe('订单列表 URL query（F7）', () => {
  it('空 query 返回默认值', () => {
    expect(parseOrderQuery(queryOf({}))).toEqual(createDefaultOrderQuery())
  })

  it('解析状态/分页，非法状态回退全部', () => {
    expect(parseOrderQuery(queryOf({ status: 'PAID', page: '2', pageSize: '20' }))).toEqual({
      status: 'PAID',
      page: 2,
      pageSize: 20
    })
    expect(parseOrderQuery(queryOf({ status: 'paid' })).status).toBe('PAID')
    expect(parseOrderQuery(queryOf({ status: 'UNKNOWN' })).status).toBe('')
    expect(parseOrderQuery(queryOf({ pageSize: '500' })).pageSize).toBe(100)
    expect(parseOrderQuery(queryOf({ page: '0' })).page).toBe(1)
  })

  it('数组参数取首值', () => {
    expect(parseOrderQuery(queryOf({ status: ['REFUNDED', 'PAID'] })).status).toBe('REFUNDED')
  })

  it('构造 URL 省略默认值', () => {
    expect(buildOrderQuery(createDefaultOrderQuery())).toEqual({})
    expect(buildOrderQuery({ status: 'PENDING_PAYMENT', page: 3, pageSize: 20 })).toEqual({
      status: 'PENDING_PAYMENT',
      page: '3',
      pageSize: '20'
    })
  })

  it('API 参数：空状态不传，分页收敛', () => {
    expect(buildOrderApiParams({ status: '', page: 1, pageSize: 10 })).toEqual({
      page: 1,
      pageSize: 10,
      status: undefined
    })
    expect(buildOrderApiParams({ status: 'PAID', page: 0, pageSize: 1000 })).toEqual({
      page: 1,
      pageSize: 100,
      status: 'PAID'
    })
  })
})
