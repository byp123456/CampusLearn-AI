import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { ApiError } from './errors'
import { http } from './http'
import {
  RECOMMEND_DEFAULT_LIMIT,
  RECOMMEND_EVENT_BATCH_MAX,
  RECOMMEND_LIMIT_MAX,
  chunkRecommendEvents,
  getRecommendations,
  normalizeRecommendLimit,
  postRecommendEvents,
  type RecommendEvent
} from './recommend'

/**
 * M3 T3.9 推荐 API 单测：参数收敛 / 响应解包 / 错误归一 / 埋点切批。
 *
 * 契约：`Implements.md` v1.5 §7.1（GET /recommendations）、§7.2（POST /recommendations/events）。
 */

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null
let requestCount = 0

function respond(data: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    requestCount += 1
    return {
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }
  }
}

function failWithResponse(status: number, code: number, message: string): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    requestCount += 1
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: {
        status,
        statusText: '',
        data: { code, message, data: null, traceId: `trace-${code}` },
        headers: {},
        config
      }
    })
  }
}

/** axios 在 adapter 前已把请求体序列化为 JSON 字符串。 */
function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

const RECOMMENDATION_RESULT = {
  items: [
    {
      courseId: 20002,
      title: 'Spring Cloud 入门',
      coverUrl: 'https://oss.example.com/cover.jpg',
      priceCent: 12900,
      reason: '与你关注的标签「Java、Spring」匹配',
      reasonType: 'RULE_TAG',
      score: 0.76
    },
    {
      courseId: 20003,
      title: 'MySQL 性能优化',
      coverUrl: null,
      priceCent: 0,
      reason: '热门课程',
      reasonType: 'RULE_HOT',
      score: 0.5
    }
  ],
  explainText: '由 AI 生成，仅供学习参考',
  explainAvailable: true,
  fallback: false
}

const SAMPLE_EVENT: RecommendEvent = {
  eventId: 'evt-0001',
  courseId: 20002,
  event: 'EXPOSURE',
  scene: 'HOME',
  position: 1,
  clientTs: '2026-12-04T10:00:00.000Z'
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
  requestCount = 0
})

describe('推荐列表 API（§7.1）', () => {
  it('HOME：GET /recommendations，limit 缺省收敛为 5，不带 courseId', async () => {
    respond(RECOMMENDATION_RESULT)
    const result = await getRecommendations({ scene: 'HOME' })

    expect(lastConfig?.url).toBe('/recommendations')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ scene: 'HOME', limit: RECOMMEND_DEFAULT_LIMIT })
    expect(result.items).toHaveLength(2)
    expect(result.items[0]).toMatchObject({
      courseId: 20002,
      title: 'Spring Cloud 入门',
      priceCent: 12900,
      reasonType: 'RULE_TAG',
      score: 0.76
    })
    expect(result.explainAvailable).toBe(true)
    expect(result.fallback).toBe(false)
    expect(result.explainText).toContain('AI')
  })

  it('COURSE_DETAIL：携带 courseId 与显式 limit（≤10）', async () => {
    respond(RECOMMENDATION_RESULT)
    await getRecommendations({ scene: 'COURSE_DETAIL', courseId: 20001, limit: 3 })

    expect(lastConfig?.params).toEqual({ scene: 'COURSE_DETAIL', courseId: 20001, limit: 3 })
  })

  it('limit 收敛：非法/越界值不发非法参数', async () => {
    respond(RECOMMENDATION_RESULT)
    await getRecommendations({ scene: 'HOME', limit: 50 })
    expect(lastConfig?.params).toEqual({ scene: 'HOME', limit: RECOMMEND_LIMIT_MAX })

    await getRecommendations({ scene: 'HOME', limit: 0 })
    expect(lastConfig?.params).toEqual({ scene: 'HOME', limit: 1 })

    await getRecommendations({ scene: 'HOME', limit: Number.NaN })
    expect(lastConfig?.params).toEqual({ scene: 'HOME', limit: RECOMMEND_DEFAULT_LIMIT })
  })

  it('normalizeRecommendLimit：缺省 5、截断小数、上下界收敛', () => {
    expect(normalizeRecommendLimit()).toBe(RECOMMEND_DEFAULT_LIMIT)
    expect(normalizeRecommendLimit(3.9)).toBe(3)
    expect(normalizeRecommendLimit(-2)).toBe(1)
    expect(normalizeRecommendLimit(100)).toBe(RECOMMEND_LIMIT_MAX)
    expect(normalizeRecommendLimit(Number.POSITIVE_INFINITY)).toBe(RECOMMEND_DEFAULT_LIMIT)
  })

  it('业务错误（code≠0）归一为 ApiError，保留 traceId', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => ({
      data: { code: 7001, message: '服务内部异常', data: null, traceId: 'trace-err' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })
    await expect(getRecommendations({ scene: 'HOME' })).rejects.toMatchObject({
      name: 'ApiError',
      code: 7001,
      message: '服务内部异常',
      traceId: 'trace-err'
    })
  })

  it('未登录（HTTP 401/2001）归一为 ApiError', async () => {
    failWithResponse(401, 2001, '未登录或登录已失效，请重新登录')
    const error = await getRecommendations({ scene: 'HOME' }).catch((raw: unknown) => raw)
    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).code).toBe(2001)
    expect((error as ApiError).isUnauthorized).toBe(true)
  })
})

