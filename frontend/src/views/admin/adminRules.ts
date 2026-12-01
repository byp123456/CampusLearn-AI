import type {
  AdminUserRoleRequest,
  AssignableRole,
  RefundRequest,
  Role,
  UserStatus,
  UserStatusUpdateRequest
} from '@/api/types'
import { ASSIGNABLE_ROLES } from '@/api/types'
import { ROLE_LABELS } from '@/config/courseOptions'
import { yuanToCent } from '@/utils/money'

/**
 * 管理端高风险操作规则（F9/M1.6）：冻结/解冻/注销、退款、修改用户角色。
 *
 * 契约：`PATCH /admin/users/{id}/status` 与 `POST /admin/orders/{id}/refund`
 * 均要求 `confirm=true`（后端 `@NotNull`），退款金额 1 ≤ amountCent ≤ 订单金额。
 */

export interface AdminUserStatusAction {
  key: 'freeze' | 'activate' | 'cancel'
  label: string
  target: UserStatus
  danger: boolean
  /** 需要填写原因（二次确认弹窗带输入框） */
  requireReason: boolean
  description: string
}

const FREEZE_ACTION: AdminUserStatusAction = {
  key: 'freeze',
  label: '冻结',
  target: 'FROZEN',
  danger: true,
  requireReason: true,
  description: '冻结后立即吊销该用户全部会话，无法登录'
}

const ACTIVATE_ACTION: AdminUserStatusAction = {
  key: 'activate',
  label: '解冻',
  target: 'ACTIVE',
  danger: false,
  requireReason: false,
  description: '恢复账号登录与学习权限'
}

const CANCEL_ACTION: AdminUserStatusAction = {
  key: 'cancel',
  label: '注销',
  target: 'CANCELLED',
  danger: true,
  requireReason: true,
  description: '注销为终态，不可恢复；将吊销全部会话'
}

/**
 * 按用户当前状态给出可执行动作（§3.6 用户状态机）。
 *
 * `isSelf` 为 true 时不允许自我操作（避免管理员把自己冻结/注销后无人可管）。
 */
export function userStatusActions(
  status: UserStatus | string | null | undefined,
  options: { isSelf?: boolean } = {}
): AdminUserStatusAction[] {
  if (options.isSelf) {
    return []
  }
  switch (status) {
    case 'ACTIVE':
      return [FREEZE_ACTION, CANCEL_ACTION]
    case 'FROZEN':
      return [ACTIVATE_ACTION, CANCEL_ACTION]
    default:
      // CANCELLED 为终态；未知状态不提供动作。
      return []
  }
}

export interface UserStatusConfirmSpec {
  title: string
  message: string
  confirmText: string
  requireReason: boolean
  danger: boolean
}

/** 二次确认弹窗文案（含目标用户与后果说明）。 */
export function userStatusConfirmSpec(
  action: AdminUserStatusAction,
  user: { userId: number; nickname?: string; username?: string }
): UserStatusConfirmSpec {
  const who = user.nickname || user.username || `#${user.userId}`
  const messageByKey: Record<AdminUserStatusAction['key'], string> = {
    freeze: `确认冻结用户「${who}」（ID ${user.userId}）？冻结后该用户将立即被强制下线且无法登录。`,
    activate: `确认解冻用户「${who}」（ID ${user.userId}）？解冻后该用户可正常登录。`,
    cancel: `确认注销用户「${who}」（ID ${user.userId}）？注销为终态，不可恢复。`
  }
  return {
    title: `${action.label}确认`,
    message: messageByKey[action.key],
    confirmText: action.danger ? `确认${action.label}` : action.label,
    requireReason: action.requireReason,
    danger: action.danger
  }
}

/** 组装用户状态变更请求：`confirm` 恒为 true（二次确认后才会调用）。 */
export function buildUserStatusRequest(
  action: AdminUserStatusAction,
  reason: string
): UserStatusUpdateRequest {
  const trimmed = (reason ?? '').trim()
  return {
    status: action.target,
    reason: trimmed ? trimmed.slice(0, 200) : undefined,
    confirm: true
  }
}

/** 退款金额校验：正整数分、1 ≤ 金额 ≤ 订单金额。 */
export function refundAmountIssue(amountYuan: string, maxAmountCent: number): string | null {
  const raw = (amountYuan ?? '').trim()
  if (!raw) {
    return '请填写退款金额'
  }
  const cent = yuanToCent(raw)
  if (cent === null) {
    return '退款金额格式不正确（最多两位小数）'
  }
  if (cent < 1) {
    return '退款金额至少为 ¥0.01'
  }
  if (!Number.isFinite(maxAmountCent) || maxAmountCent < 1) {
    return '订单金额非法，无法退款'
  }
  if (cent > maxAmountCent) {
    return '退款金额不能超过订单金额'
  }
  return null
}

/** 退款原因校验（≤200，与契约一致）。 */
export function refundReasonIssue(reason: string): string | null {
  return (reason ?? '').trim().length > 200 ? '退款原因不能超过 200 字' : null
}

/** 组装退款请求；非法输入返回 null（调用方应先展示校验提示）。 */
export function buildRefundRequest(
  amountYuan: string,
  reason: string,
  maxAmountCent: number
): RefundRequest | null {
  if (refundAmountIssue(amountYuan, maxAmountCent) !== null) {
    return null
  }
  if (refundReasonIssue(reason) !== null) {
    return null
  }
  const amountCent = yuanToCent(amountYuan)
  if (amountCent === null) {
    return null
  }
  const trimmed = (reason ?? '').trim()
  return {
    amountCent,
    reason: trimmed ? trimmed : undefined,
    confirm: true
  }
}

// ---------------------------------------------------------------------------
// 修改用户角色（M1.6 `PATCH /admin/users/{userId}/role`）
// ---------------------------------------------------------------------------

/** 可授予角色下拉项（GUEST/INTERNAL 不可通过管理端授予）。 */
export const ASSIGNABLE_ROLE_OPTIONS: ReadonlyArray<{ value: AssignableRole; label: string }> =
  ASSIGNABLE_ROLES.map((role) => ({ value: role, label: ROLE_LABELS[role] }))

/** 管理员不能修改自己的角色（后端 403/2002）。 */
export function canChangeUserRole(userId: number, currentUserId: number | null | undefined): boolean {
  return typeof currentUserId !== 'number' || userId !== currentUserId
}

/** 目标角色与当前角色相同时无需调用接口（后端幂等返回 200，但不写审计）。 */
export function roleChangeIssue(currentRole: Role, targetRole: AssignableRole): string | null {
  if (currentRole === targetRole) {
    return '目标角色与当前角色相同，无需修改'
  }
  return null
}

/** 组装角色修改请求：`confirm` 恒为 true（弹窗二次确认后才会调用），原因 ≤200。 */
export function buildUserRoleRequest(
  role: AssignableRole,
  reason: string
): AdminUserRoleRequest {
  const trimmed = (reason ?? '').trim()
  return {
    role,
    reason: trimmed ? trimmed.slice(0, 200) : undefined,
    confirm: true
  }
}
