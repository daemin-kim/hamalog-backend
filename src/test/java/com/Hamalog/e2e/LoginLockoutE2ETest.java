package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.dto.auth.response.LoginResponse;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 계정별 로그인 실패 잠금 · 비밀번호 변경 시 다른 세션 종료 E2E
 * (테스트의 Redis 는 가짜라 LoginAttemptService 는 메모리 카운터로 동작한다 — Redis 장애 때와 같은 경로)
 */
@DisplayName("E2E: 로그인 실패 잠금과 비밀번호 변경")
class LoginLockoutE2ETest extends BaseE2ETest {

    private ResultActions loginRequest(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{\"loginId\":\"%s\",\"password\":\"%s\"}", loginId, password)));
    }

    private MockHttpServletResponse failTenTimes(String loginId) throws Exception {
        for (int i = 1; i <= 9; i++) {
            loginRequest(loginId, "Wrong1234!").andExpect(status().isUnauthorized());
        }
        return loginRequest(loginId, "Wrong1234!")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("LOGIN_TEMPORARILY_LOCKED"))
                .andExpect(jsonPath("$.details.retryAfterMinutes").value(15))
                .andExpect(header().string("Retry-After", "900"))
                .andReturn().getResponse();
    }

    @Test
    @DisplayName("10번 틀리면 15분 잠금: 10번째부터 429 + retryAfterMinutes, 잠긴 동안은 맞는 비밀번호도 429")
    void locksAccountAfterTenFailures() throws Exception {
        failTenTimes(testLoginId);

        loginRequest(testLoginId, TEST_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("LOGIN_TEMPORARILY_LOCKED"));
        // 대소문자만 바꿔도 같은 잠금
        loginRequest(testLoginId.toUpperCase(), TEST_PASSWORD).andExpect(status().isTooManyRequests());
    }

    @Test
    @DisplayName("없는 이메일도 같은 횟수·같은 응답으로 잠긴다 (계정 존재 노출 없음)")
    void nonexistentEmailBehavesTheSame() throws Exception {
        String unknown = "nobody" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";

        MockHttpServletResponse unknownLocked = failTenTimes(unknown);
        MockHttpServletResponse knownLocked = failTenTimes(testLoginId);

        assertThat(objectMapper.readTree(unknownLocked.getContentAsString()).get("details"))
                .isEqualTo(objectMapper.readTree(knownLocked.getContentAsString()).get("details"));
    }

    @Test
    @DisplayName("잠기기 전에 맞는 비밀번호로 로그인하면 실패 횟수가 초기화된다")
    void successResetsCounter() throws Exception {
        for (int i = 0; i < 9; i++) {
            loginRequest(testLoginId, "Wrong1234!").andExpect(status().isUnauthorized());
        }
        login(testLoginId, TEST_PASSWORD);
        for (int i = 0; i < 9; i++) {
            loginRequest(testLoginId, "Wrong1234!").andExpect(status().isUnauthorized());
        }
        login(testLoginId, TEST_PASSWORD);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("비밀번호를 바꾸면 이 기기만 남고 다른 기기의 access·refresh token 은 바로 401")
    void passwordChangeEndsOtherSessions() throws Exception {
        LoginResponse otherDevice = login(testLoginId, TEST_PASSWORD);
        LoginResponse thisDevice = login(testLoginId, TEST_PASSWORD);

        mockMvc.perform(put("/member/password")
                        .header("Authorization", "Bearer " + thisDevice.token())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + TEST_PASSWORD
                                + "\",\"newPassword\":\"NewPass123!\",\"confirmPassword\":\"NewPass123!\"}"))
                .andExpect(status().isNoContent());

        mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + otherDevice.token()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + otherDevice.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + thisDevice.token()))
                .andExpect(status().isOk());
        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + thisDevice.refreshToken() + "\"}"))
                .andExpect(status().isOk());
        login(testLoginId, "NewPass123!");
    }

    private ResultActions changePassword(String accessToken, String currentPassword) throws Exception {
        return mockMvc.perform(put("/member/password")
                .header("Authorization", "Bearer " + accessToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"" + currentPassword
                        + "\",\"newPassword\":\"NewPass123!\",\"confirmPassword\":\"NewPass123!\"}"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("비밀번호 변경: 현재 비밀번호를 5번 틀리면 429 + 이 기기 세션 종료, 다른 기기에서도 잠긴 동안 맞는 비밀번호로 못 바꾼다")
    void passwordChangeLocksAfterFiveWrongCurrentPasswords() throws Exception {
        LoginResponse attacker = login(testLoginId, TEST_PASSWORD);
        LoginResponse owner = login(testLoginId, TEST_PASSWORD);

        for (int i = 1; i <= 4; i++) {
            changePassword(attacker.token(), "Guess" + i + "!x")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));
        }
        changePassword(attacker.token(), "Guess5!x")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_TEMPORARILY_LOCKED"))
                .andExpect(jsonPath("$.details.retryAfterMinutes").value(15))
                .andExpect(header().string("Retry-After", "900"));

        // 잠근 요청의 세션은 끝났다: 그 access·refresh token 은 바로 401
        mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + attacker.token()))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\":\"" + attacker.refreshToken() + "\"}"))
                .andExpect(status().isUnauthorized());

        // 잠긴 동안은 다른 기기에서 맞는 비밀번호를 보내도 429 (비밀번호를 확인하지 않는다), 그 기기 세션은 그대로
        changePassword(owner.token(), TEST_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_TEMPORARILY_LOCKED"));
        mockMvc.perform(get("/member/profile").header("Authorization", "Bearer " + owner.token()))
                .andExpect(status().isOk());
        // 비밀번호는 바뀌지 않았고, 로그인 잠금과는 따로 센다
        login(testLoginId, TEST_PASSWORD);
    }

    @Test
    @DisplayName("비밀번호 변경: 4번 틀린 뒤 맞히면 바뀌고 횟수가 초기화된다 (예전: 40번 틀려도 41번째에 통과)")
    void passwordChangeCounterResetsOnSuccess() throws Exception {
        loginAsTestMember();
        for (int i = 1; i <= 4; i++) {
            changePassword(accessToken, "Guess" + i + "!x").andExpect(status().isBadRequest());
        }
        changePassword(accessToken, TEST_PASSWORD).andExpect(status().isNoContent());
        // 횟수가 지워져 다시 4번까지는 400
        for (int i = 1; i <= 4; i++) {
            changePassword(accessToken, "Guess" + i + "!x")
                    .andExpect(jsonPath("$.code").value("INVALID_CURRENT_PASSWORD"));
        }
    }

    @Test
    @DisplayName("변형 이메일로 새 횟수를 받지 못한다: 잠긴 계정은 대문자·앞뒤 공백을 붙여도 429, 비ASCII 변형은 400")
    void variantsCannotBypassLock() throws Exception {
        failTenTimes(testLoginId);

        loginRequest(" " + testLoginId.toUpperCase() + " ", TEST_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("LOGIN_TEMPORARILY_LOCKED"));
        // MySQL utf8mb4_unicode_ci 가 같은 행으로 보는 변형(무시 문자 U+06DE)은 형식에서 거절 (2026-11 보안 점검)
        String variant = testLoginId.substring(0, 2) + "\u06DE" + testLoginId.substring(2);
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("loginId", variant,
                                "password", TEST_PASSWORD))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations.loginId").exists());
    }
}
