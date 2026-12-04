import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { confirmAction } from '@/utils/confirm'
import AdminAiFaqView from './AdminAiFaqView.vue'

// Element Plus 真实挂载在「全量并行」测试下更慢：放宽本文件单测超时，避免资源竞争导致的假超时。
vi.setConfig({ testTimeout: 20_000 })

/**
 * M3 T3.10 管理端 FAQ 运营组件测试（`/admin/ai/faq`）。
 *
 * 真实挂载 + 桩 axios adapter：列表渲染、courseId 筛选、分页、新增/编辑弹窗校验与请求、
 * 启用/禁用（PUT enabled）、删除二次确认（确认/取消）、错误态；`confirmAction` 以 mock 替代弹窗。
 */

vi.mock('@/utils/confirm', () => ({
  confirmAction: vi.fn()
}))

const confirmMock = vi.mocked(confirmAction)
const originalAdapter = http.defaults.adapter

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
  data?: Record<string, unknown>
}

let requests: RecordedRequest[] = []
let failList = false

const FAQ_ITEMS = [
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

    if (config.url === '/admin/ai/faq' && method === 'get') {
      if (failList) {
        throw apiError(config, 500, 7001, 'FAQ 服务内部异常')
      }
      return respond({ records: FAQ_ITEMS, page: 1, pageSize: 10, total: 2, totalPages: 1 })
    }
    if (config.url === '/admin/ai/faq' && method === 'post') {
      return respond({ faqId: 7003 }, 201)
    }
    if (/^\/admin\/ai\/faq\/\d+$/.test(config.url ?? '') && method === 'put') {
      const faqId = Number(config.url?.split('/').at(-1))
      return respond({ faqId, updatedAt: '2026-12-04T12:00:00+08:00' })
    }
    if (/^\/admin\/ai\/faq\/\d+$/.test(config.url ?? '') && method === 'delete') {
      const faqId = Number(config.url?.split('/').at(-1))
      return respond({ faqId, deleted: true })
    }
    throw apiError(config, 404, 3001, '资源不存在')
  }
  return requests
}

async function mountPage(): Promise<VueWrapper> {
  const wrapper = mount(AdminAiFaqView, { attachTo: document.body })
  await flushPromises()
  await flushPromises()
  return wrapper
}

function requestsTo(url: string): RecordedRequest[] {
  return requests.filter((request) => request.url === url)
}

beforeEach(() => {
  confirmMock.mockResolvedValue({ confirmed: true, reason: '' })
})

afterEach(() => {
  http.defaults.adapter = originalAdapter
  confirmMock.mockReset()
  requests = []
  failList = false
  window.localStorage.clear()
})

describe('FAQ 管理：列表与筛选', () => {
  it('渲染 FAQ 列表（课程/全局、启用状态、更新时间）并请求分页参数', async () => {
    stubApi()
    const wrapper = await mountPage()

    const text = wrapper.text()
    expect(text).toContain('FAQ 管理')
    expect(text).toContain('如何申请课程补考？')
    expect(text).toContain('平台支持哪些支付方式？')
    expect(text).toContain('全局')
    expect(text).toContain('课程 20001')

    const get = requestsTo('/admin/ai/faq')[0]
    expect(get.method).toBe('get')
    expect(get.params).toEqual({ page: 1, pageSize: 10 })

    const enabledSwitch = wrapper.find('[data-test="faq-toggle-7001"]')
    const disabledSwitch = wrapper.find('[data-test="faq-toggle-7002"]')
    expect(enabledSwitch.classes()).toContain('is-checked')
    expect(disabledSwitch.classes()).not.toContain('is-checked')

    wrapper.unmount()
  })

  it('courseId 筛选进入 Query；重置后回到全部', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-course-filter"]').setValue('20001')
    await wrapper.find('[data-test="faq-search"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(requestsTo('/admin/ai/faq').at(-1)?.params).toEqual({
      courseId: 20001,
      page: 1,
      pageSize: 10
    })

    await wrapper.find('[data-test="faq-reset"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(requestsTo('/admin/ai/faq').at(-1)?.params).toEqual({ page: 1, pageSize: 10 })

    wrapper.unmount()
  })

  it('筛选校验：非法 courseId 不发请求（仅提示）', async () => {
    stubApi()
    const wrapper = await mountPage()
    const baseline = requestsTo('/admin/ai/faq').length

    await wrapper.find('[data-test="faq-course-filter"]').setValue('abc')
    await wrapper.find('[data-test="faq-search"]').trigger('click')
    await flushPromises()

    expect(requestsTo('/admin/ai/faq')).toHaveLength(baseline)
    expect(document.body.textContent).toContain('课程 ID 需为正整数')

    wrapper.unmount()
  })

  it('分页：切换页码按 page=2 重新请求', async () => {
    stubApi()
    const wrapper = await mountPage()

    wrapper.findComponent({ name: 'ElPagination' }).vm.$emit('current-change', 2)
    await flushPromises()

    expect(requestsTo('/admin/ai/faq').at(-1)?.params).toMatchObject({ page: 2, pageSize: 10 })

    wrapper.unmount()
  })

  it('列表加载失败：展示错误态 + traceId 与重试，不白屏', async () => {
    stubApi()
    failList = true
    const wrapper = await mountPage()

    expect(wrapper.find('[data-test="faq-error"]').exists()).toBe(true)
    expect(wrapper.find('[data-test="faq-error"]').text()).toContain('FAQ 服务内部异常')
    expect(wrapper.find('[data-test="faq-error"]').text()).toContain('trace-7001')

    wrapper.unmount()
  })
})

