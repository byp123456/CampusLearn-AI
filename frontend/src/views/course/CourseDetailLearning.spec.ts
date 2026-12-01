import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import CourseDetail from './CourseDetail.vue'

/**
 * M1.7 课程详情页「学习入口」测试：
 *
 * - 已上架课程展示「开始学习/继续学习/登录后学习」；
 * - 点击先 `POST /learning/courses/{id}/enroll`（幂等），成功后跳学习详情；
 * - 3003 未购买 → 引导去确认下单页；接口未就绪 → 优雅提示且不跳转；
 * - 未上架课程不展示学习入口。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const COURSE = {
  courseId: 20001,
  title: 'Java 后端实战',
  teacherName: '张老师',
  category: '编程开发',
  major: '计算机科学与技术',
  difficulty: 'INTERMEDIATE',
  priceCent: 9900,
  studentCount: 12,
  status: 'ON_SHELF',
  description: '从 0 到 1 掌握 Spring Boot',
  chapters: [{ chapterId: 30001, title: '环境准备', sortOrder: 1 }]
}

const LEARNING_DETAIL = {
  courseId: 20001,
  title: 'Java 后端实战',
  coverUrl: null,
  totalChapters: 1,
  completedChapters: 0,
  progressPercent: 0,
  status: 'NOT_STARTED',
  lastChapterId: null,
  lastStudiedAt: null,
  completedAt: null,
  chapters: []
}

const ENROLLMENT = {
  enrollmentId: 70001,
  courseId: 20001,
  courseTitle: 'Java 后端实战',
  entitlementSource: 'FREE',
  totalChapters: 1,
  status: 'NOT_STARTED',
  progressPercent: 0,
  enrolledAt: '2026-12-01T10:00:00+08:00'
}

interface RecordedRequest {
  url?: string
  method?: string
}

type Outcome = 'success' | 'entitlement' | 'unavailable'

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function stubApi(options: {
  course?: Record<string, unknown>
  probe?: Outcome
  enroll?: Outcome
}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const method = (config.method ?? 'get').toLowerCase()
    requests.push({ url: config.url, method })

    function fail(config_: InternalAxiosRequestConfig, status: number, code: number, message: string) {
      throw Object.assign(new Error('Request failed'), {
        isAxiosError: true,
        config: config_,
        response: {
          status,
          statusText: '',
          data: { code, message, data: null, traceId: `trace-${code}` },
          headers: {},
          config: config_
        }
      })
    }

    const respond = (data: unknown) => ({
      data: ok(data),
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    })

    const probe = options.probe ?? 'entitlement'
    const enroll = options.enroll ?? 'success'

    if (config.url === '/courses/20001') {
      return respond(options.course ?? COURSE)
    }
    if (config.url === '/courses/20001/documents') {
      return respond([])
    }
    if (config.url === '/learning/courses/20001' && method === 'get') {
      if (probe === 'success') {
        return respond(LEARNING_DETAIL)
      }
      if (probe === 'unavailable') {
        fail(config, 404, 3001, '资源不存在')
      }
      fail(config, 403, 3003, '请先购买/开通该课程')
    }
    if (config.url === '/learning/courses/20001/enroll' && method === 'post') {
      if (enroll === 'success') {
        return respond(ENROLLMENT)
      }
      if (enroll === 'unavailable') {
        fail(config, 404, 3001, '资源不存在')
      }
      fail(config, 403, 3003, '请先购买/开通该课程')
    }

    fail(config, 404, 3001, '资源不存在')
    throw new Error('unreachable')
  }
  return requests
}

async function makeRouter(path: string) {
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/courses', name: 'courses', component: Empty },
      { path: '/courses/:id', name: 'course-detail', component: CourseDetail },
      { path: '/learning/:courseId', name: 'learning-detail', component: Empty },
      { path: '/checkout/:courseId', name: 'checkout', component: Empty },
      { path: '/login', name: 'login', component: Empty }
    ]
  })
  await router.push(path)
  await router.isReady()
  return router
}

async function mountDetail() {
  const router = await makeRouter('/courses/20001')
  const wrapper = mount(CourseDetail, {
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

describe('课程详情学习入口（M1.7）', () => {
  it('未登录：展示「登录后学习」，点击去登录并带 redirect', async () => {
    stubApi({ probe: 'entitlement' })
    const { wrapper, router } = await mountDetail()

    const entry = wrapper.find('[data-test="learning-entry"]')
    expect(entry.exists()).toBe(true)
    expect(entry.text()).toContain('登录后学习')

    await wrapper.find('[data-test="learning-button"]').trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('login')
    expect(router.currentRoute.value.query.redirect).toBe('/courses/20001')

    wrapper.unmount()
  })

  it('已开通：展示「继续学习」，点击 enroll（幂等）后进入学习详情', async () => {
    loginAsStudent()
    const requests = stubApi({ probe: 'success', enroll: 'success' })
    const { wrapper, router } = await mountDetail()

    expect(wrapper.find('[data-test="learning-entry"]').text()).toContain('继续学习')

    await wrapper.find('[data-test="learning-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(requests.find((request) => request.url === '/learning/courses/20001/enroll')).toBeTruthy()
    expect(router.currentRoute.value.path).toBe('/learning/20001')

    wrapper.unmount()
  })

  it('未开通（3003）：展示「开始学习」，点击 enroll 被拒后引导去确认下单页', async () => {
    loginAsStudent()
    const requests = stubApi({ probe: 'entitlement', enroll: 'entitlement' })
    const { wrapper, router } = await mountDetail()

    expect(wrapper.find('[data-test="learning-entry"]').text()).toContain('开始学习')

    await wrapper.find('[data-test="learning-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(requests.find((request) => request.url === '/learning/courses/20001/enroll')).toBeTruthy()
    expect(router.currentRoute.value.path).toBe('/checkout/20001')

    wrapper.unmount()
  })

  it('学习接口未就绪：优雅提示且不跳转（不影响课程详情）', async () => {
    loginAsStudent()
    stubApi({ probe: 'unavailable', enroll: 'unavailable' })
    const { wrapper, router } = await mountDetail()

    expect(wrapper.find('[data-test="learning-entry"]').text()).toContain('开始学习')

    await wrapper.find('[data-test="learning-button"]').trigger('click')
    await flushPromises()
    await flushPromises()

    expect(router.currentRoute.value.path).toBe('/courses/20001')
    expect(wrapper.text()).toContain('Java 后端实战')

    wrapper.unmount()
  })

  it('未上架课程不展示学习入口', async () => {
    loginAsStudent()
    stubApi({ course: { ...COURSE, status: 'OFF_SHELF' } })
    const { wrapper } = await mountDetail()

    expect(wrapper.find('[data-test="learning-entry"]').exists()).toBe(false)

    wrapper.unmount()
  })
})
