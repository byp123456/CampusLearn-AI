import { afterEach, describe, expect, it } from 'vitest'
import type { AxiosProgressEvent, InternalAxiosRequestConfig } from 'axios'

import { uploadFile } from './file'
import { http } from './http'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

const FILE_VO = {
  fileId: 90001,
  fileKey: '2026/12/01/avatar.png',
  url: 'https://oss.example.com/avatar.png',
  originalName: 'avatar.png',
  contentType: 'image/png',
  sizeBytes: 5,
  bizType: 'AVATAR'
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

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('文件上传 API（M1.6）', () => {
  it('POST /files：multipart 字段 file + bizType，返回 FileVO', async () => {
    respond(FILE_VO)
    const file = new File(['hello'], 'avatar.png', { type: 'image/png' })

    const result = await uploadFile(file, 'AVATAR')

    expect(lastConfig?.url).toBe('/files')
    expect(lastConfig?.method).toBe('post')
    expect(lastConfig?.data).toBeInstanceOf(FormData)

    const form = lastConfig?.data as FormData
    expect((form.get('file') as File).name).toBe('avatar.png')
    expect(form.get('bizType')).toBe('AVATAR')
    expect(result).toEqual(FILE_VO)
  })

  it('课程文档 bizType=COURSE_DOC，使用独立上传超时（60s）', async () => {
    respond({ ...FILE_VO, fileId: 90002, bizType: 'COURSE_DOC', originalName: 'syllabus.pdf' })
    const file = new File(['pdf'], 'syllabus.pdf', { type: 'application/pdf' })

    const result = await uploadFile(file, 'COURSE_DOC')

    const form = lastConfig?.data as FormData
    expect(form.get('bizType')).toBe('COURSE_DOC')
    expect(lastConfig?.timeout).toBe(60_000)
    expect(result.fileId).toBe(90002)
  })

  it('onProgress 按 loaded/total 计算百分比', async () => {
    const percents: number[] = []
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      config.onUploadProgress?.({ loaded: 50, total: 100, bytes: 50 } as AxiosProgressEvent)
      return {
        data: { code: 0, message: 'OK', data: FILE_VO, traceId: 'trace-ok' },
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }

    await uploadFile(new File(['x'], 'avatar.png'), 'AVATAR', {
      onProgress: (percent) => percents.push(percent)
    })

    expect(percents).toEqual([50])
  })
})
