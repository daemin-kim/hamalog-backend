package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.KakaoApiClient;
import com.Hamalog.service.oauth2.KakaoTokenInfo;
import com.Hamalog.service.oauth2.KakaoUserInfo;
import java.util.concurrent.ThreadLocalRandom;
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
 * 카카오 앱(네이티브 SDK) 로그인 E2E
 *
 * <p>카카오 API 는 {@link KakaoApiClient} 를 가짜로 바꿔 네트워크 없이 흉내 낸다.
 * application-test.properties 의 hamalog.oauth2.kakao.app-id=1234567 과 같은 앱 ID 를 돌려줘야 통과한다.
 */
@DisplayName("E2E: 카카오 앱 로그인")
class KakaoLoginE2ETest extends BaseE2ETest {

    private static final long OUR_APP_ID = 1234567L;

    @MockitoBean
    private KakaoApiClient kakaoApiClient;

    private long stubKakaoUser(String token, String nickname) {
        long kakaoId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        given(kakaoApiClient.fetchTokenInfo(token)).willReturn(new KakaoTokenInfo(kakaoId, OUR_APP_ID, 3600));
        given(kakaoApiClient.fetchUserInfo(token)).willReturn(new KakaoUserInfo(kakaoId, nickname));
        return kakaoId;
    }

