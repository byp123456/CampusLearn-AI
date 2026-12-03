package com.campuslearn.ai.chat;

import com.campuslearn.ai.fallback.FallbackType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;

/**
 * 答疑指标（T2.8；Spec §8.6 / {@code Implements.md} §12.2 冻结命名）。
 *
 * <ul>
 *   <li>{@code ai_chat_fallback_total{fallback_type}}：兜底次数（含缓存命中的兜底响应，
 *       因为对调用方同样是兜底结果）；</li>
 *   <li>{@code ai_chat_latency_seconds}：答疑时延（所有返回/异常路径统一在 {@code ChatService.chat} finally 记录）。</li>
 * </ul>
 *
 * <p>Resilience4j 自带 {@code resilience4j.circuitbreaker.state} 指标由 starter 自动注册，本类不重复造。
 */
@Component
public class AiChatMetrics {

    /** 兜底计数指标名（契约 §12.2 冻结）。 */
    public static final String FALLBACK_COUNTER = "ai_chat_fallback_total";
    /** 兜底类型标签名。 */
    public static final String FALLBACK_TYPE_TAG = "fallback_type";
    /** 答疑时延指标名（契约 §12.2 冻结）。 */
    public static final String LATENCY_TIMER = "ai_chat_latency_seconds";

    private final Timer latencyTimer;
    private final Map<FallbackType, Counter> fallbackCounters = new EnumMap<>(FallbackType.class);

    public AiChatMetrics(MeterRegistry meterRegistry) {
        this.latencyTimer = Timer.builder(LATENCY_TIMER)
                .description("AI chat latency")
                .register(meterRegistry);
        for (FallbackType fallbackType : FallbackType.values()) {
            fallbackCounters.put(fallbackType, Counter.builder(FALLBACK_COUNTER)
                    .description("AI chat fallback count by fallback type")
                    .tag(FALLBACK_TYPE_TAG, fallbackType.name())
                    .register(meterRegistry));
        }
    }

    /** 记录一次兜底（fallbackType 不应为 null；未知类型忽略）。 */
    public void recordFallback(FallbackType fallbackType) {
        if (fallbackType == null) {
            return;
        }
        Counter counter = fallbackCounters.get(fallbackType);
        if (counter != null) {
            counter.increment();
        }
    }

    /** 记录一次答疑时延（纳秒；负值防御为 0）。 */
    public void recordLatency(long latencyNanos) {
        latencyTimer.record(Duration.ofNanos(Math.max(0L, latencyNanos)));
    }
}
