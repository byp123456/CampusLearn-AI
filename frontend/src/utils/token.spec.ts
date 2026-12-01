import { beforeEach, describe, expect, it } from 'vitest'

import {
  AUTH_STORAGE_KEY,
  clearSession,
  computeExpiresAt,
  getToken,
  readSession,
  saveSession,
  type AuthSession
} from './token'

const validSession: AuthSession = {
  token: 'opaque-token-1',
  expiresAt: Date.now() + 60_000,
  user: { userId: 10001, nickname: 'Alice', role: 'STUDENT' }
}

beforeEach(() => {
  window.localStorage.clear()
})

describe('token / 会话本地存储（D-FE-03）', () => {
  it('保存后可按原结构读取', () => {
    saveSession(validSession)
    expect(readSession()).toEqual(validSession)
    expect(getToken()).toBe('opaque-token-1')
  })

  it('过期会话读取时被清除', () => {
    saveSession({ ...validSession, expiresAt: Date.now() - 1 })
    expect(readSession()).toBeNull()
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('无 expiresAt 时视为不过期（以服务端 401 为准）', () => {
    saveSession({ ...validSession, expiresAt: null })
    expect(readSession()?.token).toBe('opaque-token-1')
  })

  it('非法 JSON / 缺少 token 时清除并返回 null', () => {
    window.localStorage.setItem(AUTH_STORAGE_KEY, '{not-json')
    expect(readSession()).toBeNull()
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()

    window.localStorage.setItem(AUTH_STORAGE_KEY, JSON.stringify({ token: '', user: validSession.user }))
    expect(readSession()).toBeNull()
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('用户结构非法时保留 token、丢弃 user', () => {
    saveSession({ ...validSession, user: { userId: 1, nickname: 'A', role: 'SUPERADMIN' } as never })
    expect(readSession()?.token).toBe('opaque-token-1')
    expect(readSession()?.user).toBeNull()
  })

  it('clearSession 清空存储', () => {
    saveSession(validSession)
    clearSession()
    expect(getToken()).toBeNull()
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('computeExpiresAt 由 expiresIn 秒推算毫秒时间戳', () => {
    expect(computeExpiresAt(7200, 1_000)).toBe(1_000 + 7_200_000)
    expect(computeExpiresAt(0, 1_000)).toBeNull()
    expect(computeExpiresAt(-1, 1_000)).toBeNull()
    expect(computeExpiresAt(Number.NaN, 1_000)).toBeNull()
  })
})
