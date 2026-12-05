package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsStringIgnoringCase;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.repository.security.RefreshTokenRepository;
import com.Hamalog.security.TokenDigests;
import com.Hamalog.security.jwt.JwtTokenProvider;
import jakarta.servlet.http.Cookie;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 웹 앱 refresh token HttpOnly 쿠키 E2E.
 *
 * <p>웹 앱({@code X-Client: hamalog-app/1.0 (Web)})은 refresh token 을 본문 대신 {@code hamalog_refresh} 쿠키로 받고 보낸다.
 * 네이티브 앱은 예전과 같다. 쿠키로 온 갱신·로그아웃은 웹 X-Client(→ preflight)·허용 Origin 이 있어야 한다.
 * 허용 출처는 application-test.properties 의 {@code http://localhost:3000, http://localhost:8080}.
 */
@DisplayName("E2E: 웹 앱 refresh token HttpOnly 쿠키")
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class WebRefreshCookieE2ETest extends BaseE2ETest {

    private static final String COOKIE = "hamalog_refresh";
    private static final String WEB = "hamalog-app/1.0 (Web)";
    private static final String WEB_ORIGIN = "http://localhost:3000";
    private static final String CHROME_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final long REFRESH_MAX_AGE_SECONDS = 604_800;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    @LocalServerPort
    private int port;

    /** 웹 앱 탭 하나: 메모리의 access token + 브라우저 쿠키 저장소의 refresh 쿠키 */
    private record WebSession(String accessToken, String refreshCookie) {}

    private MockHttpServletRequestBuilder web(MockHttpServletRequestBuilder request) {
        return request.header("X-Client", WEB).header("User-Agent", CHROME_UA).header("Origin", WEB_ORIGIN);
    }

    private WebSession webLogin() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(web(post("/auth/login"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse();
        return new WebSession(objectMapper.readTree(response.getContentAsString()).get("access_token").asString(),
                response.getCookie(COOKIE).getValue());
    }

    private ResultActions refreshWithCookie(String cookieValue) throws Exception {
        return mockMvc.perform(web(post("/auth/refresh")).cookie(new Cookie(COOKIE, cookieValue)));
    }

    private WebSession refreshed(String cookieValue) throws Exception {
        MockHttpServletResponse response = refreshWithCookie(cookieValue)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.refresh_token").value(nullValue()))
                .andReturn().getResponse();
        return new WebSession(objectMapper.readTree(response.getContentAsString()).get("access_token").asString(),
                response.getCookie(COOKIE).getValue());
    }

    private ResultActions profile(String accessToken) throws Exception {
        return mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + accessToken));
    }

    @Nested
    @DisplayName("로그인")
    class Login {

        @Test
        @DisplayName("웹 로그인: Set-Cookie hamalog_refresh (HttpOnly; Secure; SameSite=Strict; Path=/auth; Max-Age=7일), "
                + "본문 refresh_token 은 null (키는 남김)")
        void webLoginSetsCookie() throws Exception {
            MockHttpServletResponse response = mockMvc.perform(web(post("/auth/login"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(cookie().httpOnly(COOKIE, true))
                    .andExpect(cookie().secure(COOKIE, true))
                    .andExpect(cookie().sameSite(COOKIE, "Strict"))
                    .andExpect(cookie().path(COOKIE, "/auth"))
                    .andExpect(cookie().maxAge(COOKIE, (int) REFRESH_MAX_AGE_SECONDS))
                    .andExpect(header().string("Access-Control-Allow-Origin", WEB_ORIGIN))
                    .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$", hasKey("refresh_token")))
                    .andExpect(jsonPath("$.refresh_token").value(nullValue()))
                    .andExpect(jsonPath("$.member_id").value(testMember.getMemberId()))
                    .andReturn().getResponse();

            assertThat(response.getHeaders("Set-Cookie")).hasSize(1);
            String refreshCookie = response.getCookie(COOKIE).getValue();
            assertThat(refreshCookie).matches("[0-9a-f]{64}");
            // 서버는 해시만 저장한다 - 쿠키 값이 그 세션의 refresh token 이다
            String accessToken = objectMapper.readTree(response.getContentAsString()).get("access_token").asString();
            assertThat(refreshTokenRepository.findByTokenHash(TokenDigests.sha256Hex(refreshCookie)).orElseThrow().getSessionId())
                    .isEqualTo(jwtTokenProvider.getSessionIdFromToken(accessToken));
            profile(accessToken).andExpect(status().isOk());
        }

        @Test
        @DisplayName("네이티브(iOS·Android·X-Client 없음) 로그인은 그대로: 본문 refresh_token, Set-Cookie 없음")
        void nativeLoginUnchanged() throws Exception {
            for (String xClient : new String[] {"hamalog-app/1.0 (iOS)", "hamalog-app/1.0 (Android)", null}) {
                var request = post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}");
                if (xClient != null) {
                    request.header("X-Client", xClient);
                }
                String body = mockMvc.perform(request)
                        .andExpect(status().isOk())
                        .andExpect(header().doesNotExist("Set-Cookie"))
                        .andExpect(jsonPath("$.refresh_token").isString())
                        .andReturn().getResponse().getContentAsString();

                // 본문 토큰으로 갱신 - 예전과 같은 본문 응답, 쿠키 없음
                String refreshToken = objectMapper.readTree(body).get("refresh_token").asString();
                var refresh = post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + refreshToken + "\"}");
                if (xClient != null) {
                    refresh.header("X-Client", xClient);
                }
                mockMvc.perform(refresh)
                        .andExpect(status().isOk())
                        .andExpect(header().doesNotExist("Set-Cookie"))
                        .andExpect(jsonPath("$.refresh_token").isString());
            }
        }
    }

    @Nested
    @DisplayName("쿠키로 갱신")
    class Refresh {

        @Test
        @DisplayName("쿠키로 갱신하면 로테이션 + 새 쿠키, 같은 세션 - 새 쿠키로 다시 갱신된다")
        void rotatesAndResetsCookie() throws Exception {
            WebSession login = webLogin();
            String sid = jwtTokenProvider.getSessionIdFromToken(login.accessToken());

            WebSession first = refreshed(login.refreshCookie());
            assertThat(first.refreshCookie()).isNotEqualTo(login.refreshCookie()).matches("[0-9a-f]{64}");
            assertThat(jwtTokenProvider.getSessionIdFromToken(first.accessToken())).isEqualTo(sid);
            refreshWithCookie(first.refreshCookie())
                    .andExpect(status().isOk())
                    .andExpect(cookie().httpOnly(COOKIE, true))
                    .andExpect(cookie().sameSite(COOKIE, "Strict"))
                    .andExpect(cookie().path(COOKIE, "/auth"))
                    .andExpect(cookie().maxAge(COOKIE, (int) REFRESH_MAX_AGE_SECONDS));
            profile(first.accessToken()).andExpect(status().isOk());
        }

        @Test
        @DisplayName("탭 두 개가 같은 쿠키로 갱신: 10초 유예 안의 같은 브라우저 재요청은 같은 새 토큰을 다시 주고 "
                + "Set-Cookie 도 다시 심는다")
        void secondTabWithinGraceGetsSameCookieAgain() throws Exception {
            WebSession login = webLogin();

            WebSession tabA = refreshed(login.refreshCookie());
            WebSession tabB = refreshed(login.refreshCookie());

            assertThat(tabB.refreshCookie()).isEqualTo(tabA.refreshCookie());
            profile(tabA.accessToken()).andExpect(status().isOk());
            profile(tabB.accessToken()).andExpect(status().isOk());
            // 그 쿠키로 세션이 이어진다
            refreshed(tabB.refreshCookie());
        }

        @Test
        @DisplayName("유예(10초)가 지난 옛 쿠키는 기존 규칙대로 탈취 의심 → 401 REFRESH_TOKEN_REVOKED + 그 세션 종료")
        void oldCookieAfterGraceEndsSession() throws Exception {
            WebSession login = webLogin();
            WebSession next = refreshed(login.refreshCookie());

            RefreshToken old = refreshTokenRepository.findByTokenHash(TokenDigests.sha256Hex(login.refreshCookie())).orElseThrow();
            old.setRevokedAt(LocalDateTime.now().minusMinutes(10));
            refreshTokenRepository.save(old);

            refreshWithCookie(login.refreshCookie())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REVOKED"))
                    // 실패한 갱신은 쿠키를 건드리지 않는다 (다른 탭이 방금 받은 새 쿠키를 지우지 않게)
                    .andExpect(header().doesNotExist("Set-Cookie"));
            refreshWithCookie(next.refreshCookie())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REVOKED"));
            profile(next.accessToken()).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("예전 웹 앱이 localStorage 에 둔 refresh token 을 본문으로 보내면 새 토큰은 쿠키로 옮겨진다 (본문 null)")
        void legacyBodyTokenMovesToCookie() throws Exception {
            String legacy = objectMapper.readTree(mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                    .get("refresh_token").asString();

            MockHttpServletResponse response = mockMvc.perform(web(post("/auth/refresh"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + legacy + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.refresh_token").value(nullValue()))
                    .andExpect(cookie().httpOnly(COOKIE, true))
                    .andReturn().getResponse();

            refreshed(response.getCookie(COOKIE).getValue());
        }

        @Test
        @DisplayName("웹 앱인데 쿠키·본문 모두 없으면 401 REFRESH_TOKEN_MISSING (새로고침 → 시작 화면)")
        void noCookie() throws Exception {
            mockMvc.perform(web(post("/auth/refresh")))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_MISSING"))
                    .andExpect(header().doesNotExist("Set-Cookie"));
            mockMvc.perform(web(post("/auth/refresh")).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_MISSING"));
            refreshWithCookie("0".repeat(64))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        }
    }

    @Nested
    @DisplayName("쿠키 요청의 교차 사이트 차단")
    class CrossSite {

        @Test
        @DisplayName("쿠키 갱신에 웹 X-Client 가 없으면(단순 요청) 403 REFRESH_COOKIE_REJECTED - 로테이션하지 않는다")
        void cookieRefreshWithoutXClientRejected() throws Exception {
            WebSession login = webLogin();

            mockMvc.perform(post("/auth/refresh").header("Origin", WEB_ORIGIN).header("User-Agent", CHROME_UA)
                            .cookie(new Cookie(COOKIE, login.refreshCookie())))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("REFRESH_COOKIE_REJECTED"));
            mockMvc.perform(post("/auth/logout/refresh-token").cookie(new Cookie(COOKIE, login.refreshCookie())))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("REFRESH_COOKIE_REJECTED"));

            // 쿠키·세션은 그대로 (같은 쿠키로 정상 갱신)
            refreshed(login.refreshCookie());
        }

        @Test
        @DisplayName("허용 목록 밖 Origin: 다른 사이트는 CORS 가 403, 같은 출처지만 목록 밖이면 403 REFRESH_COOKIE_REJECTED")
        void foreignOriginRejected() throws Exception {
            WebSession login = webLogin();

            mockMvc.perform(post("/auth/refresh").header("X-Client", WEB).header("Origin", "https://evil.example")
                            .cookie(new Cookie(COOKIE, login.refreshCookie())))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                    .andExpect(header().doesNotExist("Set-Cookie"));
            // MockMvc 요청은 http://localhost 라 이 Origin 은 같은 출처 → CORS 필터는 통과, 컨트롤러가 막는다
            mockMvc.perform(post("/auth/refresh").header("X-Client", WEB).header("Origin", "http://localhost")
                            .cookie(new Cookie(COOKIE, login.refreshCookie())))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("REFRESH_COOKIE_REJECTED"));

            refreshed(login.refreshCookie());
        }

        @Test
        @DisplayName("CORS preflight: 허용 출처는 자격 증명·X-Client 허용, 다른 출처는 403 (Allow-Origin 없음, 와일드카드 없음)")
        void preflight() throws Exception {
            mockMvc.perform(options("/auth/refresh")
                            .header("Origin", WEB_ORIGIN)
                            .header("Access-Control-Request-Method", "POST")
                            .header("Access-Control-Request-Headers", "x-client, content-type"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Access-Control-Allow-Origin", WEB_ORIGIN))
                    .andExpect(header().string("Access-Control-Allow-Credentials", "true"))
                    .andExpect(header().string("Access-Control-Allow-Headers", containsStringIgnoringCase("x-client")))
                    .andExpect(header().string("Access-Control-Allow-Methods", containsStringIgnoringCase("POST")))
                    .andExpect(header().string("Access-Control-Max-Age", "3600"));

            mockMvc.perform(options("/auth/refresh")
                            .header("Origin", "https://evil.example")
                            .header("Access-Control-Request-Method", "POST")
                            .header("Access-Control-Request-Headers", "x-client"))
                    .andExpect(status().isForbidden())
                    .andExpect(header().doesNotExist("Access-Control-Allow-Origin"))
                    .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        }
    }

    @Nested
    @DisplayName("로그아웃·세션 종료는 쿠키를 지운다")
    class Logout {

        @Test
        @DisplayName("쿠키로 로그아웃(POST /auth/logout/refresh-token, 본문 없음): 세션 종료 + Set-Cookie Max-Age=0, "
                + "다시 불러도 204")
        void cookieLogout() throws Exception {
            WebSession login = webLogin();

            mockMvc.perform(web(post("/auth/logout/refresh-token")).cookie(new Cookie(COOKIE, login.refreshCookie())))
                    .andExpect(status().isNoContent())
                    .andExpect(cookie().maxAge(COOKIE, 0))
                    .andExpect(cookie().value(COOKIE, ""))
                    .andExpect(cookie().path(COOKIE, "/auth"))
                    .andExpect(cookie().httpOnly(COOKIE, true))
                    .andExpect(cookie().secure(COOKIE, true))
                    .andExpect(cookie().sameSite(COOKIE, "Strict"));

            refreshWithCookie(login.refreshCookie())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REVOKED"));
            profile(login.accessToken()).andExpect(status().isUnauthorized());
            // 쿠키가 지워진 뒤(쿠키 없이) 다시 불러도 204
            mockMvc.perform(web(post("/auth/logout/refresh-token")))
                    .andExpect(status().isNoContent())
                    .andExpect(cookie().maxAge(COOKIE, 0));
        }

        @Test
        @DisplayName("Bearer 로그아웃(POST /auth/logout)도 웹이면 쿠키를 지우고 그 쿠키의 세션은 끝난다")
        void bearerLogoutClearsCookie() throws Exception {
            WebSession login = webLogin();

            mockMvc.perform(web(post("/auth/logout")).header("Authorization", "Bearer " + login.accessToken()))
                    .andExpect(status().isNoContent())
                    .andExpect(cookie().maxAge(COOKIE, 0));

            refreshWithCookie(login.refreshCookie()).andExpect(status().isUnauthorized());
        }

        @Test
        @DisplayName("이 기기 세션 종료(DELETE /auth/sessions/{현재})·회원 탈퇴는 쿠키를 지운다")
        void endCurrentSessionAndWithdrawalClearCookie() throws Exception {
            WebSession login = webLogin();
            String sid = jwtTokenProvider.getSessionIdFromToken(login.accessToken());

            mockMvc.perform(web(delete("/auth/sessions/{sid}", sid)).header("Authorization", "Bearer " + login.accessToken()))
                    .andExpect(status().isNoContent())
                    .andExpect(cookie().maxAge(COOKIE, 0));
            refreshWithCookie(login.refreshCookie()).andExpect(status().isUnauthorized());

            WebSession again = webLogin();
            mockMvc.perform(web(delete("/auth/account")).header("Authorization", "Bearer " + again.accessToken()))
                    .andExpect(status().isNoContent())
                    .andExpect(cookie().maxAge(COOKIE, 0));
            refreshWithCookie(again.refreshCookie()).andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("실제 Tomcat (HTTP)")
    class RealHttp {

        private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

        private HttpRequest.Builder request(String path) {
            return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                    .timeout(Duration.ofSeconds(10))
                    .header("X-Client", WEB)
                    .header("User-Agent", CHROME_UA)
                    .header("Origin", WEB_ORIGIN);
        }

        private static String cookieValue(String setCookie) {
            return setCookie.substring(setCookie.indexOf('=') + 1, setCookie.indexOf(';'));
        }

        @Test
        @DisplayName("Set-Cookie 원문 속성 확인: 로그인 → 쿠키로 갱신 → preflight → 쿠키로 로그아웃")
        void setCookieHeaderOnTheWire() throws Exception {
            HttpResponse<String> login = http.send(request("/auth/login")
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(
                            "{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}"))
                    .build(), HttpResponse.BodyHandlers.ofString());

            assertThat(login.statusCode()).isEqualTo(200);
            List<String> setCookies = login.headers().allValues("Set-Cookie");
            assertThat(setCookies).hasSize(1);
            String setCookie = setCookies.get(0);
            assertThat(setCookie).matches("hamalog_refresh=[0-9a-f]{64}; .*");
            assertThat(setCookie.split(";\\s*")).contains(
                    "Path=/auth", "Max-Age=" + REFRESH_MAX_AGE_SECONDS, "Secure", "HttpOnly", "SameSite=Strict");
            assertThat(setCookie).contains("Expires=").doesNotContain("Domain=");
            assertThat(login.headers().firstValue("Access-Control-Allow-Origin")).hasValue(WEB_ORIGIN);
            assertThat(login.headers().firstValue("Access-Control-Allow-Credentials")).hasValue("true");
            assertThat(login.headers().firstValue("Cache-Control")).hasValueSatisfying(v -> assertThat(v).contains("no-store"));
            JsonNode loginBody = objectMapper.readTree(login.body());
            assertThat(loginBody.has("refresh_token")).isTrue();
            assertThat(loginBody.get("refresh_token").isNull()).isTrue();

            HttpResponse<String> preflight = http.send(request("/auth/refresh")
                    .header("Access-Control-Request-Method", "POST")
                    .header("Access-Control-Request-Headers", "x-client")
                    .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(preflight.statusCode()).isEqualTo(200);
            assertThat(preflight.headers().firstValue("Access-Control-Allow-Origin")).hasValue(WEB_ORIGIN);
            assertThat(preflight.headers().firstValue("Access-Control-Allow-Credentials")).hasValue("true");

            HttpResponse<String> refresh = http.send(request("/auth/refresh")
                    .header("Cookie", "hamalog_refresh=" + cookieValue(setCookie))
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(refresh.statusCode()).isEqualTo(200);
            String rotated = refresh.headers().firstValue("Set-Cookie").orElseThrow();
            assertThat(cookieValue(rotated)).matches("[0-9a-f]{64}").isNotEqualTo(cookieValue(setCookie));
            assertThat(rotated.split(";\\s*")).contains("Path=/auth", "Secure", "HttpOnly", "SameSite=Strict");
            assertThat(objectMapper.readTree(refresh.body()).get("refresh_token").isNull()).isTrue();

            HttpResponse<String> logout = http.send(request("/auth/logout/refresh-token")
                    .header("Cookie", "hamalog_refresh=" + cookieValue(rotated))
                    .POST(HttpRequest.BodyPublishers.noBody())
                    .build(), HttpResponse.BodyHandlers.ofString());
            assertThat(logout.statusCode()).isEqualTo(204);
            String cleared = logout.headers().firstValue("Set-Cookie").orElseThrow();
            assertThat(cleared).startsWith("hamalog_refresh=;");
            assertThat(cleared.split(";\\s*")).contains("Path=/auth", "Max-Age=0", "Secure", "HttpOnly", "SameSite=Strict");
        }
    }
}
