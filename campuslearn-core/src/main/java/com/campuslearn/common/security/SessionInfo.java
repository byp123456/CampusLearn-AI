package com.campuslearn.common.security;

/**
 * Redis 会话快照：opaque token → 用户身份与状态。
 *
 * @param userId 用户 ID
 * @param role   角色（{@code com.campuslearn.common.enums.Role} 名称）
 * @param status 用户状态（ACTIVE/FROZEN/CANCELLED），用于请求时即时校验
 */
public record SessionInfo(long userId, String role, String status) {
}
