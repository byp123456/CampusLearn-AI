package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 内部新增 FAQ 结果（{@code POST /internal/v1/faq} 响应 {@code data}，§11.8.2）。
 *
 * @param faqId     FAQ ID
 * @param enabled   生效启用状态
 * @param updatedAt ISO-8601 更新时间
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FaqCreatedResult(long faqId, boolean enabled, String updatedAt) {
}
