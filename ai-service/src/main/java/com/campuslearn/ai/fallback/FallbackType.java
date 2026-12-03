package com.campuslearn.ai.fallback;

/**
 * 兜底类型（冻结枚举，与 {@code Implements.md} §6.1 / M2 Spec §8.3 一致）。
 *
 * <p>M2 T2.6 实际产生：{@link #NONE}（正常/低置信未找到）、{@link #FAQ}（低置信/模型故障 FAQ 兜底）；
 * {@link #OLLAMA}/{@link #HOT_COURSE}/{@link #AI_BUSY} 为 T2.8/T2.9 降级预留值（只加不删）。
 */
public enum FallbackType {
    /** 正常回答，无兜底。 */
    NONE,
    /** 低置信/模型故障 → FAQ 兜底。 */
    FAQ,
    /** 本地 Ollama 简化回答（P1 预留）。 */
    OLLAMA,
    /** 业务侧热门课程降级（T2.9）。 */
    HOT_COURSE,
    /** 业务侧 AI 服务不可用降级（T2.9）。 */
    AI_BUSY
}
