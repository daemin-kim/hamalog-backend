package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.GoogleLoginProperties;
import com.Hamalog.domain.member.AccountType;
import com.Hamalog.service.oauth2.GooglePublicKeyClient;
import com.Hamalog.service.oauth2.GoogleTestTokens;
import jakarta.servlet.http.Cookie;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import tools.jackson.databind.JsonNode;

/**
 * Google 로그인 E2E ({@code POST /oauth2/google/token})
 *
 * <p>Google 공개키는 {@link GooglePublicKeyClient} 를 테스트용 RSA 키로 바꾸고, ID 토큰은 그 키로 서명한다
 * ({@link GoogleTestTokens}). 검증(GoogleIdTokenVerifier)·회원 생성·토큰 발급·웹 쿠키는 실제 코드가 돈다.
 * BaseE2ETest 와 같이 테스트 트랜잭션 없이 실제 요청처럼 돈다.
 */
@DisplayName("E2E: Google 로그인")
class GoogleLoginE2ETest extends BaseE2ETest {

    private static final String WEB_CLIENT = "hamalog-app/1.0 (Web)";
    private static final String WEB_ORIGIN = "http://localhost:3000";

    @MockitoBean
    private GooglePublicKeyClient googlePublicKeyClient;

    @Autowired
    private GoogleLoginProperties googleLoginProperties;

    @BeforeEach
    void stubGoogleKeys() {
        given(googlePublicKeyClient.fetchPublicKeys()).willReturn(GoogleTestTokens.jwks());
    }

    private static String uniqueEmail() {
        return "g" + UUID.randomUUID().toString().substring(0, 8) + "@gmail.com";
    }

