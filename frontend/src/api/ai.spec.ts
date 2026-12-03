import { afterEach, describe, expect, it } from 'vitest'
import type { AxiosError, InternalAxiosRequestConfig, RawAxiosResponseHeaders } from 'axios'

import { postAiChat, AI_CHAT_TIMEOUT_MS, type AiChatResponse } from './ai'
import { ApiError, ErrorCodes, NETWORK_ERROR_CODE } from './errors'
import { http, REQUEST_TIMEOUT_MS } from './http'

/**
 * M2 AI 答疑 API 单测（`Implements.md` v1.4 §6.1）：
 * 请求形状（POST /ai/chat、stream=false）、成功字段解析、FAQ 兜底结构，
 * 以及 1001/6001/7002/网络异常到统一 {@link ApiError} 的映射。
 */

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

/** axios 在 adapter 前已把请求体序列化为 JSON 字符串。 */
function bodyOf(config: InternalAxiosRequestConfig | null): unknown {
  const data = config?.data
  return typeof data === 'string' ? JSON.parse(data) : data
}

function ok<T>(data: T, traceId = 'trace-ok'): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    return {
      data: { code: 0, message: 'OK', data, traceId },
      status: 200,
      statusText: 'OK',
      headers: {},
      config
    }
  }
}

interface ErrorResponseOptions {
  status: number
  code: number
  message: string
  traceId?: string
  headers?: RawAxiosResponseHeaders
}

/** 模拟 axios 的 HTTP 失败：adapter 必须自行 reject（与拦截器契约一致）。 */
function fail(options: ErrorResponseOptions): void {
  http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
    lastConfig = config
    const response = {
      status: options.status,
      statusText: '',
      data: { code: options.code, message: options.message, data: null, traceId: options.traceId },
      headers: options.headers ?? {},
      config
    }
    throw Object.assign(new Error(options.message), {
      isAxiosError: true,
      config,
      response
    }) as AxiosError
  }
}

const CITATION = {
  documentId: 90001,
  chunkId: 900011,
  courseId: 20001,
  title: 'Spring Boot 核心机制.pdf',
  similarity: 0.87,
  snippet: '自动配置基于条件注解按需装配 Bean。'
}

const NORMAL_RESPONSE: AiChatResponse = {
  answer: 'Spring Boot 通过 @EnableAutoConfiguration 收集候选配置类。',
  citations: [CITATION],
  confidence: 0.82,
  fallback: false,
  fallbackType: 'NONE',
  faqs: [],
  model: 'qwen-plus',
  latencyMs: 1650
}

afterEach(() => {
  http.defaults.adapter = originalAdapter
  lastConfig = null
})

