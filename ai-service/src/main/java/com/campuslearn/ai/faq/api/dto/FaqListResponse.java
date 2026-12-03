package com.campuslearn.ai.faq.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.List;

/**
 * 内部 FAQ 查询响应 {@code data}（{@code Implements.md} v1.4 §11.8.1）。
 *
 * <p>兜底模式（不传 {@code page}）只返回 {@code faqs}；运营模式（传 {@code page}）额外返回
 * {@code page/pageSize/total/totalPages}——分页字段为 null 时不参与序列化。
 *
 * @param faqs       FAQ 列表（无记录为空数组；课程级无记录时调用方已回退全局）
 * @param page       当前页（仅运营模式）
 * @param pageSize   每页条数（仅运营模式）
 * @param total      总条数（仅运营模式）
 * @param totalPages 总页数（仅运营模式）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FaqListResponse(
        List<FaqItemResponse> faqs,
        Long page,
        Long pageSize,
        Long total,
        Long totalPages) {

    /** 兜底模式响应（无分页字段）。 */
    public static FaqListResponse fallback(List<FaqItemResponse> faqs) {
        return new FaqListResponse(faqs, null, null, null, null);
    }

    /** 运营分页模式响应。 */
    public static FaqListResponse paged(List<FaqItemResponse> faqs, long page, long pageSize,
                                        long total, long totalPages) {
        return new FaqListResponse(faqs, page, pageSize, total, totalPages);
    }
}
