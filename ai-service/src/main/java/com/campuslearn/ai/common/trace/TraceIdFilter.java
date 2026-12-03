package com.campuslearn.ai.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 入站 traceId 过滤器：读取/生成 traceId → 写入 MDC 与响应头 → 请求结束清理。
 *
 * <p>位于过滤器链最前，保证内部签名过滤器拒绝请求时也能返回/记录同一个 traceId。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    /** 请求级 traceId 缓存，保证 REQUEST 与 ERROR dispatch 使用同一个 ID。 */
    public static final String REQUEST_ATTRIBUTE = TraceIdFilter.class.getName() + ".traceId";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String existing = (String) request.getAttribute(REQUEST_ATTRIBUTE);
        String traceId = existing != null
                ? existing
                : TraceContext.normalizeOrGenerate(request.getHeader(TraceContext.HEADER));
        request.setAttribute(REQUEST_ATTRIBUTE, traceId);
        TraceContext.set(traceId);
        response.setHeader(TraceContext.HEADER, traceId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            TraceContext.clear();
        }
    }

    @Override
    protected boolean shouldNotFilterErrorDispatch() {
        return false;
    }
}
