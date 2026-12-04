package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * 内部推荐重排响应 {@code data}（{@code Implements.md} v1.5 §11.2，M3 T3.6）。
 *
 * <p>语义：
 * <ul>
 *   <li>成功：{@code fallback=false}，{@code ranking} 为候选 courseId 的重排子集（非空、无重复、
 *       只含请求候选），{@code explanation} 为一句可展示解释（可能为空）；</li>
 *   <li>ai-service 兜底：{@code fallback=true}，{@code ranking} 为原候选顺序、{@code explanation=null}，
 *       业务侧据此保留规则顺序与规则理由（不空推荐、不 5xx）。</li>
 * </ul>
 *
 * <p>未知字段忽略（契约只加不删）；字段缺失按兜底处理，避免 ai-service 版本演进导致解析失败。
 *
 * @param ranking     重排后的 courseId 列表（兜底为原顺序）
 * @param explanation 一句解释（兜底为 null）
 * @param fallback    是否兜底
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RecommendRerankResult(
        List<Long> ranking,
        String explanation,
        boolean fallback) {
}