describe('FAQ 管理：新增 / 编辑', () => {
  it('新增：打开弹窗，填写 question/answer/courseId → POST 并刷新列表', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-create"]').trigger('click')
    await flushPromises()
    expect(wrapper.find('[data-test="faq-dialog"]').exists()).toBe(true)

    await wrapper.find('[data-test="faq-form-question"]').setValue('Spring 循环依赖怎么解决？')
    await wrapper.find('[data-test="faq-form-answer"]').setValue('使用构造器注入或 @Lazy 打破循环。')
    await wrapper.find('[data-test="faq-form-course"]').setValue('20001')
    await wrapper.find('[data-test="faq-form-submit"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const post = requests.find((request) => request.method === 'post')
    expect(post?.url).toBe('/admin/ai/faq')
    expect(post?.data).toEqual({
      question: 'Spring 循环依赖怎么解决？',
      answer: '使用构造器注入或 @Lazy 打破循环。',
      courseId: 20001,
      enabled: true
    })
    // POST 与页面刷新共用 /admin/ai/faq，因此只统计 GET 次数
    expect(requestsTo('/admin/ai/faq').filter((request) => request.method === 'get')).toHaveLength(2)

    wrapper.unmount()
  })

  it('新增校验：question/answer 为空时不发 POST，展示校验错误', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-create"]').trigger('click')
    await flushPromises()
    await wrapper.find('[data-test="faq-form-submit"]').trigger('click')
    await flushPromises()

    expect(requests.filter((request) => request.method === 'post')).toHaveLength(0)
    expect(wrapper.find('[data-test="faq-form-error"]').text()).toContain('请填写问题')

    wrapper.unmount()
  })

  it('编辑：回填列表项 → PUT 全量字段（含 enabled）', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-edit-7001"]').trigger('click')
    await flushPromises()

    expect(
      (wrapper.find('[data-test="faq-form-question"]').element as HTMLTextAreaElement).value
    ).toBe('如何申请课程补考？')
    expect(
      (wrapper.find('[data-test="faq-form-course"]').element as HTMLInputElement).value
    ).toBe('20001')

    await wrapper.find('[data-test="faq-form-answer"]').setValue('更新：联系任课教师并提交补考申请。')
    await wrapper.find('[data-test="faq-form-submit"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const put = requests.find((request) => request.method === 'put')
    expect(put?.url).toBe('/admin/ai/faq/7001')
    expect(put?.data).toEqual({
      question: '如何申请课程补考？',
      answer: '更新：联系任课教师并提交补考申请。',
      courseId: 20001,
      enabled: true
    })

    wrapper.unmount()
  })
})

describe('FAQ 管理：启用/禁用与删除', () => {
  it('禁用：切换开关 → PUT enabled=false 并刷新列表', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-toggle-7001"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const put = requests.find((request) => request.method === 'put')
    expect(put?.url).toBe('/admin/ai/faq/7001')
    expect(put?.data).toEqual({
      question: '如何申请课程补考？',
      answer: '联系任课教师并在教务系统提交补考申请。',
      courseId: 20001,
      enabled: false
    })
    expect(requestsTo('/admin/ai/faq')).toHaveLength(2)

    wrapper.unmount()
  })

  it('删除：二次确认后 DELETE 并刷新列表', async () => {
    stubApi()
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-delete-7002"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(confirmMock).toHaveBeenCalledTimes(1)
    const args = confirmMock.mock.calls[0][0]
    expect(args.title).toBe('删除 FAQ')
    expect(args.danger).toBe(true)
    expect(args.message).toContain('不可恢复')

    const del = requests.find((request) => request.method === 'delete')
    expect(del?.url).toBe('/admin/ai/faq/7002')
    expect(requestsTo('/admin/ai/faq')).toHaveLength(2)

    wrapper.unmount()
  })

  it('删除取消：不调用 DELETE', async () => {
    stubApi()
    confirmMock.mockResolvedValue({ confirmed: false, reason: '' })
    const wrapper = await mountPage()

    await wrapper.find('[data-test="faq-delete-7001"]').trigger('click')
    await flushPromises()

    expect(confirmMock).toHaveBeenCalledTimes(1)
    expect(requests.filter((request) => request.method === 'delete')).toHaveLength(0)

    wrapper.unmount()
  })
})
