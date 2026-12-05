package com.Hamalog.security.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.Hamalog.security.jwt.JwtTokenProvider;
import com.Hamalog.service.security.RateLimitingService;
import com.Hamalog.service.security.RateLimitingService.ApiCategory;
import com.Hamalog.service.security.RateLimitingService.Decision;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

@DisplayName("RateLimitingFilter 테스트")
class RateLimitingFilterTest {

    private static final Decision ALLOWED = new Decision(true, 5, 20, 4, 0);
    private static final Decision BLOCKED = new Decision(false, 5, 20, 0, 42);

    private final RateLimitingService rateLimitingService = mock(RateLimitingService.class);
    private final TrustedProxyService trustedProxyService = mock(TrustedProxyService.class);
    private final JwtTokenProvider jwtTokenProvider = mock(JwtTokenProvider.class);
    private final RateLimitingFilter filter = new RateLimitingFilter(rateLimitingService, trustedProxyService, jwtTokenProvider);

    private final AtomicReference<ServletRequest> forwarded = new AtomicReference<>();
    private final FilterChain chain = (request, response) -> {
        forwarded.set(request);
        // 컨트롤러처럼 본문을 끝까지 읽는다
        request.getInputStream().readAllBytes();
    };
    private MockHttpServletResponse response;

    @BeforeEach
    void setUp() {
        response = new MockHttpServletResponse();
        when(trustedProxyService.resolveClientIp(any(HttpServletRequest.class))).thenReturn(Optional.of("203.0.113.7"));
    }

    private static MockHttpServletRequest request(String method, String rawUri) {
        MockHttpServletRequest request = new MockHttpServletRequest(method, rawUri);
        request.setRequestURI(rawUri);
        return request;
    }

    private static MockHttpServletRequest jsonPost(String uri, String json) {
        MockHttpServletRequest request = request("POST", uri);
        request.setContentType("application/json");
        request.setContent(json.getBytes(StandardCharsets.UTF_8));
        return request;
    }

    @Nested
    @DisplayName("인증 API: IP + loginId")
    class AuthEndpoints {

        @Test
        @DisplayName("본문의 loginId 를 키로 쓰고, 컨트롤러는 본문을 그대로 다시 읽는다")
        void usesLoginIdFromBody() throws Exception {
            when(rateLimitingService.consumeAuth("203.0.113.7", "user@example.com")).thenReturn(ALLOWED);
            MockHttpServletRequest request = jsonPost("/auth/login",
                    "{\"loginId\":\"user@example.com\",\"password\":\"Secret1!\"}");

            filter.doFilterInternal(request, response, chain);

            verify(rateLimitingService).consumeAuth("203.0.113.7", "user@example.com");
            assertThat(new String(forwarded.get().getInputStream().readAllBytes(), StandardCharsets.UTF_8))
                    .isEqualTo("{\"loginId\":\"user@example.com\",\"password\":\"Secret1!\"}");
            assertThat(response.getHeader("X-RateLimit-Limit-Minute")).isEqualTo("5");
            assertThat(response.getHeader("X-RateLimit-Limit-Hour")).isEqualTo("20");
            assertThat(response.getHeader("X-RateLimit-Remaining")).isEqualTo("4");
        }

        @Test
        @DisplayName("16KB 보다 큰 본문은 loginId 를 읽지 않고 본문 전체를 그대로 넘긴다 — 읽지 못한 요청끼리 같은 엄격한 버킷")
        void largeBodyIsPassedThrough() throws Exception {
            when(rateLimitingService.consumeAuth("203.0.113.7", RateLimitingFilter.UNREADABLE_LOGIN_ID)).thenReturn(ALLOWED);
            String big = "{\"loginId\":\"a@b.com\",\"pad\":\"" + "x".repeat(20_000) + "\"}";
            AtomicReference<String> read = new AtomicReference<>();

            filter.doFilterInternal(jsonPost("/auth/signup", big), response,
                    (request, servletResponse) -> read.set(new String(request.getInputStream().readAllBytes(),
                            StandardCharsets.UTF_8)));

            verify(rateLimitingService).consumeAuth("203.0.113.7", RateLimitingFilter.UNREADABLE_LOGIN_ID);
            assertThat(read.get()).isEqualTo(big);
        }

