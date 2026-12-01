import type { FormItemRule, FormRules } from 'element-plus'

import { isApiError, ErrorCodes } from '@/api/errors'
import type { FieldErrorItem, UpdateProfileRequest, UserProfile } from '@/api/types'
import {
  INTEREST_TAG_MAX_COUNT,
  INTEREST_TAG_MAX_LENGTH,
  MAJOR_MAX_LENGTH,
  NICKNAME_MAX_LENGTH,
  normalizeInterestTags,
  USERNAME_MAX_LENGTH,
  validateEmail,
  validateInterestTags,
  validatePassword,
  validateUsername
} from '@/views/auth/authRules'

/**
 * 个人资料表单规则与请求构造（M1.6 `PUT /api/v1/users/me`）。
 *
 * 契约要点：
 * - 修改 `username` / `email` / `newPassword` 时必须提供 `currentPassword`（否则 2001）；
 * - 后端返回的 `email` 为脱敏值（`al***@example.com`），不能回填到可编辑输入框；
 *   邮箱输入留空表示「不修改」；
 * - `version` 仅在服务端返回时携带（当前 `UserVO` 未返回，乐观锁冲突由 5001 兜底）；
 * - 修改密码成功后服务端吊销全部会话，页面必须清理本地会话并跳转登录页。
 */

export const AVATAR_URL_MAX_LENGTH = 512

export interface ProfileFormState {
  nickname: string
  username: string
  /** 留空表示不修改（脱敏邮箱不可回填） */
  email: string
  major: string
  interestTags: string[]
  avatarUrl: string
}

export interface ProfilePasswordFormState {
  currentPassword: string
  newPassword: string
  confirmPassword: string
}

export const PASSWORD_MIN_LENGTH = 8
export const PASSWORD_MAX_LENGTH = 64

/** 资料 → 表单：邮箱留空、标签归一（去重、去空白）。 */
export function createProfileForm(profile: UserProfile): ProfileFormState {
  return {
    nickname: profile.nickname ?? '',
    username: profile.username ?? '',
    email: '',
    major: profile.major ?? '',
    interestTags: normalizeInterestTags(profile.interestTags ?? []),
    avatarUrl: profile.avatarUrl ?? ''
  }
}

export function createProfilePasswordForm(): ProfilePasswordFormState {
  return { currentPassword: '', newPassword: '', confirmPassword: '' }
}

function tagKey(tags: readonly string[]): string {
  return normalizeInterestTags(tags)
    .map((tag) => tag.toLowerCase())
    .join('\u0000')
}

/** 用户名/邮箱是否发生变化（决定是否需要当前密码）。 */
export function profileNeedsCurrentPassword(form: ProfileFormState, profile: UserProfile): boolean {
  const usernameChanged = form.username.trim() !== (profile.username ?? '')
  const emailChanged = form.email.trim().length > 0
  return usernameChanged || emailChanged
}

/** 是否存在需要提交的修改（无修改时页面提示而不是发空请求）。 */
export function profileHasChanges(form: ProfileFormState, profile: UserProfile): boolean {
  return (
    form.nickname.trim() !== (profile.nickname ?? '') ||
    form.username.trim() !== (profile.username ?? '') ||
    form.email.trim().length > 0 ||
    form.major.trim() !== (profile.major ?? '') ||
    tagKey(form.interestTags) !== tagKey(profile.interestTags ?? []) ||
    form.avatarUrl.trim() !== (profile.avatarUrl ?? '')
  )
}

/** 资料表单校验（提交前统一调用），返回全部问题。 */
export function profileFormIssues(form: ProfileFormState): string[] {
  const issues: string[] = []

  const nickname = form.nickname.trim()
  if (!nickname) {
    issues.push('请填写昵称')
  } else if (nickname.length > NICKNAME_MAX_LENGTH) {
    issues.push(`昵称长度不能超过 ${NICKNAME_MAX_LENGTH} 个字符`)
  }

  const usernameIssue = validateUsername(form.username)
  if (usernameIssue) {
    issues.push(usernameIssue)
  }

  if (form.email.trim()) {
    const emailIssue = validateEmail(form.email)
    if (emailIssue) {
      issues.push(emailIssue)
    }
  }

  if (form.major.trim().length > MAJOR_MAX_LENGTH) {
    issues.push(`专业长度不能超过 ${MAJOR_MAX_LENGTH} 个字符`)
  }

  const tags = normalizeInterestTags(form.interestTags)
  if (tags.length > INTEREST_TAG_MAX_COUNT) {
    issues.push(`兴趣标签最多 ${INTEREST_TAG_MAX_COUNT} 个`)
  }
  if (tags.some((tag) => tag.length > INTEREST_TAG_MAX_LENGTH)) {
    issues.push(`单个兴趣标签不能超过 ${INTEREST_TAG_MAX_LENGTH} 个字符`)
  }

  if (form.avatarUrl.trim().length > AVATAR_URL_MAX_LENGTH) {
    issues.push(`头像地址不能超过 ${AVATAR_URL_MAX_LENGTH} 个字符`)
  }

  return issues
}

/**
 * 构造资料更新请求（仅提交发生变化的字段）。
 *
 * @returns 无修改、或缺少当前密码时返回 null（调用方负责提示）
 */
