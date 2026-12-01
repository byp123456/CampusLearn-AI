import { beforeEach, describe, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

import { ApiError, ErrorCodes } from '@/api/errors'
import { AUTH_STORAGE_KEY, saveSession, type AuthSession } from '@/utils/token'
import { useAuthStore } from './auth'

const apiMocks = vi.hoisted(() => ({
  login: vi.fn(),
  logout: vi.fn(),
  fetchCurrentUser: vi.fn()
}))

vi.mock('@/api/auth', () => ({
  login: apiMocks.login,
  logout: apiMocks.logout,
  register: vi.fn()
}))

vi.mock('@/api/user', () => ({
  fetchCurrentUser: apiMocks.fetchCurrentUser,
  updateCurrentUser: vi.fn()
}))

const seededSession: AuthSession = {
  token: 'persisted-token',
  expiresAt: Date.now() + 7_200_000,
  user: { userId: 10001, nickname: 'Alice', role: 'STUDENT' }
}

beforeEach(() => {
  setActivePinia(createPinia())
  window.localStorage.clear()
  vi.clearAllMocks()
})

describe('auth store：登录 / 登出 / 会话恢复', () => {
  it('登录成功写入 state 与 localStorage', async () => {
    apiMocks.login.mockResolvedValue({
      token: 'token-abc',
      expiresIn: 7200,
      user: { userId: 10001, nickname: 'Alice', role: 'STUDENT' }
    })

    const store = useAuthStore()
    await store.login({ account: 'alice', password: 'Passw0rd' })

    expect(store.isAuthenticated).toBe(true)
    expect(store.token).toBe('token-abc')
    expect(store.role).toBe('STUDENT')
    expect(store.displayName).toBe('Alice')

    const stored = JSON.parse(window.localStorage.getItem(AUTH_STORAGE_KEY) ?? '{}') as AuthSession
    expect(stored.token).toBe('token-abc')
    expect(stored.user).toEqual({ userId: 10001, nickname: 'Alice', role: 'STUDENT' })
    expect(stored.expiresAt).toBeGreaterThan(Date.now())
  })

  it('登录失败（2001）不写入本地会话', async () => {
    apiMocks.login.mockRejectedValue(
      new ApiError({ code: ErrorCodes.UNAUTHORIZED, message: '账号或密码错误' })
    )

    const store = useAuthStore()
    await expect(store.login({ account: 'alice', password: 'wrong' })).rejects.toBeInstanceOf(ApiError)
    expect(store.isAuthenticated).toBe(false)
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('启动时恢复持久化会话', () => {
    saveSession(seededSession)
    const store = useAuthStore()
    expect(store.isAuthenticated).toBe(true)
    expect(store.role).toBe('STUDENT')
  })

  it('登出清理本地会话，即使退出接口失败', async () => {
    saveSession(seededSession)
    apiMocks.logout.mockRejectedValue(new Error('network down'))

    const store = useAuthStore()
    await store.logout()

    expect(store.session).toBeNull()
    expect(store.isAuthenticated).toBe(false)
    expect(store.role).toBe('GUEST')
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('未登录时登出不调用服务端接口', async () => {
    const store = useAuthStore()
    await store.logout()
    expect(apiMocks.logout).not.toHaveBeenCalled()
    expect(store.isAuthenticated).toBe(false)
  })

  it('syncSession 清理已过期会话', () => {
    saveSession({ ...seededSession, expiresAt: Date.now() - 1_000 })
    const store = useAuthStore()
    // 构造后首次读取即已清理；模拟运行期过期
    saveSession({ ...seededSession, expiresAt: Date.now() - 1_000 })
    store.syncSession()
    expect(store.isAuthenticated).toBe(false)
    expect(window.localStorage.getItem(AUTH_STORAGE_KEY)).toBeNull()
  })

  it('refreshProfile 回填昵称与角色', async () => {
    saveSession(seededSession)
    apiMocks.fetchCurrentUser.mockResolvedValue({
      userId: 10001,
      username: 'alice2026',
      nickname: 'Alice 老师',
      role: 'TEACHER',
      status: 'ACTIVE'
    })

    const store = useAuthStore()
    await store.refreshProfile()

    expect(store.user?.nickname).toBe('Alice 老师')
    expect(store.role).toBe('TEACHER')
    expect(store.isAdminLike).toBe(true)

    const stored = JSON.parse(window.localStorage.getItem(AUTH_STORAGE_KEY) ?? '{}') as AuthSession
    expect(stored.user?.role).toBe('TEACHER')
  })

  it('hasAnyRole 按角色白名单判断', () => {
    saveSession(seededSession)
    const store = useAuthStore()
    expect(store.hasAnyRole(['STUDENT'])).toBe(true)
    expect(store.hasAnyRole(['ADMIN'])).toBe(false)
    expect(store.hasAnyRole([])).toBe(true)
    expect(store.isAdminLike).toBe(false)
  })
})
