package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/**
 * FAQ 查询结果（{@code GET /internal/v1/faq} 响应 {@code data}，{@code Implements.md} §11.8.1）。
 *
 * <p>T2.7 低置信兜底使用兜底模式（不传 page）：课程级优先、不足回退全局；
 * 运营模式的分页字段（page/pageSize/total/totalPages）后续任务需要时只加不删。
 *
 * @param faqs FAQ 列表；无记录为空数组（业务侧返回"未找到可靠内容，建议联系教师"）
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FaqListResult(List<FaqItem> faqs) {

    /**
     * 单条 FAQ。{@code courseId=null} 表示全局。
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FaqItem(
            long faqId,
            String question,
            String answer,
            Long courseId,
            boolean enabled,
            String createdAt,
            String updatedAt) {
    }
}
