package com.Hamalog.security.jwt;

import com.Hamalog.exception.member.AccountDeletionScheduledException;
import com.Hamalog.security.CustomUserDetails;
import com.Hamalog.security.RequestPaths;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.security.filter.TrustedProxyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Set;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

@Slf4j
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final Set<String> PUBLIC_AUTH_PATHS = Set.of(
            "/auth/login", "/auth/signup", "/auth/check-email", "/auth/refresh", "/auth/account/restore",
            "/oauth2/kakao/token", "/oauth2/apple/token");

    private final JwtTokenProvider jwtTokenProvider;
    private final UserDetailsService userDetailsService;
    private final TrustedProxyService trustedProxyService;

    public JwtAuthenticationFilter(JwtTokenProvider jwtTokenProvider, UserDetailsService userDetailsService,
                                   TrustedProxyService trustedProxyService) {
        this.jwtTokenProvider = jwtTokenProvider;
        this.userDetailsService = userDetailsService;
        this.trustedProxyService = trustedProxyService;
    }

    @Override
    protected void doFilterInternal(
        HttpServletRequest request,
        HttpServletResponse response,
        FilterChain filterChain
    ) throws ServletException, IOException {

        String token = resolveToken(request);
        String clientIp = getClientIpAddress(request);
        String userAgent = request.getHeader("User-Agent");
        String requestUri = request.getRequestURI();
        String method = request.getMethod();

        AccountDeletionScheduledException blockedResponse = null;

        // Add security context to MDC
        MDC.put("security.clientIp", clientIp);
        MDC.put("security.userAgent", sanitizeForLogging(userAgent, 50));

        try {
            if (token != null) {
                log.debug("[SECURITY] JWT token authentication attempt - method={} uri={} clientIp={}", 
                    method, requestUri, clientIp);
                
                if (jwtTokenProvider.validateToken(token)) {
                    String loginId = jwtTokenProvider.getLoginIdFromToken(token);
                    UserDetails userDetails = userDetailsService.loadUserByUsername(loginId);
                    if (userDetails instanceof CustomUserDetails customUserDetails) {
                        if (!customUserDetails.isEnabled()) {
                            blockedResponse = AccountDeletionScheduledException.of(
                                    customUserDetails.getMember().getDeletionDueAt());
                            return;
                        }
                        // 컨트롤러가 "이 기기" 세션을 알 수 있게 sid 를 주체에 싣는다
                        userDetails = customUserDetails.withSessionId(jwtTokenProvider.getSessionIdFromToken(token));
                    }

                    UsernamePasswordAuthenticationToken authentication =
                            new UsernamePasswordAuthenticationToken(
                                    userDetails, null, userDetails.getAuthorities());

                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    
                    // Add authenticated user to MDC
                    MDC.put("security.authenticatedUser", loginId);
                    
                    log.info("[SECURITY] Authentication successful - user={} method={} uri={} clientIp={} userAgent={}", 
                        loginId, method, requestUri, clientIp, sanitizeForLogging(userAgent, 30));
                } else {
                    log.warn("[SECURITY] JWT token validation failed - method={} uri={} clientIp={} reason=invalid_token", 
                        method, requestUri, clientIp);
                }
            } else if (requiresAuthentication(request)) {
                log.debug("[SECURITY] No JWT token provided for protected resource - method={} uri={} clientIp={}", 
                    method, requestUri, clientIp);
            }
        } catch (Exception ex) {
            SecurityContextHolder.clearContext();
            log.error("[SECURITY] Authentication error - method={} uri={} clientIp={} error={}", 
                method, requestUri, clientIp, ex.getMessage(), ex);
        } finally {
            try {
                if (blockedResponse != null && !isPublicAuthPath(request)) {
                    // 탈퇴 유예 중인 회원의 기존 access token → 403 (복구 토큰 없음). 로그인·복구 API 는 인증 없이 그대로 통과
                    SecurityContextHolder.clearContext();
                    SecurityErrorResponseWriter.write(request, response, blockedResponse);
                } else {
                    filterChain.doFilter(request, response);
                }
            } finally {
                // Clean up security MDC
                MDC.remove("security.clientIp");
                MDC.remove("security.userAgent");
                MDC.remove("security.authenticatedUser");
            }
        }
    }

    private String resolveToken(HttpServletRequest request) {
        String bearerToken = request.getHeader("Authorization");
        if (StringUtils.hasText(bearerToken) && bearerToken.startsWith("Bearer ")) {
            return bearerToken.substring(7);
        }
        return null;
    }

    private String getClientIpAddress(HttpServletRequest request) {
        String remoteAddr = request.getRemoteAddr();
        if (!trustedProxyService.isTrustedProxy(remoteAddr)) {
            return remoteAddr;
        }

        return trustedProxyService.extractClientIp(request.getHeader("X-Forwarded-For"))
                .or(() -> trustedProxyService.extractSingleIp(request.getHeader("X-Real-IP")))
                .or(() -> trustedProxyService.extractSingleIp(request.getHeader("X-Client-IP")))
                .orElse(remoteAddr);
    }

    /** 인증 없이 부르는 로그인·복구 API (탈퇴 유예 회원의 오래된 Authorization 헤더가 붙어 와도 막지 않는다) */
    private static boolean isPublicAuthPath(HttpServletRequest request) {
        return RequestPaths.lookupPath(request).map(PUBLIC_AUTH_PATHS::contains).orElse(false);
    }

    private boolean requiresAuthentication(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String method = request.getMethod();

        // Skip authentication for public endpoints
        if (uri.startsWith("/auth/login")
                || uri.startsWith("/auth/signup")
                || uri.startsWith("/oauth2/")
                || uri.startsWith("/actuator/health")
                || (uri.equals("/") && "GET".equals(method))) {
            return false;
        }

        // Most endpoints require authentication (except Swagger)
        return !uri.startsWith("/v3/api-docs") && !uri.startsWith("/swagger-ui");
    }

    /**
     * Sanitizes input strings for safe logging, preventing log injection attacks
     * @param input the input string to sanitize
     * @param maxLength maximum length of the output string
     * @return sanitized string safe for logging
     */
    private String sanitizeForLogging(String input, int maxLength) {
        if (input == null) {
            return "unknown";
        }
        
        // Remove potential log injection characters (newlines, carriage returns, etc.)
        String sanitized = input.replaceAll("[\r\n\t]", "_")
                               .replaceAll("[\\p{Cntrl}]", "_");
        
        // Limit length to prevent log bloat
        if (sanitized.length() > maxLength) {
            sanitized = sanitized.substring(0, maxLength) + "...";
        }
        
        return sanitized;
    }
}
