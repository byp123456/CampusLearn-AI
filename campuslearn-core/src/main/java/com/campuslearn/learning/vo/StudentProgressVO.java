package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 教师端：学生学习进度列表项（只读，Implements D-L-13）。
 */
public record StudentProgressVO(
        long userId,
        String nickname,
        String status,
        int progressPercent,
        int completedChapters,
        int totalChapters,
        OffsetDateTime lastStudiedAt,
        OffsetDateTime enrolledAt) {
}
