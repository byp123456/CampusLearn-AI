import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import {
  createFaq,
  deleteFaq,
  FALLBACK_TYPES,
  getQualityMetrics,
  listFaq,
  listLowConfidence,
  updateFaq,
  type FaqItem
} from './adminAi'
import { ApiError } from './errors'
import { http } from './http'

/**
 * M3 T3.10 管理端 AI 运营 API 单测：质量台（§9.1/§9.2）+ FAQ 运营（§9.3/§9.4）。
 *
 * 覆盖参数收敛（空值不进 URL、`marked=false` 保留）、响应解包、写操作方法/请求体、
 * 错误归一（403/2002、422/5001 字段明细）。全部使用桩 axios adapter，不依赖后端。
 */

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null
let requestCount = 0

function respond(data: unknown, status = 200): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    requestCount += 1
    return {
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status,
      statusText: 'OK',
      headers: {},
      config
    }
  }
}

function failWithResponse(status: number, body: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    requestCount += 1
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: { status, statusText: '', data: body, headers: {}, config }
    })
  }
}

/** axios 在 adapter 前已把请求体序列化为 JSON 字符串。 */
function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

const LOW_CONFIDENCE_PAGE = {
  records: [
    {
      id: 9001,
      traceId: 'trace-low-1',
      userId: 10001,
      courseId: 20001,
      queryPreview: 'Spring 循环依赖怎么解决？',
      topSimilarity: 0.4123,
      fallbackType: 'FAQ',
      createdAt: '2026-12-04T10:00:00+08:00'
    }
  ],
  page: 1,
  pageSize: 10,
  total: 1
}

const QUALITY_METRICS = {
  chatTotal: 120,
  fallbackCount: 8,
  noCitationCount: 0,
  dashscopeFailureCount: 3,
  circuitOpenCount: 1,
  p95LatencyMs: 1830,
  note: 'chatTotal 为自启动累计；noCitationCount 恒 0（M2 无引用即兜底）'
}

const FAQ_ITEMS: FaqItem[] = [
  {
    faqId: 7001,
    question: '如何申请课程补考？',
    answer: '联系任课教师并在教务系统提交补考申请。',
    courseId: 20001,
    enabled: true,
    createdAt: '2026-12-01T09:00:00+08:00',
    updatedAt: '2026-12-01T09:00:00+08:00'
  },
  {
    faqId: 7002,
    question: '平台支持哪些支付方式？',
    answer: '当前演示环境使用模拟支付；生产接入后支持微信/支付宝。',
    courseId: null,
    enabled: false,
    createdAt: '2026-12-02T09:00:00+08:00',
    updatedAt: '2026-12-02T09:30:00+08:00'
  }
]

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
  requestCount = 0
})

describe('质量台 API（§9.1 低置信列表 / §9.2 指标）', () => {
  it('低置信列表：GET /admin/ai/quality/low-confidence，可选参数为空时不进 URL', async () => {
    respond(LOW_CONFIDENCE_PAGE)
    const page = await listLowConfidence({ page: 2, pageSize: 20 })

    expect(lastConfig?.url).toBe('/admin/ai/quality/low-confidence')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ page: 2, pageSize: 20 })
    expect(lastConfig?.params).not.toHaveProperty('from')
    expect(lastConfig?.params).not.toHaveProperty('to')
    expect(lastConfig?.params).not.toHaveProperty('courseId')
    expect(page.records[0]).toMatchObject({
      id: 9001,
      traceId: 'trace-low-1',
      courseId: 20001,
      queryPreview: 'Spring 循环依赖怎么解决？',
      topSimilarity: 0.4123,
      fallbackType: 'FAQ'
    })
    expect(page.total).toBe(1)
  })

  it('低置信列表：全部筛选（courseId/from/to/fallbackType/marked）按契约 Query 发送', async () => {
    respond(LOW_CONFIDENCE_PAGE)
    await listLowConfidence({
      page: 1,
      pageSize: 10,
      courseId: 20001,
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T23:59:59+08:00',
      fallbackType: 'FAQ',
      marked: false
    })

    expect(lastConfig?.params).toEqual({
      page: 1,
      pageSize: 10,
      courseId: 20001,
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T23:59:59+08:00',
      fallbackType: 'FAQ',
      marked: false
    })
  })

  it('兜底枚举：FALLBACK_TYPES 与契约 §6.1 一致', () => {
    expect([...FALLBACK_TYPES]).toEqual(['NONE', 'FAQ', 'OLLAMA', 'HOT_COURSE', 'AI_BUSY'])
  })

  it('指标：GET /admin/ai/quality/metrics，携带 from/to/granularity 与全部字段', async () => {
    respond(QUALITY_METRICS)
    const metrics = await getQualityMetrics({
      from: '2026-11-27T00:00:00+08:00',
      to: '2026-12-04T00:00:00+08:00',
      granularity: 'day'
    })

    expect(lastConfig?.url).toBe('/admin/ai/quality/metrics')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({
      from: '2026-11-27T00:00:00+08:00',
      to: '2026-12-04T00:00:00+08:00',
      granularity: 'day'
    })
    expect(metrics).toMatchObject({
      chatTotal: 120,
      fallbackCount: 8,
      noCitationCount: 0,
      dashscopeFailureCount: 3,
      circuitOpenCount: 1,
      p95LatencyMs: 1830
    })
    expect(metrics.note).toContain('自启动累计')
  })

  it('指标：granularity 缺省不发送（后端默认 day）', async () => {
    respond(QUALITY_METRICS)
    await getQualityMetrics({ from: '2026-12-01T00:00:00+08:00', to: '2026-12-04T00:00:00+08:00' })

    expect(lastConfig?.params).toEqual({
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T00:00:00+08:00'
    })
  })

  it('质量台 403/2002 归一为 ApiError 并保留 traceId（STUDENT 越权提示）', async () => {
    failWithResponse(403, { code: 2002, message: '无权限执行该操作', data: null, traceId: 'trace-forbid' })
    const error = (await getQualityMetrics({
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T00:00:00+08:00'
    }).catch((raw: unknown) => raw)) as ApiError

    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(2002)
    expect(error.httpStatus).toBe(403)
    expect(error.traceId).toBe('trace-forbid')
    expect(error.isForbidden).toBe(true)
  })
})

