package com.campuslearn.ai.chat;

import com.campuslearn.ai.fallback.FallbackType;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * T2.8 答疑指标单测（Spec §8.6 / §12.2 冻结命名）：
 * {@code ai_chat_fallback_total{fallback_type}} counter 与 {@code ai_chat_latency_seconds} timer。
 */
class AiChatMetricsTest {

    private SimpleMeterRegistry meterRegistry;
    private AiChatMetrics metrics;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        metrics = new AiChatMetrics(meterRegistry);
    }

    @Test
    @DisplayName("ai_chat_fallback_total：按 fallback_type 标签累计（FAQ/NONE 独立计数）")
    void fallbackCounterTaggedByFallbackType() {
        assertEquals(0.0d, fallbackCount(FallbackType.FAQ));
        assertEquals(0.0d, fallbackCount(FallbackType.NONE));

        metrics.recordFallback(FallbackType.FAQ);
        metrics.recordFallback(FallbackType.FAQ);
        metrics.recordFallback(FallbackType.NONE);

        assertEquals(2.0d, fallbackCount(FallbackType.FAQ));
        assertEquals(1.0d, fallbackCount(FallbackType.NONE));
        assertEquals(0.0d, fallbackCount(FallbackType.AI_BUSY));
    }

    @Test
    @DisplayName("所有冻结 fallbackType 均有独立 counter 标签（NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY）")
    void allFallbackTypesHaveCounters() {
        for (FallbackType type : FallbackType.values()) {
            assertNotNull(meterRegistry.find(AiChatMetrics.FALLBACK_COUNTER)
                    .tag(AiChatMetrics.FALLBACK_TYPE_TAG, type.name()).counter(),
                    "fallbackType=" + type + " 缺少 counter");
        }
    }

    @Test
    @DisplayName("ai_chat_latency_seconds：timer 记录次数与累计耗时")
    void latencyTimerRecordsAllPaths() {
        metrics.recordLatency(1_500_000L);
        metrics.recordLatency(2_500_000L);

        Timer timer = meterRegistry.find(AiChatMetrics.LATENCY_TIMER).timer();
        assertNotNull(timer);
        assertEquals(2, timer.count());
        assertTrue(timer.totalTime(java.util.concurrent.TimeUnit.NANOSECONDS) >= 4_000_000L);
    }

    @Test
    @DisplayName("负耗时防御：不抛异常且仍记录（clock 回拨防御）")
    void negativeLatencyIsClamped() {
        metrics.recordLatency(-1L);
        Timer timer = meterRegistry.find(AiChatMetrics.LATENCY_TIMER).timer();
        assertNotNull(timer);
        assertEquals(1, timer.count());
    }

    private double fallbackCount(FallbackType type) {
        Counter counter = meterRegistry.find(AiChatMetrics.FALLBACK_COUNTER)
                .tag(AiChatMetrics.FALLBACK_TYPE_TAG, type.name()).counter();
        return counter == null ? 0.0d : counter.count();
    }
}
