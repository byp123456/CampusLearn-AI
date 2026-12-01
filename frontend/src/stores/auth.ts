import { computed, ref } from 'vue'
import { defineStore } from 'pinia'

import { login as loginApi, logout as logoutApi } from '@/api/auth'
import type { LoginRequest, LoginResult, Role, UserProfile } from '@/api/types'
import { fetchCurrentUser } from '@/api/user'
import { ADMIN_ROLES } from '@/config/roles'
import {
  clearSession as clearStoredSession,
  computeExpiresAt,
  readSession,
  saveSession,
  type AuthSession,
  type StoredUser
} from '@/utils/token'

/**
 * 鉴权状态（D-FE-03：token 持久化到 localStorage）。
 *
 * 安全边界：本 store 只做体验层判断，权限最终由服务端 401/403 裁决（FE-mvp §10）。
 */
export const useAuthStore = defineStore('auth', () => {
  const session = ref<AuthSession | null>(readSession())

  const token = computed(() => session.value?.token ?? null)
  const user = computed(() => session.value?.user ?? null)
  const role = computed<Role>(() => session.value?.user?.role ?? 'GUEST')
  const isAuthenticated = computed(() => Boolean(session.value?.token))
  const isAdminLike = computed(() => ADMIN_ROLES.includes(role.value))
  const displayName = computed(() => session.value?.user?.nickname || '未登录')

  function persist(next: AuthSession): void {
    saveSession(next)
    session.value = next
  }

  function toStoredUser(user: Pick<StoredUser, 'userId' | 'nickname' | 'role'>): StoredUser {
    return { userId: user.userId, nickname: user.nickname, role: user.role }
  }

  /** 从 localStorage 重新同步（顺带清理已过期会话），路由守卫每次导航前调用。 */
  function syncSession(): void {
    session.value = readSession()
  }

  async function login(payload: LoginRequest): Promise<LoginResult> {
    const result = await loginApi(payload)
    persist({
      token: result.token,
      expiresAt: computeExpiresAt(result.expiresIn),
      user: toStoredUser(result.user)
    })
    return result
  }

  /**
   * 退出：即使服务端退出接口失败（会话已失效/网络异常），也必须清理本地会话。
   */
  async function logout(): Promise<void> {
    const hadSession = session.value !== null
    try {
      if (hadSession) {
        await logoutApi()
      }
    } catch {
      // 本地登出不能被服务端错误阻塞；不记录敏感信息。
    } finally {
      clear()
    }
  }

  function clear(): void {
    clearStoredSession()
    session.value = null
  }

  /**
   * 用服务端返回的最新资料回填会话展示信息（昵称/角色）。
   *
   * 资料保存后直接调用，避免再发一次 `GET /users/me`；
   * token 与过期时间保持不变（角色变更由服务端吊销会话，下一次请求会 401）。
   */
  function applyProfile(profile: Pick<UserProfile, 'userId' | 'nickname' | 'role'>): void {
    const current = session.value
    if (!current) {
      return
    }
    persist({
      ...current,
      user: toStoredUser({ userId: profile.userId, nickname: profile.nickname, role: profile.role })
    })
  }

  /** 拉取当前用户资料并回填昵称/角色（刷新后恢复展示）。 */
  async function refreshProfile(): Promise<UserProfile> {
    const profile = await fetchCurrentUser()
    applyProfile(profile)
    return profile
  }

  function hasAnyRole(roles: readonly Role[]): boolean {
    return roles.length === 0 || roles.includes(role.value)
  }

  return {
    session,
    token,
    user,
    role,
    displayName,
    isAuthenticated,
    isAdminLike,
    syncSession,
    login,
    logout,
    clear,
    applyProfile,
    refreshProfile,
    hasAnyRole
  }
})
