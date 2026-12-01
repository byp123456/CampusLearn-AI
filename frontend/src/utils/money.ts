/**
 * 金额工具：后端一律整数「分」（`*Cent`），前端只做整数分 ↔ 展示元 的转换，
 * 禁止浮点运算（Implements.md §0.1、FE-mvp §5.4）。
 */

const YUAN_PATTERN = /^\d+(\.\d{1,2})?$/

function groupThousands(value: number): string {
  return String(value).replace(/\B(?=(\d{3})+(?!\d))/g, ',')
}

/** 分 → 元字符串（两位小数，含千分位，不带符号），如 `9900` → `99.00`。 */
export function centToYuan(cent: number): string {
  const safe = Math.trunc(cent)
  const negative = safe < 0
  const abs = Math.abs(safe)
  const yuan = Math.floor(abs / 100)
  const fraction = abs % 100
  return `${negative ? '-' : ''}${groupThousands(yuan)}.${String(fraction).padStart(2, '0')}`
}

/**
 * 分 → 无千分位元字符串（可直接被 {@link yuanToCent} 解析），用于表单回填。
 *
 * 例：`9900` → `99.00`、`123456789` → `1234567.89`。
 */
export function centToYuanPlain(cent: number): string {
  const safe = Math.trunc(cent)
  const negative = safe < 0
  const abs = Math.abs(safe)
  const yuan = Math.floor(abs / 100)
  const fraction = abs % 100
  return `${negative ? '-' : ''}${yuan}.${String(fraction).padStart(2, '0')}`
}

/**
 * 分 → 展示价格，如 `9900` → `¥99.00`、`123456789` → `¥1,234,567.89`。
 * 非有限数返回 `—`，避免出现 `NaN` 或 `undefined`。
 */
export function formatPrice(cent: number | null | undefined): string {
  if (cent === null || cent === undefined || !Number.isFinite(cent)) {
    return '—'
  }
  const text = centToYuan(cent)
  return text.startsWith('-') ? `-¥${text.slice(1)}` : `¥${text}`
}

/**
 * 元（字符串/数字）→ 分。只接受非负、最多两位小数；非法输入返回 null。
 *
 * 例：`'99'` → 9900，`'0.01'` → 1，`'12.3'` → 1230，`'1.234'` → null。
 */
export function yuanToCent(value: string | number | null | undefined): number | null {
  if (value === null || value === undefined) {
    return null
  }
  const raw = typeof value === 'number' ? String(value) : value.trim()
  if (!YUAN_PATTERN.test(raw)) {
    return null
  }
  const [yuanPart, fractionPart = ''] = raw.split('.')
  const fraction = Number(fractionPart.padEnd(2, '0'))
  const total = Number(yuanPart) * 100 + fraction
  if (!Number.isSafeInteger(total)) {
    return null
  }
  return total
}
