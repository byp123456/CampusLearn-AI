package com.campuslearn.recommend.vo;

import java.util.List;

/**
 * 推荐列表响应 {@code data}（{@code Implements.md} v1.5.2 §7.1）。
 *
 * <p>语义（REC-01~03 / D-M3-04 v1.5.2 异步缓存语义）：
 * <ul>
 *   <li>{@code items}：规则召回 + 可选缓存重排结果；<b>有候选时永不为空</b>；</li>
 *   <li>{@code explainText}：AI 一句解释；仅 {@code explainAvailable=true} 时非空；</li>
 *   <li>{@code explainAvailable}：解释缓存是否命中；首次请求/解释生成中/失败/超时/熔断为 false，
 *       后台异步重排成功并写缓存后，后续同 key 请求为 true；</li>
 *   <li>{@code fallback}：仅表示“无候选/规则兜底空结果”（true 时 items 为空）；
 *       LLM 解释未就绪或失败<b>不再</b>置 true（主响应不等待 LLM，解释是可选增强）。</li>
 * </ul>
 *
 * @param items           推荐项（有候选时非空）
 * @param explainText     AI 解释（可空）
 * @param explainAvailable AI 解释是否可用（缓存命中）
 * @param fallback        是否规则兜底（无候选时 true）
 */
public record RecommendResponseVO(
        List<RecommendItemVO> items,
        String explainText,
        boolean explainAvailable,
        boolean fallback) {

    public RecommendResponseVO {
        items = items == null ? List.of() : List.copyOf(items);
    }
}
