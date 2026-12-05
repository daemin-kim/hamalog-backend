package com.Hamalog.security.jwt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

import com.Hamalog.security.filter.TrustedProxyService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.slf4j.MDC;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
@DisplayName("JwtAuthenticationFilter Tests")
class JwtAuthenticationFilterTest {

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private UserDetailsService userDetailsService;

    @Mock
    private HttpServletRequest request;

    @Mock
    private HttpServletResponse response;

    @Mock
    private FilterChain filterChain;

    @Mock
    private TrustedProxyService trustedProxyService;

    @Mock
    private SecurityContext securityContext;

    private JwtAuthenticationFilter jwtAuthenticationFilter;

    @BeforeEach
    void setUp() {
        jwtAuthenticationFilter = new JwtAuthenticationFilter(jwtTokenProvider, userDetailsService, trustedProxyService);
        SecurityContextHolder.setContext(securityContext);
        MDC.clear(); // Clear MDC before each test

        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(false);
    }

    @Test
    @DisplayName("Should authenticate successfully with valid JWT token")
    void doFilterInternal_ValidToken_AuthenticatesSuccessfully() throws ServletException, IOException {
        // given
        String token = "valid-jwt-token";
        String loginId = "test@example.com";
        UserDetails userDetails = new User(loginId, "password", Collections.emptyList());

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getLoginIdFromToken(token)).thenReturn(loginId);
        when(userDetailsService.loadUserByUsername(loginId)).thenReturn(userDetails);

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext).setAuthentication(any(Authentication.class));
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider).validateToken(token);
        verify(jwtTokenProvider).getLoginIdFromToken(token);
        verify(userDetailsService).loadUserByUsername(loginId);
    }

    @Test
    @DisplayName("Should not authenticate with invalid JWT token")
    void doFilterInternal_InvalidToken_DoesNotAuthenticate() throws ServletException, IOException {
        // given
        String token = "invalid-jwt-token";

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        when(jwtTokenProvider.validateToken(token)).thenReturn(false);

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider).validateToken(token);
        verify(jwtTokenProvider, never()).getLoginIdFromToken(anyString());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    @DisplayName("Should handle missing Authorization header")
    void doFilterInternal_NoToken_ContinuesFilterChain() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("Should handle non-Bearer token format")
    void doFilterInternal_NonBearerToken_DoesNotAuthenticate() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn("Basic dGVzdA==");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("Should resolve client IP from X-Forwarded-For header")
    void doFilterInternal_XForwardedForHeader_ResolvesCorrectIp() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("X-Forwarded-For")).thenReturn("192.168.1.1, 10.0.0.1");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // IP should be resolved from X-Forwarded-For (first IP)
    }

    @Test
    @DisplayName("Should resolve client IP from X-Real-IP header when X-Forwarded-For is not present")
    void doFilterInternal_XRealIpHeader_ResolvesCorrectIp() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("X-Forwarded-For")).thenReturn(null);
        when(request.getHeader("X-Real-IP")).thenReturn("192.168.1.100");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Should skip authentication for public endpoints")
    void doFilterInternal_PublicEndpoint_SkipsAuthentication() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/auth/login");
        when(request.getMethod()).thenReturn("POST");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("인증 실패(토큰 해석 오류)는 인증 없이 계속 → 보호된 API 는 401")
    void doFilterInternal_AuthenticationException_ClearsSecurityContext() throws ServletException, IOException {
        // given
        String token = "valid-jwt-token";

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getLoginIdFromToken(token)).thenThrow(new io.jsonwebtoken.MalformedJwtException("Token parsing error"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        SecurityContextHolder.clearContext();
    }

    @Test
    @DisplayName("Should sanitize user agent for logging")
    void doFilterInternal_MaliciousUserAgent_SanitizesForLogging() throws ServletException, IOException {
        // given
        String maliciousUserAgent = "Mozilla/5.0\r\nInjected-Header: malicious\nAnother: value";

        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn(maliciousUserAgent);
        when(request.getRequestURI()).thenReturn("/auth/login");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // User agent should be sanitized in logs (newlines replaced with underscores)
    }

    @Test
    @DisplayName("Should clean up MDC after filter execution")
    void doFilterInternal_FilterExecution_CleanupMDC() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/auth/login");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // MDC should be cleaned up after filter execution
        assertThat(MDC.get("security.clientIp")).isNull();
        assertThat(MDC.get("security.userAgent")).isNull();
        assertThat(MDC.get("security.authenticatedUser")).isNull();
    }

    @Test
    @DisplayName("Should require authentication for protected API endpoints")
    void doFilterInternal_ProtectedEndpoint_RequiresAuthentication() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/medication/schedules");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // Should log debug message about missing token for protected resource
    }

    @Test
    @DisplayName("Should handle empty Authorization header")
    void doFilterInternal_EmptyAuthorizationHeader_DoesNotAuthenticate() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn("");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("Should authenticate successfully with valid JWT token from trusted proxy")
    void doFilterInternal_ValidToken_AuthenticatesSuccessfully_TrustedProxy() throws ServletException, IOException {
        // given
        String token = "valid-jwt-token";
        String loginId = "test@example.com";
        UserDetails userDetails = new User(loginId, "password", Collections.emptyList());

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getLoginIdFromToken(token)).thenReturn(loginId);
        when(userDetailsService.loadUserByUsername(loginId)).thenReturn(userDetails);
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.of("192.168.1.1"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext).setAuthentication(any(Authentication.class));
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider).validateToken(token);
        verify(jwtTokenProvider).getLoginIdFromToken(token);
        verify(userDetailsService).loadUserByUsername(loginId);
    }

    @Test
    @DisplayName("Should not authenticate with invalid JWT token from trusted proxy")
    void doFilterInternal_InvalidToken_DoesNotAuthenticate_TrustedProxy() throws ServletException, IOException {
        // given
        String token = "invalid-jwt-token";

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        when(jwtTokenProvider.validateToken(token)).thenReturn(false);
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.of("192.168.1.1"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider).validateToken(token);
        verify(jwtTokenProvider, never()).getLoginIdFromToken(anyString());
        verify(userDetailsService, never()).loadUserByUsername(anyString());
    }

    @Test
    @DisplayName("Should handle missing Authorization header for requests from trusted proxy")
    void doFilterInternal_NoToken_ContinuesFilterChain_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.of("192.168.1.1"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("Should handle non-Bearer token format for requests from trusted proxy")
    void doFilterInternal_NonBearerToken_DoesNotAuthenticate_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn("Basic dGVzdA==");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.of("192.168.1.1"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("Should resolve client IP from X-Forwarded-For header for requests from trusted proxy")
    void doFilterInternal_XForwardedForHeader_ResolvesCorrectIp_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("X-Forwarded-For")).thenReturn("192.168.1.1, 10.0.0.1");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.of("192.168.1.1"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // IP should be resolved from X-Forwarded-For (first IP)
    }

    @Test
    @DisplayName("Should resolve client IP from X-Real-IP header when X-Forwarded-For is not present for requests from trusted proxy")
    void doFilterInternal_XRealIpHeader_ResolvesCorrectIp_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("X-Forwarded-For")).thenReturn(null);
        when(request.getHeader("X-Real-IP")).thenReturn("192.168.1.100");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.empty());
        when(trustedProxyService.extractSingleIp("192.168.1.100")).thenReturn(Optional.of("192.168.1.100"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Should skip authentication for public endpoints even when request comes from trusted proxy")
    void doFilterInternal_PublicEndpoint_SkipsAuthentication_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/auth/login");
        when(request.getMethod()).thenReturn("POST");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.of("192.168.1.1"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @Test
    @DisplayName("없는 회원(UsernameNotFoundException)도 인증 실패 → 인증 없이 계속")
    void doFilterInternal_UnknownMember_ContinuesUnauthenticated() throws ServletException, IOException {
        // given
        String token = "valid-jwt-token";

        when(request.getHeader("Authorization")).thenReturn("Bearer " + token);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");

        when(jwtTokenProvider.validateToken(token)).thenReturn(true);
        when(jwtTokenProvider.getLoginIdFromToken(token)).thenReturn("gone@example.com");
        when(userDetailsService.loadUserByUsername("gone@example.com"))
                .thenThrow(new org.springframework.security.core.userdetails.UsernameNotFoundException("gone"));

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        SecurityContextHolder.clearContext();
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"db", "redis", "tx"})
    @DisplayName("DB·Redis 장애는 401(로그아웃) 대신 503 SERVICE_UNAVAILABLE + Retry-After, 체인을 멈춘다")
    void doFilterInternal_InfrastructureError_Returns503(String kind) throws Exception {
        org.springframework.mock.web.MockHttpServletRequest servletRequest =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/member/profile");
        servletRequest.addHeader("Authorization", "Bearer valid-jwt-token");
        org.springframework.mock.web.MockHttpServletResponse servletResponse =
                new org.springframework.mock.web.MockHttpServletResponse();
        RuntimeException failure = switch (kind) {
            case "db" -> new org.springframework.dao.DataAccessResourceFailureException("Unable to acquire JDBC Connection");
            case "redis" -> new org.springframework.data.redis.RedisConnectionFailureException("Redis down");
            default -> new org.springframework.transaction.CannotCreateTransactionException("pool exhausted");
        };
        when(jwtTokenProvider.validateToken("valid-jwt-token")).thenThrow(failure);

        jwtAuthenticationFilter.doFilterInternal(servletRequest, servletResponse, filterChain);

        assertThat(servletResponse.getStatus()).isEqualTo(503);
        assertThat(servletResponse.getHeader("Retry-After")).isEqualTo("5");
        assertThat(servletResponse.getContentAsString()).contains("\"code\":\"SERVICE_UNAVAILABLE\"");
        verify(filterChain, never()).doFilter(any(), any());
        verify(securityContext, never()).setAuthentication(any());
    }

    @Test
    @DisplayName("Should sanitize user agent for logging even when request comes from trusted proxy")
    void doFilterInternal_MaliciousUserAgent_SanitizesForLogging_TrustedProxy() throws ServletException, IOException {
        // given
        String maliciousUserAgent = "Mozilla/5.0\r\nInjected-Header: malicious\nAnother: value";

        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn(maliciousUserAgent);
        when(request.getRequestURI()).thenReturn("/auth/login");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.empty());

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // User agent should be sanitized in logs (newlines replaced with underscores)
    }

    @Test
    @DisplayName("Should clean up MDC after filter execution even when request comes from trusted proxy")
    void doFilterInternal_FilterExecution_CleanupMDC_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/auth/login");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.empty());

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // MDC should be cleaned up after filter execution
        assertThat(MDC.get("security.clientIp")).isNull();
        assertThat(MDC.get("security.userAgent")).isNull();
        assertThat(MDC.get("security.authenticatedUser")).isNull();
    }

    @Test
    @DisplayName("Should require authentication for protected API endpoints even when request comes from trusted proxy")
    void doFilterInternal_ProtectedEndpoint_RequiresAuthentication_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn(null);
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/medication/schedules");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.empty());

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(filterChain).doFilter(request, response);
        // Should log debug message about missing token for protected resource
    }

    @Test
    @DisplayName("Should handle empty Authorization header for requests from trusted proxy")
    void doFilterInternal_EmptyAuthorizationHeader_DoesNotAuthenticate_TrustedProxy() throws ServletException, IOException {
        // given
        when(request.getHeader("Authorization")).thenReturn("");
        when(request.getHeader("User-Agent")).thenReturn("Mozilla/5.0");
        when(request.getRequestURI()).thenReturn("/api/test");
        when(request.getMethod()).thenReturn("GET");
        when(request.getRemoteAddr()).thenReturn("127.0.0.1");
        when(trustedProxyService.isTrustedProxy(anyString())).thenReturn(true);
        when(trustedProxyService.extractClientIp(anyString())).thenReturn(Optional.empty());

        // when
        jwtAuthenticationFilter.doFilterInternal(request, response, filterChain);

        // then
        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(request, response);
        verify(jwtTokenProvider, never()).validateToken(anyString());
    }

    @org.junit.jupiter.api.Nested
    @DisplayName("탈퇴 유예 중인 회원의 access token")
    class DeletionScheduledMember {

        private final org.springframework.mock.web.MockHttpServletResponse servletResponse =
                new org.springframework.mock.web.MockHttpServletResponse();

        private org.springframework.mock.web.MockHttpServletRequest requestTo(String uri) {
            org.springframework.mock.web.MockHttpServletRequest servletRequest =
                    new org.springframework.mock.web.MockHttpServletRequest("GET", uri);
            servletRequest.addHeader("Authorization", "Bearer scheduled-token");
            return servletRequest;
        }

        @BeforeEach
        void scheduledMember() {
            com.Hamalog.domain.member.Member member = com.Hamalog.domain.member.Member.builder()
                    .memberId(3L).loginId("bye@example.com").nickName("하마").build();
            member.scheduleDeletion(java.time.LocalDateTime.of(2026, 11, 29, 8, 30), 30);
            when(jwtTokenProvider.validateToken("scheduled-token")).thenReturn(true);
            when(jwtTokenProvider.getLoginIdFromToken("scheduled-token")).thenReturn("bye@example.com");
            when(jwtTokenProvider.getMemberIdFromToken("scheduled-token")).thenReturn(3L);
            when(userDetailsService.loadUserByUsername("bye@example.com"))
                    .thenReturn(new com.Hamalog.security.CustomUserDetails(member));
        }

        @Test
        @DisplayName("보호 API 는 체인을 멈추고 403 ACCOUNT_DELETION_SCHEDULED (deletionDueAt, 복구 토큰 없음)")
        void protectedApiIsForbidden() throws Exception {
            var servletRequest = requestTo("/member/profile");

            jwtAuthenticationFilter.doFilterInternal(servletRequest, servletResponse, filterChain);

            assertThat(servletResponse.getStatus()).isEqualTo(403);
            assertThat(servletResponse.getContentAsString())
                    .contains("\"code\":\"ACCOUNT_DELETION_SCHEDULED\"")
                    .contains("\"deletionDueAt\":\"2026-12-29T08:30:00\"")
                    .doesNotContain("restoreToken");
            verify(filterChain, never()).doFilter(any(), any());
            verify(securityContext, never()).setAuthentication(any());
        }

        @Test
        @DisplayName("로그인·복구 API 는 인증 없이 그대로 통과 (오래된 Authorization 헤더가 붙어 와도)")
        void publicAuthApiPassesUnauthenticated() throws Exception {
            var servletRequest = requestTo("/auth/account/restore");

            jwtAuthenticationFilter.doFilterInternal(servletRequest, servletResponse, filterChain);

            verify(filterChain).doFilter(servletRequest, servletResponse);
            verify(securityContext, never()).setAuthentication(any());
        }
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(longs = {78L})
    @DisplayName("토큰의 memberId 클레임이 subject 로 찾은 회원과 다르면(없으면) 인증하지 않는다 (탈퇴 후 같은 이메일로 다시 가입한 회원 등)")
    void memberIdClaimMustMatchSubjectMember(Long claimMemberId) throws Exception {
        com.Hamalog.domain.member.Member member = com.Hamalog.domain.member.Member.builder()
                .memberId(77L).loginId("reused@example.com").nickName("하마").build();
        org.springframework.mock.web.MockHttpServletRequest servletRequest =
                new org.springframework.mock.web.MockHttpServletRequest("GET", "/member/profile");
        servletRequest.addHeader("Authorization", "Bearer old-account-token");
        when(jwtTokenProvider.validateToken("old-account-token")).thenReturn(true);
        when(jwtTokenProvider.getLoginIdFromToken("old-account-token")).thenReturn("reused@example.com");
        when(jwtTokenProvider.getMemberIdFromToken("old-account-token")).thenReturn(claimMemberId);
        when(userDetailsService.loadUserByUsername("reused@example.com"))
                .thenReturn(new com.Hamalog.security.CustomUserDetails(member));

        jwtAuthenticationFilter.doFilterInternal(servletRequest,
                new org.springframework.mock.web.MockHttpServletResponse(), filterChain);

        verify(securityContext, never()).setAuthentication(any());
        verify(filterChain).doFilter(eq(servletRequest), any());
    }

    @Test
    @DisplayName("인증 성공 로그(DEBUG 포함)에 이메일 원문을 남기지 않는다 — 회원 ID 로 남긴다")
    void doFilterInternal_DoesNotLogEmail() throws Exception {
        ch.qos.logback.classic.Logger logger =
                (ch.qos.logback.classic.Logger) org.slf4j.LoggerFactory.getLogger(JwtAuthenticationFilter.class);
        ch.qos.logback.core.read.ListAppender<ch.qos.logback.classic.spi.ILoggingEvent> appender =
                new ch.qos.logback.core.read.ListAppender<>();
        appender.start();
        ch.qos.logback.classic.Level previous = logger.getLevel();
        logger.setLevel(ch.qos.logback.classic.Level.DEBUG);
        logger.addAppender(appender);
        try {
            com.Hamalog.domain.member.Member member = com.Hamalog.domain.member.Member.builder()
                    .memberId(77L).loginId("private.person@example.com").nickName("하마").build();
            org.springframework.mock.web.MockHttpServletRequest servletRequest =
                    new org.springframework.mock.web.MockHttpServletRequest("GET", "/member/profile");
            servletRequest.addHeader("Authorization", "Bearer t");
            when(jwtTokenProvider.validateToken("t")).thenReturn(true);
            when(jwtTokenProvider.getLoginIdFromToken("t")).thenReturn("private.person@example.com");
            when(jwtTokenProvider.getMemberIdFromToken("t")).thenReturn(77L);
            when(userDetailsService.loadUserByUsername("private.person@example.com"))
                    .thenReturn(new com.Hamalog.security.CustomUserDetails(member));

            jwtAuthenticationFilter.doFilterInternal(servletRequest,
                    new org.springframework.mock.web.MockHttpServletResponse(), filterChain);

            assertThat(appender.list).isNotEmpty();
            assertThat(appender.list).allSatisfy(event -> {
                assertThat(event.getFormattedMessage()).doesNotContain("private.person@example.com");
                assertThat(event.getLevel()).isNotEqualTo(ch.qos.logback.classic.Level.INFO);
            });
            assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage()).contains("memberId:77"));
        } finally {
            logger.detachAppender(appender);
            logger.setLevel(previous);
        }
    }
}
