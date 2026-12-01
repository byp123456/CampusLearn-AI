import { describe, expect, it } from 'vitest'

import { centToYuan, centToYuanPlain, formatPrice, yuanToCent } from './money'

describe('money：金额分转元', () => {
  it('centToYuan 保留两位小数并添加千分位', () => {
    expect(centToYuan(0)).toBe('0.00')
    expect(centToYuan(1)).toBe('0.01')
    expect(centToYuan(100)).toBe('1.00')
    expect(centToYuan(9900)).toBe('99.00')
    expect(centToYuan(123456789)).toBe('1,234,567.89')
    expect(centToYuan(-100)).toBe('-1.00')
  })

  it('centToYuanPlain 无千分位，可直接被 yuanToCent 回读（表单回填）', () => {
    expect(centToYuanPlain(0)).toBe('0.00')
    expect(centToYuanPlain(1)).toBe('0.01')
    expect(centToYuanPlain(9900)).toBe('99.00')
    expect(centToYuanPlain(123456789)).toBe('1234567.89')
    for (const cent of [0, 1, 99, 100, 9900, 123456789, 10_000_000]) {
      expect(yuanToCent(centToYuanPlain(cent))).toBe(cent)
    }
  })

  it('formatPrice 输出带 ¥ 的展示价格', () => {
    expect(formatPrice(0)).toBe('¥0.00')
    expect(formatPrice(9900)).toBe('¥99.00')
    expect(formatPrice(123456789)).toBe('¥1,234,567.89')
    expect(formatPrice(-100)).toBe('-¥1.00')
  })

  it('formatPrice 对非法值给出占位符而不是 NaN', () => {
    expect(formatPrice(Number.NaN)).toBe('—')
    expect(formatPrice(Number.POSITIVE_INFINITY)).toBe('—')
    expect(formatPrice(null)).toBe('—')
    expect(formatPrice(undefined)).toBe('—')
  })
})

describe('money：元转分（禁止浮点运算）', () => {
  it('接受整数与最多两位小数', () => {
    expect(yuanToCent('99')).toBe(9900)
    expect(yuanToCent('99.9')).toBe(9990)
    expect(yuanToCent('99.99')).toBe(9999)
    expect(yuanToCent('0.1')).toBe(10)
    expect(yuanToCent('0.01')).toBe(1)
    expect(yuanToCent('0')).toBe(0)
    expect(yuanToCent(' 12.34 ')).toBe(1234)
  })

  it('数字输入按十进制字符串处理，避免 0.1 + 0.2 类误差', () => {
    expect(yuanToCent(0.1)).toBe(10)
    expect(yuanToCent(99.5)).toBe(9950)
  })

  it('拒绝负数、超过两位小数与非数字输入', () => {
    expect(yuanToCent('-5')).toBeNull()
    expect(yuanToCent('12.345')).toBeNull()
    expect(yuanToCent('1e3')).toBeNull()
    expect(yuanToCent('1,000')).toBeNull()
    expect(yuanToCent('abc')).toBeNull()
    expect(yuanToCent('')).toBeNull()
    expect(yuanToCent('   ')).toBeNull()
    expect(yuanToCent(null)).toBeNull()
    expect(yuanToCent(undefined)).toBeNull()
  })

  it('分 ↔ 元往返一致', () => {
    for (const cent of [0, 1, 99, 100, 9900, 123456789]) {
      expect(yuanToCent(centToYuan(cent).replaceAll(',', ''))).toBe(cent)
    }
  })
})
