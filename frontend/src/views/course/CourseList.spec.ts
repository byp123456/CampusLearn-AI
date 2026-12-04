import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import CourseList from './CourseList.vue'

/**
 * M3 T3.9 课程中心「为你推荐」嵌入测试（真实挂载 + 桩 axios adapter）：
 *
 * - 未登录：不请求 `/recommendations`，不渲染推荐区块；
 * - 登录：课程列表上方渲染「为你推荐」，上报 EXPOSURE（scene=HOME）；
 * - 推荐接口失败：静默隐藏、课程列表主流程不受影响（降级不阻塞）。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
  data?: unknown
}

const COURSE_PAGE = {
  records: [
    {
      courseId: 30001,
      title: '数据结构与算法',
      category: '计算机基础',
      major: '计算机科学与技术',
      difficulty: 'INTERMEDIATE',
      priceCent: 0,
      studentCount: 88,
      status: 'ON_SHELF'
    }
  ],
  page: 1,
  pageSize: 10,
  total: 1,
  totalPages: 1
}

const RECOMMENDATIONS = {
  items: [
    {
      courseId: 20002,
      title: 'Spring Cloud 入门',
      coverUrl: null,
      priceCent: 12900,
      reason: '与你关注的标签「Java」匹配',
      reasonType: 'RULE_TAG',
      score: 0.76
    },
    {
      courseId: 20003,
      title: 'MySQL 性能优化',
      coverUrl: null,
      priceCent: 9900,
      reason: '热门课程',
      reasonType: 'RULE_HOT',
      score: 0.5
    }
  ],
  explainText: '由 AI 生成，仅供学习参考',
  explainAvailable: true,
  fallback: false
}

function fail(config: InternalAxiosRequestConfig, status: number, code: number) {
  throw Object.assign(new Error('Request failed'), {
    isAxiosError: true,
    config,
    response: {
      status,
      statusText: '',
      data: { code, message: '请求失败', data: null, traceId: `trace-${code}` },
      headers: {},
      config
    }
  })
}

function stubApi(options: { recommendFail?: boolean } = {}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    requests.push({
      url: config.url,
      method: (config.method ?? 'get').toLowerCase(),
      params: config.params as Record<string, unknown> | undefined,
      data: typeof config.data === 'string' ? JSON.parse(config.data) : config.data
    })
    const respond = (data: unknown) => ({
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })

    if (config.url === '/courses') {
      return respond(COURSE_PAGE)
    }
    if (config.url === '/recommendations') {
      if (options.recommendFail) {
        fail(config, 500, 7001)
      }
      return respond(RECOMMENDATIONS)
    }
    if (config.url === '/recommendations/events') {
      return respond({ ack: true, accepted: 1, duplicated: 0 })
    }
    fail(config, 404, 3001)
    throw new Error('unreachable')
  }
  return requests
}

async function mountCourseList() {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/courses', name: 'courses', component: CourseList },
      { path: '/courses/:id', name: 'course-detail', component: Empty }
    ]
  })
  await router.push('/courses')
  await router.isReady()
  const wrapper = mount(CourseList, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  await flushPromises()
  return { wrapper, router }
}

function loginAsStudent(): void {
  saveSession({
    token: 'token-student',
    expiresAt: Date.now() + 600_000,
    user: { userId: 10001, nickname: '学生', role: 'STUDENT' }
  })
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('课程中心「为你推荐」（M3 T3.9）', () => {
  it('未登录：不请求推荐、不渲染推荐区块，课程列表正常展示', async () => {
    const requests = stubApi()
    const { wrapper } = await mountCourseList()

    expect(requests.some((request) => request.url === '/recommendations')).toBe(false)
    expect(requests.some((request) => request.url === '/recommendations/events')).toBe(false)
    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('数据结构与算法')

    wrapper.unmount()
  })

  it('登录：列表上方渲染「为你推荐」并上报 EXPOSURE（scene=HOME，position 1-based）', async () => {
    loginAsStudent()
    const requests = stubApi()
    const { wrapper } = await mountCourseList()

    const recommendRequest = requests.find((request) => request.url === '/recommendations')
    expect(recommendRequest?.method).toBe('get')
    expect(recommendRequest?.params).toEqual({ scene: 'HOME', limit: 5 })

    const section = wrapper.find('[data-test="recommend-section"]')
    expect(section.exists()).toBe(true)
    expect(section.text()).toContain('为你推荐')
    expect(section.text()).toContain('Spring Cloud 入门')
    expect(section.text()).toContain('标签匹配')

    const eventRequest = requests.find((request) => request.url === '/recommendations/events')
    expect(eventRequest?.method).toBe('post')
    const events = (eventRequest?.data as { events?: Array<Record<string, unknown>> } | undefined)?.events ?? []
    expect(events).toHaveLength(2)
    expect(events[0]).toMatchObject({ event: 'EXPOSURE', scene: 'HOME', courseId: 20002, position: 1 })
    expect(events[1]).toMatchObject({ event: 'EXPOSURE', scene: 'HOME', courseId: 20003, position: 2 })
    for (const event of events) {
      expect(typeof event.eventId).toBe('string')
      expect((event.eventId as string).length).toBeGreaterThan(0)
    }

    wrapper.unmount()
  })

  it('推荐接口失败：静默隐藏，不阻塞课程列表', async () => {
    loginAsStudent()
    stubApi({ recommendFail: true })
    const { wrapper } = await mountCourseList()

    expect(wrapper.find('[data-test="recommend-section"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('数据结构与算法')
    expect(wrapper.text()).not.toContain('推荐加载失败')

    wrapper.unmount()
  })
})
