import { describe, expect, it } from 'vitest'

import type { LocationQuery } from 'vue-router'

import {
  buildCourseApiParams,
  buildCourseQuery,
  clampPage,
  clampPageSize,
  createDefaultCourseQuery,
  DEFAULT_PAGE_SIZE,
  hasActiveFilters,
  PAGE_SIZE_OPTIONS,
  parseCourseQuery,
  priceRangeIssue
} from './courseQuery'

function queryOf(values: Record<string, string>): LocationQuery {
  return values as unknown as LocationQuery
}

describe('课程列表 URL query 解析（F4）', () => {
  it('空 query 返回默认值', () => {
    expect(parseCourseQuery(queryOf({}))).toEqual(createDefaultCourseQuery())
    expect(createDefaultCourseQuery()).toMatchObject({ page: 1, pageSize: DEFAULT_PAGE_SIZE, sort: 'hot' })
  })

  it('解析全部筛选字段', () => {
    const state = parseCourseQuery(
      queryOf({
        keyword: 'Java',
        category: '编程开发',
        major: '计算机科学与技术',
        difficulty: 'ADVANCED',
        minPrice: '10',
        maxPrice: '99.9',
        sort: 'price_asc',
        page: '3',
        pageSize: '24'
      })
    )
    expect(state).toEqual({
      keyword: 'Java',
      category: '编程开发',
      major: '计算机科学与技术',
      difficulty: 'ADVANCED',
      minPriceYuan: '10',
      maxPriceYuan: '99.9',
      sort: 'price_asc',
      page: 3,
      pageSize: 24
    })
  })

  it('非法枚举回退默认值，非法分页被收敛', () => {
    expect(parseCourseQuery(queryOf({ difficulty: 'EXPERT' })).difficulty).toBe('')
    expect(parseCourseQuery(queryOf({ sort: 'hottest' })).sort).toBe('hot')
    expect(parseCourseQuery(queryOf({ page: '0' })).page).toBe(1)
    expect(parseCourseQuery(queryOf({ page: '-3' })).page).toBe(1)
    expect(parseCourseQuery(queryOf({ page: 'abc' })).page).toBe(1)
    expect(parseCourseQuery(queryOf({ pageSize: '500' })).pageSize).toBe(100)
    expect(parseCourseQuery(queryOf({ pageSize: '0' })).pageSize).toBe(DEFAULT_PAGE_SIZE)
    expect(parseCourseQuery(queryOf({ pageSize: 'abc' })).pageSize).toBe(DEFAULT_PAGE_SIZE)
  })

  it('clamp 边界与分页上限 100', () => {
    expect(clampPage(2.9)).toBe(2)
    expect(clampPage(undefined)).toBe(1)
    expect(clampPageSize(100)).toBe(100)
    expect(clampPageSize(101)).toBe(100)
    expect(clampPageSize(12.7)).toBe(12)
    for (const size of PAGE_SIZE_OPTIONS) {
      expect(size).toBeLessThanOrEqual(100)
    }
  })

  it('超长 keyword 被截断，数组 query 取首个值', () => {
    expect(parseCourseQuery(queryOf({ keyword: 'a'.repeat(80) })).keyword).toHaveLength(64)
    const arrayQuery = { page: ['2', '5'] } as unknown as LocationQuery
    expect(parseCourseQuery(arrayQuery).page).toBe(2)
  })
})

describe('课程列表 URL query 构造', () => {
  it('默认值不写入 URL', () => {
    expect(buildCourseQuery(createDefaultCourseQuery())).toEqual({})
  })

  it('筛选/排序/分页仅在非默认时写入', () => {
    const state = {
      ...createDefaultCourseQuery(),
      keyword: ' Java ',
      category: '编程开发',
      difficulty: 'BEGINNER' as const,
      minPriceYuan: '10',
      maxPriceYuan: '20',
      sort: 'new' as const,
      page: 2,
      pageSize: 48
    }
    expect(buildCourseQuery(state)).toEqual({
      keyword: 'Java',
      category: '编程开发',
      difficulty: 'BEGINNER',
      minPrice: '10',
      maxPrice: '20',
      sort: 'new',
      page: '2',
      pageSize: '48'
    })
  })

  it('URL 解析 → 构造往返一致', () => {
    const state = parseCourseQuery(
      queryOf({ keyword: 'AI', difficulty: 'INTERMEDIATE', sort: 'price_desc', page: '4', pageSize: '100' })
    )
    const rebuilt = parseCourseQuery(queryOf(buildCourseQuery(state) as unknown as Record<string, string>))
    expect(rebuilt).toEqual(state)
  })
})

describe('课程列表 API 参数（元 → 分）', () => {
  it('价格由元换算为分', () => {
    const params = buildCourseApiParams({
      ...createDefaultCourseQuery(),
      minPriceYuan: '12.5',
      maxPriceYuan: '99'
    })
    expect(params.minPrice).toBe(1250)
    expect(params.maxPrice).toBe(9900)
  })

  it('非法价格忽略、空筛选不传参', () => {
    const params = buildCourseApiParams({
      ...createDefaultCourseQuery(),
      minPriceYuan: 'abc',
      keyword: '   ',
      category: '',
      major: ''
    })
    expect(params.minPrice).toBeUndefined()
    expect(params.keyword).toBeUndefined()
    expect(params.category).toBeUndefined()
    expect(params.major).toBeUndefined()
    expect(params.page).toBe(1)
    expect(params.pageSize).toBe(DEFAULT_PAGE_SIZE)
    expect(params.sort).toBe('hot')
  })

  it('分页参数超出上限时按 100 发送', () => {
    const params = buildCourseApiParams({ ...createDefaultCourseQuery(), pageSize: 500, page: 0 })
    expect(params.pageSize).toBe(100)
    expect(params.page).toBe(1)
  })
})

describe('筛选辅助逻辑', () => {
  it('价格区间：格式与大小校验', () => {
    const base = createDefaultCourseQuery()
    expect(priceRangeIssue(base)).toBeNull()
    expect(priceRangeIssue({ minPriceYuan: '12.345', maxPriceYuan: '' })).toContain('最低价')
    expect(priceRangeIssue({ minPriceYuan: '', maxPriceYuan: 'x' })).toContain('最高价')
    expect(priceRangeIssue({ minPriceYuan: '100', maxPriceYuan: '10' })).toContain('最低价不能高于最高价')
    expect(priceRangeIssue({ minPriceYuan: '10', maxPriceYuan: '100' })).toBeNull()
  })

  it('hasActiveFilters 忽略空白字符', () => {
    expect(hasActiveFilters(createDefaultCourseQuery())).toBe(false)
    expect(hasActiveFilters({ ...createDefaultCourseQuery(), keyword: '   ' })).toBe(false)
    expect(hasActiveFilters({ ...createDefaultCourseQuery(), keyword: 'Java' })).toBe(true)
    expect(hasActiveFilters({ ...createDefaultCourseQuery(), difficulty: 'BEGINNER' })).toBe(true)
    expect(hasActiveFilters({ ...createDefaultCourseQuery(), minPriceYuan: '0' })).toBe(true)
  })
})
