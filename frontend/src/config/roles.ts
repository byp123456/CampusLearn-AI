import type { Role } from '@/api/types'

/** 管理端（课程/用户/订单/审计）允许的角色，见契约 §1.4、§15。 */
export const ADMIN_ROLES: Role[] = ['TEACHER', 'OPERATOR', 'ADMIN']

export function isAdminLikeRole(role: Role): boolean {
  return ADMIN_ROLES.includes(role)
}

/** 登录成功/访客访问登录页后的角色落位。 */
export function landingPathForRole(role: Role): string {
  return isAdminLikeRole(role) ? '/admin' : '/courses'
}
