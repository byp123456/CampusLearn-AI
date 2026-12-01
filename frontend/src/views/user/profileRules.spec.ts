import { describe, expect, it } from 'vitest'

import { ApiError, ErrorCodes } from '@/api/errors'
import type { UserProfile } from '@/api/types'
import {
  buildPasswordUpdateRequest,
  buildProfileUpdateRequest,
  createProfileForm,
  createProfilePasswordForm,
  describeProfileError,
  passwordFormIssues,
  profileFormIssues,
  profileHasChanges,
  profileNeedsCurrentPassword
} from './profileRules'

const PROFILE: UserProfile = {
  userId: 10001,
  username: 'alice2026',
  nickname: 'Alice',
  avatarUrl: null,
  email: 'al***@example.com',
  phone: '138****5678',
  role: 'STUDENT',
  major: '计算机科学与技术',
  interestTags: ['java', 'ai'],
  status: 'ACTIVE',
  updatedAt: '2026-11-30T10:00:00+08:00'
}

describe('个人资料表单（M1.6 / §3.5）', () => {
  it('回填表单：脱敏邮箱留空、标签归一、头像为空字符串', () => {
    const form = createProfileForm({
      ...PROFILE,
      avatarUrl: null,
      interestTags: [' Java ', 'AI', 'java', '']
    })

    expect(form.email).toBe('')
    expect(form.nickname).toBe('Alice')
    expect(form.username).toBe('alice2026')
    expect(form.interestTags).toEqual(['Java', 'AI'])
    expect(form.avatarUrl).toBe('')
  })

  it('昵称必填且 ≤32，用户名/邮箱/专业/标签镜像后端规则', () => {
    const form = createProfileForm(PROFILE)
    expect(profileFormIssues(form)).toEqual([])

    expect(profileFormIssues({ ...form, nickname: '  ' })).toContain('请填写昵称')
    expect(profileFormIssues({ ...form, nickname: 'x'.repeat(33) })).toContain('昵称长度不能超过 32 个字符')
    expect(profileFormIssues({ ...form, username: 'ab' })[0]).toContain('用户名长度应为 4–32')
    expect(profileFormIssues({ ...form, username: 'bad-name' })).toContain('用户名只能包含字母、数字和下划线')
    expect(profileFormIssues({ ...form, email: 'not-an-email' })).toContain('邮箱格式不正确')
    expect(profileFormIssues({ ...form, major: 'x'.repeat(65) })[0]).toContain('专业长度不能超过 64')
    expect(
      profileFormIssues({ ...form, interestTags: Array.from({ length: 11 }, (_, index) => `t${index}`) })
    ).toContain('兴趣标签最多 10 个')
    expect(profileFormIssues({ ...form, interestTags: ['x'.repeat(17)] })).toContain(
      '单个兴趣标签不能超过 16 个字符'
    )
  })

  it('修改用户名或填写邮箱时需要当前密码', () => {
    const form = createProfileForm(PROFILE)
    expect(profileNeedsCurrentPassword(form, PROFILE)).toBe(false)

    form.username = 'alice2027'
    expect(profileNeedsCurrentPassword(form, PROFILE)).toBe(true)

    form.username = PROFILE.username
    form.email = 'alice@example.com'
    expect(profileNeedsCurrentPassword(form, PROFILE)).toBe(true)
  })

  it('仅提交变化字段；无修改/缺当前密码返回 null', () => {
    const form = createProfileForm(PROFILE)
    expect(profileHasChanges(form, PROFILE)).toBe(false)
    expect(buildProfileUpdateRequest(form, PROFILE)).toBeNull()

    form.nickname = ' Alice 2 '
    expect(buildProfileUpdateRequest(form, PROFILE)).toEqual({ nickname: 'Alice 2' })

    form.username = 'alice2027'
    expect(buildProfileUpdateRequest(form, PROFILE)).toBeNull()
    expect(buildProfileUpdateRequest(form, PROFILE, 'OldPass1')).toEqual({
      nickname: 'Alice 2',
      username: 'alice2027',
      currentPassword: 'OldPass1'
    })

    form.email = 'alice@example.com'
    const request = buildProfileUpdateRequest(form, PROFILE, 'OldPass1')
    expect(request?.email).toBe('alice@example.com')
    expect(request?.currentPassword).toBe('OldPass1')
    expect(request).not.toHaveProperty('major')
  })

  it('头像/专业/标签变化不要求密码，且携带服务端 version', () => {
    const form = createProfileForm({ ...PROFILE, version: 7 })
    form.avatarUrl = 'https://oss.example.com/avatar.png'
    form.major = '软件工程'
    form.interestTags = ['Java', 'AI', 'database']

    const request = buildProfileUpdateRequest(form, { ...PROFILE, version: 7 })
    expect(request).toEqual({
      major: '软件工程',
      interestTags: ['Java', 'AI', 'database'],
      avatarUrl: 'https://oss.example.com/avatar.png',
      version: 7
    })
  })
})

describe('密码修改表单（M1.6）', () => {
  it('校验当前密码、新密码复杂度、与当前密码不同、两次一致', () => {
    const form = createProfilePasswordForm()
    expect(passwordFormIssues(form)).toEqual(['请输入当前密码', '请输入新密码', '请再次输入新密码'])

    expect(
      passwordFormIssues({
        currentPassword: 'OldPass1',
        newPassword: 'shortpass',
        confirmPassword: 'shortpass'
      })
    ).toContain('密码需包含大写字母')

    expect(
      passwordFormIssues({
        currentPassword: 'OldPass1',
        newPassword: 'OldPass1',
        confirmPassword: 'OldPass1'
      })
    ).toContain('新密码不能与当前密码相同')

    expect(
      passwordFormIssues({
        currentPassword: 'OldPass1',
        newPassword: 'NewPass1',
        confirmPassword: 'NewPass2'
      })
    ).toContain('两次输入的新密码不一致')
  })

  it('合法输入构造 currentPassword/newPassword 请求', () => {
    const form = {
      currentPassword: 'OldPass1',
      newPassword: 'NewPass1',
      confirmPassword: 'NewPass1'
    }
    expect(passwordFormIssues(form)).toEqual([])
    expect(buildPasswordUpdateRequest(form)).toEqual({
      currentPassword: 'OldPass1',
      newPassword: 'NewPass1'
    })
  })
})

describe('资料错误文案映射（2001 / 4001 / 1001）', () => {
  it('当前密码错误 / 重复 / 参数校验 / 冲突', () => {
    expect(
      describeProfileError(new ApiError({ code: ErrorCodes.UNAUTHORIZED, message: '当前密码错误' })).text
    ).toBe('当前密码错误，请重新输入')

    expect(
      describeProfileError(new ApiError({ code: ErrorCodes.DUPLICATE_REQUEST, message: '用户名已存在' })).text
    ).toBe('用户名或邮箱已被占用，请更换后重试')

    const invalid = describeProfileError(
      new ApiError({
        code: ErrorCodes.PARAM_INVALID,
        message: '参数校验失败',
        errors: [{ field: 'email', reason: '邮箱格式非法' }]
      })
    )
    expect(invalid.text).toContain('email: 邮箱格式非法')
    expect(invalid.fieldErrors).toHaveLength(1)

    expect(
      describeProfileError(
        new ApiError({ code: ErrorCodes.BUSINESS_RULE_VIOLATION, message: '资料已被修改', traceId: 't-1' })
      )
    ).toEqual({ text: '资料已被修改，请刷新页面后重试', traceId: 't-1', fieldErrors: [] })

    expect(describeProfileError(new Error('boom')).text).toBe('保存失败，请稍后重试')
  })
})