describe('FAQ 运营 API（§9.3 新增 / §9.4 查询·更新·删除）', () => {
  it('列表：GET /admin/ai/faq，courseId 为空时不发送', async () => {
    respond({ records: FAQ_ITEMS, page: 1, pageSize: 10, total: 2, totalPages: 1 })
    const page = await listFaq({ page: 1, pageSize: 10 })

    expect(lastConfig?.url).toBe('/admin/ai/faq')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ page: 1, pageSize: 10 })
    expect(page.records).toHaveLength(2)
    expect(page.records[1].courseId).toBeNull()
    expect(page.totalPages).toBe(1)
  })

  it('列表：courseId 筛选进入 Query', async () => {
    respond({ records: FAQ_ITEMS.slice(0, 1), page: 1, pageSize: 10, total: 1, totalPages: 1 })
    await listFaq({ courseId: 20001, page: 1, pageSize: 10 })

    expect(lastConfig?.params).toEqual({ courseId: 20001, page: 1, pageSize: 10 })
  })

  it('新增：POST /admin/ai/faq，HTTP 201 解包 faqId；enabled/courseId 随请求体发送', async () => {
    respond({ faqId: 7003 }, 201)
    const created = await createFaq({
      question: 'Spring 循环依赖怎么解决？',
      answer: '使用构造器注入或 @Lazy 打破循环。',
      courseId: 20001,
      enabled: true
    })

    expect(lastConfig?.url).toBe('/admin/ai/faq')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({
      question: 'Spring 循环依赖怎么解决？',
      answer: '使用构造器注入或 @Lazy 打破循环。',
      courseId: 20001,
      enabled: true
    })
    expect(created.faqId).toBe(7003)
  })

  it('新增：全局 FAQ（courseId 缺省）不发送 courseId', async () => {
    respond({ faqId: 7004 }, 201)
    await createFaq({ question: '平台支持哪些支付方式？', answer: '模拟支付。', enabled: false })

    expect(bodyOf(lastConfig)).toEqual({
      question: '平台支持哪些支付方式？',
      answer: '模拟支付。',
      enabled: false
    })
  })

  it('更新：PUT /admin/ai/faq/{faqId}，全量字段 + enabled 开关', async () => {
    respond({ faqId: 7001, updatedAt: '2026-12-04T12:00:00+08:00' })
    const updated = await updateFaq(7001, {
      question: '如何申请课程补考？（更新）',
      answer: '联系任课教师并在教务系统提交补考申请。',
      courseId: 20001,
      enabled: false
    })

    expect(lastConfig?.url).toBe('/admin/ai/faq/7001')
    expect(lastConfig?.method).toBe('put')
    expect(bodyOf(lastConfig)).toEqual({
      question: '如何申请课程补考？（更新）',
      answer: '联系任课教师并在教务系统提交补考申请。',
      courseId: 20001,
      enabled: false
    })
    expect(updated.faqId).toBe(7001)
    expect(updated.updatedAt).toBe('2026-12-04T12:00:00+08:00')
  })

  it('删除：DELETE /admin/ai/faq/{faqId}；不存在时 404/3001 归一为 ApiError', async () => {
    respond({ faqId: 7002, deleted: true })
    const deleted = await deleteFaq(7002)

    expect(lastConfig?.url).toBe('/admin/ai/faq/7002')
    expect(lastConfig?.method).toBe('delete')
    expect(deleted).toEqual({ faqId: 7002, deleted: true })

    failWithResponse(404, { code: 3001, message: '资源不存在', data: null, traceId: 'trace-404' })
    const error = (await deleteFaq(9999).catch((raw: unknown) => raw)) as ApiError
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(3001)
    expect(error.httpStatus).toBe(404)
  })

  it('新增参数校验失败（422/1001）归一为 ApiError 并保留字段明细', async () => {
    failWithResponse(422, {
      code: 1001,
      message: '参数校验失败，请检查输入',
      data: null,
      traceId: 'trace-invalid',
      errors: [{ field: 'answer', reason: 'answer 必填' }]
    })
    const error = (await createFaq({ question: '缺少回答', answer: '' }).catch((raw: unknown) => raw)) as ApiError

    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(1001)
    expect(error.detailText).toBe('answer: answer 必填')
    expect(requestCount).toBe(1)
  })
})