        @Test
        @DisplayName("JSON 이 아닌 본문(폼)은 읽지 않고 원래 요청을 그대로 넘긴다 (읽지 못한 요청의 엄격한 버킷)")
        void formBodyIsNotPeeked() throws Exception {
            when(rateLimitingService.consumeAuth("203.0.113.7", RateLimitingFilter.UNREADABLE_LOGIN_ID)).thenReturn(ALLOWED);
            MockHttpServletRequest request = request("POST", "/auth/login");
            request.setContentType("application/x-www-form-urlencoded");
            request.setContent("loginId=a%40b.com".getBytes(StandardCharsets.UTF_8));

            filter.doFilterInternal(request, response, chain);

            verify(rateLimitingService).consumeAuth("203.0.113.7", RateLimitingFilter.UNREADABLE_LOGIN_ID);
            assertThat(forwarded.get()).isSameAs(request);
        }

        @Test
        @DisplayName("JSON 값 뒤에 내용이 더 있어도 컨트롤러처럼 loginId 를 읽는다 (Jackson 3 기본값이면 못 읽음)")
        void trailingContentAfterJson() throws Exception {
            when(rateLimitingService.consumeAuth("203.0.113.7", "user@example.com")).thenReturn(ALLOWED);

            filter.doFilterInternal(jsonPost("/auth/login",
                    "{\"loginId\":\"user@example.com\",\"password\":\"Secret1!\"} trailing"), response, chain);

            verify(rateLimitingService).consumeAuth("203.0.113.7", "user@example.com");
        }

        @ParameterizedTest
        @ValueSource(strings = {"not json", "{\"loginId\": 123}", "[]"})
        @DisplayName("loginId 를 읽지 못하면 그런 요청끼리 같은 IP + '-' 버킷 (엄격한 한도를 피하지 못한다)")
        void noLoginId(String body) throws Exception {
            when(rateLimitingService.consumeAuth("203.0.113.7", RateLimitingFilter.UNREADABLE_LOGIN_ID)).thenReturn(ALLOWED);

            filter.doFilterInternal(jsonPost("/auth/check-email", body), response, chain);

            verify(rateLimitingService).consumeAuth("203.0.113.7", RateLimitingFilter.UNREADABLE_LOGIN_ID);
        }

        @ParameterizedTest
        @ValueSource(strings = {"/oauth2/kakao/token", "/oauth2/apple/token", "/oauth2/google/token", "/auth/logout", "/auth/account/restore"})
        @DisplayName("loginId 가 없는 인증 API 는 본문을 읽지 않고 IP 버킷만")
        void loginIdlessEndpoints(String uri) throws Exception {
            when(rateLimitingService.consumeAuth(eq("203.0.113.7"), isNull())).thenReturn(ALLOWED);
            MockHttpServletRequest request = jsonPost(uri, "{\"loginId\":\"ignored@b.com\"}");

            filter.doFilterInternal(request, response, chain);

            verify(rateLimitingService).consumeAuth(eq("203.0.113.7"), isNull());
            assertThat(forwarded.get()).isSameAs(request);
        }

        @Test
        @DisplayName("초과하면 429 TOO_MANY_REQUESTS + Retry-After, 체인을 멈춘다")
        void blocked() throws Exception {
            when(rateLimitingService.consumeAuth(anyString(), any())).thenReturn(BLOCKED);

            filter.doFilterInternal(jsonPost("/auth/login", "{\"loginId\":\"a@b.com\"}"), response, chain);

            assertThat(response.getStatus()).isEqualTo(429);
            assertThat(response.getHeader("Retry-After")).isEqualTo("42");
            assertThat(response.getContentAsString()).contains("\"code\":\"TOO_MANY_REQUESTS\"");
            assertThat(forwarded.get()).isNull();
        }

