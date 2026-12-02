import { flushPromises, mount } from '@vue/test-utils'
import { createPinia } from 'pinia'
import { afterEach, describe, expect, it } from 'vitest'
import { createMemoryHistory, createRouter } from 'vue-router'
import { defineComponent, h } from 'vue'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from '@/api/http'
import { saveSession } from '@/utils/token'
import AdminCourseStudents from './AdminCourseStudents.vue'

/**
 * M1.8 学生学习进度页测试（`/admin/courses/:courseId/students`）：
 *
 * - `GET /courses/{id}/learning/students?page&pageSize`（默认 status=ALL 不传）；
 * - 列：学生（昵称/userId）、状态、进度条、完成章节/总章节、最近学习时间；
 * - 状态筛选 → 接口带 status；空态/403 文案。
 */

const originalAdapter = http.defaults.adapter
const Empty = defineComponent({ render: () => h('div') })

const STUDENTS = {
  records: [
    {
      userId: 10001,
      nickname: '小明',
      status: 'IN_PROGRESS',
      progressPercent: 40,
      completedChapters: 2,
      totalChapters: 5,
      lastStudiedAt: '2026-12-01T10:05:00+08:00',
      enrolledAt: '2026-11-30T09:00:00+08:00'
    },
    {
      userId: 10002,
      nickname: '小红',
      status: 'COMPLETED',
      progressPercent: 100,
      completedChapters: 5,
      totalChapters: 5,
      lastStudiedAt: '2026-12-01T11:00:00+08:00',
      enrolledAt: '2026-11-29T09:00:00+08:00'
    }
  ],
  page: 1,
  pageSize: 10,
  total: 2,
  totalPages: 1
}

interface RecordedRequest {
  url?: string
  params?: Record<string, unknown>
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

interface StubOptions {
  students?: unknown
  forbidden?: boolean
}

function stubApi(options: StubOptions = {}): RecordedRequest[] {
  const requests: RecordedRequest[] = []
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    requests.push({
      url: config.url,
      params: config.params as Record<string, unknown> | undefined
    })
    if (config.url === '/courses/20001/learning/students') {
      if (options.forbidden) {
        throw Object.assign(new Error('Request failed'), {
          isAxiosError: true,
          config,
          response: {
            status: 403,
            statusText: '',
            data: { code: 2002, message: '只能查看本人课程的学习数据', data: null, traceId: 'trace-2002' },
            headers: {},
            config
          }
        })
      }
      return {
        data: ok(options.students ?? STUDENTS),
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }
    if (config.url === '/courses/20001/learning/overview') {
      return {
        data: ok({
          courseId: 20001,
          learnerCount: 2,
          completedLearnerCount: 1,
          completionRatePercent: 50,
          averageProgressPercent: 70,
          last7dActiveLearnerCount: 2
        }),
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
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

async function mountPage(options: StubOptions = {}) {
  saveSession({
    token: 'token-teacher',
    expiresAt: Date.now() + 600_000,
    user: { userId: 9, nickname: '张老师', role: 'TEACHER' }
  })
  const router = createRouter({
    history: createMemoryHistory(),
    routes: [
      { path: '/admin/courses', name: 'admin-courses', component: Empty },
      { path: '/admin/courses/:id/edit', name: 'admin-course-edit', component: Empty },
      {
        path: '/admin/courses/:courseId/students',
        name: 'admin-course-students',
        component: AdminCourseStudents
      }
    ]
  })
  await router.push({ path: '/admin/courses/20001/students', query: { title: 'Java 后端实战' } })
  await router.isReady()
  const requests = stubApi(options)
  const wrapper = mount(AdminCourseStudents, {
    global: { plugins: [createPinia(), router] },
    attachTo: document.body
  })
  await flushPromises()
  await flushPromises()
  return { wrapper, router, requests }
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  window.localStorage.clear()
})

describe('学生学习进度页（M1.8）', () => {
  it('渲染学习者列表：昵称/userId、状态、完成章节/总章节、最近学习时间', async () => {
    const { wrapper, requests } = await mountPage()

    expect(requests[0].url).toBe('/courses/20001/learning/students')
    expect(requests[0].params).toEqual({ page: 1, pageSize: 10 })

    const text = wrapper.text()
    expect(text).toContain('Java 后端实战')
    expect(text).toContain('小明')
    expect(text).toContain('userId 10001')
    expect(text).toContain('学习中')
    expect(text).toContain('40%')
    expect(text).toContain('2/5')
    expect(text).toContain('小红')
    expect(text).toContain('已完成')
    expect(text).toContain('100%')
    expect(text).toContain('5/5')
    expect(wrapper.find('[data-test="students-total"]').text()).toBe('2')
    expect(wrapper.find('[data-test="students-table"]').exists()).toBe(true)

    wrapper.unmount()
  })

  it('状态筛选 → 接口带 status=IN_PROGRESS', async () => {
    const { wrapper, requests } = await mountPage()

    const select = wrapper
      .findAllComponents({ name: 'ElSelect' })
      .find((item) => item.props('placeholder') === '全部状态')
    expect(select).toBeTruthy()
    select?.vm.$emit('update:modelValue', 'IN_PROGRESS')
    select?.vm.$emit('change', 'IN_PROGRESS')
    await flushPromises()
    await flushPromises()

    const studentsRequests = requests.filter((request) => request.url === '/courses/20001/learning/students')
    expect(studentsRequests.length).toBeGreaterThanOrEqual(2)
    expect(studentsRequests.at(-1)?.params).toEqual({
      page: 1,
      pageSize: 10,
      status: 'IN_PROGRESS'
    })

    wrapper.unmount()
  })

  it('空态：无学习者时展示空态与返回入口', async () => {
    const { wrapper } = await mountPage({
      students: { records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 }
    })

    const empty = wrapper.find('[data-test="students-empty"]')
    expect(empty.exists()).toBe(true)
    expect(empty.text()).toContain('当前筛选条件下暂无学习者')
    expect(wrapper.find('[data-test="students-table"]').exists()).toBe(false)

    wrapper.unmount()
  })

  it('403/2002 越权 → 错误态提示只能查看本人课程', async () => {
    const { wrapper } = await mountPage({ forbidden: true })

    const text = wrapper.text()
    expect(text).toContain('学生学习进度加载失败')
    expect(text).toContain('无权查看该课程的学习数据')
    expect(text).toContain('教师只能查看本人课程')
    expect(wrapper.findAll('button').some((button) => button.text() === '重新加载')).toBe(true)

    wrapper.unmount()
  })
})

