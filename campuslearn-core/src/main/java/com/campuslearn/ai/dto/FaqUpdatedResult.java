package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 内部更新 FAQ 结果（{@code PUT /internal/v1/faq/{faqId}} 响应 {@code data}，§11.8.3）。
 *
 * @param faqId     FAQ ID
 * @param updatedAt ISO-8601 更新时间
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FaqUpdatedResult(long faqId, String updatedAt) {
}
