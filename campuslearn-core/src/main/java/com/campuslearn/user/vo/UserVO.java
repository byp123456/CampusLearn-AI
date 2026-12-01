package com.campuslearn.user.vo;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 用户 VO（脱敏，Implements.md §3.4）：不含密码哈希，邮箱/手机号脱敏。
 */
public record UserVO(
        long userId,
        String username,
        String nickname,
        String avatarUrl,
        String email,
        String phone,
        String role,
        String major,
        List<String> interestTags,
        String status,
        OffsetDateTime updatedAt) {
}
