package com.campuslearn.user.dto;

/**
 * 登录响应（Implements.md §3.2）：token + 过期秒数 + 用户摘要。
 */
public record LoginResponse(String token, long expiresIn, LoginUserVO user) {
}