export function buildProfileUpdateRequest(
  form: ProfileFormState,
  profile: UserProfile,
  currentPassword = ''
): UpdateProfileRequest | null {
  if (!profileHasChanges(form, profile)) {
    return null
  }
  const needsPassword = profileNeedsCurrentPassword(form, profile)
  if (needsPassword && !currentPassword) {
    return null
  }

  const request: UpdateProfileRequest = {}
  const nickname = form.nickname.trim()
  if (nickname !== (profile.nickname ?? '')) {
    request.nickname = nickname
  }
  const username = form.username.trim()
  if (username !== (profile.username ?? '')) {
    request.username = username
  }
  const email = form.email.trim()
  if (email) {
    request.email = email
  }
  const major = form.major.trim()
  if (major !== (profile.major ?? '')) {
    request.major = major
  }
  if (tagKey(form.interestTags) !== tagKey(profile.interestTags ?? [])) {
    request.interestTags = normalizeInterestTags(form.interestTags)
  }
  const avatarUrl = form.avatarUrl.trim()
  if (avatarUrl !== (profile.avatarUrl ?? '')) {
    request.avatarUrl = avatarUrl
  }
  if (needsPassword) {
    request.currentPassword = currentPassword
  }
  if (typeof profile.version === 'number') {
    request.version = profile.version
  }
  return request
}

/** 密码修改表单校验。 */
export function passwordFormIssues(form: ProfilePasswordFormState): string[] {
  const issues: string[] = []
  if (!form.currentPassword) {
    issues.push('请输入当前密码')
  }
  if (!form.newPassword) {
    issues.push('请输入新密码')
  } else {
    const passwordIssue = validatePassword(form.newPassword)
    if (passwordIssue) {
      issues.push(passwordIssue)
    } else if (form.newPassword === form.currentPassword) {
      issues.push('新密码不能与当前密码相同')
    }
  }
  if (!form.confirmPassword) {
    issues.push('请再次输入新密码')
  } else if (form.confirmPassword !== form.newPassword) {
    issues.push('两次输入的新密码不一致')
  }
  return issues
}

/** 构造密码修改请求；校验不通过返回 null。 */
export function buildPasswordUpdateRequest(
  form: ProfilePasswordFormState
): UpdateProfileRequest | null {
  if (passwordFormIssues(form).length > 0) {
    return null
  }
  return {
    currentPassword: form.currentPassword,
    newPassword: form.newPassword
  }
}

export interface ProfileErrorInfo {
  text: string
  traceId: string
  fieldErrors: FieldErrorItem[]
}

/**
 * 统一错误文案：2001 当前密码错误、4001 用户名/邮箱重复、1001 参数校验。
 */
export function describeProfileError(error: unknown): ProfileErrorInfo {
  if (!isApiError(error)) {
    return { text: '保存失败，请稍后重试', traceId: '', fieldErrors: [] }
  }
  const fieldErrors = error.errors ?? []
  const traceId = error.traceId ?? ''
  switch (error.code) {
    case ErrorCodes.UNAUTHORIZED:
      return { text: '当前密码错误，请重新输入', traceId, fieldErrors }
    case ErrorCodes.DUPLICATE_REQUEST:
      return { text: '用户名或邮箱已被占用，请更换后重试', traceId, fieldErrors }
    case ErrorCodes.PARAM_INVALID:
      return {
        text: error.detailText ? `${error.message}（${error.detailText}）` : error.message,
        traceId,
        fieldErrors
      }
    case ErrorCodes.FORBIDDEN:
      return { text: '无权限修改该资料', traceId, fieldErrors }
    case ErrorCodes.BUSINESS_RULE_VIOLATION:
      return { text: '资料已被修改，请刷新页面后重试', traceId, fieldErrors }
    default:
      return { text: error.message, traceId, fieldErrors }
  }
}

// ---------------------------------------------------------------------------
// Element Plus 表单规则（与纯函数同源约束）
// ---------------------------------------------------------------------------

function ruleFrom(
  validator: (value: unknown) => string | null,
  trigger: 'blur' | 'change' = 'blur'
): FormItemRule {
  return {
    trigger,
    validator: (_rule, value, callback) => {
      const message = validator(value)
      if (message) {
        callback(new Error(message))
        return
      }
      callback()
    }
  }
}

export const PROFILE_FORM_RULES: FormRules = {
  nickname: [
    { required: true, message: '请填写昵称', trigger: 'blur' },
    { max: NICKNAME_MAX_LENGTH, message: `昵称长度不能超过 ${NICKNAME_MAX_LENGTH} 个字符`, trigger: 'blur' }
  ],
  username: [ruleFrom(validateUsername)],
  email: [
    ruleFrom((value) => {
      if (typeof value !== 'string' || !value.trim()) {
        return null
      }
      return validateEmail(value)
    })
  ],
  major: [{ max: MAJOR_MAX_LENGTH, message: `专业长度不能超过 ${MAJOR_MAX_LENGTH} 个字符`, trigger: 'blur' }],
  interestTags: [ruleFrom(validateInterestTags, 'change')]
}

/** 密码修改规则：确认密码需要读取新密码，故用 getter 注入。 */
export function createPasswordRules(getNewPassword: () => string): FormRules {
  return {
    currentPassword: [{ required: true, message: '请输入当前密码', trigger: 'blur' }],
    newPassword: [ruleFrom(validatePassword)],
    confirmPassword: [
      ruleFrom((value) => {
        if (typeof value !== 'string' || !value) {
          return '请再次输入新密码'
        }
        if (value !== getNewPassword()) {
          return '两次输入的新密码不一致'
        }
        return null
      })
    ]
  }
}

/** 用户名输入框长度提示（与后端规则一致）。 */
export const PROFILE_USERNAME_HINT = `4–${USERNAME_MAX_LENGTH} 位字母/数字/下划线`
