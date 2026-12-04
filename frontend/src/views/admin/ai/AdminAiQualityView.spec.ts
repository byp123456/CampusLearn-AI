import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, describe, expect, it, vi } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { isIsoDateTime } from '../adminQuery'
import { http } from '@/api/http'
import AdminAiQualityView from './AdminAiQualityView.vue'

// Element Plus 真实挂载在「全量并行」测试下更慢：放宽本文件单测超时，避免资源竞争导致的假超时。
vi.setConfig({ testTimeout: 20_000 })

/**
 * M3 T3.10 管理端 AI 质量台组件测试（`/admin/ai/quality`）。
 *
 * 真实挂载页面 + 桩 axios adapter（不依赖后端）：
 * 指标卡/口径说明、低置信列表渲染、筛选参数、分页、加入 FAQ 流程（预填→创建→刷新）、
 * 错误态（列表失败不白屏 / 指标失败降级）。
 */

const originalAdapter = http.defaults.adapter

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
  data?: Record<string, unknown>
}

let requests: RecordedRequest[] = []
let failList = false
let failMetrics = false
let failCreate = false

const LOW_CONFIDENCE_RECORDS = [
  {
    id: 9001,
    traceId: 'trace-low-1',
    userId: 10001,
    courseId: 20001,
    queryPreview: 'Spring 循环依赖怎么解决？',
    topSimilarity: 0.4123,
    fallbackType: 'FAQ',
    createdAt: '2026-12-04T10:00:00+08:00'
  },
  {
    id: 9002,
    traceId: 'trace-low-2',
    userId: 10002,
    courseId: null,
    queryPreview: '学分认定流程是什么？',
    topSimilarity: 0.3561,
    fallbackType: 'AI_BUSY',
    createdAt: '2026-12-04T11:00:00+08:00'
  }
]

const METRICS = {
  chatTotal: 120,
  fallbackCount: 8,
  noCitationCount: 0,
  dashscopeFailureCount: 3,
  circuitOpenCount: 1,
  p95LatencyMs: 1830
}

function parseBody(config: InternalAxiosRequestConfig): Record<string, unknown> | undefined {
  const data = config.data
  if (typeof data === 'string') {
    try {
      return JSON.parse(data) as Record<string, unknown>
    } catch {
      return undefined
    }
  }
  return typeof data === 'object' && data !== null ? (data as Record<string, unknown>) : undefined
}

