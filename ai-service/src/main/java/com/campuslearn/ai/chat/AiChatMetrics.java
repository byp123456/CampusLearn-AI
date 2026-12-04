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
 * 答疑指标（T2.8；Spec §8.6 / {@code Implements.md} §12.2 冻结命名；M3 T3.7 质量台扩展）。
 *
 * <ul>
 *   <li>{@code ai_chat_fallback_total{fallback_type}}：兜底次数（含缓存命中的兜底响应，
 *       因为对调用方同样是兜底结果）；</li>
 *   <li>{@code ai_chat_latency_seconds}：答疑时延（所有返回/异常路径统一在 {@code ChatService.chat} finally 记录）；
 *       M3 T3.7 起显式 {@code publishPercentiles(0.95)} 供质量台 §11.9.2 读取 p95
 *       （客户端分位，自进程启动累计，<b>非严格区间分位</b>）；</li>
 *   <li>{@code ai_chat_total}（M3 T3.7）：进入 {@code ChatService.chat} 的次数（含参数校验失败），
 *       自进程启动累计，<b>非区间计数</b>；</li>
 *   <li>{@code ai_chat_dashscope_failure_total}（M3 T3.7）：答疑链路 ChatModel 调用失败次数
 *       （异常/超时/熔断短路；空答案与无引用不计入），自进程启动累计，<b>非区间计数</b>。</li>
 * </ul>
 *
 * <p>Resilience4j 自带 {@code resilience4j.circuitbreaker.state} 指标由 starter 自动注册，本类不重复造；
 * 质量台 {@code circuitOpenCount} 直接对该指标/注册表做 OPEN 状态采样（§11.9.2）。
 */
@Component
public class AiChatMetrics {

    /** 兜底计数指标名（契约 §12.2 冻结）。 */
    public static final String FALLBACK_COUNTER = "ai_chat_fallback_total";
    /** 兜底类型标签名。 */
    public static final String FALLBACK_TYPE_TAG = "fallback_type";
    /** 答疑时延指标名（契约 §12.2 冻结）。 */
    public static final String LATENCY_TIMER = "ai_chat_latency_seconds";
    /** 答疑进入计数指标名（M3 T3.7 质量台 §11.9.2 chatTotal；自启动累计）。 */
    public static final String CHAT_TOTAL_COUNTER = "ai_chat_total";
    /** 答疑 ChatModel 调用失败计数指标名（M3 T3.7 质量台 §11.9.2 dashscopeFailureCount；自启动累计）。 */
    public static final String DASHSCOPE_FAILURE_COUNTER = "ai_chat_dashscope_failure_total";
    /** 质量台 p95 客户端分位（M3 T3.7；客户端分位自启动累计，非严格区间分位）。 */
    public static final double LATENCY_P95_PERCENTILE = 0.95d;

    private final Timer latencyTimer;
    private final Counter chatTotalCounter;
    private final Counter dashscopeFailureCounter;
    private final Map<FallbackType, Counter> fallbackCounters = new EnumMap<>(FallbackType.class);

    public AiChatMetrics(MeterRegistry meterRegistry) {
        this.latencyTimer = Timer.builder(LATENCY_TIMER)
                .description("AI chat latency")
                // M3 T3.7：质量台需要 p95，必须显式发布客户端分位（未配置分位时 Timer 不保留分布）
                .publishPercentiles(LATENCY_P95_PERCENTILE)
                .register(meterRegistry);
        this.chatTotalCounter = Counter.builder(CHAT_TOTAL_COUNTER)
                .description("AI chat request count since startup")
                .register(meterRegistry);
        this.dashscopeFailureCounter = Counter.builder(DASHSCOPE_FAILURE_COUNTER)
                .description("AI chat DashScope chat-model failure count since startup")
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

    /** 记录一次答疑进入（M3 T3.7 {@code ai_chat_total}；含参数校验失败，自启动累计）。 */
    public void recordChat() {
        chatTotalCounter.increment();
    }

    /** 记录一次 ChatModel 调用失败（M3 T3.7 {@code ai_chat_dashscope_failure_total}）。 */
    public void recordDashscopeFailure() {
        dashscopeFailureCounter.increment();
    }
}
