package com.campuslearn.common.web;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 请求元信息提取：用于审计日志的 IP（脱敏网段）与 User-Agent（截断）。
 */
public final class RequestInfo {

    public static final String UNKNOWN_IP = "unknown";
    public static final int MAX_USER_AGENT_LENGTH = 256;

    /** 仅当部署在可信反向代理之后才信任 X-Forwarded-For（防伪造绕过限流/污染审计）。 */
    private static volatile boolean trustForwardedFor = false;

    public static void setTrustForwardedFor(boolean trust) {
        trustForwardedFor = trust;
    }

    private RequestInfo() {
    }

    public record IpAndUserAgent(String ip, String userAgent) {
    }

    /**
     * 无 Web 请求上下文（如定时任务）时返回 null。
     */
    public static IpAndUserAgent current() {
        var attributes = RequestContextHolder.getRequestAttributes();
        if (!(attributes instanceof ServletRequestAttributes servletAttributes)) {
            return null;
        }
        HttpServletRequest request = servletAttributes.getRequest();
        return new IpAndUserAgent(maskIp(clientIp(request)), truncate(request.getHeader("User-Agent")));
    }

    static String clientIp(HttpServletRequest request) {
        if (trustForwardedFor) {
            String forwarded = request.getHeader("X-Forwarded-For");
            if (forwarded != null && !forwarded.isBlank()) {
                return forwarded.split(",")[0].trim();
            }
        }
        return request.getRemoteAddr();
    }

    /**
     * 只保留网段：IPv4 保留前 3 段，IPv6 保留前 4 组。
     */
    static String maskIp(String ip) {
        if (ip == null || ip.isBlank()) {
            return UNKNOWN_IP;
        }
        if (ip.contains(":")) {
            String[] parts = ip.split(":");
            StringBuilder builder = new StringBuilder();
            for (int i = 0; i < Math.min(4, parts.length); i++) {
                if (i > 0) {
                    builder.append(':');
                }
                builder.append(parts[i]);
            }
            return builder.append("::").toString();
        }
        String[] parts = ip.split("\\.");
        if (parts.length == 4) {
            return parts[0] + "." + parts[1] + "." + parts[2] + ".0";
        }
        return UNKNOWN_IP;
    }

    static String truncate(String userAgent) {
        if (userAgent == null) {
            return null;
        }
        return userAgent.length() > MAX_USER_AGENT_LENGTH
                ? userAgent.substring(0, MAX_USER_AGENT_LENGTH)
                : userAgent;
    }
}

