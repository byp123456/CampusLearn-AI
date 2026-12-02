import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import {
  createChapter,
  deleteChapter,
  fetchManagedChapters,
  reorderChapters,
  updateChapter
} from './courseChapters'
import {
  ApiError,
  CHAPTER_FORCE_DELETE_MESSAGE,
  isChapterForceDeleteRequired
} from './errors'
import { http } from './http'

/**
 * M1.8 章节管理 API 测试：请求形状（路径/方法/query/body）与 422/5001 删除二次确认判定。
 * 契约来源：`CourseChapterController` + `docs/openapi/v1.yaml`（`/courses/{courseId}/chapters/**`）。
 */

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

const CHAPTER = {
  chapterId: 30001,
  title: '第 1 章 环境准备',
  sortOrder: 1,
  videoUrl: 'https://oss.example.com/course/ch1.mp4',
  freePreview: true,
  deleted: false,
  deletedAt: null
}

function ok<T>(data: T) {
  return { code: 0, message: 'OK', data, traceId: 'trace-ok' }
}

function respond(body: unknown, status = 200): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return { data: body, status, statusText: 'OK', headers: {}, config }
  }
}

function fail(status: number, body: unknown): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    throw Object.assign(new Error('Request failed'), {
      isAxiosError: true,
      config,
      response: { status, statusText: '', data: body, headers: {}, config }
    })
  }
}

function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('章节管理 API（M1.8）', () => {
  it('列表：GET /courses/{id}/chapters/manage?includeDeleted=false', async () => {
    respond(ok([CHAPTER]))

    const chapters = await fetchManagedChapters(20001)

    expect(lastConfig?.url).toBe('/courses/20001/chapters/manage')
    expect(lastConfig?.method).toBe('get')
    expect(lastConfig?.params).toEqual({ includeDeleted: false })
    expect(chapters[0].freePreview).toBe(true)
    expect(chapters[0].videoUrl).toBe('https://oss.example.com/course/ch1.mp4')
  })

  it('列表：includeDeleted=true 用于只读查看软删除章节', async () => {
    respond(ok([{ ...CHAPTER, deleted: true, deletedAt: '2026-12-01T10:00:00+08:00' }]))

    await fetchManagedChapters(20001, true)

    expect(lastConfig?.params).toEqual({ includeDeleted: true })
  })

  it('新增：POST /courses/{id}/chapters，body 为 title/sortOrder/videoUrl/freePreview', async () => {
    respond(ok(CHAPTER))

    const created = await createChapter(20001, {
      title: '第 1 章 环境准备',
      sortOrder: 1,
      videoUrl: 'https://oss.example.com/course/ch1.mp4',
      freePreview: true
    })

    expect(lastConfig?.url).toBe('/courses/20001/chapters')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({
      title: '第 1 章 环境准备',
      sortOrder: 1,
      videoUrl: 'https://oss.example.com/course/ch1.mp4',
      freePreview: true
    })
    expect(created.chapterId).toBe(30001)
  })

  it('更新：PUT /courses/{id}/chapters/{chapterId}', async () => {
    respond(ok({ ...CHAPTER, title: '第 1 章 环境准备（更新）' }))

    await updateChapter(20001, 30001, { title: '第 1 章 环境准备（更新）', freePreview: false })

    expect(lastConfig?.url).toBe('/courses/20001/chapters/30001')
    expect(lastConfig?.method).toBe('put')
    expect(bodyOf(lastConfig)).toEqual({ title: '第 1 章 环境准备（更新）', freePreview: false })
  })

  it('排序：PATCH /courses/{id}/chapters/order，body 为全量 chapterIds', async () => {
    respond(ok(null))

    await reorderChapters(20001, [30003, 30001, 30002])

    expect(lastConfig?.url).toBe('/courses/20001/chapters/order')
    expect(lastConfig?.method).toBe('patch')
    expect(bodyOf(lastConfig)).toEqual({ chapterIds: [30003, 30001, 30002] })
  })

  it('删除：DELETE ?force=false / force=true（软删除，二次确认后重试）', async () => {
    respond(ok(null))

    await deleteChapter(20001, 30001)
    expect(lastConfig?.url).toBe('/courses/20001/chapters/30001')
    expect(lastConfig?.method).toBe('delete')
    expect(lastConfig?.params).toEqual({ force: false })

    await deleteChapter(20001, 30001, true)
    expect(lastConfig?.params).toEqual({ force: true })
  })

  it('422/5001「需二次确认」→ isChapterForceDeleteRequired 为 true', async () => {
    fail(422, {
      code: 5001,
      message: '该课程已有 3 名学习者，删除需二次确认（force=true，软删除并保留学习进度）',
      data: null,
      traceId: 'trace-force'
    })

    const error = (await deleteChapter(20001, 30001).catch((caught) => caught)) as ApiError

    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(5001)
    expect(error.httpStatus).toBe(422)
    expect(isChapterForceDeleteRequired(error)).toBe(true)
    expect(CHAPTER_FORCE_DELETE_MESSAGE).toContain('学习进度会保留')
  })

  it('非删除确认类错误（5001 乐观锁 / 403 / 网络）不误判', async () => {
    expect(
      isChapterForceDeleteRequired(
        new ApiError({ code: 5001, message: '数据已被修改，请刷新后重试', httpStatus: 409 })
      )
    ).toBe(false)
    expect(
      isChapterForceDeleteRequired(new ApiError({ code: 2002, message: '无权限' }))
    ).toBe(false)
    expect(isChapterForceDeleteRequired(new Error('boom'))).toBe(false)
  })
})
