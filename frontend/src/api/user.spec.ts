import { afterEach, describe, expect, it } from 'vitest'
import type { InternalAxiosRequestConfig } from 'axios'

import { http } from './http'
import { fetchCurrentUser, updateCurrentUser } from './user'

const originalAdapter = http.defaults.adapter
let lastConfig: InternalAxiosRequestConfig | null = null

const PROFILE = {
  userId: 10001,
  username: 'alice2026',
  nickname: 'Alice',
  avatarUrl: null,
  email: 'al***@example.com',
  phone: '138****5678',
  role: 'STUDENT',
  major: '计算机科学与技术',
  interestTags: ['java', 'ai'],
  status: 'ACTIVE',
  updatedAt: '2026-11-30T10:00:00+08:00'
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

describe('个人资料 API（§3.4/§3.5，M1.6 扩展字段）', () => {
  it('GET /users/me 返回脱敏用户 VO', async () => {
    respond(PROFILE)
    const profile = await fetchCurrentUser()

    expect(lastConfig?.url).toBe('/users/me')
    expect(lastConfig?.method).toBe('get')
    expect(profile.email).toBe('al***@example.com')
  })

  it('PUT /users/me 完整传递用户名/邮箱/密码修改字段', async () => {
    respond(PROFILE)
    await updateCurrentUser({
      nickname: 'Alice',
      username: 'alice2027',
      email: 'alice@example.com',
      currentPassword: 'OldPass1',
      newPassword: 'NewPass1',
      major: '软件工程',
      interestTags: ['java'],
      avatarUrl: 'https://oss.example.com/a.png'
    })

    expect(lastConfig?.url).toBe('/users/me')
    expect(lastConfig?.method).toBe('put')
    expect(bodyOf(lastConfig)).toEqual({
      nickname: 'Alice',
      username: 'alice2027',
      email: 'alice@example.com',
      currentPassword: 'OldPass1',
      newPassword: 'NewPass1',
      major: '软件工程',
      interestTags: ['java'],
      avatarUrl: 'https://oss.example.com/a.png'
    })
  })
})
