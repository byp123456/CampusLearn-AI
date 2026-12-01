import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import {
  changeCourseStatus,
  createCourse,
  fetchManagedCourses,
  forceOffShelfCourse,
  updateCourse
} from './course'
import { http } from './http'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

function respond(data: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return {
      data: { code: 0, message: 'OK', data, traceId: 'trace-ok' },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }
  }
}

const COURSE_DETAIL = {
  courseId: 20001,
  title: 'Java 后端实战',
  category: '编程开发',
  difficulty: 'INTERMEDIATE',
  priceCent: 9900,
  studentCount: 0,
  status: 'DRAFT',
  description: '从 0 到 1',
  tags: ['Java'],
  chapters: [],
  createdAt: '2026-11-30T10:00:00+08:00'
}

/** axios 在 adapter 前已把请求体序列化为 JSON 字符串。 */
function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('课程管理 API（F8 / §4.3–§4.5、§10.4）', () => {
  it('管理列表：GET /courses/manage（关键字/状态/分页）', async () => {
    respond({ records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 })
    await fetchManagedCourses({ keyword: 'Java', status: 'OFF_SHELF', page: 1, pageSize: 10 })

    expect(lastConfig?.url).toBe('/courses/manage')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({
      keyword: 'Java',
      status: 'OFF_SHELF',
      page: 1,
      pageSize: 10
    })

    await fetchManagedCourses({ page: 2, pageSize: 20 })
    expect(lastConfig?.params).toEqual({ page: 2, pageSize: 20 })
  })

  it('创建课程：POST /courses，未选状态默认 DRAFT', async () => {
    respond(COURSE_DETAIL)
    const payload = {
      title: 'Java 后端实战',
      category: '编程开发',
      difficulty: 'INTERMEDIATE' as const,
      priceCent: 9900,
      status: 'DRAFT' as const
    }
    const created = await createCourse(payload)
    expect(lastConfig?.url).toBe('/courses')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual(payload)
    expect(created.status).toBe('DRAFT')
  })

  it('更新课程：PUT /courses/{id} 携带 version（乐观锁）', async () => {
    respond(COURSE_DETAIL)
    await updateCourse(20001, {
      title: 'Java 后端实战（第 2 版）',
      category: '编程开发',
      difficulty: 'INTERMEDIATE',
      priceCent: 12900,
      version: 3
    })
    expect(lastConfig?.url).toBe('/courses/20001')
    expect(lastConfig?.method).toBe('put')
    expect((bodyOf(lastConfig) as { version: number }).version).toBe(3)
  })

  it('上下架：PATCH /courses/{id}/status，confirm 恒为 true', async () => {
    respond(COURSE_DETAIL)
    await changeCourseStatus(20001, { status: 'OFF_SHELF', reason: '内容调整', confirm: true })
    expect(lastConfig?.url).toBe('/courses/20001/status')
    expect(lastConfig?.method).toBe('patch')
    expect(bodyOf(lastConfig)).toEqual({ status: 'OFF_SHELF', reason: '内容调整', confirm: true })
  })

  it('管理员强制下架：PATCH /admin/courses/{id}/status', async () => {
    respond({ ...COURSE_DETAIL, status: 'OFF_SHELF' })
    const result = await forceOffShelfCourse(20001, { status: 'OFF_SHELF', confirm: true })
    expect(lastConfig?.url).toBe('/admin/courses/20001/status')
    expect(lastConfig?.method).toBe('patch')
    expect(result.status).toBe('OFF_SHELF')
  })
})
