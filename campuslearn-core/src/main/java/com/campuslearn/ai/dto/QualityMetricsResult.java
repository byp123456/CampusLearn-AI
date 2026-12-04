package com.campuslearn.ai.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * 内部质量台指标响应 {@code data}（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.2；字段与 §9.2 同名同义）。
 *
 * <p>字段为 ai-service P0 诚实口径（M3 Spec §8 / D-M3-06），{@code note} 为其口径说明（只加不删）。
 * 未知字段忽略；字段缺失按 null 处理，由业务 VO 层兜底为 0，避免 ai-service 版本演进导致转发失败。
 *
 * @param chatTotal             答疑总次数（进程启动累计，非区间）
 * @param fallbackCount         兜底次数（low_confidence_queries 区间计数）
 * @param noCitationCount       无引用降级次数（恒 0，M2 已强制无引用→兜底）
 * @param dashscopeFailureCount DashScope ChatModel 失败次数（进程启动累计）
 * @param circuitOpenCount      当前 OPEN 熔断器数量（采样）
 * @param p95LatencyMs          答疑 P95 时延毫秒（自启动累计客户端分位，近似）
 * @param note                  口径说明
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record QualityMetricsResult(
        Long chatTotal,
        Long fallbackCount,
        Long noCitationCount,
        Long dashscopeFailureCount,
        Long circuitOpenCount,
        Long p95LatencyMs,
        String note) {
}
