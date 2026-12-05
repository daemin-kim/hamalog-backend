package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 기간 조회 API 의 범위 제한 E2E — 날짜마다 객체를 만드는 조회가 기간 제한 없이 수만 일을 펼치던 문제 (DoS)
 */
@DisplayName("E2E: 기간 조회 범위 제한")
class QueryRangeE2ETest extends BaseE2ETest {

    private static final LocalDate END = LocalDate.of(2026, 11, 29);

    @BeforeEach
    void login() throws Exception {
        loginAsTestMember();
    }

    private ResultActions adherence(LocalDate from, LocalDate to) throws Exception {
        return mockMvc.perform(get("/medication-stats/adherence")
                .param("startDate", from.toString())
                .param("endDate", to.toString())
                .header("Authorization", bearerToken()));
    }

    @Nested
    @DisplayName("복약 이행률 GET /medication-stats/adherence")
    class Adherence {

        @Test
        @DisplayName("100년 범위(예전엔 3만 6천여 일의 통계를 만들었다)는 400 INVALID_QUERY_RANGE")
        void hugeRangeRejected() throws Exception {
            adherence(LocalDate.of(1926, 1, 1), END)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUERY_RANGE"));
        }

        @Test
        @DisplayName("시작일이 종료일보다 늦으면 400, 367일은 400, 366일은 200")
        void boundaries() throws Exception {
            adherence(END, END.minusDays(1))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUERY_RANGE"));
            adherence(END.minusDays(366), END).andExpect(status().isBadRequest());
            adherence(END.minusDays(365), END)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.dailyStats.length()").value(366));
        }
    }

    @Nested
    @DisplayName("마음 일기 통계·캘린더")
    class MoodDiary {

        @Test
        @DisplayName("통계: 367일·역순 기간은 400 INVALID_QUERY_RANGE, 366일은 200")
        void statsRange() throws Exception {
            mockMvc.perform(get("/mood-diary/stats")
                            .param("startDate", END.minusDays(366).toString())
                            .param("endDate", END.toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUERY_RANGE"));
            mockMvc.perform(get("/mood-diary/stats")
                            .param("startDate", END.toString())
                            .param("endDate", END.minusDays(1).toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get("/mood-diary/stats")
                            .param("startDate", END.minusDays(365).toString())
                            .param("endDate", END.toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isOk());
        }

        @Test
        @DisplayName("캘린더: 13월·연도 범위 밖은 400 INVALID_QUERY_RANGE (예전엔 500)")
        void calendarMonth() throws Exception {
            mockMvc.perform(get("/mood-diary/calendar")
                            .param("year", "2026").param("month", "13")
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUERY_RANGE"));
            mockMvc.perform(get("/mood-diary/calendar")
                            .param("year", "999999999").param("month", "1")
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get("/mood-diary/calendar")
                            .param("year", "2026").param("month", "11")
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("목록 페이지 page·size")
    class Paging {

        @Test
        @DisplayName("size=0·page=-1 은 400 (예전엔 증상·일기 목록이 500 + 서버 오류 알림), 100 넘는 size 는 100 으로")
        void invalidPageParamsRejected() throws Exception {
            for (String path : new String[]{"/side-effect/record", "/mood-diary", "/auth/login-history"}) {
                mockMvc.perform(get(path).param("size", "0").header("Authorization", bearerToken()))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("INVALID_PAGE_SIZE"));
                mockMvc.perform(get(path).param("page", "-1").header("Authorization", bearerToken()))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.code").value("INVALID_PAGE_NUMBER"));
            }
            mockMvc.perform(get("/side-effect/record").param("size", "500").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.pageSize").value(100));
            mockMvc.perform(get("/mood-diary").param("size", "500").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.pageSize").value(100));
        }
    }

    @Nested
    @DisplayName("진료용 CSV GET /export/medication-records")
    class MedicationCsv {

        private ResultActions csv(LocalDate from, LocalDate to) throws Exception {
            return mockMvc.perform(get("/export/medication-records")
                    .param("startDate", from.toString())
                    .param("endDate", to.toString())
                    .header("Authorization", bearerToken()));
        }

        @Test
        @DisplayName("기간 367일·100년은 400 INVALID_QUERY_RANGE (예전엔 무제한), 366일은 200")
        void rangeIsBounded() throws Exception {
            csv(LocalDate.of(1926, 1, 1), END)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUERY_RANGE"));
            csv(END.minusDays(366), END).andExpect(status().isBadRequest());
            csv(END.minusDays(365), END).andExpect(status().isOk());
        }
    }
}