        @ParameterizedTest
        @ValueSource(strings = {"/auth/%6Cogin", "/auth/%6cogin", "/%61uth/login", "/auth/login;x=1"})
        @DisplayName("인코딩한 인증 경로도 인증 한도로 제한된다 (예전엔 /auth/%6Cogin 이 레이트 리밋을 빠져나갔다)")
        void encodedAuthPath(String rawUri) throws Exception {
            when(rateLimitingService.consumeAuth(anyString(), any())).thenReturn(BLOCKED);

            filter.doFilterInternal(jsonPost(rawUri, "{\"loginId\":\"a@b.com\"}"), response, chain);

            verify(rateLimitingService).consumeAuth("203.0.113.7", "a@b.com");
            assertThat(response.getStatus()).isEqualTo(429);
        }
    }

    @Nested
    @DisplayName("인증이 필요한 API: 회원 ID")
    class ProtectedEndpoints {

        @Test
        @DisplayName("서명이 맞는 토큰이면 회원 ID 로 센다 (CGNAT 의 다른 사용자와 한도를 나누지 않는다)")
        void memberKey() throws Exception {
            when(jwtTokenProvider.peekMemberId("good-token")).thenReturn(Optional.of(42L));
            when(rateLimitingService.consumeApi(42L, "203.0.113.7", ApiCategory.RECORD))
                    .thenReturn(new Decision(true, 60, 1000, 59, 0));
            MockHttpServletRequest request = request("GET", "/medication-record/7");
            request.addHeader("Authorization", "Bearer good-token");

            filter.doFilterInternal(request, response, chain);

            verify(rateLimitingService).consumeApi(42L, "203.0.113.7", ApiCategory.RECORD);
            assertThat(forwarded.get()).isSameAs(request);
        }

        @Test
        @DisplayName("토큰이 없거나 서명이 틀리면 IP 로 센다, 초과면 429")
        void ipKey() throws Exception {
            when(jwtTokenProvider.peekMemberId("forged")).thenReturn(Optional.empty());
            when(rateLimitingService.consumeApi(null, "203.0.113.7", ApiCategory.RECORD))
                    .thenReturn(new Decision(false, 60, 1000, 0, 3));
            MockHttpServletRequest request = request("POST", "/side-effect/record");
            request.addHeader("Authorization", "Bearer forged");

            filter.doFilterInternal(request, response, chain);

            assertThat(response.getStatus()).isEqualTo(429);
            assertThat(response.getHeader("Retry-After")).isEqualTo("3");
        }

        @ParameterizedTest
        @ValueSource(strings = {"/member/profile", "/member/password", "/auth/sessions", "/auth/login-history",
                "/mood-diary/list", "/hama", "/notification/settings", "/medication-recordx", "/reports"})
        @DisplayName("그 밖의 인증이 필요한 경로도 모두 회원 기본 버킷으로 센다 (예전에는 4개 경로만)")
        void everyAuthenticatedPathIsLimited(String path) throws Exception {
            when(jwtTokenProvider.peekMemberId("good-token")).thenReturn(Optional.of(42L));
            when(rateLimitingService.consumeApi(42L, "203.0.113.7", ApiCategory.DEFAULT))
                    .thenReturn(new Decision(true, 120, 3000, 119, 0));
            MockHttpServletRequest request = request("PUT", path);
            request.addHeader("Authorization", "Bearer good-token");

            filter.doFilterInternal(request, response, chain);

            verify(rateLimitingService).consumeApi(42L, "203.0.113.7", ApiCategory.DEFAULT);
            assertThat(response.getHeader("X-RateLimit-Limit-Minute")).isEqualTo("120");
        }

