package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.domain.security.RefreshToken;
import com.Hamalog.repository.security.RefreshTokenRepository;
import com.Hamalog.security.jwt.JwtTokenProvider;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 로그인 세션 E2E (gaps G-I1·G-I2·G-I3·G-I4)
 *
 * <p>세션 종료가 실제 로그아웃인지(그 기기의 access token 이 즉시 401, refresh token 도 401)와
 * 다른 기기의 세션이 살아남는지를 실제 요청처럼(테스트 트랜잭션 없이) 확인한다.
 */
@DisplayName("E2E: 로그인 세션 (기기별 로그아웃)")
class LoginSessionE2ETest extends BaseE2ETest {

    private static final String IPHONE_APP_UA = "Hamalog/1 CFNetwork/1494.0.7 Darwin/23.4.0";
    private static final String IOS_APP_CLIENT = "hamalog-app/1.0 (iOS)";
    private static final String MAC_CHROME_UA = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    /** 한 기기의 로그인 결과 */
    private record Device(String accessToken, String refreshToken, String sessionId) {
        Device withTokens(JsonNode refreshed, String sessionId) {
            return new Device(refreshed.get("access_token").asString(), refreshed.get("refresh_token").asString(), sessionId);
        }
    }

    private Device loginOn(String userAgent, String xClient) throws Exception {
        var request = post("/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header("User-Agent", userAgent)
                .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}");
        if (xClient != null) {
            request.header("X-Client", xClient);
        }
        JsonNode body = objectMapper.readTree(mockMvc.perform(request)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        String accessToken = body.get("access_token").asString();
        return new Device(accessToken, body.get("refresh_token").asString(), jwtTokenProvider.getSessionIdFromToken(accessToken));
    }

    private ResultActions profile(Device device) throws Exception {
        return mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + device.accessToken()));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/auth/refresh")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"));
    }

    private JsonNode refreshFrom(String refreshToken, String userAgent, String xClient, int expectedStatus) throws Exception {
        var request = post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .header("User-Agent", userAgent)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}");
        if (xClient != null) {
            request.header("X-Client", xClient);
        }
        return objectMapper.readTree(mockMvc.perform(request)
                .andExpect(status().is(expectedStatus)).andReturn().getResponse().getContentAsString());
    }

    private Device refreshed(Device device) throws Exception {
        JsonNode body = objectMapper.readTree(refresh(device.refreshToken())
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(jwtTokenProvider.getSessionIdFromToken(body.get("access_token").asString()))
                .as("로테이션해도 같은 sid").isEqualTo(device.sessionId());
        return device.withTokens(body, device.sessionId());
    }

    private ResultActions sessions(Device device) throws Exception {
        return mockMvc.perform(get("/auth/sessions").header("Authorization", "Bearer " + device.accessToken()));
    }

    @Nested
    @DisplayName("세션 목록")
    class SessionList {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("isCurrentSession 은 요청한 기기만 true, 이 기기가 맨 위, 기기 이름은 서버가 만든다")
        void currentSessionAndDeviceNames() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);

            sessions(mac)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalActiveSessions").value(2))
                    .andExpect(jsonPath("$.sessions[0].sessionId").value(mac.sessionId()))
                    .andExpect(jsonPath("$.sessions[0].isCurrentSession").value(true))
                    .andExpect(jsonPath("$.sessions[0].deviceName").value("Chrome · Mac"))
                    .andExpect(jsonPath("$.sessions[0].deviceType").value("DESKTOP"))
                    .andExpect(jsonPath("$.sessions[1].sessionId").value(phone.sessionId()))
                    .andExpect(jsonPath("$.sessions[1].isCurrentSession").value(false))
                    .andExpect(jsonPath("$.sessions[1].deviceName").value("iPhone · 하마로그 앱"))
                    .andExpect(jsonPath("$.sessions[1].deviceType").value("MOBILE"));

            sessions(phone)
                    .andExpect(jsonPath("$.sessions[0].sessionId").value(phone.sessionId()))
                    .andExpect(jsonPath("$.sessions[0].isCurrentSession").value(true))
                    .andExpect(jsonPath("$.sessions[1].isCurrentSession").value(false));
        }
    }

    @Nested
    @DisplayName("세션 종료 = 실제 로그아웃")
    class EndSession {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("다른 기기를 로그아웃하면 그 기기의 access token 은 바로 401, refresh token 도 401 — 이 기기는 그대로")
        void endOtherDevice() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);
            profile(mac).andExpect(status().isOk());

            mockMvc.perform(delete("/auth/sessions/{sid}", mac.sessionId())
                            .header("Authorization", "Bearer " + phone.accessToken()))
                    .andExpect(status().isNoContent());

            // 그 기기의 다음 요청이 실패한다 (AC-SESS-01) — access token 은 아직 만료 전이다
            profile(mac).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
            refresh(mac.refreshToken()).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REVOKED"));

            // 이 기기는 살아 있다
            profile(phone).andExpect(status().isOk());
            Device phoneAgain = refreshed(phone);
            profile(phoneAgain).andExpect(status().isOk());
            sessions(phoneAgain)
                    .andExpect(jsonPath("$.totalActiveSessions").value(1))
                    .andExpect(jsonPath("$.sessions[0].sessionId").value(phone.sessionId()));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("다른 기기에서 모두 로그아웃(exceptCurrent=true): 현재 세션만 남는다")
        void endAllOthersKeepsCurrent() throws Exception {
            Device current = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device other1 = loginOn(MAC_CHROME_UA, null);
            Device other2 = loginOn("okhttp/4.9.2", "hamalog-app/1.0 (Android)");

            mockMvc.perform(delete("/auth/sessions").param("exceptCurrent", "true")
                            .header("Authorization", "Bearer " + current.accessToken()))
                    .andExpect(status().isNoContent());

            for (Device other : List.of(other1, other2)) {
                profile(other).andExpect(status().isUnauthorized());
                refresh(other.refreshToken()).andExpect(status().isUnauthorized());
            }
            profile(current).andExpect(status().isOk());
            Device currentAgain = refreshed(current);
            sessions(currentAgain)
                    .andExpect(jsonPath("$.totalActiveSessions").value(1))
                    .andExpect(jsonPath("$.sessions[0].isCurrentSession").value(true));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("exceptCurrent 없이 DELETE /auth/sessions 는 이 기기까지 모두 로그아웃")
        void endAllIncludingCurrent() throws Exception {
            Device current = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device other = loginOn(MAC_CHROME_UA, null);

            mockMvc.perform(delete("/auth/sessions").header("Authorization", "Bearer " + current.accessToken()))
                    .andExpect(status().isNoContent());

            profile(current).andExpect(status().isUnauthorized());
            profile(other).andExpect(status().isUnauthorized());
            refresh(current.refreshToken()).andExpect(status().isUnauthorized());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("로그아웃(POST /auth/logout)은 현재 세션만 끝낸다")
        void logoutEndsOnlyCurrentSession() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);

            mockMvc.perform(post("/auth/logout").header("Authorization", "Bearer " + phone.accessToken()))
                    .andExpect(status().isNoContent());

            profile(phone).andExpect(status().isUnauthorized());
            refresh(phone.refreshToken()).andExpect(status().isUnauthorized());
            profile(mac).andExpect(status().isOk());
            refreshed(mac);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("refresh token 으로 로그아웃(POST /auth/logout/refresh-token): access token 없이도 그 세션만 끝난다")
        void refreshTokenLogoutWithoutAccessToken() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);

            // access token 이 만료된 앱처럼 Authorization 없이
            mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + phone.refreshToken() + "\"}"))
                    .andExpect(status().isNoContent());

            refresh(phone.refreshToken()).andExpect(status().isUnauthorized());
            profile(phone).andExpect(status().isUnauthorized());
            profile(mac).andExpect(status().isOk());
            refreshed(mac);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("refresh token 로그아웃: 이미 끝난·없는 토큰도 204 (토큰 유효 여부를 알려 주지 않음), 본문 없으면 400")
        void refreshTokenLogoutIsIdempotent() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            String logoutBody = "{\"refreshToken\":\"" + phone.refreshToken() + "\"}";

            mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON).content(logoutBody))
                    .andExpect(status().isNoContent());
            mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON).content(logoutBody))
                    .andExpect(status().isNoContent());
            mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"no-such-token\"}"))
                    .andExpect(status().isNoContent());
            mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("refresh token 로그아웃: 로테이션으로 폐기된 같은 세션의 옛 토큰으로도 그 세션을 끝낸다")
        void refreshTokenLogoutWithRotatedToken() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device phoneAgain = refreshed(phone);

            mockMvc.perform(post("/auth/logout/refresh-token").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + phone.refreshToken() + "\"}"))
                    .andExpect(status().isNoContent());

            refresh(phoneAgain.refreshToken()).andExpect(status().isUnauthorized());
            profile(phoneAgain).andExpect(status().isUnauthorized());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("다른 회원의 세션은 끝낼 수 없다 (404 SESSION_NOT_FOUND)")
        void cannotEndOtherMembersSession() throws Exception {
            Device victim = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            mockMvc.perform(delete("/auth/sessions/{sid}", victim.sessionId()).header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("SESSION_NOT_FOUND"));
            profile(victim).andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("refresh 로테이션은 세션 단위")
    class Rotation {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("한 기기가 refresh 해도 다른 기기의 refresh token 은 그대로 쓸 수 있다")
        void rotationDoesNotRevokeOtherDevices() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);

            phone = refreshed(phone);
            phone = refreshed(phone);

            Device macAgain = refreshed(mac);
            profile(macAgain).andExpect(status().isOk());
            profile(phone).andExpect(status().isOk());
            // 새로 로그인해도 기존 기기 토큰을 폐기하지 않는다
            loginOn(MAC_CHROME_UA, null);
            refreshed(phone);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("같은 refresh token 으로 동시에 두 번 갱신: 새 토큰은 하나만 (진 쪽은 401 또는 같은 토큰) — 세션과 다른 기기는 살아 있다")
        void concurrentRefreshOneWins() throws Exception {
            Device other = loginOn(MAC_CHROME_UA, null);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                for (int round = 0; round < 3; round++) {
                    Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
                    CountDownLatch start = new CountDownLatch(1);
                    Callable<org.springframework.mock.web.MockHttpServletResponse> call = () -> {
                        start.await();
                        return refresh(phone.refreshToken()).andReturn().getResponse();
                    };
                    List<Future<org.springframework.mock.web.MockHttpServletResponse>> results =
                            new ArrayList<>(List.of(pool.submit(call), pool.submit(call)));
                    start.countDown();
                    List<Integer> statuses = new ArrayList<>();
                    List<String> issued = new ArrayList<>();
                    for (Future<org.springframework.mock.web.MockHttpServletResponse> result : results) {
                        var response = result.get();
                        statuses.add(response.getStatus());
                        if (response.getStatus() == 200) {
                            issued.add(objectMapper.readTree(response.getContentAsString()).get("refresh_token").asString());
                        }
                    }

                    // DB 에서 정말 겹치면 진 쪽은 401, 이긴 쪽이 커밋한 뒤에 읽었으면 같은 클라이언트의 재요청이라
                    // 이긴 쪽과 같은 새 토큰을 받는다 (유예 10초, 멱등). 어느 쪽이든 새 토큰은 하나뿐이다
                    assertThat(statuses).as("round %d", round).hasSize(2).contains(200).isSubsetOf(200, 401);
                    assertThat(issued.stream().distinct().toList()).as("round %d 새 refresh token 은 하나", round).hasSize(1);
                    String winnerRefreshToken = issued.get(0);
                    // 이긴 쪽이 받은 새 refresh token 으로 세션이 이어진다 (DB 에는 해시만 있어 응답에서 꺼낸다)
                    assertThat(refreshTokenRepository.findBySessionId(phone.sessionId()).stream()
                            .filter(token -> !token.isRevoked()).toList()).hasSize(1);
                    refreshed(new Device(phone.accessToken(), winnerRefreshToken, phone.sessionId()));
                }
            } finally {
                pool.shutdownNow();
            }
            profile(other).andExpect(status().isOk());
            refreshed(other);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("같은 회원의 로그인과 다른 기기 refresh 가 겹쳐도 500(잠금 경합) 없이 모두 성공한다")
        void concurrentLoginAndRefreshDoNotDeadlock() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            try {
                Future<List<Integer>> refreshes = pool.submit(() -> {
                    List<Integer> statuses = new ArrayList<>();
                    String token = phone.refreshToken();
                    for (int i = 0; i < 8; i++) {
                        var response = refresh(token).andReturn().getResponse();
                        statuses.add(response.getStatus());
                        if (response.getStatus() == 200) {
                            token = objectMapper.readTree(response.getContentAsString()).get("refresh_token").asString();
                        }
                    }
                    return statuses;
                });
                Future<List<Integer>> logins = pool.submit(() -> {
                    List<Integer> statuses = new ArrayList<>();
                    for (int i = 0; i < 8; i++) {
                        statuses.add(mockMvc.perform(post("/auth/login")
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .header("User-Agent", MAC_CHROME_UA)
                                        .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"" + TEST_PASSWORD + "\"}"))
                                .andReturn().getResponse().getStatus());
                    }
                    return statuses;
                });

                assertThat(refreshes.get()).containsOnly(200);
                assertThat(logins.get()).containsOnly(200);
            } finally {
                pool.shutdownNow();
            }
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("DB 에는 refresh token 원문이 없고 SHA-256 해시만 있다 — DB 값으로는 갱신할 수 없다")
        void refreshTokenIsStoredHashed() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            RefreshToken stored = refreshTokenRepository.findBySessionId(phone.sessionId()).get(0);

            assertThat(stored.getTokenHash()).isNotEqualTo(phone.refreshToken())
                    .isEqualTo(com.Hamalog.security.TokenDigests.sha256Hex(phone.refreshToken()));
            refresh(stored.getTokenHash()).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
            refreshed(phone);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("응답을 못 받은 앱이 같은 refresh token 을 10초 안에 다시 보내면 같은 새 토큰을 다시 받는다 (멱등)")
        void sameClientRetryWithinGraceGetsSameRefreshToken() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);

            JsonNode first = refreshFrom(phone.refreshToken(), IPHONE_APP_UA, IOS_APP_CLIENT, 200);
            JsonNode retry = refreshFrom(phone.refreshToken(), IPHONE_APP_UA, IOS_APP_CLIENT, 200);

            assertThat(retry.get("refresh_token").asString()).isEqualTo(first.get("refresh_token").asString());
            assertThat(jwtTokenProvider.getSessionIdFromToken(retry.get("access_token").asString()))
                    .isEqualTo(phone.sessionId());
            // 그 토큰으로 세션이 이어진다
            Device next = phone.withTokens(retry, phone.sessionId());
            profile(next).andExpect(status().isOk());
            refreshed(next);
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("10초 안이라도 다른 클라이언트가 방금 로테이션된 refresh token 을 보내면 탈취 의심 → 그 세션 종료")
        void otherClientWithinGraceEndsSession() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);
            String stolen = phone.refreshToken();
            JsonNode rotated = refreshFrom(stolen, IPHONE_APP_UA, IOS_APP_CLIENT, 200);

            mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                            .header("User-Agent", MAC_CHROME_UA)
                            .content("{\"refreshToken\":\"" + stolen + "\"}"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REVOKED"));

            Device phoneAgain = phone.withTokens(rotated, phone.sessionId());
            refresh(phoneAgain.refreshToken()).andExpect(status().isUnauthorized());
            profile(phoneAgain).andExpect(status().isUnauthorized());
            profile(mac).andExpect(status().isOk());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("오래전에 폐기된 refresh token 재사용(탈취 의심)은 그 세션만 끝내고 다른 기기는 살린다")
        void staleReuseEndsOnlyThatSession() throws Exception {
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);
            Device mac = loginOn(MAC_CHROME_UA, null);
            String stolen = phone.refreshToken();
            Device phoneAgain = refreshed(phone);

            // 폐기된 지 10분 지난 것으로 만든다 (재사용 유예 10초 밖)
            RefreshToken old = refreshTokenRepository.findByTokenHash(com.Hamalog.security.TokenDigests.sha256Hex(stolen)).orElseThrow();
            old.setRevokedAt(LocalDateTime.now().minusMinutes(10));
            refreshTokenRepository.save(old);

            refresh(stolen).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_REVOKED"));

            // 그 세션(sid 계열)은 끝났다: 새 refresh token·access token 모두 거부
            refresh(phoneAgain.refreshToken()).andExpect(status().isUnauthorized());
            profile(phoneAgain).andExpect(status().isUnauthorized());
            assertThat(refreshTokenRepository.findByTokenHash(com.Hamalog.security.TokenDigests.sha256Hex(stolen)).orElseThrow().isReuseDetected()).isTrue();

            // 다른 기기는 그대로
            profile(mac).andExpect(status().isOk());
            refreshed(mac);
        }
    }

    @Nested
    @DisplayName("로그인 기록")
    class LoginHistory {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("성공·실패가 기기 이름과 함께 남고, 최근 7일 실패 횟수를 준다")
        void historyWithFailures() throws Exception {
            for (int i = 0; i < 3; i++) {
                mockMvc.perform(post("/auth/login")
                                .contentType(MediaType.APPLICATION_JSON)
                                .header("User-Agent", MAC_CHROME_UA)
                                .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"Wrong1234!\"}"))
                        .andExpect(status().isUnauthorized());
            }
            Device phone = loginOn(IPHONE_APP_UA, IOS_APP_CLIENT);

            mockMvc.perform(get("/auth/login-history").header("Authorization", "Bearer " + phone.accessToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.totalElements").value(4))
                    .andExpect(jsonPath("$.recentFailedCount").value(3))
                    .andExpect(jsonPath("$.retentionDays").value(90))
                    .andExpect(jsonPath("$.histories[0].loginStatus").value("SUCCESS"))
                    .andExpect(jsonPath("$.histories[0].deviceName").value("iPhone · 하마로그 앱"))
                    .andExpect(jsonPath("$.histories[0].isActive").value(true))
                    .andExpect(jsonPath("$.histories[1].loginStatus").value("FAILED"))
                    .andExpect(jsonPath("$.histories[1].deviceName").value("Chrome · Mac"))
                    .andExpect(jsonPath("$.histories[1].isActive").value(false));
        }
    }
}