function apiError(
  config: InternalAxiosRequestConfig,
  status: number,
  code: number,
  message: string
): Error {
  return Object.assign(new Error('Request failed'), {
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

function stubApi(): RecordedRequest[] {
  requests = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const method = (config.method ?? 'get').toLowerCase()
    requests.push({
      url: config.url,
      method,
      params: config.params as Record<string, unknown> | undefined,
      data: parseBody(config)
    })

    const respond = (data: unknown, status = 200) => ({
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status,
      statusText: 'OK',
      headers: {},
      config
    })

    if (config.url === '/admin/ai/quality/metrics' && method === 'get') {
      if (failMetrics) {
        throw apiError(config, 500, 7001, '指标服务内部异常')
      }
      return respond(METRICS)
    }
    if (config.url === '/admin/ai/quality/low-confidence' && method === 'get') {
      if (failList) {
        throw apiError(config, 500, 7001, '质量台服务内部异常')
      }
      return respond({
        records: LOW_CONFIDENCE_RECORDS,
        page: 1,
        pageSize: 10,
        total: 25,
        totalPages: 3
      })
    }
    if (config.url === '/admin/ai/faq' && method === 'post') {
      if (failCreate) {
        throw apiError(config, 500, 7001, 'FAQ 服务内部异常')
      }
      return respond({ faqId: 7003 }, 201)
    }
    throw apiError(config, 404, 3001, '资源不存在')
  }
  return requests
}

async function mountPage(): Promise<VueWrapper> {
  const wrapper = mount(AdminAiQualityView, { attachTo: document.body })
  await flushPromises()
  await flushPromises()
  return wrapper
}

function requestsTo(url: string): RecordedRequest[] {
  return requests.filter((request) => request.url === url)
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  requests = []
  failList = false
  failMetrics = false
  failCreate = false
  window.localStorage.clear()
})

describe('AI 质量台：指标卡与口径说明', () => {
  it('渲染六个指标卡（含 0 值如实展示）与统一口径提示，指标请求带 from/to/granularity', async () => {
    stubApi()
    const wrapper = await mountPage()

    const text = wrapper.text()
    expect(text).toContain('AI 质量台')
    expect(text).toContain('指标口径说明')
    expect(text).toContain('近似口径')

    expect(wrapper.find('[data-test="caliber-alert"]').text()).toContain('noCitationCount 恒为 0')
    expect(wrapper.find('[data-test="caliber-alert"]').text()).toContain('自进程启动累计')

    for (const key of [
      'chatTotal',
      'fallbackCount',
      'noCitationCount',
      'dashscopeFailureCount',
      'circuitOpenCount',
      'p95LatencyMs'
    ]) {
      expect(wrapper.find(`[data-test="metric-${key}"]`).exists(), `缺少指标卡 ${key}`).toBe(true)
    }
    expect(wrapper.find('[data-test="metric-chatTotal"]').text()).toContain('120')
    expect(wrapper.find('[data-test="metric-fallbackCount"]').text()).toContain('8')
    expect(wrapper.find('[data-test="metric-noCitationCount"]').text()).toContain('0')
    expect(wrapper.find('[data-test="metric-p95LatencyMs"]').text()).toContain('1830')
    expect(wrapper.find('[data-test="metric-p95LatencyMs"]').text()).toContain('ms')

    const metricsRequests = requestsTo('/admin/ai/quality/metrics')
    expect(metricsRequests).toHaveLength(1)
    expect(metricsRequests[0].params?.granularity).toBe('day')
    expect(isIsoDateTime(String(metricsRequests[0].params?.from))).toBe(true)
    expect(isIsoDateTime(String(metricsRequests[0].params?.to))).toBe(true)

    wrapper.unmount()
  })

  it('指标加载失败：显示指标错误态与重试，但低置信列表照常渲染（不白屏）', async () => {
    stubApi()
    failMetrics = true
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="metrics-error"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="metrics-error"]').text()).toContain('指标服务内部异常')
    expect(wrapper.find('[data-test="low-confidence-table"]').exists()).toBe(true)

    wrapper.unmount()
  })
})

