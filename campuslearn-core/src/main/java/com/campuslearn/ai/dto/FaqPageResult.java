package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * FAQ 运营分页查询结果（{@code GET /internal/v1/faq?page=&pageSize=} 响应 {@code data}，§11.8.1 运营模式）。
 *
 * @param faqs       FAQ 列表
 * @param page       当前页
 * @param pageSize   每页条数
 * @param total      总条数
 * @param totalPages 总页数
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FaqPageResult(
        List<Item> faqs,
        Long page,
        Long pageSize,
        Long total,
        Long totalPages) {

    /**
     * 单条 FAQ（§11.8.1 faqs[]）。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Item(
            long faqId,
            String question,
            String answer,
            Long courseId,
            boolean enabled,
            String createdAt,
            String updatedAt) {
    }
}
