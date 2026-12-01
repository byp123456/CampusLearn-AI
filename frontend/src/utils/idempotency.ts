/**
 * 幂等键工具（契约 §1.6 / FE-mvp §5.3）。
 *
 * 下单页进入时生成一个 UUID v4，提交失败重试必须复用同一个 Key；
 * 下单成功后重置，避免下一次下单复用旧 Key 触发 4003。
 * 本段（F1/F2）先交付工具与单测，F6 接入下单页。
 */

function randomHex(bytes: number): string {
  const cryptoApi = globalThis.crypto
  if (cryptoApi && typeof cryptoApi.getRandomValues === 'function') {
    const buffer = new Uint8Array(bytes)
    cryptoApi.getRandomValues(buffer)
    return Array.from(buffer, (byte) => byte.toString(16).padStart(2, '0')).join('')
  }
  let out = ''
  for (let index = 0; index < bytes; index += 1) {
    out += Math.floor(Math.random() * 256)
      .toString(16)
      .padStart(2, '0')
  }
  return out
}

/** 生成 UUID v4（优先 `crypto.randomUUID`，不可用时降级为同一格式）。 */
export function createUuidV4(): string {
  const cryptoApi = globalThis.crypto
  if (cryptoApi && typeof cryptoApi.randomUUID === 'function') {
    return cryptoApi.randomUUID()
  }
  const chars = randomHex(16).split('')
  chars[12] = '4'
  chars[16] = ((Number.parseInt(chars[16], 16) & 0x3) | 0x8).toString(16)
  const hex = chars.join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}

/** 契约 §1.6：`Idempotency-Key` 为 UUID v4。 */
export function createIdempotencyKey(): string {
  return createUuidV4()
}

/**
 * 幂等键持有器：同一页面生命周期内 `current()` 幂等返回同一个 Key，
 * `reset()` 后下次调用生成新 Key。生成器可注入，便于单测。
 */
export class IdempotencyKeyStore {
  private key: string | null = null

  constructor(private readonly generate: () => string = createIdempotencyKey) {}

  get hasKey(): boolean {
    return this.key !== null
  }

  /** 取当前 Key；不存在则生成。 */
  current(): string {
    if (this.key === null) {
      this.key = this.generate()
    }
    return this.key
  }

  /** 下单成功后重置。 */
  reset(): void {
    this.key = null
  }
}
