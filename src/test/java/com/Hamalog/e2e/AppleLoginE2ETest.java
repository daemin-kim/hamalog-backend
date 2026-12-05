package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.service.oauth2.AppleAuthClient;
import com.Hamalog.service.oauth2.AppleNotificationEvent;
import com.Hamalog.service.oauth2.ApplePublicKeyClient;
import com.Hamalog.service.oauth2.AppleTestTokens;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Apple로 로그인 E2E
 *
 * <p>Apple 공개키는 {@link ApplePublicKeyClient} 를 테스트용 RSA 키로 바꾸고, identity token·알림은 그 키로 서명한다.
 * 검증 로직(AppleTokenVerifier)은 실제 코드가 돈다. 토큰 교환·폐기({@link AppleAuthClient})는 가짜로 바꾼다.
 */
@DisplayName("E2E: Apple로 로그인")
class AppleLoginE2ETest extends BaseE2ETest {

    @MockitoBean
    private ApplePublicKeyClient applePublicKeyClient;

    @MockitoBean
    private AppleAuthClient appleAuthClient;

    @BeforeEach
    void stubAppleKeys() {
        given(applePublicKeyClient.fetchPublicKeys()).willReturn(AppleTestTokens.jwks());
        given(appleAuthClient.exchangeAuthorizationCode(anyString())).willReturn(Optional.empty());
    }

    private static String newSub() {
        return "001234." + UUID.randomUUID().toString().replace("-", "") + ".0123";
    }

