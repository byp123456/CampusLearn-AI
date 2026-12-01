import { apiRequest } from './http'
import type { LoginRequest, LoginResult, RegisterRequest, UserProfile } from './types'

/** §3.1 注册（USER-01，GUEST）。 */
export function register(payload: RegisterRequest): Promise<UserProfile> {
  return apiRequest<UserProfile>({
    url: '/auth/register',
    method: 'POST',
    data: payload
  })
}

/** §3.2 登录（USER-01，GUEST）。错误：2001 / 2003 / 6001。 */
export function login(payload: LoginRequest): Promise<LoginResult> {
  return apiRequest<LoginResult>({
    url: '/auth/login',
    method: 'POST',
    data: payload
  })
}

/** §3.3 退出（USER-01，STUDENT+）。服务端删除 Redis 会话。 */
export function logout(): Promise<void> {
  return apiRequest<void>({
    url: '/auth/logout',
    method: 'POST'
  })
}
