package com.campuslearn.common.security;

import com.campuslearn.common.enums.Role;
import com.campuslearn.common.enums.UserStatus;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Bearer token 认证过滤器：解析 {@code Authorization: Bearer <token>} → Redis 会话 → SecurityContext。
 *
 * <p>冻结/注销用户即使持有未过期 token 也即时 403/2003；无效 token 返回 401/2001（统一响应体）。
 */
public class BearerTokenAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final SessionTokenService sessionTokenService;
    private final SecurityErrorWriter securityErrorWriter;

    public BearerTokenAuthenticationFilter(SessionTokenService sessionTokenService,
                                           SecurityErrorWriter securityErrorWriter) {
        this.sessionTokenService = sessionTokenService;
        this.securityErrorWriter = securityErrorWriter;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            filterChain.doFilter(request, response);
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        Optional<SessionInfo> session = sessionTokenService.getSession(token);
        if (session.isEmpty()) {
            securityErrorWriter.commence(request, response,
                    new InsufficientAuthenticationException("token invalid or expired"));
            return;
        }
        SessionInfo info = session.get();
        if (UserStatus.FROZEN.name().equals(info.status()) || UserStatus.CANCELLED.name().equals(info.status())) {
            securityErrorWriter.writeFrozen(response);
            return;
        }
        UserPrincipal principal = new UserPrincipal(info.userId(), Role.valueOf(info.role()));
        var authentication = new UsernamePasswordAuthenticationToken(principal, token,
                List.of(new SimpleGrantedAuthority("ROLE_" + info.role())));
        SecurityContextHolder.getContext().setAuthentication(authentication);
        filterChain.doFilter(request, response);
    }
}

