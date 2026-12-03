package com.campuslearn.ai.common.trace;

import org.slf4j.MDC;

import java.util.UUID;
import java.util.regex.Pattern;

/**
 * 全链路追踪 ID 上下文（SLF4J MDC）。
 *
 * <p>约定：入站 Header 为 {@code X-Trace-Id}；合法值复用，非法/缺失时生成 16 位小写十六进制；
 * 响应头与响应体 {@code traceId} 必须与日志 MDC 一致（对齐业务单体同名实现）。
 */
public final class TraceContext {

    public static final String MDC_KEY = "traceId";
    public static final String HEADER = "X-Trace-Id";

    private static final Pattern VALID_TRACE_ID = Pattern.compile("^[A-Za-z0-9_-]{8,64}$");
    private static final int GENERATED_LENGTH = 16;

    private TraceContext() {
    }

    public static String currentTraceId() {
        return MDC.get(MDC_KEY);
    }

    public static void set(String traceId) {
        MDC.put(MDC_KEY, traceId);
    }

    public static void clear() {
        MDC.remove(MDC_KEY);
    }

    /**
     * 复用合法入站 traceId，否则生成新的。
     */
    public static String normalizeOrGenerate(String incomingTraceId) {
        if (incomingTraceId != null && VALID_TRACE_ID.matcher(incomingTraceId).matches()) {
            return incomingTraceId;
        }
        return generate();
    }

    static String generate() {
        String raw = UUID.randomUUID().toString().replace("-", "");
        return raw.substring(0, GENERATED_LENGTH);
    }
}
