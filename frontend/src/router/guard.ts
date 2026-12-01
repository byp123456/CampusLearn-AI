import type { Role } from '@/api/types'
import { landingPathForRole } from '@/config/roles'

/** 路由 meta 约定（供守卫与标题使用）。 */
export interface RouteAccessMeta {
  /** 需要登录 */
  requiresAuth?: boolean
  /** 仅游客可访问（登录/注册） */
  guestOnly?: boolean
  /** 允许的角色；未登录或角色不符 → /403 */
  roles?: Role[]
  /** 浏览器标题 */
  title?: string
}

export interface GuardAuthState {
  isAuthenticated: boolean
  role: Role
}

export interface GuardTarget {
  fullPath: string
  meta: RouteAccessMeta
}

export type GuardDecision = true | { path: string; query?: Record<string, string> }

export const LOGIN_PATH = '/login'
export const FORBIDDEN_PATH = '/403'

/**
 * 纯函数路由决策（可单测，不依赖 router 实例）：
 * 1. guestOnly 且已登录 → 按角色落位；
 * 2. requiresAuth 且未登录 → /login?redirect=<fullPath>；
 * 3. roles 不含当前角色 → /403；
 * 4. 其余放行。
 */
export function resolveRouteAccess(target: GuardTarget, auth: GuardAuthState): GuardDecision {
  const meta = target.meta

  if (meta.guestOnly && auth.isAuthenticated) {
    return { path: landingPathForRole(auth.role) }
  }

  if (meta.requiresAuth && !auth.isAuthenticated) {
    return { path: LOGIN_PATH, query: { redirect: target.fullPath } }
  }

  if (meta.roles && meta.roles.length > 0 && !meta.roles.includes(auth.role)) {
    return { path: FORBIDDEN_PATH }
  }

  return true
}
