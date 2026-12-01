import type { FormItemRule, FormRules } from 'element-plus'

/**
 * 认证表单校验规则 —— 镜像后端约束（Implements.md §3.1）：
 * - username：4–32 位，`^[a-zA-Z0-9_]+$`，唯一；
 * - password：8–64 位，含大写 + 小写 + 数字；
 * - email：邮箱格式，≤128，唯一；
 * - nickname ≤32、major ≤64；
 * - interestTags ≤10 个，每个 ≤16（后端自动去重归一）。
 *
 * 这里只做体验层校验；最终以后端 `errors[]` 为准。
 */

export const USERNAME_PATTERN = /^[a-zA-Z0-9_]+$/
export const USERNAME_MIN_LENGTH = 4
export const USERNAME_MAX_LENGTH = 32
export const PASSWORD_MIN_LENGTH = 8
export const PASSWORD_MAX_LENGTH = 64
export const EMAIL_MAX_LENGTH = 128
export const NICKNAME_MAX_LENGTH = 32
export const MAJOR_MAX_LENGTH = 64
export const INTEREST_TAG_MAX_COUNT = 10
export const INTEREST_TAG_MAX_LENGTH = 16

const EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/

/** 返回错误文案，合法返回 null。 */
export function validateUsername(value: unknown): string | null {
  const text = typeof value === 'string' ? value.trim() : ''
  if (!text) {
    return '请输入用户名'
  }
  if (text.length < USERNAME_MIN_LENGTH || text.length > USERNAME_MAX_LENGTH) {
    return `用户名长度应为 ${USERNAME_MIN_LENGTH}–${USERNAME_MAX_LENGTH} 个字符`
  }
  if (!USERNAME_PATTERN.test(text)) {
    return '用户名只能包含字母、数字和下划线'
  }
  return null
}

/** 登录账号（用户名或邮箱）：只要求非空，具体校验交给服务端（2001 统一文案）。 */
export function validateAccount(value: unknown): string | null {
  const text = typeof value === 'string' ? value.trim() : ''
  if (!text) {
    return '请输入用户名或邮箱'
  }
  if (text.length > EMAIL_MAX_LENGTH) {
    return `账号长度不能超过 ${EMAIL_MAX_LENGTH} 个字符`
  }
  return null
}

export function validatePassword(value: unknown): string | null {
  const text = typeof value === 'string' ? value : ''
  if (!text) {
    return '请输入密码'
  }
  if (text.length < PASSWORD_MIN_LENGTH || text.length > PASSWORD_MAX_LENGTH) {
    return `密码长度应为 ${PASSWORD_MIN_LENGTH}–${PASSWORD_MAX_LENGTH} 个字符`
  }
  if (!/[a-z]/.test(text)) {
    return '密码需包含小写字母'
  }
  if (!/[A-Z]/.test(text)) {
    return '密码需包含大写字母'
  }
  if (!/\d/.test(text)) {
    return '密码需包含数字'
  }
  return null
}

export function validateEmail(value: unknown): string | null {
  const text = typeof value === 'string' ? value.trim() : ''
  if (!text) {
    return '请输入邮箱'
  }
  if (text.length > EMAIL_MAX_LENGTH) {
    return `邮箱长度不能超过 ${EMAIL_MAX_LENGTH} 个字符`
  }
  if (!EMAIL_PATTERN.test(text)) {
    return '邮箱格式不正确'
  }
  return null
}

export function validateNickname(value: unknown): string | null {
  if (value === undefined || value === null || value === '') {
    return null
  }
  const text = typeof value === 'string' ? value.trim() : ''
  if (text.length > NICKNAME_MAX_LENGTH) {
    return `昵称长度不能超过 ${NICKNAME_MAX_LENGTH} 个字符`
  }
  return null
}

export function validateMajor(value: unknown): string | null {
  if (value === undefined || value === null || value === '') {
    return null
  }
  const text = typeof value === 'string' ? value.trim() : ''
  if (text.length > MAJOR_MAX_LENGTH) {
    return `专业长度不能超过 ${MAJOR_MAX_LENGTH} 个字符`
  }
  return null
}

export function validateInterestTags(value: unknown): string | null {
  if (value === undefined || value === null || value === '') {
    return null
  }
  if (!Array.isArray(value)) {
    return '兴趣标签格式不正确'
  }
  const tags = value.filter((tag): tag is string => typeof tag === 'string')
  if (tags.length > INTEREST_TAG_MAX_COUNT) {
    return `兴趣标签最多 ${INTEREST_TAG_MAX_COUNT} 个`
  }
  for (const tag of tags) {
    const text = tag.trim()
    if (!text) {
      return '兴趣标签不能为空'
    }
    if (text.length > INTEREST_TAG_MAX_LENGTH) {
      return `单个兴趣标签不能超过 ${INTEREST_TAG_MAX_LENGTH} 个字符`
    }
  }
  return null
}

/** 注册前归一：去空白、去空项、大小写不敏感去重，保持首次出现顺序。 */
export function normalizeInterestTags(tags: readonly string[]): string[] {
  const seen = new Set<string>()
  const result: string[] = []
  for (const tag of tags) {
    const text = tag.trim()
    if (!text) {
      continue
    }
    const key = text.toLowerCase()
    if (seen.has(key)) {
      continue
    }
    seen.add(key)
    result.push(text)
  }
  return result
}

function ruleFrom(validator: (value: unknown) => string | null, trigger: 'blur' | 'change' = 'blur'): FormItemRule {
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

export const loginRules: FormRules = {
  account: [ruleFrom(validateAccount)],
  password: [ruleFrom((value) => (typeof value === 'string' && value ? null : '请输入密码'))]
}

/**
 * 注册规则。确认密码需要访问当前密码值，故通过 getter 注入，避免规则模块持有页面状态。
 */
export function createRegisterRules(getPassword: () => string): FormRules {
  return {
    username: [ruleFrom(validateUsername)],
    email: [ruleFrom(validateEmail)],
    password: [ruleFrom(validatePassword)],
    confirmPassword: [
      ruleFrom((value) => {
        if (typeof value !== 'string' || !value) {
          return '请再次输入密码'
        }
        if (value !== getPassword()) {
          return '两次输入的密码不一致'
        }
        return null
      })
    ],
    nickname: [ruleFrom(validateNickname)],
    major: [ruleFrom(validateMajor)],
    interestTags: [ruleFrom(validateInterestTags, 'change')]
  }
}
