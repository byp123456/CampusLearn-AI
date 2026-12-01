import { describe, expect, it } from 'vitest'

import { createIdempotencyKey, createUuidV4, IdempotencyKeyStore } from './idempotency'

const UUID_V4_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i

describe('幂等键工具（契约 §1.6）', () => {
  it('生成合法 UUID v4', () => {
    for (let index = 0; index < 5; index += 1) {
      expect(createUuidV4()).toMatch(UUID_V4_PATTERN)
    }
    expect(createIdempotencyKey()).toMatch(UUID_V4_PATTERN)
  })

  it('同一页面生命周期内复用同一个 Key（失败重试不换 Key）', () => {
    const store = new IdempotencyKeyStore()
    const first = store.current()
    expect(store.current()).toBe(first)
    expect(store.current()).toBe(first)
    expect(store.hasKey).toBe(true)
  })

  it('reset 后生成新 Key（下单成功后重置）', () => {
    let counter = 0
    const store = new IdempotencyKeyStore(() => {
      counter += 1
      return `key-${counter}`
    })

    expect(store.current()).toBe('key-1')
    expect(store.current()).toBe('key-1')
    store.reset()
    expect(store.hasKey).toBe(false)
    expect(store.current()).toBe('key-2')
  })

  it('每次生成的新 Key 不重复', () => {
    const store = new IdempotencyKeyStore()
    const keys = new Set([store.current()])
    for (let index = 0; index < 10; index += 1) {
      store.reset()
      keys.add(store.current())
    }
    expect(keys.size).toBe(11)
  })
})
