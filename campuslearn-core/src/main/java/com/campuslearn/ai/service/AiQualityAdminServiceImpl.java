package com.campuslearn.ai.service;

import com.campuslearn.ai.client.InternalAiClient;
import com.campuslearn.ai.dto.LowConfidenceQueryCommand;
import com.campuslearn.ai.dto.LowConfidenceQueryPageResult;
import com.campuslearn.ai.dto.QualityMetricsCommand;
import com.campuslearn.ai.dto.QualityMetricsResult;
import com.campuslearn.ai.vo.LowConfidenceQueryVO;
import com.campuslearn.ai.vo.QualityMetricsVO;
import com.campuslearn.common.api.PageGuard;
import com.campuslearn.common.api.PageResult;
import com.campuslearn.common.enums.FallbackType;
import com.campuslearn.common.error.ErrorCode;
import com.campuslearn.common.exception.BizException;
import com.campuslearn.common.trace.TraceContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Locale;

/**
 * AI 质量台应用服务实现（M3 T3.7/T3.8，{@code Implements.md} v1.5.1 §9.1/§9.2）。
 *
 * <p>职责边界：Controller 只做路由与 {@code @PreAuthorize('OPERATOR','ADMIN')}；本类做
 * 参数守门（分页 §1.5 / from·to ISO-8601 / fallbackType 枚举）、内部转发、内部错误码脱敏映射、
 * VO 组装。低置信数据与指标权威来源均为 ai-service（§11.9），业务侧不落库、不做二次统计。
 *
 * <p>不做课程存在性校验：{@code courseId} 是列表过滤维度而非目标资源，不存在时返回空列表
 * （契约 §9.1 未定义 3001；与 FAQ 管理不同）。
 */
@Slf4j
@Service
public class AiQualityAdminServiceImpl implements AiQualityAdminService {

    /** §11.9.2 granularity 缺省 day（P0 仅契约兼容与校验）。 */
    private static final String DEFAULT_GRANULARITY = "day";

    private final InternalAiClient internalAiClient;

    public AiQualityAdminServiceImpl(InternalAiClient internalAiClient) {
        this.internalAiClient = internalAiClient;
    }

    @Override
    public PageResult<LowConfidenceQueryVO> listLowConfidence(String from, String to, Long courseId,
                                                              String fallbackType, int page, int pageSize) {
        PageGuard.validate(page, pageSize);
        if (courseId != null && courseId <= 0) {
            throw new BizException(ErrorCode.PARAM_INVALID, "courseId 必须为正整数");
        }
        FallbackType effectiveFallbackType = parseFallbackType(fallbackType);
        validateTimeRange(from, to, false);

        LowConfidenceQueryPageResult result;
        try {
            result = internalAiClient.lowConfidenceQueries(new LowConfidenceQueryCommand(
                    from, to, courseId, effectiveFallbackType, page, pageSize));
        } catch (RuntimeException e) {
            throw forwardError(e, "quality low-confidence");
        }
        List<LowConfidenceQueryVO> records = result.records() == null ? List.of()
                : result.records().stream()
                        .map(item -> new LowConfidenceQueryVO(item.id(), item.traceId(), item.userId(),
                                item.courseId(), item.queryHash(), item.queryPreview(),
                                item.topSimilarity(), item.fallbackType(), item.createdAt()))
                        .toList();
        long total = result.total() == null ? records.size() : result.total();
        long effectivePage = result.page() == null ? page : result.page();
        long effectivePageSize = result.pageSize() == null ? pageSize : result.pageSize();
        long totalPages = result.totalPages() == null
                ? (total == 0 ? 0 : (total + effectivePageSize - 1) / effectivePageSize)
                : result.totalPages();
        log.info("quality low-confidence forwarded page={} pageSize={} total={} courseId={} fallbackType={} traceId={}",
                effectivePage, effectivePageSize, total, courseId, effectiveFallbackType,
                TraceContext.currentTraceId());
        return new PageResult<>(records, effectivePage, effectivePageSize, total, totalPages);
    }

    @Override
    public QualityMetricsVO metrics(String from, String to, String granularity) {
        validateTimeRange(from, to, true);
        String effectiveGranularity = parseGranularity(granularity);
        QualityMetricsResult result;
        try {
            result = internalAiClient.qualityMetrics(
                    new QualityMetricsCommand(from, to, effectiveGranularity));
        } catch (RuntimeException e) {
            throw forwardError(e, "quality metrics");
        }
        log.info("quality metrics forwarded granularity={} traceId={}",
                effectiveGranularity, TraceContext.currentTraceId());
        return QualityMetricsVO.from(result);
    }

    // ------------------------------------------------------------------ validation

    /** from/to 校验：ISO-8601 带时区偏移（§1.9）；required=true 时二者必填；两者都有时 from ≤ to。 */
    private static void validateTimeRange(String from, String to, boolean required) {
        OffsetDateTime fromTime = parseIncomingTime(from, "from");
        OffsetDateTime toTime = parseIncomingTime(to, "to");
        if (required && (fromTime == null || toTime == null)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "from/to 必填（ISO-8601 带时区偏移）");
        }
        if (fromTime != null && toTime != null && fromTime.isAfter(toTime)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "from 不能晚于 to");
        }
    }

    private static OffsetDateTime parseIncomingTime(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    field + " 必须为 ISO-8601 带时区偏移的时间（如 2026-12-04T10:00:00+08:00）");
        }
    }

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

    // ------------------------------------------------------------------ helpers

    /** 内部错误码/细节不得直出公网（§11 通用约定）；映射规则见 {@link AiForwardErrors}。 */
    private RuntimeException forwardError(RuntimeException cause, String action) {
        log.warn("quality forward failed action={} traceId={} error={}",
                action, TraceContext.currentTraceId(), cause.getClass().getSimpleName());
        return AiForwardErrors.map(cause);
    }
}
