package com.campuslearn.learning.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * 章节进度上报入参（Implements.md §19.5）：无需 Idempotency-Key / 客户端 version。
 */
public record LearningProgressRequest(
        @NotNull @Min(0) @Max(100) Integer progressPercent,
        @Min(0) Integer positionSec,
        @Min(0) @Max(3600) Integer durationSec,
        @Size(max = 64) String eventId,
        String clientTs) {
}
