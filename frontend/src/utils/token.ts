import { ROLES, type Role } from '@/api/types'

/** localStorage 中的登录会话（D-FE-03：token 存 localStorage，已登记 XSS 风险）。 */
export interface StoredUser {
  userId: number
  nickname: string
  role: Role
}

export interface AuthSession {
  token: string
  /** 本地过期时间（epoch ms），由登录返回的 `expiresIn` 推算；服务端仍是最终裁决方。 */
  expiresAt: number | null
  user: StoredUser | null
}

export const AUTH_STORAGE_KEY = 'campuslearn.auth.session'

function getStorage(): Storage | null {
  try {
    if (typeof window === 'undefined' || !window.localStorage) {
      return null
    }
    return window.localStorage
  } catch {
    // 隐私模式/禁用存储时降级为内存态，不阻塞页面。
    return null
  }
}

export function isRole(value: unknown): value is Role {
  return typeof value === 'string' && (ROLES as readonly string[]).includes(value)
}

export function normalizeStoredUser(value: unknown): StoredUser | null {
  if (typeof value !== 'object' || value === null) {
    return null
  }
  const record = value as Record<string, unknown>
  if (
    typeof record.userId !== 'number' ||
    typeof record.nickname !== 'string' ||
    !isRole(record.role)
  ) {
    return null
  }
  return { userId: record.userId, nickname: record.nickname, role: record.role }
}

/**
 * 读取本地会话；过期或结构非法时清除并返回 null（路由守卫据此判断未登录）。
 */
export function readSession(now: number = Date.now()): AuthSession | null {
  const storage = getStorage()
  const raw = storage?.getItem(AUTH_STORAGE_KEY)
  if (!raw) {
    return null
  }
  try {
    const parsed = JSON.parse(raw) as Record<string, unknown> | null
    if (!parsed || typeof parsed !== 'object') {
      clearSession()
      return null
    }
    const token = typeof parsed.token === 'string' ? parsed.token : ''
    if (!token) {
      clearSession()
      return null
    }
    const expiresAt = typeof parsed.expiresAt === 'number' ? parsed.expiresAt : null
    if (expiresAt !== null && expiresAt <= now) {
      clearSession()
      return null
    }
    return { token, expiresAt, user: normalizeStoredUser(parsed.user) }
  } catch {
    clearSession()
    return null
  }
}

export function saveSession(session: AuthSession): void {
  getStorage()?.setItem(AUTH_STORAGE_KEY, JSON.stringify(session))
}

export function clearSession(): void {
  getStorage()?.removeItem(AUTH_STORAGE_KEY)
}

/** 供 Axios 请求拦截器使用；已过期会自动清空。 */
export function getToken(now: number = Date.now()): string | null {
  return readSession(now)?.token ?? null
}

/** 由登录返回的 `expiresIn`（秒）推算过期时间；非法值返回 null（不设本地过期）。 */
export function computeExpiresAt(expiresIn: number, now: number = Date.now()): number | null {
  if (!Number.isFinite(expiresIn) || expiresIn <= 0) {
    return null
  }
  return now + expiresIn * 1000
}