describe('AI 答疑 API（M2 §6.1）', () => {
  it('正常提问：POST /ai/chat，恒以 stream=false 提交，解析 answer/citations/confidence', async () => {
    ok(NORMAL_RESPONSE, 'trace-normal')

    const response = await postAiChat({
      question: 'Spring Boot 自动配置原理？',
      courseId: 20001,
      stream: false
    })

    expect(lastConfig?.url).toBe('/ai/chat')
    expect(lastConfig?.method).toBe('post')
    expect(bodyOf(lastConfig)).toEqual({
      question: 'Spring Boot 自动配置原理？',
      courseId: 20001,
      stream: false
    })
    expect(response.answer).toContain('@EnableAutoConfiguration')
    expect(response.citations).toHaveLength(1)
    expect(response.citations[0]).toMatchObject({
      documentId: 90001,
      chunkId: 900011,
      courseId: 20001,
      title: 'Spring Boot 核心机制.pdf',
      similarity: 0.87
    })
    expect(response.confidence).toBe(0.82)
    expect(response.fallback).toBe(false)
    expect(response.fallbackType).toBe('NONE')
    expect(response.model).toBe('qwen-plus')
    expect(response.latencyMs).toBe(1650)
    // 统一响应体 traceId 合并进返回对象，供页面展示排障信息
    expect(response.traceId).toBe('trace-normal')
  })

  it('未指定课程时请求体不含 courseId（不限课程）', async () => {
    ok(NORMAL_RESPONSE)

    await postAiChat({ question: '什么是 JVM？' })

    expect(bodyOf(lastConfig)).toEqual({ question: '什么是 JVM？', stream: false })
  })

  it('单请求超时 30s：覆盖全局 15s 且 > 业务 25s（G5 MAJ-05，慢正常回答不被浏览器判超时）', async () => {
    ok(NORMAL_RESPONSE)

    await postAiChat({ question: 'Spring Boot 自动配置原理？' })

    // 单请求覆写：axios config.timeout = 30s
    expect(lastConfig?.timeout).toBe(AI_CHAT_TIMEOUT_MS)
    expect(AI_CHAT_TIMEOUT_MS).toBe(30_000)
    // 不改变全局实例默认值：其它普通 JSON 请求仍 15s
    expect(REQUEST_TIMEOUT_MS).toBe(15_000)
    expect(http.defaults.timeout).toBe(REQUEST_TIMEOUT_MS)
    // 覆盖业务单体 → ai-service read 25s（实测最长正常回答 16.235s，见 M2-review MAJ-05）
    expect(AI_CHAT_TIMEOUT_MS).toBeGreaterThan(25_000)
  })

  it('低置信 FAQ 兜底：fallback=true、citations=[]、faqs[] 完整解析', async () => {
    ok({
      answer: '未找到足够可靠的课程资料，以下是相关常见问题。',
      citations: [],
      confidence: 0.21,
      fallback: true,
      fallbackType: 'FAQ',
      faqs: [{ faqId: 7, question: '课程可以退款吗？', answer: '支付后 7 天内可申请退款。' }],
      circuitState: null,
      model: null,
      latencyMs: 120
    })

    const response = await postAiChat({ question: '退款政策是什么？', courseId: 20002 })

    expect(response.fallback).toBe(true)
    expect(response.fallbackType).toBe('FAQ')
    expect(response.citations).toEqual([])
    expect(response.confidence).toBe(0.21)
    expect(response.faqs?.[0]).toMatchObject({
      faqId: 7,
      question: '课程可以退款吗？',
      answer: '支付后 7 天内可申请退款。'
    })
    expect(response.model).toBeNull()
  })

  it('熔断降级：fallbackType=AI_BUSY，带 circuitState 与热门课程（T2.9 业务侧降级字段）', async () => {
    ok({
      answer: 'AI 服务暂时繁忙，请稍后再试。',
      citations: [],
      confidence: 0,
      fallback: true,
      fallbackType: 'AI_BUSY',
      faqs: [],
      hotCourses: [
        { courseId: 20003, title: 'Redis 缓存实战', coverUrl: null },
        { courseId: 20004, title: 'Vue 3 组件化开发', coverUrl: 'https://oss.example.com/cover.png' }
      ],
      circuitState: 'OPEN',
      model: null,
      latencyMs: 30
    })

    const response = await postAiChat({ question: '什么是指数退避？' })

    expect(response.fallbackType).toBe('AI_BUSY')
    expect(response.circuitState).toBe('OPEN')
    expect(response.hotCourses).toHaveLength(2)
    expect(response.hotCourses?.[0]).toMatchObject({ courseId: 20003, title: 'Redis 缓存实战' })
  })

  it('参数错误 1001：归一为 ApiError 并保留 traceId', async () => {
    fail({ status: 400, code: ErrorCodes.PARAM_INVALID, message: '参数校验失败：question 长度应为 1–1000', traceId: 'trace-param' })

    await expect(postAiChat({ question: '' })).rejects.toMatchObject({
      name: 'ApiError',
      code: ErrorCodes.PARAM_INVALID,
      traceId: 'trace-param'
    })
    expect(lastConfig?.url).toBe('/ai/chat')
  })

  it('限流 6001：429 + Retry-After 秒数进入 ApiError.retryAfter', async () => {
    fail({
      status: 429,
      code: ErrorCodes.RATE_LIMITED,
      message: '请求过于频繁',
      headers: { 'retry-after': '7' } as RawAxiosResponseHeaders
    })

    const error = await postAiChat({ question: '什么是事务隔离级别？' }).catch((reason: unknown) => reason)

    expect(error).toBeInstanceOf(ApiError)
    expect((error as ApiError).code).toBe(ErrorCodes.RATE_LIMITED)
    expect((error as ApiError).retryAfter).toBe(7)
    expect((error as ApiError).message).toContain('7 秒后重试')
  })

  it('AI 不可用 7002：HTTP 200 但 code 非 0 同样按失败处理', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      return {
        data: { code: ErrorCodes.AI_UNAVAILABLE, message: 'AI 服务暂不可用', data: null, traceId: 'trace-ai' },
        status: 200,
        statusText: 'OK',
        headers: {},
        config
      }
    }

    await expect(postAiChat({ question: '解释一下 CAP' })).rejects.toMatchObject({
      code: ErrorCodes.AI_UNAVAILABLE,
      traceId: 'trace-ai'
    })
  })

  it('网络异常：无 HTTP 响应 → 归一为本地网络错误码', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      throw Object.assign(new Error('Network Error'), { isAxiosError: true, config })
    }

    await expect(postAiChat({ question: '解释一下 CAP' })).rejects.toMatchObject({
      code: NETWORK_ERROR_CODE
    })
  })

  it('请求超时（Axios ECONNABORTED）：友好「请求超时」文案，不露技术细节', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      throw Object.assign(new Error('timeout of 30000ms exceeded'), {
        isAxiosError: true,
        code: 'ECONNABORTED',
        config
      }) as AxiosError
    }

    const error = (await postAiChat({ question: '解释一下 CAP' }).catch(
      (reason: unknown) => reason
    )) as ApiError

    // 超时仍请求 30s 超时预算
    expect(lastConfig?.timeout).toBe(AI_CHAT_TIMEOUT_MS)
    expect(error).toBeInstanceOf(ApiError)
    expect(error.code).toBe(NETWORK_ERROR_CODE)
    expect(error.isTimeout).toBe(true)
    expect(error.message).toBe('请求超时，请稍后重试')
    expect(error.message).not.toContain('timeout')
    expect(error.message).not.toContain('ECONNABORTED')
  })

  it('响应体缺失 traceId 时用响应头 X-Trace-Id 兜底', async () => {
    http.defaults.adapter = async (config: InternalAxiosRequestConfig) => {
      lastConfig = config
      return {
        data: { code: 0, message: 'OK', data: NORMAL_RESPONSE },
        status: 200,
        statusText: 'OK',
        headers: { 'x-trace-id': 'trace-header' } as RawAxiosResponseHeaders,
        config
      }
    }

    const response = await postAiChat({ question: '什么是 IOC？' })

    expect(response.traceId).toBe('trace-header')
  })
})
