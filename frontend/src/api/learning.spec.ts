import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { ApiError } from './errors'
import { http } from './http'
import {
  enrollCourse,
  fetchContinueLearning,
  fetchCourseLearningOverview,
  fetchCourseStudentProgress,
  fetchLearningCourseDetail,
  fetchLearningCourseDocuments,
  fetchLearningCourses,
  fetchLearningRecords,
  reportChapterProgress
} from './learning'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function respond(body: unknown, status = 200, headers: Record<string, string> = {}): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return { data: body, status, statusText: 'OK', headers, config }
  }
}

function fail(status: number, body: unknown, headers: Record<string, string> = {}): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: { status, statusText: '', data: body, headers, config }
    })
  }
}

/** axios 在 adapter 前已把请求体序列化为 JSON 字符串。 */
function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

const ENROLLMENT = {
  enrollmentId: 70001,
  courseId: 20001,
  courseTitle: 'Java 后端实战',
  entitlementSource: 'PURCHASE',
  totalChapters: 12,
  status: 'NOT_STARTED',
  progressPercent: 0,
  enrolledAt: '2026-12-01T10:00:00+08:00'
}

const CHAPTER = {
  chapterId: 30003,
  title: '第 3 章 Spring AOP',
  sortOrder: 3,
  progressPercent: 60,
  status: 'IN_PROGRESS',
  lastPositionSec: 320,
  lastStudiedAt: '2026-12-01T10:05:00+08:00',
  completedAt: null
}

const COURSE_DETAIL = {
  courseId: 20001,
  title: 'Java 后端实战',
  coverUrl: null,
  totalChapters: 12,
  completedChapters: 3,
  progressPercent: 34,
  status: 'IN_PROGRESS',
  lastChapterId: 30003,
  lastStudiedAt: '2026-12-01T10:05:00+08:00',
  completedAt: null,
  chapters: [CHAPTER]
}

const PROGRESS_RESULT = {
  chapter: {
    chapterId: 30003,
    progressPercent: 60,
    status: 'IN_PROGRESS',
    lastPositionSec: 320,
    lastStudiedAt: '2026-12-01T10:05:00+08:00',
    completedAt: null
  },
  course: {
    courseId: 20001,
    completedChapters: 3,
    totalChapters: 12,
    progressPercent: 34,
    status: 'IN_PROGRESS',
    completedAt: null
  }
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('学习 API（Implements.md §19）', () => {
  it('选课：POST /learning/courses/{courseId}/enroll，无 body', async () => {
    respond(ok(ENROLLMENT))

    const enrollment = await enrollCourse(20001)

    expect(lastConfig?.url).toBe('/learning/courses/20001/enroll')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toBeUndefined()
    expect(enrollment.enrollmentId).toBe(70001)
    expect(enrollment.entitlementSource).toBe('PURCHASE')
  })

  it('我的学习列表：分页 + 状态筛选参数；ALL 不传 status', async () => {
    respond(ok({ records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 }))

    await fetchLearningCourses({ page: 2, pageSize: 20, status: 'IN_PROGRESS' })
    expect(lastConfig?.url).toBe('/learning/courses')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ page: 2, pageSize: 20, status: 'IN_PROGRESS' })

    await fetchLearningCourses({ page: 1, pageSize: 10, status: 'ALL' })
    expect(lastConfig?.params).toEqual({ page: 1, pageSize: 10 })
  })

  it('学习详情：GET /learning/courses/{courseId}，返回章节目录', async () => {
    respond(ok(COURSE_DETAIL))

    const detail = await fetchLearningCourseDetail(20001)

    expect(lastConfig?.url).toBe('/learning/courses/20001')
    expect(lastConfig?.method).toBe('get')
    expect(detail.progressPercent).toBe(34)
    expect(detail.chapters?.[0].chapterId).toBe(30003)
    expect(detail.chapters?.[0].title).toBe('第 3 章 Spring AOP')
  })

  it('上报进度：PUT .../chapters/{chapterId}/progress，请求体字段对齐契约', async () => {
    respond(ok(PROGRESS_RESULT))

    const result = await reportChapterProgress(20001, 30003, {
      progressPercent: 60,
      durationSec: 120,
      positionSec: 320,
      eventId: 'evt-1',
      clientTs: '2026-12-01T10:05:00.000Z'
    })

    expect(lastConfig?.url).toBe('/learning/courses/20001/chapters/30003/progress')
    expect(lastConfig?.method).toBe('put')
    expect(bodyOf(lastConfig)).toEqual({
      progressPercent: 60,
      durationSec: 120,
      positionSec: 320,
      eventId: 'evt-1',
      clientTs: '2026-12-01T10:05:00.000Z'
    })
    expect(result.chapter.progressPercent).toBe(60)
    expect(result.course.completedChapters).toBe(3)
  })

  it('学习记录：分页 + recordType 筛选；不传类型时不带 recordType', async () => {
    respond(ok({ records: [], page: 1, pageSize: 10, total: 0, totalPages: 0 }))

    await fetchLearningRecords(20001, { page: 1, pageSize: 10, recordType: 'COMPLETE' })
    expect(lastConfig?.url).toBe('/learning/courses/20001/records')
    expect(lastConfig?.params).toEqual({ page: 1, pageSize: 10, recordType: 'COMPLETE' })

    await fetchLearningRecords(20001, { page: 3, pageSize: 5 })
    expect(lastConfig?.params).toEqual({ page: 3, pageSize: 5 })
  })

  it('继续学习：GET /learning/continue；无记录时 data 为 null', async () => {
    respond(ok(null))

    const item = await fetchContinueLearning()

    expect(lastConfig?.url).toBe('/learning/continue')
    expect(lastConfig?.method).toBe('get')
    expect(item).toBeNull()
  })

  it('学习概览：GET /courses/{courseId}/learning/overview（P1）', async () => {
    respond(
      ok({
        courseId: 20001,
        learnerCount: 128,
        completedLearnerCount: 32,
        completionRatePercent: 25,
        averageProgressPercent: 58,
        last7dActiveLearnerCount: 41
      })
    )

    const overview = await fetchCourseLearningOverview(20001)

    expect(lastConfig?.url).toBe('/courses/20001/learning/overview')
    expect(lastConfig?.method).toBe('get')
    expect(overview.completionRatePercent).toBe(25)
    expect(overview.last7dActiveLearnerCount).toBe(41)
  })

  it('3003 未开通 → ApiError（HTTP 403），文案可展示并保留 traceId', async () => {
    fail(403, { code: 3003, message: '请先购买/开通该课程', data: null, traceId: 'trace-3003' })

    const error = (await fetchLearningCourseDetail(20001).catch((caught) => caught)) as ApiError

    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(3003)
    expect(error.httpStatus).toBe(403)
    expect(error.isLearningNotEntitled).toBe(true)
    expect(error.message).toBe('请先购买/开通该课程')
    expect(error.traceId).toBe('trace-3003')
  })

  it('429 限流 → 保留 Retry-After 秒数并给出明确文案', async () => {
    fail(
      429,
      { code: 6001, message: '限流', data: null, traceId: 'trace-429' },
      { 'retry-after': '42' }
    )

    const error = (await reportChapterProgress(20001, 30003, { progressPercent: 60 }).catch(
      (caught) => caught
    )) as ApiError

    expect(error.code).toBe(6001)
    expect(error.retryAfter).toBe(42)
    expect(error.message).toContain('42 秒后重试')
  })
})

