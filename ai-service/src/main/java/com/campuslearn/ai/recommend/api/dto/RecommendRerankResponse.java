package com.campuslearn.ai.recommend.api.dto;

import java.util.List;

/**
 * 内部推荐重排响应 {@code data}（{@code Implements.md} v1.5 §11.2，M3 T3.6）。
 *
 * <p>语义（REC-03）：
 * <ul>
 *   <li>正常：{@code fallback=false}，{@code ranking} 为候选 courseId 的重排（非空、无重复、
 *       只含请求候选、≤Top-5），{@code explanation} 为一句解释（可能为空）；</li>
 *   <li>失败/超时/熔断/非法输出：HTTP 200 + {@code fallback=true}，
 *       {@code ranking} 为<b>原候选顺序</b>、{@code explanation=null}，业务保留规则结果。</li>
 * </ul>
 *
 * @param ranking     重排后的 courseId（兜底为原候选顺序）
 * @param explanation 一句解释（兜底为 null）
 * @param fallback    是否兜底
 */
public record RecommendRerankResponse(List<Long> ranking, String explanation, boolean fallback) {
}
