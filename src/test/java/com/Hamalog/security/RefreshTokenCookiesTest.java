package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.Hamalog.dto.auth.request.TokenRefreshRequest;
import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.exception.validation.InvalidInputException;
import jakarta.servlet.http.Cookie;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;

@DisplayName("RefreshTokenCookies - 웹 refresh 쿠키 발급·읽기·교차 사이트 차단")
class RefreshTokenCookiesTest {

    private static final String WEB = "hamalog-app/1.0 (Web)";
    private static final Validator VALIDATOR = Validation.buildDefaultValidatorFactory().getValidator();

    private final RefreshTokenCookies cookies = new RefreshTokenCookies(
            "https://hamalog.shop, http://localhost:8081", 604_800_000L, true, new MockEnvironment(), VALIDATOR);

    private static MockHttpServletRequest request(String xClient, String origin, String cookieValue) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/auth/refresh");
        if (xClient != null) {
            request.addHeader("X-Client", xClient);
        }
        if (origin != null) {
            request.addHeader("Origin", origin);
        }
        if (cookieValue != null) {
            request.setCookies(new Cookie(RefreshTokenCookies.COOKIE_NAME, cookieValue));
        }
        return request;
    }

    @Nested
    @DisplayName("쿠키 속성")
    class Attributes {

        @Test
        @DisplayName("발급: HttpOnly; Secure; SameSite=Strict; Path=/auth; Max-Age=refresh 수명(초)")
        void issued() {
            String header = cookies.issue("token-value").toString();

            assertThat(header).startsWith("hamalog_refresh=token-value;")
                    .contains("Path=/auth", "Max-Age=604800", "Secure", "HttpOnly", "SameSite=Strict")
                    .doesNotContain("Domain=");
        }

        @Test
        @DisplayName("지우기: 같은 이름·Path·속성에 빈 값, Max-Age=0")
        void expired() {
            String header = cookies.expired().toString();

            assertThat(header).startsWith("hamalog_refresh=;")
                    .contains("Path=/auth", "Max-Age=0", "Secure", "HttpOnly", "SameSite=Strict");
        }

        @Test
        @DisplayName("secure=false 는 local·test 프로필에서만 (localhost 개발용) - Secure 가 빠진다")
        void insecureOnlyForDevelopmentProfiles() {
            MockEnvironment local = new MockEnvironment();
            local.setActiveProfiles("local", "local-mysql");
            RefreshTokenCookies localCookies = new RefreshTokenCookies(
                    "http://localhost:8081", 604_800_000L, false, local, VALIDATOR);
            assertThat(localCookies.issue("v").toString()).doesNotContain("Secure").contains("HttpOnly", "SameSite=Strict");

            MockEnvironment prod = new MockEnvironment();
            prod.setActiveProfiles("prod");
            assertThatThrownBy(() -> new RefreshTokenCookies("https://hamalog.shop", 604_800_000L, false, prod, VALIDATOR))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("refresh-cookie.secure");
            MockEnvironment localAndProd = new MockEnvironment();
            localAndProd.setActiveProfiles("local", "prod");
            assertThatThrownBy(() -> new RefreshTokenCookies("https://hamalog.shop", 604_800_000L, false, localAndProd, VALIDATOR))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> new RefreshTokenCookies(
                    "https://hamalog.shop", 604_800_000L, false, new MockEnvironment(), VALIDATOR))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Nested
    @DisplayName("웹 앱 판별 (X-Client)")
    class WebClient {

        @ParameterizedTest
        @ValueSource(strings = {"hamalog-app/1.0 (Web)", "hamalog-app/2.3.1 (web)", "  Hamalog-App/1.0 ( Web ) extra"})
        @DisplayName("hamalog-app/{버전} (Web) 이면 웹")
        void web(String header) {
            assertThat(LoginClient.isWebApp(header)).isTrue();
        }

        @ParameterizedTest
        @ValueSource(strings = {"hamalog-app/1.0 (iOS)", "hamalog-app/1.0 (Android)", "hamalog-app/1.0 (Webview-iOS)",
                "Mozilla/5.0 (Web)", "hamalog-app (Web)", ""})
        @DisplayName("네이티브·다른 값은 웹이 아니다")
        void notWeb(String header) {
            assertThat(LoginClient.isWebApp(header)).isFalse();
            assertThat(LoginClient.isWebApp((String) null)).isFalse();
        }
    }

    @Nested
    @DisplayName("토큰 읽기 (본문 → 쿠키)")
    class Resolve {

        @Test
        @DisplayName("본문 토큰이 있으면 그것을 쓴다 - 쿠키·헤더 검사 없음 (네이티브와 같음)")
        void bodyWins() {
            MockHttpServletRequest request = request(null, "https://evil.example", "cookie-value");

            assertThat(cookies.requireForRefresh(request, new TokenRefreshRequest("body-value"))).isEqualTo("body-value");
        }

        @Test
        @DisplayName("본문이 없으면 쿠키 - 웹 X-Client + 허용 Origin (또는 Origin 없음)")
        void cookieFromWebApp() {
            assertThat(cookies.requireForRefresh(request(WEB, "https://hamalog.shop", "c1"), null)).isEqualTo("c1");
            assertThat(cookies.requireForRefresh(request(WEB, "https://HAMALOG.shop/", "c2"), new TokenRefreshRequest(" ")))
                    .isEqualTo("c2");
            assertThat(cookies.requireForRefresh(request(WEB, null, "c3"), null)).isEqualTo("c3");
        }

        @ParameterizedTest
        @ValueSource(strings = {"https://evil.example", "null", "https://app.hamalog.shop", "http://hamalog.shop"})
        @DisplayName("쿠키인데 Origin 이 허용 목록 밖이면 403 REFRESH_COOKIE_REJECTED")
        void cookieWithForeignOrigin(String origin) {
            assertThatThrownBy(() -> cookies.requireForRefresh(request(WEB, origin, "c"), null))
                    .isInstanceOfSatisfying(CustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFRESH_COOKIE_REJECTED));
            assertThatThrownBy(() -> cookies.resolveForLogout(request(WEB, origin, "c"), null))
                    .isInstanceOf(CustomException.class);
        }

        @Test
        @DisplayName("쿠키인데 웹 X-Client 가 없으면(단순 요청 → preflight 없음) 403 REFRESH_COOKIE_REJECTED")
        void cookieWithoutWebClientHeader() {
            for (String xClient : new String[] {null, "hamalog-app/1.0 (iOS)"}) {
                assertThatThrownBy(() -> cookies.requireForRefresh(request(xClient, "https://hamalog.shop", "c"), null))
                        .isInstanceOfSatisfying(CustomException.class,
                                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFRESH_COOKIE_REJECTED));
            }
        }

        @Test
        @DisplayName("둘 다 없으면: 웹 갱신 401 REFRESH_TOKEN_MISSING, 웹 로그아웃 empty, 네이티브는 400 violations.refreshToken")
        void missing() {
            assertThatThrownBy(() -> cookies.requireForRefresh(request(WEB, "https://hamalog.shop", null), null))
                    .isInstanceOfSatisfying(CustomException.class,
                            e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.REFRESH_TOKEN_MISSING));
            assertThat(cookies.resolveForLogout(request(WEB, null, ""), null)).isEmpty();
            assertThatThrownBy(() -> cookies.requireForRefresh(request(null, null, null), new TokenRefreshRequest("")))
                    .isInstanceOfSatisfying(InvalidInputException.class, e -> {
                        assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_INPUT);
                        assertThat(e.getViolations()).containsOnlyKeys("refreshToken");
                    });
            assertThatThrownBy(() -> cookies.resolveForLogout(request(null, null, null), null))
                    .isInstanceOf(InvalidInputException.class);
        }
    }

    @Test
    @DisplayName("세션 종료 응답: 웹 앱이거나 쿠키가 왔으면 지우는 Set-Cookie, 아니면 없음")
    void sessionEnded() {
        assertThat(cookies.sessionEnded(request(WEB, null, null)).getHeaders().get("Set-Cookie"))
                .singleElement().asString().contains("Max-Age=0");
        assertThat(cookies.sessionEnded(request(null, null, "left-over")).getHeaders().get("Set-Cookie"))
                .singleElement().asString().contains("Max-Age=0");
        assertThat(cookies.sessionEnded(request("hamalog-app/1.0 (Android)", null, null)).getHeaders().containsHeader("Set-Cookie"))
                .isFalse();
    }
}