    private ResultActions appleLogin(String json) throws Exception {
        return mockMvc.perform(post("/oauth2/apple/token").contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private JsonNode firstLogin(String sub, String authorizationCode) throws Exception {
        String token = AppleTestTokens.identityToken(sub, "hide@privaterelay.appleid.com", AppleTestTokens.NONCE_HASH);
        String code = authorizationCode == null ? "null" : "\"" + authorizationCode + "\"";
        return objectMapper.readTree(appleLogin(String.format("""
                {"identityToken":"%s","authorizationCode":%s,
                 "fullName":{"givenName":"하마","familyName":"김"},"nonce":"%s"}
                """, token, code, AppleTestTokens.NONCE)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions sendAppleNotification(String payload) throws Exception {
        return mockMvc.perform(post("/oauth2/apple/notifications")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"payload\":\"" + payload + "\"}"));
    }

    @Nested
    @DisplayName("로그인 (실제 요청처럼 트랜잭션 없이)")
    class LoginWithoutTestTransaction {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("첫 로그인은 가입 + 이름·이메일 저장, 다음 로그인엔 이름·이메일이 없어도 그대로 남는다")
        void firstAndSecondLogin() throws Exception {
            String sub = newSub();
            JsonNode first = firstLogin(sub, null);
            assertThat(first.get("terms_consent_required").asBoolean()).isTrue();
            assertThat(first.get("refresh_token").asString()).isNotBlank();

            // 두 번째 인증: Apple 은 이름·이메일을 주지 않는다
            JsonNode second = objectMapper.readTree(appleLogin(String.format(
                    "{\"identityToken\":\"%s\",\"nonce\":\"%s\"}",
                    AppleTestTokens.identityToken(sub, null, AppleTestTokens.NONCE_HASH), AppleTestTokens.NONCE))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(second.get("member_id").asLong()).isEqualTo(first.get("member_id").asLong());

            mockMvc.perform(get("/member/profile")
                            .header("Authorization", "Bearer " + second.get("access_token").asString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.accountType").value("APPLE"))
                    .andExpect(jsonPath("$.name").value("김하마"))
                    .andExpect(jsonPath("$.email").value("hide@privaterelay.appleid.com"))
                    .andExpect(jsonPath("$.nickName").value("애플유저"))
                    .andExpect(jsonPath("$.phoneNumber").doesNotExist())
                    .andExpect(jsonPath("$.birth").doesNotExist())
                    .andExpect(jsonPath("$.termsAgreedAt").doesNotExist())
                    .andExpect(jsonPath("$.termsConsentRequired").value(true));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("웹 앱(X-Client (Web)) Apple 토큰 로그인: refresh token 은 hamalog_refresh 쿠키로, 본문은 null")
        void webAppleLoginSetsRefreshCookie() throws Exception {
            String token = AppleTestTokens.identityToken(newSub(), null, AppleTestTokens.NONCE_HASH);

            mockMvc.perform(post("/oauth2/apple/token")
                            .header("X-Client", "hamalog-app/1.0 (Web)")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(String.format("{\"identityToken\":\"%s\",\"nonce\":\"%s\"}", token, AppleTestTokens.NONCE)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$.refresh_token").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(cookie().httpOnly("hamalog_refresh", true))
                    .andExpect(cookie().sameSite("hamalog_refresh", "Strict"))
                    .andExpect(cookie().path("hamalog_refresh", "/auth"));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("탈퇴를 접수하면 보관한 Apple 토큰을 바로 폐기한다 (G-A2)")
        void deletionRevokesAppleToken() throws Exception {
            given(appleAuthClient.exchangeAuthorizationCode("auth-code-1")).willReturn(Optional.of("apple-rt-1"));
            given(appleAuthClient.revokeRefreshToken("apple-rt-1")).willReturn(true);
            JsonNode login = firstLogin(newSub(), "auth-code-1");

            mockMvc.perform(delete("/auth/account")
                            .header("Authorization", "Bearer " + login.get("access_token").asString()))
                    .andExpect(status().isNoContent());

            verify(appleAuthClient, timeout(5000)).revokeRefreshToken("apple-rt-1");
        }
    }

    @Test
    @DisplayName("같은 내부 loginId 의 이메일 계정(비밀번호 있음)이 있으면 이어받지 않고 409 SOCIAL_ACCOUNT_CONFLICT")
    void existingPasswordAccountIsNotAdopted() throws Exception {
        String sub = newSub();
        createTestMember("apple_" + sub + "@oauth2.internal", "Attacker1!", "공격자");

        appleLogin(String.format("{\"identityToken\":\"%s\",\"nonce\":\"%s\"}",
                AppleTestTokens.identityToken(sub, "victim@example.com", AppleTestTokens.NONCE_HASH), AppleTestTokens.NONCE))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SOCIAL_ACCOUNT_CONFLICT"));
    }

    @Test
    @DisplayName("nonce 가 다르면 401 APPLE_TOKEN_INVALID")
    void nonceMismatch() throws Exception {
        String token = AppleTestTokens.identityToken(newSub(), null, "server-nonce");
        appleLogin(String.format("{\"identityToken\":\"%s\",\"nonce\":\"other\"}", token))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("APPLE_TOKEN_INVALID"));
    }

    @Test
    @DisplayName("nonce 는 필수: 빠지면 400 (violations.nonce), 토큰의 nonce 클레임을 그대로 보내면 401 (재사용 방지)")
    void nonceRequiredAndHashed() throws Exception {
        String token = AppleTestTokens.identityToken(newSub(), null, AppleTestTokens.NONCE_HASH);

        appleLogin(String.format("{\"identityToken\":\"%s\"}", token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.nonce").exists());
        // 토큰을 가로챈 사람은 클레임(해시)만 안다 → 원문이 아니므로 거부
        appleLogin(String.format("{\"identityToken\":\"%s\",\"nonce\":\"%s\"}", token, AppleTestTokens.NONCE_HASH))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("APPLE_TOKEN_INVALID"));
        appleLogin(String.format("{\"identityToken\":\"%s\",\"nonce\":\"%s\"}", token, AppleTestTokens.NONCE))
                .andExpect(status().isOk());
    }

    @Test
    @DisplayName("다른 키로 서명된 토큰은 401")
    void forgedToken() throws Exception {
        appleLogin(String.format("{\"identityToken\":\"%s\",\"nonce\":\"%s\"}",
                AppleTestTokens.identityTokenSignedByOtherKey(newSub()), AppleTestTokens.NONCE))
                .andExpect(status().isUnauthorized());
    }

    @Nested
    @DisplayName("서버 간 알림 (실제 요청처럼 트랜잭션 없이)")
    class NotificationsWithoutTestTransaction {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("consent-revoked: 이 회원의 refresh token 이 모두 폐기돼 갱신이 거부된다")
        void consentRevokedSignsOut() throws Exception {
            String sub = newSub();
            JsonNode login = firstLogin(sub, null);

            sendAppleNotification(AppleTestTokens.notification(AppleNotificationEvent.CONSENT_REVOKED, sub)).andExpect(status().isOk());

            mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + login.get("refresh_token").asString() + "\"}"))
                    .andExpect(status().isUnauthorized());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("account-delete: 탈퇴가 예약된다")
        void accountDeleteSchedulesDeletion() throws Exception {
            String sub = newSub();
            firstLogin(sub, null);

            sendAppleNotification(AppleTestTokens.notification(AppleNotificationEvent.ACCOUNT_DELETE, sub)).andExpect(status().isOk());

            assertThat(memberRepository.findByLoginId("apple_" + sub + "@oauth2.internal"))
                    .get().extracting(m -> m.isDeletionScheduled()).isEqualTo(true);
        }
    }

    @Test
    @DisplayName("모르는 sub 의 알림은 200 으로 무시, 위조 서명은 400")
    void unknownSubAndForgedNotification() throws Exception {
        sendAppleNotification(AppleTestTokens.notification(AppleNotificationEvent.ACCOUNT_DELETE, newSub())).andExpect(status().isOk());
        sendAppleNotification(AppleTestTokens.notificationSignedByOtherKey(AppleNotificationEvent.ACCOUNT_DELETE, newSub()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("APPLE_NOTIFICATION_INVALID"));
    }
}
