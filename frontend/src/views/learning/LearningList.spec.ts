import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import LearningList from './LearningList.vue'

/**
 * M1.7「我的学习」页面冒烟：真实挂载（Pinia + Router），只桩 HTTP adapter。
 *
 * 覆盖：列表渲染/进度条、继续学习入口（P1 成功与未就绪降级）、空态「去课程广场」、
 * URL 筛选/分页 → 接口参数、行操作跳转学习详情。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

interface RecordedRequest {
  url?: string
  method?: string
  params?: Record<string, unknown>
}

const CONTINUE_ITEM = {
  courseId: 20001,
  title: 'Java 后端实战',
  coverUrl: null,
  chapterId: 30003,
  chapterTitle: '第 3 章 Spring AOP',
  chapterProgressPercent: 60,
  courseProgressPercent: 34,
  lastStudiedAt: '2026-12-01T10:05:00+08:00'
}

const LEARNING_PAGE = {
  records: [
    {
      courseId: 20001,
      title: 'Java 后端实战',
      coverUrl: null,
      totalChapters: 12,
      completedChapters: 3,
      progressPercent: 34,
      status: 'IN_PROGRESS',
      lastChapterId: 30003,
      lastChapterTitle: '第 3 章 Spring AOP',
      lastStudiedAt: '2026-12-01T10:05:00+08:00',
      enrolledAt: '2026-12-01T10:00:00+08:00',
      completedAt: null
    },
    {
      courseId: 20002,
      title: 'MySQL 性能优化',
      coverUrl: null,
      totalChapters: 8,
      completedChapters: 8,
      progressPercent: 100,
      status: 'COMPLETED',
      lastChapterId: 31008,
      lastChapterTitle: '第 8 章 索引实战',
      lastStudiedAt: '2026-11-30T18:00:00+08:00',
      enrolledAt: '2026-11-20T09:00:00+08:00',
      completedAt: '2026-11-30T18:00:00+08:00'
    }
  ],
  page: 1,
  pageSize: 10,
  total: 2,
  totalPages: 1
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

async function makeRouter(path: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/learning', name: 'learning', component: LearningList },
      { path: '/learning/:courseId', name: 'learning-detail', component: Empty },
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
  await router.push(path)
  await router.isReady()
  return router
}

function stubApi(options: { continue?: unknown; list?: unknown; failContinue?: boolean }) {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    requests.push({
      url: config.url,
      method: config.method,
      params: config.params as Record<string, unknown> | undefined
    })
    if (config.url === '/learning/continue') {
      if (options.failContinue) {
        throw Object.assign(new Error('Request failed'), {
          isAxiosError: true,
          config,
          response: {
            status: 404,
            statusText: '',
            data: { code: 3001, message: '资源不存在', data: null, traceId: 'trace-404' },
            headers: {},
            config
          }
        })
      }
      return {
        data: ok(options.continue ?? null),
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }
    return {
      data: ok(options.list ?? { records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 }),
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }
  }
  return requests
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('我的学习页面（/learning，M1.7）', () => {
  it('渲染学习列表与进度条，并展示继续学习入口（P1 成功）', async () => {
    saveSession({
      token: 'token-student',
      expiresAt: Date.now() + 600_000,
      user: { userId: 10001, nickname: '学生', role: 'STUDENT' }
    })
    stubApi({ continue: CONTINUE_ITEM, list: LEARNING_PAGE })
    const router = await makeRouter('/learning')

    const wrapper = mount(LearningList, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()
    await flushPromises()

    const text = wrapper.text()
    expect(text).toContain('我的学习')
    expect(text).toContain('Java 后端实战')
    expect(text).toContain('MySQL 性能优化')
    expect(text).toContain('学习中')
    expect(text).toContain('已完成')
    expect(text).toContain('34%')
    expect(text).toContain('100%')

    const continueCard = wrapper.find('[data-test="continue-learning"]')
    expect(continueCard.exists()).toBe(true)
    expect(continueCard.text()).toContain('继续学习')
    expect(continueCard.text()).toContain('第 3 章 Spring AOP')

    await continueCard.find('button').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/learning/20001')

    wrapper.unmount()
  })

  it('空列表：展示空态并可去课程广场（继续学习无记录时隐藏入口）', async () => {
    stubApi({ continue: null, list: { records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 } })
    const router = await makeRouter('/learning')

    const wrapper = mount(LearningList, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()
    await flushPromises()

    expect(wrapper.find('[data-test="continue-learning"]').exists()).toBe(false)
    const empty = wrapper.find('[data-test="learning-empty"]')
    expect(empty.exists()).toBe(true)
    expect(empty.text()).toContain('去课程广场')

    const goButton = wrapper.findAll('button').find((button) => button.text().includes('去课程广场'))
    expect(goButton).toBeTruthy()
    await goButton?.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/courses')

    wrapper.unmount()
  })

  it('URL 筛选/分页 → 接口参数（status=IN_PROGRESS&page=2&pageSize=20）', async () => {
    const requests = stubApi({ continue: null, list: LEARNING_PAGE })
    const router = await makeRouter('/learning?status=IN_PROGRESS&page=2&pageSize=20')

    const wrapper = mount(LearningList, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()
    await flushPromises()

    const listRequest = requests.find((request) => request.url === '/learning/courses')
    expect(listRequest).toBeTruthy()
    expect(listRequest?.params).toEqual({ page: 2, pageSize: 20, status: 'IN_PROGRESS' })

    wrapper.unmount()
  })

  it('继续学习接口失败（P1 未就绪）时静默降级，不影响列表', async () => {
    stubApi({ failContinue: true, list: LEARNING_PAGE })
    const router = await makeRouter('/learning')

    const wrapper = mount(LearningList, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()
    await flushPromises()

    expect(wrapper.find('[data-test="continue-learning"]').exists()).toBe(false)
    expect(wrapper.text()).toContain('Java 后端实战')

    wrapper.unmount()
  })

  it('行操作按状态展示「开始学习/继续学习/回看课程」，点击跳转学习详情', async () => {
    const list = {
      ...LEARNING_PAGE,
      records: [
        LEARNING_PAGE.records[0],
        LEARNING_PAGE.records[1],
        {
          ...LEARNING_PAGE.records[0],
          courseId: 20003,
          title: '数据结构基础',
          status: 'NOT_STARTED',
          progressPercent: 0,
          completedChapters: 0
        }
      ],
      total: 3
    }
    stubApi({ continue: null, list })
    const router = await makeRouter('/learning')

    const wrapper = mount(LearningList, {
      global: { plugins: [createPinia(), router] },
      attachTo: document.body
    })
    await flushPromises()
    await flushPromises()

    const buttonTexts = wrapper.findAll('button').map((button) => button.text())
    expect(buttonTexts).toContain('开始学习')
    expect(buttonTexts).toContain('继续学习')
    expect(buttonTexts).toContain('回看课程')

    const startButton = wrapper.findAll('button').find((button) => button.text() === '开始学习')
    await startButton?.trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.path).toBe('/learning/20003')

    wrapper.unmount()
  })
})
