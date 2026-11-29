package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.dto.auth.request.LoginRequest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 로그인 실패 기록은 로그인 트랜잭션 밖에서 남는다 — 실패 한 번에 DB 커넥션 하나.
 *
 * <p>커넥션 풀을 1개로 줄인다. 예전에는 로그인 트랜잭션이 그 하나를 쥔 채 실패 기록이 REQUIRES_NEW 로 커넥션을 하나 더
 * 기다리다(connection-timeout) 실패해 틀린 비밀번호가 401 이 아니라 서버 오류가 됐다. 지금은 같은 커넥션 하나로
 * 401 을 주고 실패 기록도 커밋된다 (로그인은 실패해도 기록은 남음).
 */
@TestPropertySource(properties = {
    "spring.datasource.hikari.maximum-pool-size=1",
    "spring.datasource.hikari.minimum-idle=1",
    "spring.datasource.hikari.connection-timeout=250"
})
@DisplayName("E2E: 로그인 실패 기록 (커넥션 풀 1개)")
class LoginFailureRecordE2ETest extends BaseE2ETest {

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("틀린 비밀번호는 커넥션 하나로 401, 실패 기록은 남아 로그인 기록에 보인다")
    void failedLoginKeepsRecordWithSingleConnection() throws Exception {
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/auth/login")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(objectMapper.writeValueAsString(new LoginRequest(testLoginId, "Wrong1234!"))))
                    .andExpect(status().isUnauthorized());
        }

        loginAsTestMember();
        mockMvc.perform(get("/auth/login-history").header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recentFailedCount").value(2))
                .andExpect(jsonPath("$.histories.length()").value(3))
                .andExpect(jsonPath("$.histories[0].loginStatus").value("SUCCESS"))
                .andExpect(jsonPath("$.histories[1].loginStatus").value("FAILED"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("없는 이메일은 기록 없이 401 (커넥션 하나로)")
    void unknownEmailIsUnauthorized() throws Exception {
        mockMvc.perform(post("/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new LoginRequest("nobody-" + testLoginId, "Wrong1234!"))))
                .andExpect(status().isUnauthorized());
    }
}
