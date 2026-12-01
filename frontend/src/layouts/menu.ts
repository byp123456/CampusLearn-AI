import type { Role } from '@/api/types'
import { ADMIN_ROLES } from '@/config/roles'

/**
 * 侧边菜单项（F6–F9：学生端 + 管理端）。
 *
 * 仅体验层：菜单按角色隐藏只是减少误点，真正权限由路由守卫与服务端 403 裁决（FE-mvp §10）。
 */
export interface MenuItem {
  key: string
  label: string
  /** 目标路由；缺省表示后续阶段实现，菜单项禁用 */
  to?: string
  /** 允许的角色；缺省表示所有角色可见 */
  roles?: Role[]
  /** 阶段标记（如 M2），用于展示「即将开放」 */
  stage?: string
  disabled?: boolean
}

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
    roles: ['STUDENT', 'TEACHER', 'OPERATOR', 'ADMIN'],
    stage: 'M2'
  },
  { key: 'admin-courses', label: '课程管理', to: '/admin/courses', roles: ADMIN_ROLES },
  { key: 'admin-users', label: '用户管理', to: '/admin/users', roles: ['ADMIN'] },
  { key: 'admin-orders', label: '订单管理', to: '/admin/orders', roles: ['ADMIN'] },
  { key: 'admin-audit', label: '审计日志', to: '/admin/audit', roles: ['ADMIN'] }
]

/** 按角色过滤菜单（仅体验层；真正权限以后端 403 为准）。 */
export function menuItemsForRole(role: Role): MenuItem[] {
  return MENU_ITEMS.filter((item) => !item.roles || item.roles.includes(role))
}

/** 当前路径对应的菜单项目标（最长前缀匹配，供 `el-menu` 高亮）。 */
export function activeMenuKey(path: string): string {
  let matched: MenuItem | null = null
  for (const item of MENU_ITEMS) {
    if (!item.to) {
      continue
    }
    if (path === item.to || path.startsWith(`${item.to}/`)) {
      if (!matched || (matched.to?.length ?? 0) < item.to.length) {
        matched = item
      }
    }
  }
  return matched?.to ?? path
}
