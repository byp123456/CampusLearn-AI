package com.campuslearn.ai.recommend.api.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.util.List;

/**
 * 内部推荐重排请求（{@code POST /internal/v1/recommend/rerank}，{@code Implements.md} v1.5 §11.2）。
 *
 * <p>ai-service 只对业务传入的规则候选（≤10）做 Top-5 重排 + 一句解释，<b>不新增候选</b>、
 * 不读取业务主数据（RED-03）。
 *
 * @param traceId    全链路追踪 ID（必填，≤64；响应 traceId 与之一致）
 * @param userId     用户 ID（&gt;0；用于日志串联，不落业务主数据）
 * @param scene      推荐场景（HOME/COURSE_DETAIL/LEARNING；非法 → 1001）
 * @param candidates 规则候选（非空，≤10）
 */
public record RecommendRerankRequest(
        @NotBlank @Size(max = 64) String traceId,
        @NotNull @Positive Long userId,
        @NotBlank @Size(max = 16) String scene,
        @NotEmpty @Size(max = 10) List<@Valid @NotNull Candidate> candidates) {

    /**
     * 规则候选（业务侧已打分）。
     *
     * @param courseId   课程 ID（&gt;0）
     * @param title      标题（prompt 只允许使用，不得编造）
     * @param score      规则分数（0–1）
     * @param ruleReason 规则理由（标签/热门/相似，解释依据；可空）
     */
    public record Candidate(
            @NotNull @Positive Long courseId,
            @NotBlank @Size(max = 128) String title,
            @NotNull @DecimalMin("0.0") @DecimalMax("1.0") BigDecimal score,
            @Size(max = 256) String ruleReason) {
    }
}
