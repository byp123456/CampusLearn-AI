package com.campuslearn.ai.dto;

/**
 * 内部质量台指标查询命令（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.2）。
 *
 * @param from        ISO-8601 带偏移起始时间（必填，业务侧/ai-service 双重校验）
 * @param to          ISO-8601 带偏移结束时间（必填）
 * @param granularity hour/day（缺省 day；P0 仅契约兼容，返回单一汇总）
 */
public record QualityMetricsCommand(String from, String to, String granularity) {
}