describe('推荐埋点 API（§7.2）', () => {
  it('POST /recommendations/events：提交 events[] 并解包 ack', async () => {
    respond({ ack: true, accepted: 2, duplicated: 0 })
    const result = await postRecommendEvents([SAMPLE_EVENT])

    expect(lastConfig?.url).toBe('/recommendations/events')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({ events: [SAMPLE_EVENT] })
    expect(result).toEqual({ ack: true, accepted: 2, duplicated: 0 })
  })

  it('空数组不发请求，直接返回空 ack（避免无意义往返）', async () => {
    respond({ ack: true, accepted: 0, duplicated: 0 })
    const result = await postRecommendEvents([])

    expect(requestCount).toBe(0)
    expect(result).toEqual({ ack: true, accepted: 0, duplicated: 0 })
  })

  it('单批 >100：抛 1001 且不发请求（队列层负责切批）', async () => {
    respond({ ack: true, accepted: 0, duplicated: 0 })
    const tooMany = Array.from({ length: RECOMMEND_EVENT_BATCH_MAX + 1 }, (_, index) => ({
      ...SAMPLE_EVENT,
      eventId: `evt-${index}`,
      position: index + 1
    }))

    const error = await postRecommendEvents(tooMany).catch((raw: unknown) => raw)
    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).code).toBe(1001)
    expect(requestCount).toBe(0)
  })

  it('上报失败（限流 429/6001）抛 ApiError，由调用方静默处理', async () => {
    failWithResponse(429, 6001, '请求过于频繁，请稍后再试')
    await expect(postRecommendEvents([SAMPLE_EVENT])).rejects.toMatchObject({
      name: 'ApiError',
      code: 6001
    })
  })

  it('chunkRecommendEvents：按 100 切批且保持顺序', () => {
    expect(chunkRecommendEvents([])).toEqual([])

    const events = Array.from({ length: 250 }, (_, index) => ({
      ...SAMPLE_EVENT,
      eventId: `evt-${index}`,
      position: index + 1
    }))
    const batches = chunkRecommendEvents(events)

    expect(batches.map((batch) => batch.length)).toEqual([100, 100, 50])
    expect(batches[0][0].eventId).toBe('evt-0')
    expect(batches[2][49].eventId).toBe('evt-249')

    const small = chunkRecommendEvents(events.slice(0, 5), 2)
    expect(small.map((batch) => batch.length)).toEqual([2, 2, 1])
  })
})
