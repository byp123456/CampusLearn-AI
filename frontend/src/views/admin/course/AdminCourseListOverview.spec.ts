import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import AdminCourseList from './AdminCourseList.vue'

/**
 * M1.7 教师/运营/管理员「学习概览」入口（P1）：
 *
 * - 管理端课程列表行内「学习概览」按钮 → 弹窗（`GET /courses/{courseId}/learning/overview`）；
 * - 成功展示学习人数/完成率/平均进度/近 7 天活跃；
 * - P1 接口失败/未就绪 → 弹窗内优雅空态 + 重试，不影响课程管理主流程。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const COURSE_PAGE = {
  records: [
    {
      courseId: 20001,
      title: 'Java 后端实战',
      teacherName: '张老师',
      category: '编程开发',
      major: '计算机科学与技术',
      tags: ['Java'],
      difficulty: 'INTERMEDIATE',
      priceCent: 9900,
      studentCount: 12,
      status: 'ON_SHELF'
    }
  ],
  page: 1,
  pageSize: 10,
  total: 1,
  totalPages: 1
}

const OVERVIEW = {
  courseId: 20001,
  learnerCount: 128,
  completedLearnerCount: 32,
  completionRatePercent: 25,
  averageProgressPercent: 58,
  last7dActiveLearnerCount: 41
}

interface RecordedRequest {
  url?: string
  method?: string
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function stubApi(options: { overview: 'success' | 'unavailable' }): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    const method = (config.method ?? 'get').toLowerCase()
    requests.push({ url: config.url, method })

    if (config.url === '/courses/manage') {
      return { data: ok(COURSE_PAGE), status: 200, statusText: 'OK', headers: {}, config }
    }
    if (config.url === '/courses/20001/learning/overview') {
      if (options.overview === 'success') {
        return { data: ok(OVERVIEW), status: 200, statusText: 'OK', headers: {}, config }
      }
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
  return requests
}

async function mountList() {
  saveSession({
    token: 'token-teacher',
    expiresAt: Date.now() + 600_000,
    user: { userId: 9, nickname: '张老师', role: 'TEACHER' }
  })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/courses', name: 'admin-courses', component: AdminCourseList },
      { path: '/admin/courses/new', name: 'admin-course-new', component: Empty },
      { path: '/admin/courses/:id/edit', name: 'admin-course-edit', component: Empty },
      {
        path: '/admin/courses/:courseId/students',
        name: 'admin-course-students',
        component: Empty
      }
    ]
  })
  await router.push('/admin/courses')
  await router.isReady()
  const wrapper = mount(AdminCourseList, {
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

describe('管理端课程列表「学习概览」（P1，M1.7）', () => {
  it('行内提供学习概览入口，成功展示聚合指标', async () => {
    const requests = stubApi({ overview: 'success' })
    const { wrapper } = await mountList()

    const overviewButton = wrapper.findAll('button').find((button) => button.text() === '学习概览')
    expect(overviewButton).toBeTruthy()
    await overviewButton?.trigger('click')
    await flushPromises()
    await flushPromises()

    expect(requests.find((request) => request.url === '/courses/20001/learning/overview')).toBeTruthy()

    const content = wrapper.find('[data-test="learning-overview-content"]')
    expect(content.exists()).toBe(true)
    const text = content.text()
    expect(text).toContain('学习人数')
    expect(text).toContain('128')
    expect(text).toContain('完成人数')
    expect(text).toContain('32')
    expect(text).toContain('25%')
    expect(text).toContain('平均学习进度')
    expect(text).toContain('58%')
    expect(text).toContain('近 7 天活跃')
    expect(text).toContain('41')

    wrapper.unmount()
  })

  it('P1 接口未就绪：弹窗内优雅空态 + 重试，不阻塞课程管理', async () => {
    stubApi({ overview: 'unavailable' })
    const { wrapper } = await mountList()

    const overviewButton = wrapper.findAll('button').find((button) => button.text() === '学习概览')
    await overviewButton?.trigger('click')
    await flushPromises()
    await flushPromises()

    const unavailable = wrapper.find('[data-test="learning-overview-unavailable"]')
    expect(unavailable.exists()).toBe(true)
    expect(unavailable.text()).toContain('学习概览暂不可用')
    expect(wrapper.text()).toContain('课程管理')
    expect(wrapper.findAll('button').some((button) => button.text() === '重试')).toBe(true)

    wrapper.unmount()
  })

  it('课程列表展示「学习人数」列（M1.8）', async () => {
    stubApi({ overview: 'success' })
    const { wrapper } = await mountList()

    const headers = wrapper.findAll('th').map((header) => header.text())
    expect(headers).toContain('学习人数')
    const rows = wrapper.findAll('.el-table__body tr')
    expect(rows[0].text()).toContain('12')

    wrapper.unmount()
  })

  it('行内「学习进度」入口跳转学生学习进度页（M1.8）', async () => {
    stubApi({ overview: 'success' })
    const { wrapper, router } = await mountList()

    const studentsButton = wrapper.findAll('button').find((button) => button.text() === '学习进度')
    expect(studentsButton).toBeTruthy()
    await studentsButton?.trigger('click')
    await flushPromises()

    expect(router.currentRoute.value.name).toBe('admin-course-students')
    expect(router.currentRoute.value.params.courseId).toBe('20001')
    expect(router.currentRoute.value.query.title).toBe('Java 后端实战')

    wrapper.unmount()
  })
})
