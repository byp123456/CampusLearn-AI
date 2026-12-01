package com.campuslearn.learning.vo;

import java.time.OffsetDateTime;

/**
 * 选课/开通响应（Implements.md §19.2）。
 */
public record EnrollmentVO(
        long enrollmentId,
        long courseId,
        String courseTitle,
        String entitlementSource,
        int totalChapters,
        String status,
        int progressPercent,
        OffsetDateTime enrolledAt) {
}
