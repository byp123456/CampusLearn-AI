package com.campuslearn.ai.quality;

import com.campuslearn.ai.chat.AiChatMetrics;
import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.common.time.IsoTimes;
import com.campuslearn.ai.common.trace.TraceContext;
import com.campuslearn.ai.fallback.FallbackType;
import com.campuslearn.ai.quality.api.dto.LowConfidenceQueryItem;
import com.campuslearn.ai.quality.api.dto.LowConfidenceQueryPageResponse;
import com.campuslearn.ai.quality.api.dto.QualityMetricsResponse;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * AI 质量台查询服务（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1/§11.9.2）。
 *
 * <ul>
 *   <li><b>低置信列表</b>：{@code low_confidence_queries} 按 page/pageSize/from/to/courseId/fallbackType
 *       过滤，{@code id DESC} 稳定分页（§1.5：pageSize 1–100、page*pageSize ≤10000）；</li>
 *   <li><b>指标</b>：P0 诚实口径（M3 Spec §8 / D-M3-06），逐字段数据源见
 *       {@link QualityMetricsResponse} 类注释与响应 {@code note}；<b>不伪造区间 BI</b>。</li>
 * </ul>
 *
 * <p>参数非法 → {@code 1001}；分页/深翻页非法 → {@code 1002}（§11.9.1 错误码）。
 * 日志只记录筛选条件与计数，不打印 {@code query_preview} 明文内容。
 */
@Slf4j
@Service
public class QualityQueryService {

    /** §1.5 分页默认值/上限。 */
    private static final int DEFAULT_PAGE = 1;
    private static final int DEFAULT_PAGE_SIZE = 10;
    private static final int MAX_PAGE_SIZE = 100;
    private static final long MAX_OFFSET = 10_000L;
    /** §11.9.2 granularity 默认 `day`（取值 hour/day；P0 不分组，仅契约兼容与校验）。 */
    private static final String DEFAULT_GRANULARITY = "day";

    private final LowConfidenceQualityRepository repository;
    private final MeterRegistry meterRegistry;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    public QualityQueryService(LowConfidenceQualityRepository repository,
                               MeterRegistry meterRegistry,
                               CircuitBreakerRegistry circuitBreakerRegistry) {
        this.repository = repository;
        this.meterRegistry = meterRegistry;
        this.circuitBreakerRegistry = circuitBreakerRegistry;
    }

