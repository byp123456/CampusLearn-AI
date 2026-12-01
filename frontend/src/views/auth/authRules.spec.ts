import { describe, expect, it } from 'vitest'

import {
  createRegisterRules,
  normalizeInterestTags,
  validateAccount,
  validateEmail,
  validateInterestTags,
  validateMajor,
  validateNickname,
  validatePassword,
  validateUsername
} from './authRules'

function runValidator(
  rule: unknown,
  value: unknown
): string | null {
  const rules = Array.isArray(rule) ? rule : [rule]
  const item = rules[0] as {
    validator?: (rule: unknown, value: unknown, callback: (error?: Error) => void) => void
  }
  let message: string | null = null
  item.validator?.({}, value, (error?: Error) => {
    message = error ? error.message : null
  })
  return message
}

describe('注册表单规则镜像后端（§3.1）', () => {
  it('username：4–32 位字母/数字/下划线', () => {
    expect(validateUsername('alice_2026')).toBeNull()
    expect(validateUsername('abcd')).toBeNull()
    expect(validateUsername('a'.repeat(32))).toBeNull()
    expect(validateUsername('')).toBe('请输入用户名')
    expect(validateUsername('abc')).toContain('4–32')
    expect(validateUsername('a'.repeat(33))).toContain('4–32')
    expect(validateUsername('alice 2026')).toContain('字母、数字和下划线')
    expect(validateUsername('张三abc')).toContain('字母、数字和下划线')
  })

  it('password：8–64 位且包含大小写与数字', () => {
    expect(validatePassword('Passw0rd')).toBeNull()
    expect(validatePassword('Aa1aaaaa')).toBeNull()
    expect(validatePassword('')).toBe('请输入密码')
    expect(validatePassword('Aa1')).toContain('8–64')
    expect(validatePassword('a'.repeat(65) + 'A1')).toContain('8–64')
    expect(validatePassword('password1')).toBe('密码需包含大写字母')
    expect(validatePassword('PASSWORD1')).toBe('密码需包含小写字母')
    expect(validatePassword('Password')).toBe('密码需包含数字')
  })

  it('email：格式与长度', () => {
    expect(validateEmail('alice@example.com')).toBeNull()
    expect(validateEmail('')).toBe('请输入邮箱')
    expect(validateEmail('ab@')).toBe('邮箱格式不正确')
    expect(validateEmail('alice@example')).toBe('邮箱格式不正确')
    expect(validateEmail(`${'a'.repeat(120)}@example.com`)).toContain('128')
  })

  it('login account 只要求非空且长度合理', () => {
    expect(validateAccount('alice')).toBeNull()
    expect(validateAccount('  ')).toBe('请输入用户名或邮箱')
    expect(validateAccount('a'.repeat(129))).toContain('128')
  })

  it('nickname / major 选填，但有长度上限', () => {
    expect(validateNickname('')).toBeNull()
    expect(validateNickname('Alice')).toBeNull()
    expect(validateNickname('a'.repeat(33))).toContain('32')
    expect(validateMajor('计算机科学与技术')).toBeNull()
    expect(validateMajor('a'.repeat(65))).toContain('64')
  })

  it('interestTags：最多 10 个、每个不超过 16 字符', () => {
    expect(validateInterestTags([])).toBeNull()
    expect(validateInterestTags(['java', 'ai'])).toBeNull()
    expect(validateInterestTags(Array.from({ length: 11 }, (_, index) => `tag${index}`))).toContain(
      '最多 10 个'
    )
    expect(validateInterestTags(['a'.repeat(17)])).toContain('16')
    expect(validateInterestTags([''])).toBe('兴趣标签不能为空')
    expect(validateInterestTags('java')).toBe('兴趣标签格式不正确')
  })

  it('interestTags 归一：去空白、去空项、大小写不敏感去重', () => {
    expect(normalizeInterestTags([' Java ', 'java', 'AI', '', 'ai', 'Spring'])).toEqual([
      'Java',
      'AI',
      'Spring'
    ])
  })
})

describe('Element Plus 表单规则对象', () => {
  it('登录规则覆盖 account/password', () => {
    const rules = createRegisterRules(() => 'Passw0rd')
    expect(Object.keys(rules)).toEqual(
      expect.arrayContaining(['username', 'email', 'password', 'confirmPassword', 'nickname', 'major', 'interestTags'])
    )
  })

  it('确认密码与密码不一致时报错', () => {
    const rules = createRegisterRules(() => 'Passw0rd')
    expect(runValidator(rules.confirmPassword, 'Passw0rd')).toBeNull()
    expect(runValidator(rules.confirmPassword, 'Passw0rD')).toBe('两次输入的密码不一致')
    expect(runValidator(rules.confirmPassword, '')).toBe('请再次输入密码')
  })

  it('注册规则复用同一套校验函数', () => {
    const rules = createRegisterRules(() => '')
    expect(runValidator(rules.username, 'ab')).toContain('4–32')
    expect(runValidator(rules.email, 'bad')).toBe('邮箱格式不正确')
    expect(runValidator(rules.password, 'weak')).toContain('8–64')
  })
})
