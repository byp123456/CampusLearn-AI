import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { addCourseDocument, deleteCourseDocument, fetchCourseDocuments } from './courseDocuments'
import { http } from './http'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

const DOCUMENT = {
  documentId: 70001,
  fileId: 90002,
  title: '课程大纲',
  url: 'https://oss.example.com/syllabus.pdf',
  contentType: 'application/pdf',
  sizeBytes: 2048,
  sortOrder: 0
}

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

function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('课程预览文档 API（M1.6）', () => {
  it('列表：GET /courses/{id}/documents（公开）', async () => {
    respond([DOCUMENT])
    const documents = await fetchCourseDocuments(20001)

    expect(lastConfig?.url).toBe('/courses/20001/documents')
    expect(lastConfig?.method).toBe('get')
    expect(documents).toEqual([DOCUMENT])
  })

  it('新增：POST /courses/{id}/documents，body 为 fileId/title/sortOrder/freePreview', async () => {
    respond({ ...DOCUMENT, freePreview: true })
    const created = await addCourseDocument(20001, {
      fileId: 90002,
      title: '课程大纲',
      sortOrder: 2,
      freePreview: true
    })

    expect(lastConfig?.url).toBe('/courses/20001/documents')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({
      fileId: 90002,
      title: '课程大纲',
      sortOrder: 2,
      freePreview: true
    })
    expect(created.documentId).toBe(70001)
    expect(created.freePreview).toBe(true)
  })

  it('删除：DELETE /courses/{id}/documents/{documentId}', async () => {
    respond(null)
    await deleteCourseDocument(20001, 70001)

    expect(lastConfig?.url).toBe('/courses/20001/documents/70001')
    expect(lastConfig?.method).toBe('delete')
  })
})
