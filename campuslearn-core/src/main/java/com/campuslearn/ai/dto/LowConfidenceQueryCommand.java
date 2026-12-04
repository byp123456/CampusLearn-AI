package com.campuslearn.ai.dto;

import com.campuslearn.common.enums.FallbackType;

/**
 * 内部低置信 query 列表查询命令（M3 T3.7，{@code Implements.md} v1.5.1 §11.9.1）。
 *
 * <p>作为 GET query 参数由 {@link com.campuslearn.ai.client.InternalAiClient#lowConfidenceQueries}
 * 转发到 ai-service {@code GET /internal/v1/quality/low-confidence}；from/to 为 ISO-8601 带偏移字符串
 * （服务端 ai-service 二次校验，非法 → 1001）。
 *
 * @param from         创建时间下界（ISO-8601 带时区偏移，可空）
 * @param to           创建时间上界（ISO-8601 带时区偏移，可空）
 * @param courseId     课程过滤（可空）
 * @param fallbackType 兜底类型过滤（§6.1 枚举，可空）
 * @param page         页码（≥1；业务侧 PageGuard 守门）
 * @param pageSize     每页条数（1–100）
 */
public record LowConfidenceQueryCommand(
        String from,
        String to,
        Long courseId,
        FallbackType fallbackType,
        int page,
        int pageSize) {
}
