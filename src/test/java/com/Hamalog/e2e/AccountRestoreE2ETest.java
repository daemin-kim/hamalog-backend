package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.domain.member.Member;
import com.Hamalog.dto.auth.response.LoginResponse;
import com.Hamalog.service.oauth2.KakaoApiClient;
import com.Hamalog.service.oauth2.KakaoTokenInfo;
import com.Hamalog.service.oauth2.KakaoUserInfo;
import java.time.LocalDateTime;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 탈퇴 유예 중 로그인 차단 · 복구 토큰으로 탈퇴 취소 E2E (hamalog-app ux/screens/auth.md §2-1, D11/G6)
 *
 * <p>예전에는 탈퇴를 신청한 회원이 다시 로그인해 앱을 평소처럼 쓰다가 30일 뒤 그대로 삭제됐다.
 */
@DisplayName("E2E: 탈퇴 유예 중 로그인 차단과 탈퇴 취소")
class AccountRestoreE2ETest extends BaseE2ETest {

    @MockitoBean
    private KakaoApiClient kakaoApiClient;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private com.Hamalog.service.auth.MemberDataPurgeService memberDataPurgeService;

    private ResultActions loginRequest(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{\"loginId\":\"%s\",\"password\":\"%s\"}", loginId, password)));
    }

    private ResultActions restore(String restoreToken) throws Exception {
        return mockMvc.perform(post("/auth/account/restore").contentType(MediaType.APPLICATION_JSON)
                .content("{\"restoreToken\":\"" + restoreToken + "\"}"));
    }

    private JsonNode body(ResultActions result) throws Exception {
        return objectMapper.readTree(result.andReturn().getResponse().getContentAsString());
    }

    private void requestDeletion() throws Exception {
        mockMvc.perform(delete("/auth/account").header("Authorization", bearerToken())).andExpect(status().isNoContent());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("이메일: 탈퇴 신청 뒤 로그인은 403 + 복구 토큰, 토큰으로 복구하면 로그인되고 탈퇴 예약이 풀린다, 토큰은 1회용")
    void emailLoginBlockedThenRestored() throws Exception {
        loginAsTestMember();
        requestDeletion();

        // 비밀번호가 틀리면 계정 상태를 알려 주지 않는다
        loginRequest(testLoginId, "Wrong1234!")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.details").doesNotExist());

        JsonNode blocked = body(loginRequest(testLoginId, TEST_PASSWORD)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DELETION_SCHEDULED"))
                .andExpect(jsonPath("$.access_token").doesNotExist())
                .andExpect(jsonPath("$.details.deletionDueAt").isString())
                .andExpect(jsonPath("$.details.restoreToken").isString())
                .andExpect(jsonPath("$.details.restoreTokenExpiresIn").value(300)));
        String restoreToken = blocked.at("/details/restoreToken").asString();
        Member scheduled = memberRepository.findByLoginId(testLoginId).orElseThrow();
        assertThat(blocked.at("/details/deletionDueAt").asString()).isEqualTo(
                scheduled.getDeletionDueAt().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss")));

        JsonNode restored = body(restore(restoreToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.refresh_token").isNotEmpty())
                .andExpect(jsonPath("$.member_id").value(testMember.getMemberId())));
        assertThat(memberRepository.findByLoginId(testLoginId).orElseThrow().isDeletionScheduled()).isFalse();

        mockMvc.perform(get("/member/profile")
                        .header("Authorization", "Bearer " + restored.get("access_token").asString()))
                .andExpect(status().isOk());
        // 1회용: 다시 쓰면 401 (앱은 "다시 로그인해 주세요")
        restore(restoreToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("RESTORE_TOKEN_INVALID"));
        // 이후 일반 로그인은 평소대로
        LoginResponse again = login(testLoginId, TEST_PASSWORD);
        assertThat(again.token()).isNotBlank();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("한 토큰으로 복구하면 같은 회원의 다른 복구 토큰은 쓸 수 없다 (탈퇴 상태와 무관한 로그인 수단 방지), "
            + "복구한 회원은 최종 삭제 대상에서 빠진다")
    void otherRestoreTokensDieAfterRestore() throws Exception {
        loginAsTestMember();
        requestDeletion();
        String first = body(loginRequest(testLoginId, TEST_PASSWORD).andExpect(status().isForbidden()))
                .at("/details/restoreToken").asString();
        String second = body(loginRequest(testLoginId, TEST_PASSWORD).andExpect(status().isForbidden()))
                .at("/details/restoreToken").asString();

        restore(first).andExpect(status().isOk());
        restore(second)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("RESTORE_TOKEN_INVALID"));

        // 스케줄러가 복구 전에 대상 목록을 뽑았더라도, 회원 행을 잠그고 다시 확인해 지우지 않는다
        assertThat(memberDataPurgeService.purgeIfStillDue(testMember.getMemberId(), LocalDateTime.now().plusDays(31)))
                .isFalse();
        assertThat(memberRepository.findById(testMember.getMemberId())).isPresent();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("웹 앱(X-Client (Web)) 복구: refresh token 은 hamalog_refresh 쿠키로, 본문은 null - 그 쿠키로 갱신된다")
    void webRestoreSetsRefreshCookie() throws Exception {
        loginAsTestMember();
        requestDeletion();
        String restoreToken = body(loginRequest(testLoginId, TEST_PASSWORD).andExpect(status().isForbidden()))
                .at("/details/restoreToken").asString();

        var response = mockMvc.perform(post("/auth/account/restore")
                        .header("X-Client", "hamalog-app/1.0 (Web)")
                        .header("Origin", "http://localhost:3000")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"restoreToken\":\"" + restoreToken + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty())
                .andExpect(jsonPath("$.refresh_token").value(org.hamcrest.Matchers.nullValue()))
                .andExpect(cookie().httpOnly("hamalog_refresh", true))
                .andExpect(cookie().secure("hamalog_refresh", true))
                .andExpect(cookie().sameSite("hamalog_refresh", "Strict"))
                .andExpect(cookie().path("hamalog_refresh", "/auth"))
                .andReturn().getResponse();

        mockMvc.perform(post("/auth/refresh")
                        .header("X-Client", "hamalog-app/1.0 (Web)")
                        .header("Origin", "http://localhost:3000")
                        .cookie(new jakarta.servlet.http.Cookie("hamalog_refresh",
                                response.getCookie("hamalog_refresh").getValue())))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("hamalog_refresh"));
    }

    @Test
    @DisplayName("위조·빈 복구 토큰은 401 RESTORE_TOKEN_INVALID / 400")
    void forgedRestoreToken() throws Exception {
        restore("forged-token-value")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("RESTORE_TOKEN_INVALID"));
        mockMvc.perform(post("/auth/account/restore").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("살아 있는 세션이 남은 채 탈퇴 예약된 회원: refresh 와 기존 access token 은 403 (복구 토큰 없음)")
    void refreshAndAccessTokenBlocked() throws Exception {
        LoginResponse session = login(testLoginId, TEST_PASSWORD);
        // 세션 종료가 빠진 경우를 흉내 낸다 (탈퇴 접수는 보통 모든 세션을 끝낸다)
        jdbcTemplate.update("UPDATE member SET deletion_scheduled = TRUE, deletion_requested_at = ?, deletion_due_at = ? "
                + "WHERE member_id = ?", LocalDateTime.now(), LocalDateTime.now().plusDays(30), testMember.getMemberId());

        mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + session.token()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DELETION_SCHEDULED"))
                .andExpect(jsonPath("$.details.deletionDueAt").isString())
                .andExpect(jsonPath("$.details.restoreToken").doesNotExist());
        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + session.refreshToken() + "\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DELETION_SCHEDULED"))
                .andExpect(jsonPath("$.details.restoreToken").doesNotExist());
        // 그 세션은 끝났다 (다시 써도 401)
        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + session.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());

        // 오래된 Authorization 헤더가 붙어 와도 로그인·복구 API 는 막지 않는다
        String restoreToken = body(mockMvc.perform(post("/auth/login")
                        .header("Authorization", "Bearer " + session.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"loginId\":\"%s\",\"password\":\"%s\"}", testLoginId, TEST_PASSWORD)))
                .andExpect(status().isForbidden())).at("/details/restoreToken").asString();
        mockMvc.perform(post("/auth/account/restore")
                        .header("Authorization", "Bearer " + session.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"restoreToken\":\"" + restoreToken + "\"}"))
                .andExpect(status().isOk());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("카카오: 탈퇴 신청 뒤 카카오 로그인은 403 + 복구 토큰, 복구하면 같은 회원으로 로그인")
    void kakaoLoginBlockedThenRestored() throws Exception {
        long kakaoId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        given(kakaoApiClient.fetchTokenInfo("kakao-token")).willReturn(new KakaoTokenInfo(kakaoId, 1234567L, 3600));
        given(kakaoApiClient.fetchUserInfo("kakao-token")).willReturn(new KakaoUserInfo(kakaoId, "하마"));
        JsonNode first = body(mockMvc.perform(post("/oauth2/kakao/token").contentType(MediaType.APPLICATION_JSON)
                .content("{\"kakaoAccessToken\":\"kakao-token\"}")).andExpect(status().isOk()));
        mockMvc.perform(delete("/auth/account")
                        .header("Authorization", "Bearer " + first.get("access_token").asString()))
                .andExpect(status().isNoContent());

        String restoreToken = body(mockMvc.perform(post("/oauth2/kakao/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kakaoAccessToken\":\"kakao-token\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_DELETION_SCHEDULED"))).at("/details/restoreToken").asString();

        restore(restoreToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member_id").value(first.get("member_id").asLong()));
        mockMvc.perform(post("/oauth2/kakao/token").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kakaoAccessToken\":\"kakao-token\"}"))
                .andExpect(status().isOk());
    }
}
