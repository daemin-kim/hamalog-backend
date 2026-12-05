package com.Hamalog.security.filter;

import com.Hamalog.security.RequestPaths;
import com.Hamalog.security.SecurityErrorResponseWriter;
import com.Hamalog.security.csrf.CsrfTokenProvider;
import com.Hamalog.security.jwt.BearerTokens;
import com.Hamalog.security.jwt.JwtTokenProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * CSRF 토큰 검증 필터.
 *
 * <p>CSRF 는 브라우저가 자격 증명(쿠키)을 자동으로 붙일 때만 성립한다. 이 API 의 인증은
 * {@code Authorization: Bearer} 헤더로만 이뤄지고, 이 헤더는 브라우저가 자동으로 붙이지 않으므로
 * Bearer 요청은 검증하지 않는다(모바일 앱·SPA 공통). 쿠키 자격 증명({@value #AUTH_COOKIE_NAME})이
 * 실린 요청만 X-CSRF-TOKEN 을 검증한다. 자격 증명이 전혀 없는 요청은 그대로 통과시켜
 * Spring Security 가 401 을 내도록 한다. 결정 배경: docs/internal/adr/0002-jwt-csrf-dual-protection.md
 */
@Component
@ConditionalOnProperty(name = "app.security.csrf.enabled", havingValue = "true", matchIfMissing = true)
public class CsrfValidationFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(CsrfValidationFilter.class);

    private static final String CSRF_TOKEN_HEADER = "X-CSRF-TOKEN";
    /**
     * 쿠키 자격 증명 이름. 이 쿠키를 주던 웹 카카오 로그인(OAuth2AuthenticationSuccessHandler)은 2026-12 에 없앴고 지금은 발급하는 곳이
     * 없다 (인증도 이 쿠키로 하지 않는다 - Bearer 만). 남은 쿠키가 실려 오면 지금처럼 CSRF 토큰을 요구한다.
     */
    static final String AUTH_COOKIE_NAME = "auth_token";

    // CSRF 검증을 건너뛸 경로들
    private static final List<String> EXCLUDED_PATHS = Arrays.asList(
        "/auth/login",
        "/auth/signup",
        "/auth/check-email",
        "/auth/csrf-token",
        // 갱신·refresh token 로그아웃: 네이티브는 본문 refresh token 이 자격 증명이라 CSRF 가 성립하지 않는다.
        // 웹의 refresh 쿠키(hamalog_refresh)로 온 요청은 RefreshTokenCookies 가 막는다
        // (SameSite=Strict + X-Client (Web) 필수 → preflight + Origin 허용 목록)
        "/auth/refresh",
        "/auth/logout/refresh-token",
        "/oauth2/",
        "/v3/api-docs",
        "/swagger-ui",
        "/error",
        "/actuator"
    );

    // CSRF 검증이 필요한 HTTP 메소드
    private static final List<String> CSRF_REQUIRED_METHODS = Arrays.asList(
        "POST", "PUT", "PATCH", "DELETE"
    );

    private final CsrfTokenProvider csrfTokenProvider;
    private final JwtTokenProvider jwtTokenProvider;

    public CsrfValidationFilter(CsrfTokenProvider csrfTokenProvider, JwtTokenProvider jwtTokenProvider) {
        this.csrfTokenProvider = csrfTokenProvider;
        this.jwtTokenProvider = jwtTokenProvider;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                  FilterChain filterChain) throws ServletException, IOException {
        // 제외 경로는 디스패처와 같은 정규화 경로로 비교한다. 모호한 경로(empty)는 제외하지 않는다 (검증 대상)
        String requestUri = RequestPaths.lookupPath(request).orElse("");

        if (!isCsrfValidationRequired(request.getMethod(), requestUri) || hasBearerToken(request)) {
            filterChain.doFilter(request, response);
            return;
        }

        String cookieToken = findAuthCookie(request);
        if (cookieToken == null) {
            // 자격 증명이 없으면 CSRF 대상이 아니다. 인증 필요 여부는 Spring Security 가 판단한다.
            filterChain.doFilter(request, response);
            return;
        }

        String userId = extractUserId(cookieToken);
        String csrfToken = request.getHeader(CSRF_TOKEN_HEADER);
        if (userId == null || !csrfTokenProvider.validateToken(userId, csrfToken)) {
            log.warn("CSRF 검증 실패 (쿠키 인증 요청). User: {}, URI: {}", com.Hamalog.logging.SensitiveDataMasker.maskEmail(userId), requestUri);
            SecurityErrorResponseWriter.write(request, response, HttpStatus.FORBIDDEN,
                "CSRF_TOKEN_INVALID", "CSRF 토큰이 유효하지 않습니다.");
            return;
        }

        log.debug("CSRF 검증 성공. User: {}, URI: {}", com.Hamalog.logging.SensitiveDataMasker.maskEmail(userId), requestUri);
        filterChain.doFilter(request, response);
    }

    /**
     * CSRF 검증이 필요한 메서드·경로인지 확인
     */
    private boolean isCsrfValidationRequired(String method, String requestUri) {
        if (!CSRF_REQUIRED_METHODS.contains(method)) {
            return false;
        }
        for (String excludedPath : EXCLUDED_PATHS) {
            if (requestUri.startsWith(excludedPath)) {
                return false;
            }
        }
        return true;
    }

    private boolean hasBearerToken(HttpServletRequest request) {
        return BearerTokens.hasBearerScheme(request);
    }

    private String findAuthCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (AUTH_COOKIE_NAME.equals(cookie.getName()) && StringUtils.hasText(cookie.getValue())) {
                return cookie.getValue();
            }
        }
        return null;
    }

    private String extractUserId(String token) {
        try {
            if (jwtTokenProvider.validateToken(token)) {
                return jwtTokenProvider.getLoginIdFromToken(token);
            }
        } catch (Exception e) {
            log.debug("쿠키 JWT 검증 실패: {}", e.getMessage());
        }
        return null;
    }
}
