import { describe, expect, it } from 'vitest'

import { activeMenuKey, MENU_ITEMS, menuItemsForRole } from './menu'

describe('主布局侧边菜单按角色显示（F6–F9 / M1.7）', () => {
  it('游客只看到课程中心（学习页需登录）', () => {
    expect(menuItemsForRole('GUEST').map((item) => item.key)).toEqual(['courses'])
  })

  it('学生看到课程/我的学习/订单/AI 答疑', () => {
    expect(menuItemsForRole('STUDENT').map((item) => item.key)).toEqual([
      'courses',
      'learning',
      'orders',
      'ai'
    ])
  })

  it('教师/运营看到我的学习与课程管理，但看不到用户/订单/审计（ADMIN 专属）', () => {
    expect(menuItemsForRole('TEACHER').map((item) => item.key)).toEqual([
      'courses',
      'learning',
      'ai',
      'admin-courses'
    ])
    // M3 T3.10：OPERATOR 额外可见「AI 运营」折叠组（质量台/FAQ）
    expect(menuItemsForRole('OPERATOR').map((item) => item.key)).toEqual([
      'courses',
      'learning',
      'ai',
      'admin-courses',
      'admin-ai'
    ])
  })

  it('管理员看到完整菜单（含我的学习与 AI 运营）', () => {
    expect(menuItemsForRole('ADMIN').map((item) => item.key)).toEqual([
      'courses',
      'learning',
      'orders',
      'ai',
      'admin-courses',
      'admin-users',
      'admin-orders',
      'admin-audit',
      'admin-ai'
    ])
  })

  it('我的学习对 STUDENT/TEACHER/OPERATOR/ADMIN 本人可见，目标为 /learning（M1.7）', () => {
    for (const role of ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN'] as const) {
      const item = menuItemsForRole(role).find((entry) => entry.key === 'learning')
      expect(item, `${role} 缺少我的学习菜单`).toBeTruthy()
      expect(item?.to).toBe('/learning')
    }
  })

  it('所有可点击菜单/子菜单目标均为真实路由（折叠组父项只做分组）', () => {
    for (const item of MENU_ITEMS) {
      if (item.children) {
        expect(item.to, `${item.key} 折叠父项不应有目标路由`).toBeUndefined()
        expect(item.children.length).toBeGreaterThan(0)
        for (const child of item.children) {
          expect(child.to, `${child.key} 缺少目标路由`).toBeTruthy()
          expect(child.disabled).not.toBe(true)
        }
      } else {
        expect(item.to, `${item.key} 缺少目标路由`).toBeTruthy()
        expect(item.disabled).not.toBe(true)
      }
    }
  })
})

describe('AI 运营菜单（M3 T3.10：质量台 / FAQ）', () => {
  it('仅 OPERATOR/ADMIN 可见；含「AI 质量台」「FAQ 管理」两个子项', () => {
    for (const role of ['STUDENT', 'TEACHER'] as const) {
      expect(menuItemsForRole(role).some((item) => item.key === 'admin-ai')).toBe(false)
    }

    for (const role of ['OPERATOR', 'ADMIN'] as const) {
      const group = menuItemsForRole(role).find((item) => item.key === 'admin-ai')
      expect(group, `${role} 缺少 AI 运营菜单`).toBeTruthy()
      expect(group?.label).toBe('AI 运营')
      expect(group?.children?.map((child) => child.key)).toEqual(['admin-ai-quality', 'admin-ai-faq'])
      expect(group?.children?.map((child) => child.to)).toEqual(['/admin/ai/quality', '/admin/ai/faq'])
      expect(group?.children?.map((child) => child.label)).toEqual(['AI 质量台', 'FAQ 管理'])
    }
  })

  it('折叠子项按角色过滤：子项无权限时整组隐藏', () => {
    for (const role of ['GUEST', 'STUDENT', 'TEACHER'] as const) {
      const group = menuItemsForRole(role).find((item) => item.key === 'admin-ai')
      // 父项角色不含该角色时整组不出现；不会出现空折叠组
      if (group) {
        expect(group.children?.length ?? 0).toBeGreaterThan(0)
      } else {
        expect(group).toBeUndefined()
      }
    }
  })
})

describe('菜单高亮匹配（最长前缀）', () => {
  it('子路径归属父菜单', () => {
    expect(activeMenuKey('/courses')).toBe('/courses')
    expect(activeMenuKey('/courses/20001')).toBe('/courses')
    expect(activeMenuKey('/learning')).toBe('/learning')
    expect(activeMenuKey('/learning/20001')).toBe('/learning')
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

  it('AI 运营子菜单高亮（M3 T3.10）', () => {
    expect(activeMenuKey('/admin/ai/quality')).toBe('/admin/ai/quality')
    expect(activeMenuKey('/admin/ai/faq')).toBe('/admin/ai/faq')
  })

  it('未匹配路径原样返回', () => {
    expect(activeMenuKey('/unknown')).toBe('/unknown')
  })
})
