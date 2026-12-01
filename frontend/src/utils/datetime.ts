/** 时间展示工具：接口时间一律 ISO-8601 带偏移（Implements.md §1.9），由客户端本地化。 */

const DATE_TIME_FORMATTER = new Intl.DateTimeFormat('zh-CN', {
  year: 'numeric',
  month: '2-digit',
  day: '2-digit',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false
})

/** ISO-8601 → 本地 `YYYY/MM/DD HH:mm`；非法或缺省返回 `—`。 */
export function formatDateTime(value: string | null | undefined): string {
  if (!value) {
    return '—'
  }
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) {
    return '—'
  }
  return DATE_TIME_FORMATTER.format(date)
}