        @ParameterizedTest
        @ValueSource(strings = {"/export/my-data", "/export/my-data/download", "/export/medication-records", "/report",
                "/medication-stats/summary", "/medication-stats/adherence", "/home/calendar"})
        @DisplayName("무거운 조회(내보내기·리포트·복약 통계·홈 달력)는 무거운 버킷도 함께 쓴다")
        void heavyPaths(String path) {
            assertThat(RateLimitingFilter.categoryOf(path)).isEqualTo(ApiCategory.HEAVY);
        }

        @Test
        @DisplayName("세그먼트 단위로 비교한다: /medication-recordx·/reports·/home 은 좁은 버킷 대상이 아니다")
        void segmentMatch() {
            assertThat(RateLimitingFilter.categoryOf("/medication-record")).isEqualTo(ApiCategory.RECORD);
            assertThat(RateLimitingFilter.categoryOf("/medication-doses/1/2/2026-11-30")).isEqualTo(ApiCategory.RECORD);
            assertThat(RateLimitingFilter.categoryOf("/medication-recordx")).isEqualTo(ApiCategory.DEFAULT);
            assertThat(RateLimitingFilter.categoryOf("/reports")).isEqualTo(ApiCategory.DEFAULT);
            assertThat(RateLimitingFilter.categoryOf("/home")).isEqualTo(ApiCategory.DEFAULT);
        }

        @ParameterizedTest
        @ValueSource(strings = {"/auth/refresh", "/oauth2/authorization/kakao", "/oauth2/apple/notifications",
                "/login/oauth2/code/kakao", "/v3/api-docs", "/swagger-ui/index.html", "/swagger-ui.html", "/error",
                "/actuator/prometheus"})
        @DisplayName("인증 없이 부르는 경로(토큰 갱신·OAuth2 웹 흐름·문서·에러)는 세지 않는다")
        void unlimitedPaths(String path) throws Exception {
            filter.doFilterInternal(request("POST", path), response, chain);

            verifyNoInteractions(rateLimitingService);
            assertThat(forwarded.get()).isNotNull();
        }

        @Test
        @DisplayName("refresh token 로그아웃은 인증 API (IP 버킷)")
        void refreshTokenLogoutIsAuthEndpoint() throws Exception {
            when(rateLimitingService.consumeAuth(eq("203.0.113.7"), isNull())).thenReturn(ALLOWED);

            filter.doFilterInternal(request("POST", "/auth/logout/refresh-token"), response, chain);

            verify(rateLimitingService).consumeAuth(eq("203.0.113.7"), isNull());
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"/auth/login%2F", "/auth/%2E%2E/auth/login", "/auth/login%252F"})
    @DisplayName("인코딩된 구분자·점 경로는 한도를 쓰지 않고 400 INVALID_REQUEST_PATH")
    void ambiguousPathRejected(String rawUri) throws Exception {
        MockHttpServletRequest request = request("POST", rawUri);

        assertThat(filter.shouldNotFilter(request)).isFalse();
        filter.doFilterInternal(request, response, chain);

        assertThat(response.getStatus()).isEqualTo(400);
        assertThat(response.getContentAsString()).contains("\"code\":\"INVALID_REQUEST_PATH\"");
        verifyNoInteractions(rateLimitingService);
        assertThat(forwarded.get()).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/static/css/main.css", "/css/a.css", "/js/a.js", "/images/logo.png", "/favicon.ico",
            "/actuator/health"})
    @DisplayName("정적 리소스·헬스체크는 필터하지 않는다")
    void shouldNotFilterStatic(String uri) {
        assertThat(filter.shouldNotFilter(request("GET", uri))).isTrue();
    }

    @Test
    @DisplayName("API 경로는 필터한다")
    void shouldFilterApi() {
        assertThat(filter.shouldNotFilter(request("POST", "/auth/login"))).isFalse();
        verify(rateLimitingService, never()).consumeAuth(any(), any());
    }
}