    /**
     * 低置信 query 分页列表（§11.9.1）。
     *
     * @throws BizException {@code 1001} 参数非法；{@code 1002} 分页非法/深翻页超限
     */
    @Transactional(readOnly = true)
    public LowConfidenceQueryPageResponse listLowConfidence(Integer page, Integer pageSize,
                                                            String from, String to,
                                                            Long courseId, String fallbackType) {
        int effectivePage = page == null ? DEFAULT_PAGE : page;
        int effectivePageSize = pageSize == null ? DEFAULT_PAGE_SIZE : pageSize;
        if (effectivePage < 1) {
            throw new BizException(ErrorCode.PARAM_INVALID, "page 必须 ≥1");
        }
        if (effectivePageSize < 1 || effectivePageSize > MAX_PAGE_SIZE) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "pageSize 必须在 1–" + MAX_PAGE_SIZE + " 之间");
        }
        if ((long) effectivePage * effectivePageSize > MAX_OFFSET) {
            throw new BizException(ErrorCode.PAGINATION_INVALID,
                    "深翻页超出上限，请缩小范围或增加筛选条件");
        }
        if (courseId != null && courseId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        FallbackType effectiveFallbackType = parseFallbackType(fallbackType);
        QualityTimeRange range = QualityTimeRange.parse(from, to, false);

        LowConfidenceQueryFilter filter = new LowConfidenceQueryFilter(
                courseId, effectiveFallbackType, range.from(), range.to());
        long total = repository.count(filter);
        int offset = (effectivePage - 1) * effectivePageSize;
        List<LowConfidenceQueryRow> rows = total == 0
                ? List.of()
                : repository.findPage(filter, effectivePageSize, offset);
        long totalPages = total == 0 ? 0 : (total + effectivePageSize - 1) / effectivePageSize;
        List<LowConfidenceQueryItem> records = rows.stream().map(QualityQueryService::toItem).toList();
        log.info("quality low-confidence listed traceId={} page={} pageSize={} total={} courseId={} fallbackType={} from={} to={}",
                TraceContext.currentTraceId(), effectivePage, effectivePageSize, total, courseId,
                effectiveFallbackType, from, to);
        return new LowConfidenceQueryPageResponse(records, effectivePage, effectivePageSize, total, totalPages);
    }

    /**
     * 降级/熔断指标（§11.9.2；字段与 §9.2 同名同义）。
     *
     * @throws BizException {@code 1001} from/to 缺失或非法、granularity 非法、from > to
     */
    @Transactional(readOnly = true)
    public QualityMetricsResponse metrics(String from, String to, String granularity) {
        QualityTimeRange range = QualityTimeRange.parse(from, to, true);
        String effectiveGranularity = parseGranularity(granularity);

        long fallbackCount = repository.count(LowConfidenceQueryFilter.range(range.from(), range.to()));
        long chatTotal = counterValue(AiChatMetrics.CHAT_TOTAL_COUNTER);
        long dashscopeFailureCount = counterValue(AiChatMetrics.DASHSCOPE_FAILURE_COUNTER);
        int circuitOpenCount = circuitOpenCount();
        long p95LatencyMs = p95LatencyMs();
        log.info("quality metrics traceId={} from={} to={} granularity={} fallbackCount={} chatTotal={} dashscopeFailureCount={} circuitOpenCount={} p95LatencyMs={}",
                TraceContext.currentTraceId(), from, to, effectiveGranularity, fallbackCount, chatTotal,
                dashscopeFailureCount, circuitOpenCount, p95LatencyMs);
        // noCitationCount 恒 0：M2 已强制「无引用即兜底」，不存在未引用回答被记录（§11.9.2 / M3 Spec §8）
        return new QualityMetricsResponse(chatTotal, fallbackCount, 0L, dashscopeFailureCount,
                circuitOpenCount, p95LatencyMs, metricsNote(effectiveGranularity));
    }

    // ------------------------------------------------------------------ metrics sources

    /** Micrometer 计数器累计值（自进程启动；未注册/不可得按 0）。 */
    private long counterValue(String meterName) {
        Counter counter = meterRegistry.find(meterName).counter();
        return counter == null ? 0L : (long) counter.count();
    }

    /** 当前 OPEN 状态熔断器数量（快照采样，非区间累计；含答疑/embedding/推荐重排实例）。 */
    private int circuitOpenCount() {
        int open = 0;
        for (CircuitBreaker breaker : circuitBreakerRegistry.getAllCircuitBreakers()) {
            if (breaker.getState() == CircuitBreaker.State.OPEN) {
                open++;
            }
        }
        return open;
    }

    /** {@code ai_chat_latency_seconds} 客户端 P95（自启动累计；不可得返回 0，口径在 note 注明）。 */
    private long p95LatencyMs() {
        Timer timer = meterRegistry.find(AiChatMetrics.LATENCY_TIMER).timer();
        if (timer == null) {
            return 0L;
        }
        Double p95 = timer.percentile(AiChatMetrics.LATENCY_P95_PERCENTILE, TimeUnit.MILLISECONDS);
        if (p95 == null || p95.isNaN() || p95.isInfinite() || p95 < 0) {
            return 0L;
        }
        return Math.round(p95);
    }

    // ------------------------------------------------------------------ helpers

    private static LowConfidenceQueryItem toItem(LowConfidenceQueryRow row) {
        return new LowConfidenceQueryItem(
                row.id(),
                row.traceId(),
                row.userId(),
                row.courseId(),
                row.queryHash(),
                row.queryPreview(),
                row.topSimilarity(),
                row.fallbackType().name(),
                IsoTimes.toIso(row.createdAt()));
    }

    /** §6.1 枚举解析；空/null 表示不过滤，非法 → 1001。 */
    private static FallbackType parseFallbackType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return FallbackType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "fallbackType 非法（可选值 NONE/FAQ/OLLAMA/HOT_COURSE/AI_BUSY）");
        }
    }

    /** §11.9.2 granularity 解析：缺省 day；仅允许 hour/day，非法 → 1001。 */
    private static String parseGranularity(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_GRANULARITY;
        }
        String normalized = raw.trim().toLowerCase(Locale.ROOT);
        if (!"hour".equals(normalized) && !"day".equals(normalized)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "granularity 仅支持 hour/day");
        }
        return normalized;
    }

    /** 指标口径说明（写入响应 note；前端质量台 tooltip 直接展示，禁止伪造准确 BI）。 */
    static String metricsNote(String granularity) {
        return "P0 诚实口径（M3 Spec §8 / D-M3-06）："
                + "fallbackCount=low_confidence_queries 区间计数（仅低置信/检索失败兜底落库的 query，非全部兜底场景）；"
                + "chatTotal=ai_chat_total 计数器（自进程启动累计，含参数校验失败，非区间）；"
                + "noCitationCount 恒为 0（M2 已强制无引用→兜底，不落无引用回答）；"
                + "dashscopeFailureCount=答疑 ChatModel 调用失败计数（异常/超时/熔断短路；自启动累计，embedding 检索失败不计入）；"
                + "circuitOpenCount=当前 OPEN 状态熔断器数量（采样快照，非区间累计；含 dashscope-chat/dashscope-embedding/dashscope-rerank）；"
                + "p95LatencyMs=ai_chat_latency_seconds 客户端 P95（自启动累计，非严格区间分位；不可得为 0）；"
                + "granularity=" + granularity + " 仅契约兼容，P0 返回单一汇总、不按时间分桶。";
    }
}
