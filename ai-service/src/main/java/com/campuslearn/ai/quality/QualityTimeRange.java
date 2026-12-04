package com.campuslearn.ai.quality;

import com.campuslearn.ai.common.error.BizException;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.common.time.IsoTimes;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;

/**
 * 质量台时间区间（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1/§11.9.2）：ISO-8601（§1.9，必须带时区偏移）
 * → {@code Asia/Shanghai} 下的 {@code timestamp(3)} 比较值，闭区间 {@code [from, to]}。
 *
 * <p>口径：
 * <ul>
 *   <li>参数非法（无法解析/缺偏移）→ {@code 1001}；</li>
 *   <li>{@code from > to} → {@code 1001}；</li>
 *   <li>低置信列表 from/to 均可选（缺省不限制）；指标接口根据 §11.9.2 要求二者必填，
 *       由 {@code QualityQueryService} 传入 {@code required=true} 校验。</li>
 * </ul>
 */
final class QualityTimeRange {

    private final LocalDateTime from;
    private final LocalDateTime to;

    private QualityTimeRange(LocalDateTime from, LocalDateTime to) {
        this.from = from;
        this.to = to;
    }

    /** 解析区间；{@code required=true} 时任一缺失 → 1001。 */
    static QualityTimeRange parse(String fromRaw, String toRaw, boolean required) {
        LocalDateTime from = parseOne(fromRaw, "from");
        LocalDateTime to = parseOne(toRaw, "to");
        if (required && (from == null || to == null)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "from/to 必填（ISO-8601 带时区偏移）");
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "from 不能晚于 to");
        }
        return new QualityTimeRange(from, to);
    }

    private static LocalDateTime parseOne(String raw, String field) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            // §1.9：接口时间一律 ISO-8601 带偏移；缺偏移视为非法（避免服务端时区歧义）
            OffsetDateTime parsed = OffsetDateTime.parse(raw.trim());
            return parsed.atZoneSameInstant(IsoTimes.ZONE_SHANGHAI).toLocalDateTime();
        } catch (DateTimeParseException e) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    field + " 必须为 ISO-8601 带时区偏移的时间（如 2026-12-04T10:00:00+08:00）");
        }
    }

    /** from（含）；null=不限制。 */
    LocalDateTime from() {
        return from;
    }

    /** to（含）；null=不限制。 */
    LocalDateTime to() {
        return to;
    }
}