    private ResultActions kakaoLogin(String token) throws Exception {
        return mockMvc.perform(post("/oauth2/kakao/token")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"kakaoAccessToken\":\"" + token + "\"}"));
    }

    @Nested
    @DisplayName("실제 요청처럼 트랜잭션 없이")
    class WithoutTestTransaction {

        // BaseE2ETest 는 테스트 전체를 트랜잭션으로 감싸 지연 로딩·커밋 문제를 가린다. 여기서는 꺼서 실제 요청 흐름을 재현한다.

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("처음 로그인하면 가입되고, 프로필에는 가짜 값 없이 KAKAO 계정으로 보인다")
        void firstLoginCreatesKakaoMemberWithoutPlaceholders() throws Exception {
            stubKakaoUser("new-user-token", "하마");

            String body = kakaoLogin("new-user-token")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$.refresh_token").isNotEmpty())
                    .andExpect(jsonPath("$.token_type").value("Bearer"))
                    .andExpect(jsonPath("$.expires_in").isNumber())
                    .andExpect(jsonPath("$.member_id").isNumber())
                    .andReturn().getResponse().getContentAsString();
            JsonNode login = objectMapper.readTree(body);

            mockMvc.perform(get("/member/profile")
                            .header("Authorization", "Bearer " + login.get("access_token").asString()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.memberId").value(login.get("member_id").asLong()))
                    .andExpect(jsonPath("$.accountType").value("KAKAO"))
                    .andExpect(jsonPath("$.nickName").value("하마"))
                    .andExpect(jsonPath("$.name").doesNotExist())
                    .andExpect(jsonPath("$.phoneNumber").doesNotExist())
                    .andExpect(jsonPath("$.birth").doesNotExist());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("다시 로그인하면 같은 회원이고, refresh_token 으로 토큰을 갱신할 수 있다")
        void secondLoginReturnsSameMemberAndRefreshWorks() throws Exception {
            stubKakaoUser("returning-token", "하마2");

            JsonNode first = objectMapper.readTree(kakaoLogin("returning-token")
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            JsonNode second = objectMapper.readTree(kakaoLogin("returning-token")
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

            assertThat(second.get("member_id").asLong()).isEqualTo(first.get("member_id").asLong());

            mockMvc.perform(post("/auth/refresh")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"refreshToken\":\"" + second.get("refresh_token").asString() + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty());
        }
    }

    @Nested
    @DisplayName("웹 앱 (refresh token HttpOnly 쿠키)")
    class WebApp {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("X-Client (Web) 카카오 토큰 로그인: refresh token 은 hamalog_refresh 쿠키로, 본문은 null - 그 쿠키로 갱신된다")
        void webKakaoLoginSetsRefreshCookie() throws Exception {
            stubKakaoUser("web-token", "웹하마");

            var response = mockMvc.perform(post("/oauth2/kakao/token")
                            .header("X-Client", "hamalog-app/1.0 (Web)")
                            .header("Origin", "http://localhost:3000")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"kakaoAccessToken\":\"web-token\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(jsonPath("$.refresh_token").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(cookie().httpOnly("hamalog_refresh", true))
                    .andExpect(cookie().secure("hamalog_refresh", true))
                    .andExpect(cookie().sameSite("hamalog_refresh", "Strict"))
                    .andExpect(cookie().path("hamalog_refresh", "/auth"))
                    .andReturn().getResponse();
            String refreshCookie = response.getCookie("hamalog_refresh").getValue();

            mockMvc.perform(post("/auth/refresh")
                            .header("X-Client", "hamalog-app/1.0 (Web)")
                            .header("Origin", "http://localhost:3000")
                            .cookie(new jakarta.servlet.http.Cookie("hamalog_refresh", refreshCookie)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty())
                    .andExpect(cookie().exists("hamalog_refresh"));
        }
    }

    @Nested
    @DisplayName("카카오 계정 가로채기 방지 (실제 요청처럼 트랜잭션 없이)")
    class PreHijackWithoutTestTransaction {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("공격자가 kakao_<id>@oauth2.internal 로 이메일 가입하려 하면 400 RESERVED_EMAIL_DOMAIN, check-email 도 400")
        void signupWithKakaoInternalLoginIdRejected() throws Exception {
            long kakaoId = stubKakaoUser("victim-token", "피해자");
            String loginId = "kakao_" + kakaoId + "@oauth2.internal";

            mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content(String.format("""
                            {"loginId":"%s","password":"Attacker1!","name":"공격자","nickName":"공격자",
                             "phoneNumber":"01055556666","birth":"1995-05-05",
                             "agreements":{"required":{"ageOver14":true,"termsOfService":true,"privacyPolicy":true,
                             "sensitiveInfo":true},"version":"v2"}}
                            """, loginId.toUpperCase())))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("RESERVED_EMAIL_DOMAIN"));
            mockMvc.perform(post("/auth/check-email").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"loginId\":\"" + loginId + "\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("RESERVED_EMAIL_DOMAIN"));
            assertThat(memberRepository.findByLoginId(loginId)).isEmpty();

            // 피해자의 첫 카카오 로그인은 새 KAKAO 계정이 된다
            kakaoLogin("victim-token").andExpect(status().isOk());
            assertThat(memberRepository.findByLoginId(loginId)).get()
                    .satisfies(member -> {
                        assertThat(member.getAccountType()).isEqualTo(com.Hamalog.domain.member.AccountType.KAKAO);
                        assertThat(member.getPassword()).isEqualTo("{oauth2}");
                    });
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("이미 같은 loginId 의 이메일 계정(비밀번호 있음)이 있으면 이어받지 않고 409 SOCIAL_ACCOUNT_CONFLICT")
        void existingPasswordAccountIsNotAdopted() throws Exception {
            long kakaoId = stubKakaoUser("squatted-token", "피해자");
            String loginId = "kakao_" + kakaoId + "@oauth2.internal";
            // 수정 전 가입 API 로 만들어졌을 수 있는 계정 (공격자가 비밀번호를 안다)
            createTestMember(loginId, "Attacker1!", "공격자");

            kakaoLogin("squatted-token")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SOCIAL_ACCOUNT_CONFLICT"))
                    .andExpect(jsonPath("$.access_token").doesNotExist());

            assertThat(memberRepository.findByLoginId(loginId)).get()
                    .satisfies(member -> assertThat(member.getAccountType())
                            .isEqualTo(com.Hamalog.domain.member.AccountType.EMAIL));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("같은 카카오 사용자의 첫 로그인이 동시에 와도 모두 200 이고 회원은 하나만 생긴다")
        void concurrentFirstLoginsCreateOneMember() throws Exception {
            long kakaoId = stubKakaoUser("race-token", "하마");
            int requests = 6;
            java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(requests);
            try {
                java.util.concurrent.CountDownLatch start = new java.util.concurrent.CountDownLatch(1);
                java.util.List<java.util.concurrent.Future<org.springframework.mock.web.MockHttpServletResponse>> results =
                        new java.util.ArrayList<>();
                for (int i = 0; i < requests; i++) {
                    results.add(pool.submit(() -> {
                        start.await();
                        return kakaoLogin("race-token").andReturn().getResponse();
                    }));
                }
                start.countDown();

                java.util.Set<Long> memberIds = new java.util.HashSet<>();
                for (var result : results) {
                    var response = result.get();
                    assertThat(response.getStatus()).as(response.getContentAsString()).isEqualTo(200);
                    memberIds.add(objectMapper.readTree(response.getContentAsString()).get("member_id").asLong());
                }
                assertThat(memberIds).hasSize(1);
                assertThat(memberRepository.findAll().stream()
                        .filter(member -> member.getLoginId().equals("kakao_" + kakaoId + "@oauth2.internal")))
                        .hasSize(1);
            } finally {
                pool.shutdownNow();
            }
        }
    }

    @Test
    @DisplayName("카카오 닉네임이 규칙에 안 맞으면 기본 닉네임(카카오유저)으로 가입된다")
    void invalidKakaoNicknameFallsBackToDefault() throws Exception {
        stubKakaoUser("emoji-token", "🦛 하마");

        String accessToken = objectMapper.readTree(kakaoLogin("emoji-token")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("access_token").asString();

        mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + accessToken))
                .andExpect(jsonPath("$.nickName").value("카카오유저"));
    }

    @Test
    @DisplayName("다른 카카오 앱에서 발급된 토큰은 401 KAKAO_TOKEN_INVALID")
    void otherAppTokenRejected() throws Exception {
        given(kakaoApiClient.fetchTokenInfo("foreign-token")).willReturn(new KakaoTokenInfo(1L, 999L, 3600));

        kakaoLogin("foreign-token")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("KAKAO_TOKEN_INVALID"));
    }

    @Test
    @DisplayName("카카오가 토큰을 거부하면 401")
    void expiredKakaoTokenRejected() throws Exception {
        given(kakaoApiClient.fetchTokenInfo("expired-token"))
                .willThrow(new CustomException(ErrorCode.KAKAO_TOKEN_INVALID));

        kakaoLogin("expired-token").andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("토큰 없이 요청하면 400")
    void missingTokenIsBadRequest() throws Exception {
        mockMvc.perform(post("/oauth2/kakao/token").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.kakaoAccessToken").exists());
    }
}
