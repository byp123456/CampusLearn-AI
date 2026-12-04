package com.campuslearn.ai.quality;

import com.campuslearn.ai.chat.AiChatMetrics;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * M3 T3.7 质量台指标打点单测（{@code Implements.md} v1.5.1 §11.9.2）：
 * {@code ai_chat_total}、{@code ai_chat_dashscope_failure_total} 与 {@code ai_chat_latency_seconds}
 * 的 p95 客户端分位发布（quality 查询服务读取口径的底层保证）。
 */
class QualityChatMetricsTest {

    private SimpleMeterRegistry meterRegistry;
    private AiChatMetrics metrics;

    @BeforeEach
    void setUp() {
        meterRegistry = new SimpleMeterRegistry();
        metrics = new AiChatMetrics(meterRegistry);
    }

    @Test
    @DisplayName("ai_chat_total：进入答疑计数（自启动累计计数器）")
    void chatTotalCounterIncrements() {
        metrics.recordChat();
        metrics.recordChat();
        metrics.recordChat();

        Counter counter = meterRegistry.find(AiChatMetrics.CHAT_TOTAL_COUNTER).counter();
        assertNotNull(counter, "质量台依赖 ai_chat_total 计数器");
        assertEquals(3.0d, counter.count(), 1e-9);
    }

    @Test
    @DisplayName("ai_chat_dashscope_failure_total：ChatModel 失败计数（异常/超时/熔断短路）")
    void dashscopeFailureCounterIncrements() {
        metrics.recordDashscopeFailure();
        metrics.recordDashscopeFailure();

        Counter counter = meterRegistry.find(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER).counter();
        assertNotNull(counter, "质量台依赖 ai_chat_dashscope_failure_total 计数器");
        assertEquals(2.0d, counter.count(), 1e-9);
    }

    @Test
    @DisplayName("ai_chat_latency_seconds 发布 P95 客户端分位：Timer.percentile(0.95) 可读且与记录值一致")
    void latencyTimerPublishesP95Percentile() {
        for (int i = 0; i < 100; i++) {
            metrics.recordLatency(50_000_000L); // 50ms
        }

        Timer timer = meterRegistry.find(AiChatMetrics.LATENCY_TIMER).timer();
        assertNotNull(timer);
        assertEquals(100, timer.count());
        Double p95 = timer.percentile(AiChatMetrics.LATENCY_P95_PERCENTILE, TimeUnit.MILLISECONDS);
        assertNotNull(p95, "必须发布 P95 客户端分位，否则质量台 p95LatencyMs 只能恒为 0");
        // Micrometer 客户端分位基于指数直方图桶边界，为近似值（§11.9.2 已声明非严格分位）
        assertEquals(50.0d, p95, 5.0d);
    }
}