describe('M1.8 教师端学生学习进度 / 已开通文档', () => {
  it('学生学习进度：GET /courses/{id}/learning/students，page/pageSize；ALL 不传 status', async () => {
    respond(
      ok({
        records: [
          {
            userId: 10001,
            nickname: '小明',
            status: 'IN_PROGRESS',
            progressPercent: 40,
            completedChapters: 1,
            totalChapters: 5,
            lastStudiedAt: '2026-12-01T10:05:00+08:00',
            enrolledAt: '2026-11-30T09:00:00+08:00'
          }
        ],
        page: 1,
        pageSize: 10,
        total: 1,
        totalPages: 1
      })
    )

    const page = await fetchCourseStudentProgress(20001, { page: 1, pageSize: 10, status: 'ALL' })
    expect(lastConfig?.url).toBe('/courses/20001/learning/students')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ page: 1, pageSize: 10 })
    expect(page.records[0].nickname).toBe('小明')
    expect(page.records[0].completedChapters).toBe(1)

    await fetchCourseStudentProgress(20001, { page: 2, pageSize: 20, status: 'COMPLETED' })
    expect(lastConfig?.params).toEqual({ page: 2, pageSize: 20, status: 'COMPLETED' })
  })

  it('已开通课程文档：GET /learning/courses/{id}/documents 返回全部（含非试看）', async () => {
    respond(
      ok([
        {
          documentId: 70001,
          fileId: 90002,
          title: '课程大纲（试看）',
          url: 'https://oss.example.com/syllabus.pdf',
          contentType: 'application/pdf',
          sizeBytes: 2048,
          sortOrder: 0,
          freePreview: true
        },
        {
          documentId: 70002,
          fileId: 90003,
          title: '第 1 章讲义',
          url: 'https://oss.example.com/chapter1.pdf',
          contentType: 'application/pdf',
          sizeBytes: 4096,
          sortOrder: 1,
          freePreview: false
        }
      ])
    )

    const documents = await fetchLearningCourseDocuments(20001)

    expect(lastConfig?.url).toBe('/learning/courses/20001/documents')
    expect(lastConfig?.method).toBe('get')
    expect(documents).toHaveLength(2)
    expect(documents[1].freePreview).toBe(false)
  })

  it('3003 未开通文档 → ApiError(403/3003)', async () => {
    fail(403, { code: 3003, message: '请先购买/开通该课程', data: null, traceId: 'trace-3003' })

    const error = (await fetchLearningCourseDocuments(20001).catch((caught) => caught)) as ApiError

    expect(error.code).toBe(3003)
    expect(error.isLearningNotEntitled).toBe(true)
  })
})
