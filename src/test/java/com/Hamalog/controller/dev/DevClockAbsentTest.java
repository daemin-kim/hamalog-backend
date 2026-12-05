package com.Hamalog.controller.dev;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.common.time.ShiftableClock;
import com.Hamalog.e2e.BaseE2ETest;
import java.time.Clock;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.MediaType;

/**
 * 로컬 개발 시계({@code /dev/clock})는 local 프로필에만 있다 — test 프로필(운영·dev 와 같은 조건)에는 빈도 경로도 없다.
 * 운영(prod) 프로필은 scripts/verify-mysql-migrations.sh 의 MySqlMigrationVerificationTest 가 같은 것을 확인한다.
 */
@DisplayName("로컬 개발 시계 /dev/clock 은 local 프로필 밖에서는 없다")
class DevClockAbsentTest extends BaseE2ETest {

    @Autowired
    private ApplicationContext context;

    @Test
    @DisplayName("test 프로필: 컨트롤러·옮길 수 있는 시계 빈이 없다")
    void noDevClockBeans() {
        assertThat(context.getBeanNamesForType(DevClockController.class)).isEmpty();
        assertThat(context.getBeanNamesForType(ShiftableClock.class)).isEmpty();
        assertThat(context.getBeansOfType(Clock.class).values()).noneMatch(ShiftableClock.class::isInstance);
    }

    @Test
    @DisplayName("test 프로필: 로그인해도 GET·PUT·DELETE /dev/clock 은 404")
    void devClockPathIsNotFound() throws Exception {
        loginAsTestMember();

        mockMvc.perform(get("/dev/clock").header("Authorization", bearerToken()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        mockMvc.perform(put("/dev/clock").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"offsetSeconds\":86400}"))
                .andExpect(status().isNotFound());
        mockMvc.perform(delete("/dev/clock").header("Authorization", bearerToken()))
                .andExpect(status().isNotFound());
    }
}
