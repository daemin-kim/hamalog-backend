package com.Hamalog.security.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.Hamalog.security.csrf.CsrfTokenProvider;
import com.Hamalog.security.jwt.JwtTokenProvider;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@ExtendWith(MockitoExtension.class)
@DisplayName("CsrfValidationFilter - 쿠키 인증 요청만 CSRF 검증")
class CsrfValidationFilterTest {

    @Mock
    private CsrfTokenProvider csrfTokenProvider;

    @Mock
    private JwtTokenProvider jwtTokenProvider;

    @Mock
    private FilterChain filterChain;

    private CsrfValidationFilter filter;
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        filter = new CsrfValidationFilter(csrfTokenProvider, jwtTokenProvider);
        response = new MockHttpServletResponse();
    }

    private MockHttpServletRequest request(String method, String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, uri);
        request.setRequestURI(uri);
        return request;
    }

    @Nested
    @DisplayName("검증하지 않는 요청")
    class Skipped {

        @ParameterizedTest
        @ValueSource(strings = {"GET", "HEAD", "OPTIONS"})
        @DisplayName("안전한 메서드는 쿠키가 있어도 통과")
        void safeMethods(String method) throws Exception {
            MockHttpServletRequest request = request(method, "/mood-diary/1");
            request.setCookies(new Cookie(CsrfValidationFilter.AUTH_COOKIE_NAME, "cookie-jwt"));

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            verifyNoInteractions(csrfTokenProvider, jwtTokenProvider);
        }

        @ParameterizedTest
        @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
        @DisplayName("Bearer 헤더 요청은 CSRF 토큰 없이 통과 (브라우저가 자동으로 붙이지 않는 자격 증명)")
        void bearerRequests(String method) throws Exception {
            MockHttpServletRequest request = request(method, "/mood-diary/1");
            request.addHeader("Authorization", "Bearer any-token");

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            verifyNoInteractions(csrfTokenProvider, jwtTokenProvider);
        }

        @Test
        @DisplayName("Bearer 와 쿠키가 함께 와도 Bearer 기준으로 통과")
        void bearerWinsOverCookie() throws Exception {
            MockHttpServletRequest request = request("POST", "/mood-diary");
            request.addHeader("Authorization", "Bearer any-token");
            request.setCookies(new Cookie(CsrfValidationFilter.AUTH_COOKIE_NAME, "cookie-jwt"));

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            verifyNoInteractions(csrfTokenProvider);
        }

        @Test
        @DisplayName("자격 증명이 없는 요청은 통과시켜 Spring Security 가 401 을 내게 한다")
        void noCredentials() throws Exception {
            MockHttpServletRequest request = request("POST", "/mood-diary");

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            assertThat(response.getStatus()).isEqualTo(200);
        }

        @Test
        @DisplayName("Bearer 접두사가 없는 Authorization 헤더만 있으면 자격 증명 없음으로 취급")
        void nonBearerAuthorization() throws Exception {
            MockHttpServletRequest request = request("POST", "/mood-diary");
            request.addHeader("Authorization", "Basic abc");

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            verifyNoInteractions(csrfTokenProvider);
        }

        @ParameterizedTest
        @ValueSource(strings = {"/auth/login", "/auth/signup", "/auth/refresh", "/auth/csrf-token",
            "/oauth2/auth/kakao", "/swagger-ui/index.html", "/v3/api-docs", "/actuator/health", "/error"})
        @DisplayName("제외 경로는 쿠키가 있어도 통과")
        void excludedPaths(String uri) throws Exception {
            MockHttpServletRequest request = request("POST", uri);
            request.setCookies(new Cookie(CsrfValidationFilter.AUTH_COOKIE_NAME, "cookie-jwt"));

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
            verifyNoInteractions(csrfTokenProvider);
        }
    }

    @Nested
    @DisplayName("쿠키 인증 요청")
    class CookieAuthenticated {

        private MockHttpServletRequest cookieRequest(String method) {
            MockHttpServletRequest request = request(method, "/mood-diary/1");
            request.setCookies(new Cookie(CsrfValidationFilter.AUTH_COOKIE_NAME, "cookie-jwt"));
            return request;
        }

        @ParameterizedTest
        @ValueSource(strings = {"POST", "PUT", "PATCH", "DELETE"})
        @DisplayName("유효한 CSRF 토큰이면 통과")
        void validToken(String method) throws Exception {
            MockHttpServletRequest request = cookieRequest(method);
            request.addHeader("X-CSRF-TOKEN", "csrf");
            given(jwtTokenProvider.validateToken("cookie-jwt")).willReturn(true);
            given(jwtTokenProvider.getLoginIdFromToken("cookie-jwt")).willReturn("user@hamalog.com");
            given(csrfTokenProvider.validateToken("user@hamalog.com", "csrf")).willReturn(true);

            filter.doFilter(request, response, filterChain);

            verify(filterChain).doFilter(request, response);
        }

        @Test
        @DisplayName("CSRF 토큰이 없거나 틀리면 표준 에러 형식의 403")
        void missingToken() throws Exception {
            MockHttpServletRequest request = cookieRequest("POST");
            given(jwtTokenProvider.validateToken("cookie-jwt")).willReturn(true);
            given(jwtTokenProvider.getLoginIdFromToken("cookie-jwt")).willReturn("user@hamalog.com");
            given(csrfTokenProvider.validateToken("user@hamalog.com", null)).willReturn(false);

            filter.doFilter(request, response, filterChain);

            verify(filterChain, never()).doFilter(any(), any());
            assertThat(response.getStatus()).isEqualTo(403);
            assertThat(response.getContentAsString())
                .contains("\"code\":\"CSRF_TOKEN_INVALID\"")
                .contains("\"path\":\"/mood-diary/1\"")
                .contains("\"timestamp\"");
        }

        @Test
        @DisplayName("쿠키의 JWT 가 유효하지 않으면 403")
        void invalidCookieJwt() throws Exception {
            MockHttpServletRequest request = cookieRequest("DELETE");
            request.addHeader("X-CSRF-TOKEN", "csrf");
            given(jwtTokenProvider.validateToken("cookie-jwt")).willReturn(false);

            filter.doFilter(request, response, filterChain);

            verify(filterChain, never()).doFilter(any(), any());
            assertThat(response.getStatus()).isEqualTo(403);
            verify(csrfTokenProvider, never()).validateToken(anyString(), anyString());
        }

        @Test
        @DisplayName("쿠키 JWT 검증 중 예외가 나도 403 으로 막는다")
        void jwtException() throws Exception {
            MockHttpServletRequest request = cookieRequest("PUT");
            given(jwtTokenProvider.validateToken("cookie-jwt")).willThrow(new RuntimeException("boom"));

            filter.doFilter(request, response, filterChain);

            verify(filterChain, never()).doFilter(any(), any());
            assertThat(response.getStatus()).isEqualTo(403);
        }
    }
}
