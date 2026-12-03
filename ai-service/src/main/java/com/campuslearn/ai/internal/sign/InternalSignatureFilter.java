package com.campuslearn.ai.internal.sign;

import com.campuslearn.ai.common.api.ApiResponse;
import com.campuslearn.ai.common.error.ErrorCode;
import com.campuslearn.ai.common.trace.TraceContext;
import com.campuslearn.ai.config.InternalSignProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * 内部接口签名过滤器：{@code /internal/v1/**} 全部强制校验 {@code Implements.md} §2 内部签名。
 *
 * <p>校验顺序（fail-fast，失败响应不泄露失败细节）：
 * <ol>
 *   <li>四个 X-Internal-* 请求头齐全 → 缺失 = 2010（401）；</li>
 *   <li>时间戳可解析且与服务器时间偏差 ≤ ±window → 超出 = 2010（401）；</li>
 *   <li>caller 必须为 {@code business-monolith} → 不匹配 = 2012（403）；</li>
 *   <li>HMAC-SHA256 签名匹配（支持 secret / secret-next 双密钥轮换）→ 不匹配 = 2010（401）；</li>
 *   <li>nonce Redis {@code SET NX EX 300} 成功 → 重复 = 2011（401）。</li>
 * </ol>
 *
 * <p>nonce 只在签名通过后才消费，避免攻击者用错误签名耗尽合法 nonce。
 * 请求体在最前面缓存原始字节，保证 sha256 与下游 controller 读取内容一致（UTF-8 原字节）。
 *
 * <p>选择：{@code /internal/v1/health} 同样要求签名（契约 §2 适用"所有 /internal/v1/** 接口"、
 * §11.3 健康探测由业务单体签名调用），不放行匿名访问。
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class InternalSignatureFilter extends OncePerRequestFilter {

    public static final String HEADER_SIGN = "X-Internal-Sign";
    public static final String HEADER_TIMESTAMP = "X-Internal-Timestamp";
    public static final String HEADER_NONCE = "X-Internal-Nonce";
    public static final String HEADER_CALLER = "X-Internal-Caller";

    private static final String INTERNAL_PATH_PREFIX = "/internal/v1/";
    private static final int MAX_NONCE_LENGTH = 128;

    private final InternalSignProperties properties;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;

    public InternalSignatureFilter(InternalSignProperties properties,
                                   StringRedisTemplate redisTemplate,
                                   ObjectMapper objectMapper) {
        this.properties = properties;
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String uri = request.getRequestURI();
        return uri == null || !uri.startsWith(INTERNAL_PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        CachedBodyHttpServletRequest wrapped;
        try {
            wrapped = new CachedBodyHttpServletRequest(request);
        } catch (IOException e) {
            log.error("failed to read internal request body, traceId={}", traceId(request));
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }

        String sign = request.getHeader(HEADER_SIGN);
        String timestampRaw = request.getHeader(HEADER_TIMESTAMP);
        String nonce = request.getHeader(HEADER_NONCE);
        String caller = request.getHeader(HEADER_CALLER);

        // 1) 请求头齐全性：缺失一律按签名失败处理（契约 §2.3，不区分具体缺失项）
        if (isBlank(sign) || isBlank(timestampRaw) || isBlank(nonce) || isBlank(caller)
                || nonce.length() > MAX_NONCE_LENGTH) {
            log.warn("internal sign rejected: missing/invalid headers path={} traceId={}",
                    request.getRequestURI(), traceId(request));
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }

        // 2) 时间窗 ±window 秒
        long timestamp;
        try {
            timestamp = Long.parseLong(timestampRaw.trim());
        } catch (NumberFormatException e) {
            log.warn("internal sign rejected: unparsable timestamp path={} traceId={}",
                    request.getRequestURI(), traceId(request));
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }
        long windowSeconds = properties.getTimestampWindowSeconds() > 0
                ? properties.getTimestampWindowSeconds()
                : 300L;
        long now = System.currentTimeMillis();
        long windowMillis = windowSeconds * 1000L;
        if (timestamp < now - windowMillis || timestamp > now + windowMillis) {
            log.warn("internal sign rejected: timestamp out of window path={} traceId={}",
                    request.getRequestURI(), traceId(request));
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }

        // 3) caller 白名单
        if (!properties.getAllowedCaller().equals(caller)) {
            log.warn("internal sign rejected: caller forbidden path={} caller={} traceId={}",
                    request.getRequestURI(), caller, traceId(request));
            reject(request, response, ErrorCode.INTERNAL_CALLER_FORBIDDEN);
            return;
        }

        // 4) HMAC 签名（双密钥轮换：任一非空密钥匹配即通过）
        List<String> secrets = configuredSecrets();
        if (secrets.isEmpty()) {
            log.error("internal sign rejected: INTERNAL_SIGN_SECRET is not configured, traceId={}",
                    traceId(request));
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }
        String signString = InternalSignStrings.buildSignString(
                request.getMethod(),
                request.getRequestURI(),
                InternalSignStrings.sortedQueryString(request.getQueryString()),
                wrapped.getCachedBody(),
                timestamp,
                nonce);
        boolean signatureMatched = secrets.stream()
                .anyMatch(secret -> InternalSignStrings.constantTimeEquals(
                        InternalSignStrings.hmacSha256Hex(secret, signString), sign));
        if (!signatureMatched) {
            log.warn("internal sign rejected: signature mismatch path={} traceId={}",
                    request.getRequestURI(), traceId(request));
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }

        // 5) nonce 去重（Redis SET NX EX window）
        String nonceKey = properties.getNonceKeyPrefix() + nonce;
        Boolean fresh;
        try {
            fresh = redisTemplate.opsForValue()
                    .setIfAbsent(nonceKey, "1", Duration.ofSeconds(windowSeconds));
        } catch (RuntimeException e) {
            log.error("internal sign rejected: nonce store unavailable path={} traceId={}",
                    request.getRequestURI(), traceId(request), e);
            reject(request, response, ErrorCode.INTERNAL_SIGN_INVALID);
            return;
        }
        if (!Boolean.TRUE.equals(fresh)) {
            log.warn("internal sign rejected: nonce replay path={} traceId={}",
                    request.getRequestURI(), traceId(request));
            reject(request, response, ErrorCode.INTERNAL_NONCE_REPLAY);
            return;
        }

        filterChain.doFilter(wrapped, response);
    }

    private List<String> configuredSecrets() {
        List<String> secrets = new ArrayList<>(2);
        if (!isBlank(properties.getSecret())) {
            secrets.add(properties.getSecret());
        }
        if (!isBlank(properties.getSecretNext())) {
            secrets.add(properties.getSecretNext());
        }
        return secrets;
    }

    private void reject(HttpServletRequest request, HttpServletResponse response, ErrorCode errorCode)
            throws IOException {
        String traceId = traceId(request);
        response.setStatus(errorCode.httpStatus());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setHeader(TraceContext.HEADER, traceId);
        objectMapper.writeValue(response.getOutputStream(), ApiResponse.fail(errorCode, traceId));
    }

    private String traceId(HttpServletRequest request) {
        String current = TraceContext.currentTraceId();
        return current != null ? current : TraceContext.normalizeOrGenerate(request.getHeader(TraceContext.HEADER));
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
