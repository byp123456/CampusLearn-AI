import { describe, expect, it } from 'vitest'

import { isLocalEnv, isMockPayEnabled } from './env'

describe('运行环境开关（D-FE-04）', () => {
  it('仅 local 视为本地演示环境', () => {
    expect(isLocalEnv('local')).toBe(true)
    expect(isLocalEnv('production')).toBe(false)
    expect(isLocalEnv('development')).toBe(false)
    expect(isLocalEnv('')).toBe(false)
  })

  it('模拟支付入口仅在 local 展示（生产构建不得出现）', () => {
    expect(isMockPayEnabled('local')).toBe(true)
    expect(isMockPayEnabled('production')).toBe(false)
    expect(isMockPayEnabled('staging')).toBe(false)
    expect(isMockPayEnabled('')).toBe(false)
  })
})
