import { describe, expect, it } from 'vitest'
import type { RouteRecordRaw } from 'vue-router'

import type { Role } from '@/api/types'
import { resolveRouteAccess } from './guard'
import { routes } from './routes'

function childRoutes(): RouteRecordRaw[] {
  const root = routes.find((route) => route.path === '/')
  return root?.children ?? []
}

function routeByName(name: string): RouteRecordRaw | undefined {
  return childRoutes().find((route) => route.name === name)
}

describe('路由角色声明（F6–F9 / AC-FE-09）', () => {
  it('下单与订单页需要登录，且所有登录角色均可购买（D-L-17）', () => {
    for (const name of ['checkout', 'orders', 'order-detail']) {
      const route = routeByName(name)
      expect(route, `${name} 路由缺失`).toBeTruthy()
      expect(route?.meta?.requiresAuth).toBe(true)
      expect(route?.meta?.roles).toEqual(['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN'])
    }
  })

  it('管理端课程路由允许 TEACHER/OPERATOR/ADMIN', () => {
    for (const name of [
      'admin-courses',
      'admin-course-new',
      'admin-course-edit',
      'admin-course-students'
    ]) {
      const route = routeByName(name)
      expect(route, `${name} 路由缺失`).toBeTruthy()
      expect(route?.meta?.requiresAuth).toBe(true)
      expect(route?.meta?.roles).toEqual(['TEACHER', 'OPERATOR', 'ADMIN'])
    }
  })

  it('学生学习进度路由（M1.8）：/admin/courses/:courseId/students', () => {
    const route = routeByName('admin-course-students')
    expect(route?.path).toBe('admin/courses/:courseId/students')
    expect(route?.meta?.title).toBe('学生学习进度')
    expect(route?.component).toBeTruthy()
  })

  it('用户/订单/审计仅 ADMIN', () => {
    for (const name of ['admin-users', 'admin-orders', 'admin-audit']) {
      const route = routeByName(name)
      expect(route, `${name} 路由缺失`).toBeTruthy()
      expect(route?.meta?.requiresAuth).toBe(true)
      expect(route?.meta?.roles).toEqual(['ADMIN'])
    }
  })

  it('/admin 已替换为课程管理落位', () => {
    const admin = childRoutes().find((route) => route.path === 'admin')
    expect(admin?.redirect).toBe('/admin/courses')
  })

  it('/ai 已接入真实答疑页（M2 T2.13）：需要登录、角色齐全、组件懒加载', async () => {
    const ai = routeByName('ai')
    expect(ai?.path).toBe('ai')
    expect(ai?.meta?.requiresAuth).toBe(true)
    expect(ai?.meta?.roles).toEqual(['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN'])
    expect(ai?.meta?.title).toBe('AI 答疑')
    expect(typeof ai?.component).toBe('function')

    const loader = ai?.component as () => Promise<{ default: { __name?: string; name?: string } }>
    const componentModule = await loader()
    expect(componentModule.default.__name ?? componentModule.default.name).toBe('AiChatView')
  })

  it('公开课程路由不要求登录（游客可浏览）', () => {
    expect(routeByName('courses')?.meta?.requiresAuth).toBeUndefined()
    expect(routeByName('course-detail')?.meta?.requiresAuth).toBeUndefined()
  })

  it('个人资料页需要登录，且不限制角色（M1.6）', () => {
    const route = routeByName('profile')
    expect(route, 'profile 路由缺失').toBeTruthy()
    expect(route?.path).toBe('me')
    expect(route?.meta?.requiresAuth).toBe(true)
    expect(route?.meta?.roles).toBeUndefined()
  })

  it('学习模块路由需要登录，且本人可见角色为 STUDENT/TEACHER/OPERATOR/ADMIN（M1.7）', () => {
    for (const name of ['learning', 'learning-detail']) {
      const route = routeByName(name)
      expect(route, `${name} 路由缺失`).toBeTruthy()
      expect(route?.meta?.requiresAuth).toBe(true)
      expect(route?.meta?.roles).toEqual(['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN'])
    }
    expect(routeByName('learning')?.path).toBe('learning')
    expect(routeByName('learning-detail')?.path).toBe('learning/:courseId')
  })
})

describe('AI 运营路由（M3 T3.10：质量台 / FAQ）', () => {
  function auth(role: Role, isAuthenticated = true) {
    return { isAuthenticated, role }
  }

  it('/admin/ai/quality、/admin/ai/faq：需要登录、仅 OPERATOR/ADMIN、懒加载组件', async () => {
    const cases = [
      {
        name: 'admin-ai-quality',
        path: 'admin/ai/quality',
        title: 'AI 质量台',
        componentName: 'AdminAiQualityView'
      },
      { name: 'admin-ai-faq', path: 'admin/ai/faq', title: 'FAQ 管理', componentName: 'AdminAiFaqView' }
    ]

    for (const item of cases) {
      const route = routeByName(item.name)
      expect(route, `${item.name} 路由缺失`).toBeTruthy()
      expect(route?.path).toBe(item.path)
      expect(route?.meta?.requiresAuth).toBe(true)
      expect(route?.meta?.roles).toEqual(['OPERATOR', 'ADMIN'])
      expect(route?.meta?.title).toBe(item.title)
      expect(typeof route?.component).toBe('function')

      const loader = route?.component as () => Promise<{
        default: { __name?: string; name?: string }
      }>
      const componentModule = await loader()
      expect(componentModule.default.__name ?? componentModule.default.name).toBe(item.componentName)
    }
  })

  it('权限矩阵：OPERATOR/ADMIN 放行；STUDENT/TEACHER/GUEST 被拒', () => {
    for (const name of ['admin-ai-quality', 'admin-ai-faq']) {
      const route = routeByName(name)
      const meta = route?.meta ?? {}
      const fullPath = `/${route?.path ?? ''}`

      for (const role of ['OPERATOR', 'ADMIN'] as const) {
        expect(resolveRouteAccess({ fullPath, meta }, auth(role)), `${role} 应可访问 ${fullPath}`).toBe(true)
      }
      for (const role of ['STUDENT', 'TEACHER'] as const) {
        expect(resolveRouteAccess({ fullPath, meta }, auth(role))).toEqual({ path: '/403' })
      }
      expect(resolveRouteAccess({ fullPath, meta }, auth('GUEST', false))).toEqual({
        path: '/login',
        query: { redirect: fullPath }
      })
    }
  })
})

