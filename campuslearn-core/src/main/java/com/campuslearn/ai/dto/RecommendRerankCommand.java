package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.util.List;

/**
 * 内部推荐重排命令（{@code POST /internal/v1/recommend/rerank} 请求体，{@code Implements.md} v1.5 §11.2）。
 *
 * <p>{@code traceId} 由 {@link com.campuslearn.ai.client.InternalAiClientImpl} 统一从
 * {@code TraceContext} 注入（与其它内部 POST 一致），本命令不重复声明。
 *
 * <p>契约语义（M3 T3.6 / REC-03）：
 * <ul>
 *   <li>candidates 为业务规则召回结果（≤10），ai-service <b>只做 Top-5 重排 + 解释</b>，
 *       不得新增候选、不得编造课程信息；</li>
 *   <li>失败/超时/非法输出时 ai-service 返回 200 + 原顺序 + {@code fallback=true}，
 *       业务侧保留规则顺序（不空推荐、不 5xx）。</li>
 * </ul>
 *
 * @param userId     当前用户 ID（&gt;0）
 * @param scene      推荐场景（HOME/COURSE_DETAIL/LEARNING）
 * @param candidates 规则候选（非空，≤10；courseId 不重复）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record RecommendRerankCommand(
        long userId,
        String scene,
        List<Candidate> candidates) {

    /**
     * 规则候选（业务侧已打分）。
     *
     * @param courseId   课程 ID（候选内唯一）
     * @param title      课程标题（prompt 只允许使用，不得编造）
     * @param score      规则分数（0–1）
     * @param ruleReason 规则理由（标签/热门/相似，prompt 解释依据）
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Candidate(long courseId, String title, BigDecimal score, String ruleReason) {
    }
}
