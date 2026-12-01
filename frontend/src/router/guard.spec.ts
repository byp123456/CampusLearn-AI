import { describe, expect, it } from 'vitest'

import type { Role } from '@/api/types'
import { resolveRouteAccess, type GuardAuthState } from './guard'

const guest: GuardAuthState = { isAuthenticated: false, role: 'GUEST' }
const student: GuardAuthState = { isAuthenticated: true, role: 'STUDENT' }

function auth(role: Role, isAuthenticated = true): GuardAuthState {
  return { isAuthenticated, role }
}

describe('路由守卫角色矩阵', () => {
  it('游客访问公开课程页放行', () => {
    expect(resolveRouteAccess({ fullPath: '/courses', meta: {} }, guest)).toBe(true)
    expect(resolveRouteAccess({ fullPath: '/courses/20001', meta: {} }, guest)).toBe(true)
  })

  it('游客访问受保护页面 → 登录页并携带 redirect', () => {
    expect(
      resolveRouteAccess({ fullPath: '/admin', meta: { requiresAuth: true, roles: ['ADMIN'] } }, guest)
    ).toEqual({ path: '/login', query: { redirect: '/admin' } })
  })

  it('redirect 保留完整路径（含 query）', () => {
    expect(
      resolveRouteAccess(
        { fullPath: '/admin?tab=users', meta: { requiresAuth: true } },
        guest
      )
    ).toEqual({ path: '/login', query: { redirect: '/admin?tab=users' } })
  })

  it('学生访问管理端 → /403', () => {
    expect(
      resolveRouteAccess(
        { fullPath: '/admin', meta: { requiresAuth: true, roles: ['TEACHER', 'OPERATOR', 'ADMIN'] } },
        student
      )
    ).toEqual({ path: '/403' })
  })

  it('教师/运营/管理员可进入管理端', () => {
    for (const role of ['TEACHER', 'OPERATOR', 'ADMIN'] as const) {
      expect(
        resolveRouteAccess(
          { fullPath: '/admin', meta: { requiresAuth: true, roles: ['TEACHER', 'OPERATOR', 'ADMIN'] } },
          auth(role)
        )
      ).toBe(true)
    }
  })

  it('无角色要求的受保护页面：登录后放行', () => {
    expect(resolveRouteAccess({ fullPath: '/orders', meta: { requiresAuth: true } }, student)).toBe(true)
  })

  it('已登录访问登录/注册页 → 按角色落位', () => {
    expect(
      resolveRouteAccess({ fullPath: '/login', meta: { guestOnly: true } }, student)
    ).toEqual({ path: '/courses' })
    expect(
      resolveRouteAccess({ fullPath: '/login', meta: { guestOnly: true } }, auth('ADMIN'))
    ).toEqual({ path: '/admin' })
  })

  it('游客访问登录页放行', () => {
    expect(resolveRouteAccess({ fullPath: '/login', meta: { guestOnly: true } }, guest)).toBe(true)
  })

  it('过期/无效会话视为游客（isAuthenticated=false 时不会落位）', () => {
    expect(
      resolveRouteAccess({ fullPath: '/login', meta: { guestOnly: true } }, auth('GUEST', false))
    ).toBe(true)
  })
})
