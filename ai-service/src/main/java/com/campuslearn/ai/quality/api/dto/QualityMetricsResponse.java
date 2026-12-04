package com.campuslearn.ai.quality.api.dto;

/**
 * 降级/熔断指标响应 {@code data}（{@code Implements.md} v1.5.1 §11.9.2，M3 T3.7；字段与 §9.2 同名同义）。
 *
 * <p><b>诚实口径（M3 Spec §8 / D-M3-06）</b>：指标为 P0 近似口径，不伪造 BI——
 * <ul>
 *   <li>{@code fallbackCount}：{@code low_confidence_queries} 区间计数（仅低置信/检索失败兜底落库的 query）；</li>
 *   <li>{@code chatTotal} / {@code dashscopeFailureCount}：Micrometer 计数器，<b>自进程启动累计</b>，非区间；</li>
 *   <li>{@code noCitationCount}：恒 0（M2 已强制无引用→兜底，不落无引用回答）；</li>
 *   <li>{@code circuitOpenCount}：当前 OPEN 状态熔断器数量（采样快照，非区间累计）；</li>
 *   <li>{@code p95LatencyMs}：{@code ai_chat_latency_seconds} 客户端 P95（自启动累计，非严格区间分位）；</li>
 *   <li>{@code note}：上述口径的中文说明（只加不删；前端质量台 tooltip 直接展示）。</li>
 * </ul>
 *
 * @param chatTotal             答疑总次数（自启动累计，含参数校验失败）
 * @param fallbackCount         兜底次数（low_confidence_queries 区间计数）
 * @param noCitationCount       无引用降级次数（恒 0，M2 已强制无引用→兜底）
 * @param dashscopeFailureCount DashScope ChatModel 调用失败次数（自启动累计）
 * @param circuitOpenCount      当前 OPEN 熔断器数量（采样）
 * @param p95LatencyMs          答疑 P95 时延毫秒（自启动累计客户端分位；不可得为 0）
 * @param note                  口径说明（前端展示，不参与计算）
 */
public record QualityMetricsResponse(
        long chatTotal,
        long fallbackCount,
        long noCitationCount,
        long dashscopeFailureCount,
        int circuitOpenCount,
        long p95LatencyMs,
        String note) {
}
