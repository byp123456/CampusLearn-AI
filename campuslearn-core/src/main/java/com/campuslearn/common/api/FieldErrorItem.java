package com.campuslearn.common.api;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * 字段级校验错误，对应 {@code Implements.md} §1.3 的 {@code errors[]} 元素。
 *
 * @param field         字段路径，如 {@code email}、{@code items[0].courseId}
 * @param reason        可展示的失败原因
 * @param rejectedValue 脱敏后的非法值；敏感字段必须为 {@code null}（不返回）
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FieldErrorItem(String field, String reason, String rejectedValue) {
}
