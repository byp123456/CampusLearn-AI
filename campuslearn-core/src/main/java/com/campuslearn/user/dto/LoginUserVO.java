package com.campuslearn.user.dto;

/**
 * 登录响应中的用户摘要（Implements.md §3.2）。
 */
public record LoginUserVO(long userId, String nickname, String role) {
}
