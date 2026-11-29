package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.exception.CustomException;
import com.Hamalog.exception.ErrorCode;
import com.Hamalog.service.oauth2.KakaoApiClient;
import com.Hamalog.service.oauth2.KakaoTokenInfo;
import com.Hamalog.service.oauth2.KakaoUserInfo;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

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
                            .header("Authorization", "Bearer " + login.get("access_token").asText()))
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
                            .content("{\"refreshToken\":\"" + second.get("refresh_token").asText() + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.access_token").isNotEmpty());
        }
    }

    @Test
    @DisplayName("카카오 닉네임이 규칙에 안 맞으면 기본 닉네임(카카오유저)으로 가입된다")
    void invalidKakaoNicknameFallsBackToDefault() throws Exception {
        stubKakaoUser("emoji-token", "🦛 하마");

        String accessToken = objectMapper.readTree(kakaoLogin("emoji-token")
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString())
                .get("access_token").asText();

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
