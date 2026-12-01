import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import LearningDetail from './LearningDetail.vue'

/**
 * M1.7 学习详情页面测试：真实挂载（Pinia + Router），只桩 HTTP adapter。
 *
 * 覆盖：章节目录/逐章进度渲染、默认章节选择、上报成功刷新课程与章节进度、
 * 30s 同章节节流（不重复打接口）、3003 引导购买、429 限流文案、详情 3003 空态、学习记录渲染与筛选。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const UUID_V4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
  data?: Record<string, unknown>
}

const DETAIL = {
  courseId: 20001,
  title: 'Java 后端实战',
  coverUrl: null,
  totalChapters: 3,
  completedChapters: 1,
  progressPercent: 33,
  status: 'IN_PROGRESS',
  lastChapterId: 30002,
  lastStudiedAt: '2026-12-01T10:05:00+08:00',
  completedAt: null,
  chapters: [
    {
      chapterId: 30001,
      title: '第 1 章 环境搭建',
      sortOrder: 1,
      progressPercent: 100,
      status: 'COMPLETED',
      lastPositionSec: 0,
      lastStudiedAt: '2026-12-01T10:02:00+08:00',
      completedAt: '2026-12-01T10:02:00+08:00'
    },
    {
      chapterId: 30002,
      title: '第 2 章 Spring 基础',
      sortOrder: 2,
      progressPercent: 40,
      status: 'IN_PROGRESS',
      lastPositionSec: 120,
      lastStudiedAt: '2026-12-01T10:05:00+08:00',
      completedAt: null
    },
    {
      chapterId: 30003,
      title: '第 3 章 AOP',
      sortOrder: 3,
      progressPercent: 0,
      status: 'NOT_STARTED',
      lastPositionSec: 0,
      lastStudiedAt: null,
      completedAt: null
    }
  ]
}

const RECORDS = {
  records: [
    {
      recordId: 880001,
      chapterId: 30002,
      chapterTitle: '第 2 章 Spring 基础',
      recordType: 'PROGRESS',
      progressPercent: 40,
      durationSec: 120,
      clientTs: '2026-12-01T10:05:00+08:00',
      createdAt: '2026-12-01T10:05:01+08:00'
    }
  ],
  page: 1,
  pageSize: 10,
  total: 1,
  totalPages: 1
}

const PROGRESS_UPDATED = {
  chapter: {
    chapterId: 30002,
    progressPercent: 100,
    status: 'COMPLETED',
    lastPositionSec: 0,
    lastStudiedAt: '2026-12-01T11:00:00+08:00',
    completedAt: '2026-12-01T11:00:00+08:00'
  },
  course: {
    courseId: 20001,
    completedChapters: 2,
    totalChapters: 3,
    progressPercent: 67,
    status: 'IN_PROGRESS',
    completedAt: null
  }
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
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

interface StubOptions {
  detail?: unknown
  detailError?: { status: number; code: number; message?: string }
  records?: unknown
  recordsError?: { status: number; code: number }
  progress?: unknown
  progressError?: { status: number; code: number; message?: string; retryAfter?: string }
}

function stubApi(options: StubOptions = {}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const method = (config.method ?? 'get').toLowerCase()
    requests.push({
      url: config.url,
      method,
      params: config.params as Record<string, unknown> | undefined,
      data: parseBody(config)
    })

    function fail(status: number, body: Record<string, unknown>, headers: Record<string, string> = {}) {
      throw Object.assign(new Error('Request failed'), {
        isAxiosError: true,
        config,
        response: { status, statusText: '', data: body, headers, config }
      })
    }

    if (config.url === '/learning/courses/20001' && method === 'get') {
      if (options.detailError) {
        fail(options.detailError.status, {
          code: options.detailError.code,
          message: options.detailError.message ?? '请先购买/开通该课程',
          data: null,
          traceId: 'trace-detail-error'
        })
      }
      return { data: ok(options.detail ?? DETAIL), status: 200, statusText: 'OK', headers: {}, config }
    }

    if (config.url === '/learning/courses/20001/records' && method === 'get') {
      if (options.recordsError) {
        fail(options.recordsError.status, {
          code: options.recordsError.code,
          message: '学习记录加载失败',
          data: null,
          traceId: 'trace-records-error'
        })
      }
      return { data: ok(options.records ?? RECORDS), status: 200, statusText: 'OK', headers: {}, config }
    }

    if (config.url?.endsWith('/progress') && method === 'put') {
      if (options.progressError) {
        const headers: Record<string, string> = {}
        if (options.progressError.retryAfter) {
          headers['retry-after'] = options.progressError.retryAfter
        }
        fail(
          options.progressError.status,
          {
            code: options.progressError.code,
            message: options.progressError.message ?? '请求失败',
            data: null,
            traceId: 'trace-progress-error'
          },
          headers
        )
      }
      return { data: ok(options.progress ?? PROGRESS_UPDATED), status: 200, statusText: 'OK', headers: {}, config }
    }

    fail(404, { code: 3001, message: '资源不存在', data: null, traceId: 'trace-404' })
    throw new Error('unreachable')
  }
  return requests
}

async function makeRouter(path: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/learning', name: 'learning', component: Empty },
      { path: '/learning/:courseId', name: 'learning-detail', component: LearningDetail },
      { path: '/courses/:id', name: 'course-detail', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
  await router.push(path)
  await router.isReady()
  return router
}

async function mountDetail() {
  saveSession({
    token: 'token-student',
    expiresAt: Date.now() + 600_000,
    user: { userId: 10001, nickname: '学生', role: 'STUDENT' }
  })
  const router = await makeRouter('/learning/20001')
  const wrapper = mount(LearningDetail, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('学习详情页面（/learning/:courseId，M1.7）', () => {
  it('渲染课程进度、章节目录与逐章进度，默认选中上次学习章节并加载学习记录', async () => {
    const requests = stubApi()
    const { wrapper } = await mountDetail()

    const text = wrapper.text()
    expect(text).toContain('Java 后端实战')
    expect(text).toContain('33%')
    expect(text).toContain('完成 1/3 章')
    expect(text).toContain('第 1 章 环境搭建')
    expect(text).toContain('第 2 章 Spring 基础')
    expect(text).toContain('第 3 章 AOP')
    expect(text).toContain('学习中')

    // 上次学习章节（lastChapterId=30002）默认选中
    const selectedRow = wrapper.find('[data-test="chapter-row-30002"]')
    expect(selectedRow.classes()).toContain('is-active')

    // 学习记录 Tab 已加载
    expect(text).toContain('学习记录')
    expect(text).toContain('进度推进')
    expect(text).toContain('2 分钟')
    const recordsRequest = requests.find((request) => request.url === '/learning/courses/20001/records')
    expect(recordsRequest?.params).toEqual({ page: 1, pageSize: 10 })

    wrapper.unmount()
  })

  it('上报成功：生成 UUID eventId，用响应快照刷新章节与课程进度', async () => {
    const requests = stubApi()
    const { wrapper } = await mountDetail()

    await wrapper.find('[data-test="report-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const putRequest = requests.find((request) => request.method === 'put')
    expect(putRequest?.url).toBe('/learning/courses/20001/chapters/30002/progress')
    expect(putRequest?.data?.progressPercent).toBe(40)
    expect(putRequest?.data?.durationSec).toBe(60)
    expect(typeof putRequest?.data?.eventId).toBe('string')
    expect(String(putRequest?.data?.eventId)).toMatch(UUID_V4)
    expect(String(putRequest?.data?.clientTs)).toContain('T')

    const text = wrapper.text()
    expect(text).toContain('67%')
    expect(text).toContain('完成 2/3 章')
    expect(text).toContain('已完成')

    wrapper.unmount()
  })

  it('同一章节 30 秒内重复上报：前端节流，不重复打接口', async () => {
    const requests = stubApi()
    const { wrapper } = await mountDetail()

    const reportButton = wrapper.find('[data-test="report-button"]')
    await reportButton.trigger('click')
    await flushPromises()
    await flushPromises()
    expect(requests.filter((request) => request.method === 'put')).toHaveLength(1)

    await reportButton.trigger('click')
    await flushPromises()
    expect(requests.filter((request) => request.method === 'put')).toHaveLength(1)

    wrapper.unmount()
  })

  it('切换章节后上报使用新章节 ID（节流按章节维度）', async () => {
    const requests = stubApi()
    const { wrapper } = await mountDetail()

    await wrapper.find('[data-test="chapter-row-30003"]').trigger('click')
    await flushPromises()

    await wrapper.find('[data-test="report-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const putRequest = requests.find((request) => request.method === 'put')
    expect(putRequest?.url).toBe('/learning/courses/20001/chapters/30003/progress')
    // 第 3 章未开始，滑块被重置为服务端进度 0
    expect(putRequest?.data?.progressPercent).toBe(0)

    wrapper.unmount()
  })

  it('上报失败 3003：展示「请先购买/开通该课程」并引导去购买', async () => {
    stubApi({ progressError: { status: 403, code: 3003 } })
    const { wrapper, router } = await mountDetail()

    await wrapper.find('[data-test="report-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const errorAlert = wrapper.find('[data-test="report-error"]')
    expect(errorAlert.exists()).toBe(true)
    expect(errorAlert.text()).toContain('请先购买/开通该课程')

    const buyButton = wrapper.findAll('button').find((button) => button.text().includes('去购买课程'))
    expect(buyButton).toBeTruthy()
    await buyButton?.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/courses/20001')

    wrapper.unmount()
  })

  it('上报失败 429：提示操作过于频繁并带 Retry-After 秒数', async () => {
    stubApi({ progressError: { status: 429, code: 6001, retryAfter: '30' } })
    const { wrapper } = await mountDetail()

    await wrapper.find('[data-test="report-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    const errorAlert = wrapper.find('[data-test="report-error"]')
    expect(errorAlert.exists()).toBe(true)
    expect(errorAlert.text()).toContain('操作过于频繁')
    expect(errorAlert.text()).toContain('30 秒后重试')

    wrapper.unmount()
  })

  it('详情 3003：展示未开通空态并引导去课程详情开通', async () => {
    stubApi({ detailError: { status: 403, code: 3003 } })
    const { wrapper, router } = await mountDetail()

    const notEntitled = wrapper.find('[data-test="learning-not-entitled"]')
    expect(notEntitled.exists()).toBe(true)
    expect(notEntitled.text()).toContain('尚未开通该课程')
    expect(notEntitled.text()).toContain('去课程详情开通')

    const openButton = wrapper.findAll('button').find((button) => button.text().includes('去课程详情开通'))
    await openButton?.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/courses/20001')

    wrapper.unmount()
  })

  it('学习记录类型筛选 → 接口带 recordType 参数', async () => {
    const requests = stubApi()
    const { wrapper } = await mountDetail()

    const recordSelect = wrapper
      .findAllComponents({ name: 'ElSelect' })
      .find((select) => select.props('placeholder') === '全部记录类型')
    expect(recordSelect).toBeTruthy()
    recordSelect?.vm.$emit('update:modelValue', 'COMPLETE')
    await flushPromises()

    const searchButton = wrapper.findAll('button').find((button) => button.text() === '查询')
    await searchButton?.trigger('click')
    await flushPromises()
    await flushPromises()

    const recordRequests = requests.filter((request) => request.url === '/learning/courses/20001/records')
    expect(recordRequests.length).toBeGreaterThanOrEqual(2)
    expect(recordRequests.at(-1)?.params).toEqual({ page: 1, pageSize: 10, recordType: 'COMPLETE' })

    wrapper.unmount()
  })

  it('学习记录为空时展示空态', async () => {
    stubApi({ records: { records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 } })
    const { wrapper } = await mountDetail()

    expect(wrapper.find('[data-test="records-empty"]').exists()).toBe(true)

    wrapper.unmount()
  })
})
