package com.campuslearn.ai.vo;

import com.campuslearn.ai.dto.QualityMetricsResult;

/**
 * 公网降级/熔断统计 VO（M3 T3.7/T3.8，{@code Implements.md} v1.5.1 §9.2）：
 * 字段与内部 §11.9.2 同名同义；{@code note} 为 ai-service 返回的口径说明（前端质量台 tooltip 展示）。
 *
 * <p>诚实口径（M3 Spec §8 / D-M3-06）：{@code fallbackCount} 为低置信质量数据区间计数；
 * {@code chatTotal}/{@code dashscopeFailureCount} 为进程启动累计（非区间）；
 * {@code noCitationCount} 恒 0；{@code circuitOpenCount} 为当前 OPEN 熔断器采样；
 * {@code p95LatencyMs} 为自启动累计客户端 P95（近似）。
 *
 * @param chatTotal             答疑总次数（进程启动累计）
 * @param fallbackCount         兜底次数（区间计数）
 * @param noCitationCount       无引用降级次数（恒 0）
 * @param dashscopeFailureCount DashScope ChatModel 失败次数（进程启动累计）
 * @param circuitOpenCount      当前 OPEN 熔断器数量（采样）
 * @param p95LatencyMs          答疑 P95 时延毫秒（近似）
 * @param note                  口径说明（不参与计算）
 */
public record QualityMetricsVO(
        long chatTotal,
        long fallbackCount,
        long noCitationCount,
        long dashscopeFailureCount,
        long circuitOpenCount,
        long p95LatencyMs,
        String note) {

    /** 内部结果 → 公网 VO（null 防御为 0，避免 ai-service 字段缺失导致 NPE）。 */
    public static QualityMetricsVO from(QualityMetricsResult result) {
        return new QualityMetricsVO(
                valueOrZero(result.chatTotal()),
                valueOrZero(result.fallbackCount()),
                valueOrZero(result.noCitationCount()),
                valueOrZero(result.dashscopeFailureCount()),
                valueOrZero(result.circuitOpenCount()),
                valueOrZero(result.p95LatencyMs()),
                result.note());
    }

    private static long valueOrZero(Long value) {
        return value == null ? 0L : value;
    }
}