describe('AI 质量台：低置信列表', () => {
  it('渲染分页列表：queryPreview/traceId/courseId/fallbackType/topSimilarity/createdAt 与总数', async () => {
    stubApi()
    const wrapper = await mountPage()

    const text = wrapper.text()
    expect(text).toContain('Spring 循环依赖怎么解决？')
    expect(text).toContain('trace-low-1')
    expect(text).toContain('20001')
    expect(text).toContain('FAQ 兜底')
    expect(text).toContain('AI 繁忙兜底')
    expect(text).toContain('0.4123')
    expect(text).toContain('共')
    expect(text).toContain('25')

    expect(wrapper.find('[data-test="quality-empty"]').exists()).toBe(false)
    expect(wrapper.find('[data-test="quality-error"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('筛选：courseId/from/to/fallbackType 进入请求；查询回到第 1 页', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="quality-course-id"]').setValue('20001')
    await wrapper.find('[data-test="quality-from"]').setValue('2026-12-01T00:00:00+08:00')
    await wrapper.find('[data-test="quality-to"]').setValue('2026-12-04T23:59:59+08:00')
    const fallbackSelect = wrapper.findComponent('[data-test="quality-fallback"]') as VueWrapper
    expect(fallbackSelect.exists()).toBe(true)
    fallbackSelect.vm.$emit('update:modelValue', 'FAQ')
    await flushPromises()

    await wrapper.find('[data-test="quality-search"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const last = requestsTo('/admin/ai/quality/low-confidence').at(-1)
    expect(last?.params).toEqual({
      page: 1,
      pageSize: 10,
      courseId: 20001,
      from: '2026-12-01T00:00:00+08:00',
      to: '2026-12-04T23:59:59+08:00',
      fallbackType: 'FAQ'
    })

    wrapper.unmount()
  })

  it('筛选校验：非法 courseId 不发请求（仅提示）', async () => {
    stubApi()
    const wrapper = await mountPage()
    const baseline = requestsTo('/admin/ai/quality/low-confidence').length

    await wrapper.find('[data-test="quality-course-id"]').setValue('abc')
    await wrapper.find('[data-test="quality-search"]').trigger('click')
    await flushPromises()

    expect(requestsTo('/admin/ai/quality/low-confidence')).toHaveLength(baseline)
    // ElMessage 提示挂载在 document.body（不在组件 DOM 内）
    expect(document.body.textContent).toContain('课程 ID 需为正整数')

    wrapper.unmount()
  })

  it('分页：切换页码按 page=2 重新请求', async () => {
    stubApi()
    const wrapper = await mountPage()

    wrapper.findComponent({ name: 'ElPagination' }).vm.$emit('current-change', 2)
    await flushPromises()

    const last = requestsTo('/admin/ai/quality/low-confidence').at(-1)
    expect(last?.params).toMatchObject({ page: 2, pageSize: 10 })

    wrapper.unmount()
  })

  it('列表加载失败：展示错误态 + traceId 与重试，不白屏', async () => {
    stubApi()
    failList = true
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="quality-error"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="quality-error"]').text()).toContain('质量台服务内部异常')
    expect(wrapper.find('[data-test="quality-error"]').text()).toContain('trace-7001')

    wrapper.unmount()
  })
})

describe('AI 质量台：低置信记录「加入 FAQ」', () => {
  it('打开弹窗预填 question/courseId；人工填写 answer 后 POST 创建并刷新列表', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-from-9001"]').trigger('click')
    await flushPromises()

    const dialog = wrapper.find('[data-test="faq-from-dialog"]')
    expect(dialog.exists()).toBe(true)
    const question = wrapper.find('[data-test="faq-question"]')
    expect(question.exists()).toBe(true)
    expect((question.element as HTMLTextAreaElement).value).toBe('Spring 循环依赖怎么解决？')
    const course = wrapper.find('[data-test="faq-course"]')
    expect((course.element as HTMLInputElement).value).toBe('20001')

    await wrapper.find('[data-test="faq-answer"]').setValue('使用构造器注入或 @Lazy 打破循环依赖。')
    await wrapper.find('[data-test="faq-submit"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const post = requests.find((request) => request.method === 'post')
    expect(post?.url).toBe('/admin/ai/faq')
    expect(post?.data).toEqual({
      question: 'Spring 循环依赖怎么解决？',
      answer: '使用构造器注入或 @Lazy 打破循环依赖。',
      courseId: 20001,
      enabled: true
    })
    // 创建成功后刷新列表
    expect(requestsTo('/admin/ai/quality/low-confidence')).toHaveLength(2)
    expect(wrapper.find('[data-test="faq-form-error"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('answer 必填：未填写回答时不发 POST，展示校验错误', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-from-9001"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="faq-submit"]').trigger('click')
    await flushPromises()

    expect(requests.filter((request) => request.method === 'post')).toHaveLength(0)
    expect(wrapper.find('[data-test="faq-form-error"]').text()).toContain('请填写回答')

    wrapper.unmount()
  })

  it('创建失败：弹窗内展示错误与 traceId，不刷新列表', async () => {
    stubApi()
    failCreate = true
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-from-9001"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="faq-answer"]').setValue('使用构造器注入。')
    await wrapper.find('[data-test="faq-submit"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(wrapper.find('[data-test="faq-form-error"]').text()).toContain('FAQ 服务内部异常')
    expect(wrapper.text()).toContain('trace-7001')
    expect(requestsTo('/admin/ai/quality/low-confidence')).toHaveLength(1)

    wrapper.unmount()
  })
})