    private static MockHttpServletRequestBuilder googleRequest(String idToken) {
        return post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON)
                .content("{\"idToken\":\"" + idToken + "\"}");
    }

    private ResultActions googleLogin(String idToken) throws Exception {
        return mockMvc.perform(googleRequest(idToken));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    @Nested
    @DisplayName("가입·로그인")
    class SignupAndLogin {

        @Test
        @DisplayName("처음이면 GOOGLE 회원으로 가입: 약관 동의 필요(true), 닉네임 '구글유저', 이름·이메일은 토큰에서, 휴대폰·생년월일 null")
        void firstLoginCreatesGoogleMember() throws Exception {
            String sub = GoogleTestTokens.newSub();
            String email = uniqueEmail();

            JsonNode login = body(googleLogin(GoogleTestTokens.idToken(sub, email, "  김   하마 "))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$.refresh_token").isNotEmpty())
                    .andExpect(jsonPath("$.token_type").value("Bearer"))
                    .andExpect(jsonPath("$.expires_in").isNumber())
                    .andExpect(jsonPath("$.member_id").isNumber())
                    .andExpect(jsonPath("$.terms_consent_required").value(true))
                    .andExpect(jsonPath("$.email_account_exists").value(false)));

            mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + login.get("access_token").asString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.memberId").value(login.get("member_id").asLong()))
                    .andExpect(jsonPath("$.accountType").value("GOOGLE"))
                    .andExpect(jsonPath("$.loginId").value("google_" + sub + "@oauth2.internal"))
                    .andExpect(jsonPath("$.email").value(email))
                    .andExpect(jsonPath("$.name").value("김 하마"))
                    .andExpect(jsonPath("$.nickName").value("구글유저"))
                    .andExpect(jsonPath("$.phoneNumber").doesNotExist())
                    .andExpect(jsonPath("$.birth").doesNotExist())
                    .andExpect(jsonPath("$.termsAgreedAt").doesNotExist())
                    .andExpect(jsonPath("$.termsConsentRequired").value(true))
                    .andExpect(jsonPath("$.missingConsents.length()").value(4));
        }

        @Test
        @DisplayName("같은 Google 계정의 다음 로그인은 같은 회원 (sub 로 식별), 이름·이메일은 처음 값 그대로, refresh token 으로 갱신된다")
        void existingGoogleMemberLogsIn() throws Exception {
            String sub = GoogleTestTokens.newSub();
            String email = uniqueEmail();
            JsonNode first = body(googleLogin(GoogleTestTokens.idToken(sub, email, "김하마")).andExpect(status().isOk()));

            // Google 쪽 이름·이메일이 바뀌어도 회원은 sub 로 찾고, 저장된 값(사용자가 앱에서 고쳤을 수 있다)은 덮지 않는다
            JsonNode second = body(googleLogin(GoogleTestTokens.idToken(sub, "changed-" + email, "다른이름"))
                    .andExpect(status().isOk()));
            assertThat(second.get("member_id").asLong()).isEqualTo(first.get("member_id").asLong());
            assertThat(memberRepository.findByLoginId("google_" + sub + "@oauth2.internal")).get()
                    .satisfies(member -> {
                        assertThat(member.getAccountType()).isEqualTo(AccountType.GOOGLE);
                        assertThat(member.getPassword()).isEqualTo("{oauth2}");
                        assertThat(member.getName()).isEqualTo("김하마");
                        assertThat(member.getEmail()).isEqualTo(email);
                    });

            mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + second.get("refresh_token").asString() + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty());
        }

        @Test
        @DisplayName("약관에 동의하면 다음 Google 로그인은 terms_consent_required=false")
        void consentClearsFlag() throws Exception {
            String sub = GoogleTestTokens.newSub();
            JsonNode first = body(googleLogin(GoogleTestTokens.idToken(sub, uniqueEmail(), null)).andExpect(status().isOk()));
            mockMvc.perform(post("/member/terms")
                            .header("Authorization", "Bearer " + first.get("access_token").asString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"required":{"ageOver14":true,"termsOfService":true,"privacyPolicy":true,
                                     "sensitiveInfo":true},"version":"v2"}
                                    """))
                    .andExpect(status().is2xxSuccessful());

            googleLogin(GoogleTestTokens.idToken(sub, uniqueEmail(), null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terms_consent_required").value(false));
        }

        @Test
        @DisplayName("같은 Google 계정의 첫 로그인이 동시에 와도 모두 200 이고 회원은 하나만 생긴다")
        void concurrentFirstLoginsCreateOneMember() throws Exception {
            String sub = GoogleTestTokens.newSub();
            String idToken = GoogleTestTokens.idToken(sub, uniqueEmail(), "하마");
            int requests = 6;
            ExecutorService pool = Executors.newFixedThreadPool(requests);
            try {
                CountDownLatch start = new CountDownLatch(1);
                List<Future<MockHttpServletResponse>> results = new ArrayList<>();
                for (int i = 0; i < requests; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return googleLogin(idToken).andReturn().getResponse();
                    }));
                }
                start.countDown();

                Set<Long> memberIds = new HashSet<>();
                for (Future<MockHttpServletResponse> result : results) {
                    MockHttpServletResponse response = result.get();
                    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
                    memberIds.add(objectMapper.readTree(response.getContentAsString()).get("member_id").asLong());
                }
                assertThat(memberIds).hasSize(1);
                assertThat(memberRepository.findAll().stream()
                        .filter(member -> member.getLoginId().equals("google_" + sub + "@oauth2.internal")))
                        .hasSize(1);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Nested
    @DisplayName("계정 연결 규칙 (이메일로 잇지 않는다)")
    class Linking {

        @Test
        @DisplayName("Google 이메일이 이메일 가입 계정과 같아도 그 계정에 로그인되지 않고 별도 GOOGLE 회원이 생긴다 - 기존 계정은 그대로")
        void sameEmailAsEmailAccountCreatesSeparateMember() throws Exception {
            String email = uniqueEmail();
            var emailMember = createTestMember(email, TEST_PASSWORD, "기존회원");

            JsonNode google = body(googleLogin(GoogleTestTokens.idToken(GoogleTestTokens.newSub(), email, "구글하마"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email_account_exists").value(true)));

            assertThat(google.get("member_id").asLong()).isNotEqualTo(emailMember.getMemberId());
            mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + google.get("access_token").asString()))
                    .andExpect(jsonPath("$.accountType").value("GOOGLE"))
                    .andExpect(jsonPath("$.email").value(email));
            // 이메일 계정은 그대로 (비밀번호 로그인·계정 종류·이름)
            assertThat(login(email, TEST_PASSWORD).memberId()).isEqualTo(emailMember.getMemberId());
            assertThat(memberRepository.findByLoginId(email)).get().satisfies(member -> {
                assertThat(member.getAccountType()).isEqualTo(AccountType.EMAIL);
                assertThat(member.getName()).isEqualTo("기존회원");
            });
        }

        @Test
        @DisplayName("email_account_exists: 대소문자만 다른 Google 이메일도 이메일 계정으로 알아본다, 약관 동의 뒤 로그인은 false, 이메일 계정이 없으면 false")
        void emailAccountHintOnlyBeforeConsent() throws Exception {
            String email = uniqueEmail();
            createTestMember(email, TEST_PASSWORD, "기존회원");
            String sub = GoogleTestTokens.newSub();

            JsonNode first = body(googleLogin(GoogleTestTokens.idToken(sub, email.toUpperCase(java.util.Locale.ROOT), null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terms_consent_required").value(true))
                    .andExpect(jsonPath("$.email_account_exists").value(true)));
            mockMvc.perform(post("/member/terms")
                            .header("Authorization", "Bearer " + first.get("access_token").asString())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"required":{"ageOver14":true,"termsOfService":true,"privacyPolicy":true,
                                     "sensitiveInfo":true},"version":"v2"}
                                    """))
                    .andExpect(status().is2xxSuccessful());

            // 약관에 동의한 Google 회원에게는 다시 알리지 않는다
            googleLogin(GoogleTestTokens.idToken(sub, email, null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.terms_consent_required").value(false))
                    .andExpect(jsonPath("$.email_account_exists").value(false));
            // 다른 Google 계정이 Google 이메일 계정(내부 loginId)과 같은 주소를 내도 이메일 계정이 아니므로 false
            googleLogin(GoogleTestTokens.idToken(GoogleTestTokens.newSub(), "google_" + sub + "@oauth2.internal", null))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.email_account_exists").value(false));
        }

        @Test
        @DisplayName("같은 내부 loginId(google_<sub>@oauth2.internal)의 비밀번호 계정이 있으면 이어받지 않고 409 SOCIAL_ACCOUNT_CONFLICT")
        void existingPasswordAccountIsNotAdopted() throws Exception {
            String sub = GoogleTestTokens.newSub();
            String loginId = "google_" + sub + "@oauth2.internal";
            // 예약 도메인 막기 전 가입 API 로 만들어졌을 수 있는 계정 (공격자가 비밀번호를 안다)
            createTestMember(loginId, "Attacker1!", "공격자");

            googleLogin(GoogleTestTokens.idToken(sub, uniqueEmail(), null))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SOCIAL_ACCOUNT_CONFLICT"))
                    .andExpect(jsonPath("$.access_token").doesNotExist());
            assertThat(memberRepository.findByLoginId(loginId)).get()
                    .satisfies(member -> assertThat(member.getAccountType()).isEqualTo(AccountType.EMAIL));
        }

        @Test
        @DisplayName("google_<sub>@oauth2.internal 로는 이메일 가입·가입 여부 확인을 할 수 없다 (400 RESERVED_EMAIL_DOMAIN)")
        void internalLoginIdIsReserved() throws Exception {
            String loginId = "google_" + GoogleTestTokens.newSub() + "@oauth2.internal";
            mockMvc.perform(post("/auth/check-email").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginId\":\"" + loginId + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("RESERVED_EMAIL_DOMAIN"));
        }
    }

    @Nested
    @DisplayName("웹 앱 · 네이티브 응답 (refresh token 전달)")
    class Clients {

        @Test
        @DisplayName("웹 앱(X-Client (Web)): refresh token 은 hamalog_refresh HttpOnly 쿠키로, 본문은 null - 그 쿠키로 갱신된다")
        void webClientGetsRefreshCookie() throws Exception {
            MockHttpServletResponse response = mockMvc.perform(googleRequest(
                                    GoogleTestTokens.idToken(GoogleTestTokens.newSub(), uniqueEmail(), "웹하마"))
                            .header("X-Client", WEB_CLIENT)
                            .header("Origin", WEB_ORIGIN))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$.refresh_token").value(Matchers.nullValue()))
                    .andExpect(jsonPath("$.terms_consent_required").value(true))
                    .andExpect(cookie().httpOnly("hamalog_refresh", true))
                    .andExpect(cookie().secure("hamalog_refresh", true))
                    .andExpect(cookie().sameSite("hamalog_refresh", "Strict"))
                    .andExpect(cookie().path("hamalog_refresh", "/auth"))
                    .andReturn().getResponse();

            mockMvc.perform(post("/auth/refresh")
                            .header("X-Client", WEB_CLIENT)
                            .header("Origin", WEB_ORIGIN)
                            .cookie(new Cookie("hamalog_refresh", response.getCookie("hamalog_refresh").getValue())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$.refresh_token").value(Matchers.nullValue()))
                    .andExpect(cookie().exists("hamalog_refresh"));
        }

        @Test
        @DisplayName("웹이 아닌 클라이언트(X-Client (iOS) 등)는 본문에 refresh token, 쿠키 없음")
        void nativeClientGetsBodyToken() throws Exception {
            mockMvc.perform(googleRequest(GoogleTestTokens.idToken(GoogleTestTokens.newSub(), uniqueEmail(), null))
                            .header("X-Client", "hamalog-app/1.0 (iOS)"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.refresh_token").isNotEmpty())
                    .andExpect(cookie().doesNotExist("hamalog_refresh"));
        }
    }

    @Nested
    @DisplayName("제거한 카카오·Apple 로그인 (2026-12)")
    class RemovedKakaoAndApple {

        @Test
        @DisplayName("토큰 로그인·Apple 서버 알림·웹 카카오 시작 경로는 404 RESOURCE_NOT_FOUND (인증 없이 불러도 401 이 아니다)")
        void removedEndpointsAreNotFound() throws Exception {
            for (String path : new String[] {"/oauth2/kakao/token", "/oauth2/apple/token", "/oauth2/apple/notifications"}) {
                mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"kakaoAccessToken\":\"x\"}"))
                        .andExpect(status().isNotFound())
                        .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
            }
            // 예전 Spring Security oauth2Login 이 카카오 로그인 화면으로 302 하던 경로
            mockMvc.perform(get("/oauth2/authorization/kakao"))
                    .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("웹 카카오 콜백(/login/oauth2/code/kakao)은 더 이상 처리하지 않는다 - 공개 경로가 아니라 401, auth_token 쿠키 없음")
        void webKakaoCallbackIsGone() throws Exception {
            mockMvc.perform(get("/login/oauth2/code/kakao").param("code", "c").param("state", "s"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(cookie().doesNotExist("auth_token"));
        }

        @Test
        @DisplayName("남아 있는 KAKAO·APPLE 회원 행은 읽히지만 비밀번호 로그인은 안 된다 (표식 {oauth2} 는 어떤 비밀번호와도 맞지 않는다)")
        void legacySocialMembersCannotLogIn() throws Exception {
            for (AccountType legacy : new AccountType[] {AccountType.KAKAO, AccountType.APPLE}) {
                String loginId = legacy.name().toLowerCase() + "_" + GoogleTestTokens.newSub() + "@oauth2.internal";
                memberRepository.save(com.Hamalog.domain.member.Member.builder()
                        .loginId(loginId).password("{oauth2}").accountType(legacy).nickName("예전회원")
                        .createdAt(java.time.LocalDateTime.now()).build());

                assertThat(memberRepository.findByLoginId(loginId)).get()
                        .extracting(com.Hamalog.domain.member.Member::getAccountType).isEqualTo(legacy);
                mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                                .content("{\"loginId\":\"" + loginId + "\",\"password\":\"{oauth2}\"}"))
                        .andExpect(status().is4xxClientError())
                        .andExpect(jsonPath("$.access_token").doesNotExist());
            }
        }
    }

    @Nested
    @DisplayName("거부")
    class Rejections {

        @Test
        @DisplayName("다른 앱의 aud·다른 키로 서명된 토큰은 401 GOOGLE_TOKEN_INVALID, 회원을 만들지 않는다")
        void invalidTokens() throws Exception {
            String sub = GoogleTestTokens.newSub();
            googleLogin(GoogleTestTokens.builder(sub, uniqueEmail(), null)
                            .audience().single("other-app.apps.googleusercontent.com").compact())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("GOOGLE_TOKEN_INVALID"));
            googleLogin(GoogleTestTokens.builder(sub, uniqueEmail(), null)
                            .signWith(GoogleTestTokens.otherPrivateKey(), io.jsonwebtoken.Jwts.SIG.RS256).compact())
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("GOOGLE_TOKEN_INVALID"));
            assertThat(memberRepository.findByLoginId("google_" + sub + "@oauth2.internal")).isEmpty();
        }

        @Test
        @DisplayName("idToken 이 없거나 비면 400 (violations.idToken)")
        void missingIdToken() throws Exception {
            mockMvc.perform(post("/oauth2/google/token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.idToken").exists());
            googleLogin(" ").andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("서버에 GOOGLE_CLIENT_IDS 가 없으면 503 GOOGLE_LOGIN_NOT_CONFIGURED (토큰을 보지 않는다)")
        void disabledWithoutClientIds() throws Exception {
            List<String> configured = googleLoginProperties.getClientIds();
            googleLoginProperties.setClientIds(List.of());
            try {
                googleLogin(GoogleTestTokens.idToken(GoogleTestTokens.newSub(), uniqueEmail(), null))
                        .andExpect(status().isServiceUnavailable())
                        .andExpect(jsonPath("$.code").value("GOOGLE_LOGIN_NOT_CONFIGURED"));
            } finally {
                googleLoginProperties.setClientIds(configured);
            }
        }
    }
}
