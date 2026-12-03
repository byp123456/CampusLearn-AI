package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 内部删除 FAQ 结果（{@code DELETE /internal/v1/faq/{faqId}} 响应 {@code data}，§11.8.4）。
 *
 * @param faqId   FAQ ID
 * @param deleted 固定 true
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record FaqDeletedResult(long faqId, boolean deleted) {
}
