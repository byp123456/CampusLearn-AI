import { describe, expect, it } from 'vitest'

import {
  ASSIGNABLE_ROLE_OPTIONS,
  buildRefundRequest,
  buildUserRoleRequest,
  buildUserStatusRequest,
  canChangeUserRole,
  refundAmountIssue,
  refundReasonIssue,
  roleChangeIssue,
  userStatusActions,
  userStatusConfirmSpec
} from './adminRules'

describe('管理端用户状态动作（F9 / §3.6）', () => {
  it('ACTIVE 可冻结/注销，FROZEN 可解冻/注销，CANCELLED 为终态', () => {
    expect(userStatusActions('ACTIVE').map((item) => item.key)).toEqual(['freeze', 'cancel'])
    expect(userStatusActions('FROZEN').map((item) => item.key)).toEqual(['activate', 'cancel'])
    expect(userStatusActions('CANCELLED')).toEqual([])
    expect(userStatusActions(undefined)).toEqual([])
  })

  it('不允许操作自己的账号', () => {
    expect(userStatusActions('ACTIVE', { isSelf: true })).toEqual([])
  })

  it('冻结/注销为危险操作，需要填写原因', () => {
    const freeze = userStatusActions('ACTIVE')[0]
    expect(freeze.target).toBe('FROZEN')
    expect(freeze.danger).toBe(true)
    expect(freeze.requireReason).toBe(true)
    const cancel = userStatusActions('ACTIVE')[1]
    expect(cancel.target).toBe('CANCELLED')
    expect(cancel.requireReason).toBe(true)
    expect(userStatusActions('FROZEN')[0].requireReason).toBe(false)
  })

  it('二次确认文案包含用户标识与后果', () => {
    const freeze = userStatusActions('ACTIVE')[0]
    const spec = userStatusConfirmSpec(freeze, { userId: 10002, nickname: 'Alice' })
    expect(spec.title).toBe('冻结确认')
    expect(spec.message).toContain('Alice')
    expect(spec.message).toContain('10002')
    expect(spec.requireReason).toBe(true)
    expect(spec.danger).toBe(true)

    const activate = userStatusActions('FROZEN')[0]
    const activateSpec = userStatusConfirmSpec(activate, { userId: 10003, username: 'bob' })
    expect(activateSpec.message).toContain('bob')
    expect(activateSpec.requireReason).toBe(false)
  })

  it('请求恒带 confirm=true 且原因去空白、超长截断 200', () => {
    const freeze = userStatusActions('ACTIVE')[0]
    expect(buildUserStatusRequest(freeze, ' 违规内容 ')).toEqual({
      status: 'FROZEN',
      reason: '违规内容',
      confirm: true
    })
    expect(buildUserStatusRequest(freeze, '   ')).toEqual({
      status: 'FROZEN',
      reason: undefined,
      confirm: true
    })
    const long = buildUserStatusRequest(freeze, 'x'.repeat(260))
    expect(long.reason).toHaveLength(200)
  })
})

describe('管理端退款校验（§5.6）', () => {  it('金额格式、最小 0.01、不得超过订单金额', () => {
    expect(refundAmountIssue('', 9900)).toBe('请填写退款金额')
    expect(refundAmountIssue('1.234', 9900)).toContain('格式')
    expect(refundAmountIssue('0', 9900)).toContain('至少')
    expect(refundAmountIssue('0.001', 9900)).toContain('格式')
    expect(refundAmountIssue('100', 9900)).toBe('退款金额不能超过订单金额')
    expect(refundAmountIssue('99', 9900)).toBeNull()
    expect(refundAmountIssue('99', 0)).toContain('订单金额非法')
  })

  it('原因不超过 200 字', () => {
    expect(refundReasonIssue('x'.repeat(200))).toBeNull()
    expect(refundReasonIssue('x'.repeat(201))).toContain('200')
  })

  it('组装退款请求：金额分、confirm=true、非法输入返回 null', () => {
    expect(buildRefundRequest('99', '  课程重复购买 ', 9900)).toEqual({
      amountCent: 9900,
      reason: '课程重复购买',
      confirm: true
    })
    expect(buildRefundRequest('99', '   ', 9900)).toEqual({
      amountCent: 9900,
      reason: undefined,
      confirm: true
    })
    expect(buildRefundRequest('100', '', 9900)).toBeNull()
    expect(buildRefundRequest('99', 'x'.repeat(201), 9900)).toBeNull()
  })
})

describe('管理端角色修改（M1.6 / §10.1）', () => {
  it('只能授予 STUDENT/TEACHER/OPERATOR/ADMIN 四种角色', () => {
    expect(ASSIGNABLE_ROLE_OPTIONS.map((item) => item.value)).toEqual([
      'STUDENT',
      'TEACHER',
      'OPERATOR',
      'ADMIN'
    ])
    expect(ASSIGNABLE_ROLE_OPTIONS.map((item) => item.label)).toEqual([
      '学生',
      '教师',
      '运营',
      '管理员'
    ])
  })

  it('不能修改自己的角色，其他用户允许', () => {
    expect(canChangeUserRole(10001, 10001)).toBe(false)
    expect(canChangeUserRole(10002, 10001)).toBe(true)
    expect(canChangeUserRole(10002, null)).toBe(true)
  })

  it('同角色无需修改，跨角色允许', () => {
    expect(roleChangeIssue('STUDENT', 'STUDENT')).toContain('无需修改')
    expect(roleChangeIssue('STUDENT', 'TEACHER')).toBeNull()
  })

  it('请求恒带 confirm=true，原因去空白并截断 200', () => {
    expect(buildUserRoleRequest('TEACHER', ' 教研室任命 ')).toEqual({
      role: 'TEACHER',
      reason: '教研室任命',
      confirm: true
    })
    expect(buildUserRoleRequest('ADMIN', '   ')).toEqual({
      role: 'ADMIN',
      reason: undefined,
      confirm: true
    })
    expect(buildUserRoleRequest('OPERATOR', 'x'.repeat(260)).reason).toHaveLength(200)
  })
})
