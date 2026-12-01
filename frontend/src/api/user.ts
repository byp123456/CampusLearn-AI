import { apiRequest } from './http'
import type { UpdateProfileRequest, UserProfile } from './types'

/** §3.4 获取当前用户（USER-02，STUDENT+）。 */
export function fetchCurrentUser(): Promise<UserProfile> {
  return apiRequest<UserProfile>({
    url: '/users/me',
    method: 'GET'
  })
}

/** §3.5 更新资料（USER-02，STUDENT+）；乐观锁冲突返回 5001。 */
export function updateCurrentUser(payload: UpdateProfileRequest): Promise<UserProfile> {
  return apiRequest<UserProfile>({
    url: '/users/me',
    method: 'PUT',
    data: payload
  })
}
