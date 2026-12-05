import type { FullConfig } from '@playwright/test'
import fs from 'node:fs'
import os from 'node:os'
import path from 'node:path'

import { AUTH_DIR, ADMIN_STATE, TEACHER_STATE } from './auth-state'

/**
 * M4 T4.8 Playwright 全局准备：通过 API 登录 teacher_dev / admin_dev，
 * 把会话写入 Playwright storageState（localStorage），后续用例直接复用登录态。
 *
 * 为什么不每个用例都 UI 登录：登录接口限流 5 次/分钟/IP（契约 §1.7），
 * 5 条关键路径各登录一次会触发 6001；改用一次 prepare + storageState 复用（业界标准做法）。
 * 登录页流程本身仍由 `auth.spec.ts` 覆盖（1 次真实 UI 登录）。
 *
 * 环境要求（见 docs/evidence/M4-e2e.md）：
 * - 业务单体在 http://127.0.0.1:18080（备用端口，8080 为用户 IntelliJ 实例，不触碰）；
 * - 先 dot-source scripts/mvn-env.ps1，注入 DEV_TEACHER_PASSWORD / DEV_ADMIN_PASSWORD。
 */

interface LoginAccount {
  name: 'teacher' | 'admin'
  statePath: string
  envAccount: string
  envPassword: string
  defaultAccount: string
}

interface ApiEnvelope<T> {
  code: number
  message: string
  data: T
}

interface LoginResult {
  token: string
  expiresIn: number
  user: { userId: number; nickname: string; role: string }
}

function fail(message: string): never {
  throw new Error(`[e2e][global-setup] ${message}`)
}

async function loginAndSave(statePath: string, account: string, password: string, origin: string): Promise<string> {
  const response = await fetch(`${process.env.E2E_BIZ_BASE_URL ?? 'http://127.0.0.1:18080'}/api/v1/auth/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ account, password })
  })
  const text = await response.text()
  let payload: ApiEnvelope<LoginResult> | null = null
  try {
    payload = JSON.parse(text) as ApiEnvelope<LoginResult>
  } catch {
    fail(`登录响应不是 JSON（HTTP ${response.status}）`)
  }
  if (!response.ok || payload.code !== 0 || !payload.data?.token) {
    fail(`账号 ${account} 登录失败（HTTP ${response.status}，code=${payload?.code}，message=${payload?.message}）`)
  }
  const session = {
    token: payload.data.token,
    expiresAt: Date.now() + payload.data.expiresIn * 1000,
    user: {
      userId: payload.data.user.userId,
      nickname: payload.data.user.nickname,
      role: payload.data.user.role
    }
  }
  // Playwright storageState 结构：origins[].localStorage 对应前端 utils/token.ts 的会话键。
  const storageState = {
    cookies: [],
    origins: [
      {
        origin,
        localStorage: [{ name: 'campuslearn.auth.session', value: JSON.stringify(session) }]
      }
    ]
  }
  fs.writeFileSync(statePath, JSON.stringify(storageState, null, 2), 'utf8')
  return `${account}（role=${session.user.role}, userId=${session.user.userId}）`
}

export default async function globalSetup(config: FullConfig): Promise<void> {
  fs.mkdirSync(AUTH_DIR, { recursive: true })
  // 旧会话先清掉，避免角色/过期错误数据被复用。
  for (const file of [TEACHER_STATE, ADMIN_STATE]) {
    if (fs.existsSync(file)) {
      fs.rmSync(file)
    }
  }

  const baseURL = config.projects[0]?.use?.baseURL
  if (!baseURL) {
    fail('未配置 baseURL（playwright.config.ts use.baseURL）')
  }
  const origin = new URL(baseURL).origin

  const accounts: LoginAccount[] = [
    {
      name: 'teacher',
      statePath: TEACHER_STATE,
      envAccount: 'E2E_TEACHER_ACCOUNT',
      envPassword: 'DEV_TEACHER_PASSWORD',
      defaultAccount: 'teacher_dev'
    },
    {
      name: 'admin',
      statePath: ADMIN_STATE,
      envAccount: 'E2E_ADMIN_ACCOUNT',
      envPassword: 'DEV_ADMIN_PASSWORD',
      defaultAccount: 'admin_dev'
    }
  ]

  for (const item of accounts) {
    const account = process.env[item.envAccount] ?? item.defaultAccount
    const password = process.env[item.envPassword] ?? ''
    if (!password) {
      fail(`缺少环境变量 ${item.envPassword}：请先执行 ". .\\scripts\\mvn-env.ps1"（密码不落盘/不打印）`)
    }
    const summary = await loginAndSave(item.statePath, account, password, origin)
    console.log(`[e2e][global-setup] 已保存登录态：${summary} → ${item.statePath}`)
  }
  console.log(`[e2e][global-setup] 前端 baseURL=${baseURL}；业务 baseURL=${process.env.E2E_BIZ_BASE_URL ?? 'http://127.0.0.1:18080'}；产物目录=${path.resolve(process.env.E2E_ARTIFACTS_DIR ?? path.join(os.tmpdir(), 'campuslearn-playwright'))}`)
}
