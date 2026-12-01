import { describe, expect, it } from 'vitest'

import { activeMenuKey, MENU_ITEMS, menuItemsForRole } from './menu'

describe('主布局侧边菜单按角色显示（F6–F9）', () => {
  it('游客只看到课程中心', () => {
    expect(menuItemsForRole('GUEST').map((item) => item.key)).toEqual(['courses'])
  })

  it('学生看到课程/订单/AI 占位', () => {
    expect(menuItemsForRole('STUDENT').map((item) => item.key)).toEqual(['courses', 'orders', 'ai'])
  })

  it('教师/运营看到课程管理，但看不到用户/订单/审计（ADMIN 专属）', () => {
    for (const role of ['TEACHER', 'OPERATOR'] as const) {
      expect(menuItemsForRole(role).map((item) => item.key)).toEqual(['courses', 'ai', 'admin-courses'])
    }
  })

  it('管理员看到完整管理端菜单', () => {
    expect(menuItemsForRole('ADMIN').map((item) => item.key)).toEqual([
      'courses',
      'orders',
      'ai',
      'admin-courses',
      'admin-users',
      'admin-orders',
      'admin-audit'
    ])
  })

  it('所有菜单项目标均为真实路由（无禁用占位）', () => {
    for (const item of MENU_ITEMS) {
      expect(item.to, `${item.key} 缺少目标路由`).toBeTruthy()
      expect(item.disabled).not.toBe(true)
    }
  })
})

describe('菜单高亮匹配（最长前缀）', () => {
  it('子路径归属父菜单', () => {
    expect(activeMenuKey('/courses')).toBe('/courses')
    expect(activeMenuKey('/courses/20001')).toBe('/courses')
    expect(activeMenuKey('/orders')).toBe('/orders')
    expect(activeMenuKey('/orders/50001')).toBe('/orders')
  })

  it('管理端路径精确匹配到对应菜单', () => {
    expect(activeMenuKey('/admin/courses')).toBe('/admin/courses')
    expect(activeMenuKey('/admin/courses/new')).toBe('/admin/courses')
    expect(activeMenuKey('/admin/courses/1/edit')).toBe('/admin/courses')
    expect(activeMenuKey('/admin/users')).toBe('/admin/users')
    expect(activeMenuKey('/admin/orders')).toBe('/admin/orders')
    expect(activeMenuKey('/admin/audit')).toBe('/admin/audit')
  })

  it('未匹配路径原样返回', () => {
    expect(activeMenuKey('/unknown')).toBe('/unknown')
  })
})
