import { describe, expect, it } from 'vitest'

import {
  buildPageQuery,
  clampPage,
  clampPageSize,
  DEFAULT_PAGE_SIZE,
  maxPageFor,
  PAGE_SIZE_OPTIONS,
  parsePageQuery,
  readFirstQueryValue
} from './pagination'

describe('分页边界收敛（契约 §1.5）', () => {
  it('clampPage：page ≥ 1 的整数，非法值回退 1', () => {
    expect(clampPage(1)).toBe(1)
    expect(clampPage(2.9)).toBe(2)
    expect(clampPage('5')).toBe(5)
    expect(clampPage(0)).toBe(1)
    expect(clampPage(-3)).toBe(1)
    expect(clampPage('abc')).toBe(1)
    expect(clampPage(undefined)).toBe(1)
  })

  it('clampPageSize：1–100，非法值回退默认 10', () => {
    expect(DEFAULT_PAGE_SIZE).toBe(10)
    expect(clampPageSize(20)).toBe(20)
    expect(clampPageSize(100)).toBe(100)
    expect(clampPageSize(101)).toBe(100)
    expect(clampPageSize(0)).toBe(10)
    expect(clampPageSize('abc')).toBe(10)
    expect(clampPageSize(undefined)).toBe(10)
    expect(clampPageSize(0, 20)).toBe(20)
    expect(clampPageSize(12.7)).toBe(12)
    for (const size of PAGE_SIZE_OPTIONS) {
      expect(size).toBeLessThanOrEqual(100)
    }
  })

  it('maxPageFor 遵循深翻页上限 page * pageSize ≤ 10000', () => {
    expect(maxPageFor(10)).toBe(1000)
    expect(maxPageFor(100)).toBe(100)
    expect(maxPageFor(0)).toBe(1000)
  })
})

describe('分页 URL query 解析/构造', () => {
  it('默认值省略，非默认写入', () => {
    expect(buildPageQuery({ page: 1, pageSize: 10 })).toEqual({})
    expect(buildPageQuery({ page: 2, pageSize: 20 })).toEqual({ page: '2', pageSize: '20' })
    expect(buildPageQuery({ page: 1, pageSize: 20 }, 20)).toEqual({})
  })

  it('解析收敛：数组取首值、非法页码/页大小回退', () => {
    expect(parsePageQuery({ page: ['3', '9'], pageSize: '50' })).toEqual({ page: 3, pageSize: 50 })
    expect(parsePageQuery({})).toEqual({ page: 1, pageSize: 10 })
    expect(parsePageQuery({ page: '0', pageSize: '500' })).toEqual({ page: 1, pageSize: 100 })
    expect(parsePageQuery({ pageSize: 'abc' }, 20)).toEqual({ page: 1, pageSize: 20 })
  })

  it('readFirstQueryValue 兼容字符串/数组/数字/缺省', () => {
    expect(readFirstQueryValue('x')).toBe('x')
    expect(readFirstQueryValue(['a', 'b'])).toBe('a')
    expect(readFirstQueryValue(undefined)).toBe('')
    expect(readFirstQueryValue(42)).toBe('42')
    expect(readFirstQueryValue({})).toBe('')
  })
})
