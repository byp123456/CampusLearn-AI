import type { Role } from '@/api/types'
import { ADMIN_ROLES } from '@/config/roles'

/**
 * 侧边菜单项（F6–F9：学生端 + 管理端；M3 T3.10 新增「AI 运营」折叠组）。
 *
 * 仅体验层：菜单按角色隐藏只是减少误点，真正权限由路由守卫与服务端 403 裁决（FE-mvp §10）。
 */
export interface MenuItem {
  key: string
  label: string
  /** 目标路由；缺省表示后续阶段实现，菜单项禁用；有 `children` 的父项仅用于分组 */
  to?: string
  /** 允许的角色；缺省表示所有角色可见 */
  roles?: Role[]
  /** 阶段标记（如 M2），用于展示「即将开放」 */
  stage?: string
  disabled?: boolean
  /** 可折叠子菜单；父项无 `to`，按角色过滤后为空则整组隐藏 */
  children?: MenuItem[]
}

/** AI 运营（质量台/FAQ）允许的角色：契约 §9 为 OPERATOR/ADMIN（TEACHER 不可见）。 */
const AI_OPS_ROLES: Role[] = ['OPERATOR', 'ADMIN']

export const MENU_ITEMS: readonly MenuItem[] = [
  { key: 'courses', label: '课程中心', to: '/courses' },
  {
    key: 'learning',
    label: '我的学习',
    to: '/learning',
    roles: ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN']
  },
  { key: 'orders', label: '我的订单', to: '/orders', roles: ['STUDENT', 'ADMIN'] },
  {
    key: 'ai',
    label: 'AI 答疑',
    to: '/ai',
    roles: ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN']
  },
  { key: 'admin-courses', label: '课程管理', to: '/admin/courses', roles: ADMIN_ROLES },
  { key: 'admin-users', label: '用户管理', to: '/admin/users', roles: ['ADMIN'] },
  { key: 'admin-orders', label: '订单管理', to: '/admin/orders', roles: ['ADMIN'] },
  { key: 'admin-audit', label: '审计日志', to: '/admin/audit', roles: ['ADMIN'] },
  {
    key: 'admin-ai',
    label: 'AI 运营',
    roles: AI_OPS_ROLES,
    children: [
      { key: 'admin-ai-quality', label: 'AI 质量台', to: '/admin/ai/quality', roles: AI_OPS_ROLES },
      { key: 'admin-ai-faq', label: 'FAQ 管理', to: '/admin/ai/faq', roles: AI_OPS_ROLES }
    ]
  }
]

/**
 * 按角色过滤菜单（仅体验层；真正权限以后端 403 为准）。
 *
 * 折叠组同时过滤子项；子项全部不可见时整组隐藏（如 ADMIN 之外的角色看不到用户管理）。
 */
export function menuItemsForRole(role: Role): MenuItem[] {
  return MENU_ITEMS.filter((item) => !item.roles || item.roles.includes(role))
    .map((item) =>
      item.children
        ? {
            ...item,
            children: item.children.filter((child) => !child.roles || child.roles.includes(role))
          }
        : item
    )
    .filter((item) => !item.children || item.children.length > 0)
}

/** 当前路径对应的菜单项目标（最长前缀匹配，供 `el-menu` 高亮；含折叠组子项）。 */
export function activeMenuKey(path: string): string {
  let matched = ''
  const visit = (items: readonly MenuItem[]): void => {
    for (const item of items) {
      if (item.to && (path === item.to || path.startsWith(`${item.to}/`)) && item.to.length > matched.length) {
        matched = item.to
      }
      if (item.children) {
        visit(item.children)
      }
    }
  }
  visit(MENU_ITEMS)
  return matched || path
}
