package com.Hamalog.e2e;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 수면 기록 E2E 테스트 (G13)
 */
@DisplayName("E2E: 수면 기록 시나리오")
class SleepRecordE2ETest extends BaseE2ETest {

    private static String body(String sleepAt, String wakeAt, Boolean refreshed) {
        return String.format("{\"sleepAt\":\"%s\",\"wakeAt\":\"%s\",\"refreshed\":%s}", sleepAt, wakeAt, refreshed);
    }

    private long create(String sleepAt, String wakeAt) throws Exception {
        String response = mockMvc.perform(post("/sleep-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(sleepAt, wakeAt, true)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(response).get("sleepRecordId").asLong();
    }

    @Nested
    @DisplayName("시나리오 1: 수면 기록 CRUD")
    class Crud {

        @Test
        @DisplayName("생성 → 같은 날 중복 409 → 날짜·기간 조회 → 수정 → 삭제")
        void fullFlow() throws Exception {
            loginAsTestMember();

            // 생성: 취침 23:40, 기상 07:30 (분 단위 입력) → 기상 날짜, 470분, 최적
            String created = mockMvc.perform(post("/sleep-record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-28T23:40", "2026-11-29T07:30", true)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memberId").value(testMember.getMemberId()))
                    .andExpect(jsonPath("$.recordDate").value("2026-11-29"))
                    .andExpect(jsonPath("$.sleepAt").value("2026-11-28T23:40:00"))
                    .andExpect(jsonPath("$.wakeAt").value("2026-11-29T07:30:00"))
                    .andExpect(jsonPath("$.durationMinutes").value(470))
                    .andExpect(jsonPath("$.evaluation").value("GOOD"))
                    .andExpect(jsonPath("$.refreshed").value(true))
                    .andReturn().getResponse().getContentAsString();
            long id = objectMapper.readTree(created).get("sleepRecordId").asLong();

            // 같은 기상 날짜로 다시 생성 → 409
            mockMvc.perform(post("/sleep-record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-29T01:00", "2026-11-29T06:00", null)))
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.code").value("SLEEP_RECORD_ALREADY_EXISTS"));

            // 날짜별 조회
            mockMvc.perform(get("/sleep-record/date/{date}", "2026-11-29").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sleepRecordId").value(id));

            // 기간 조회 (다른 날 하나 더)
            create("2026-11-27T02:00", "2026-11-27T06:30"); // 04:00 이후 기상 → 11-27 (D39)
            mockMvc.perform(get("/sleep-record")
                            .param("from", "2026-11-23").param("to", "2026-11-29")
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$", hasSize(2)))
                    .andExpect(jsonPath("$[0].recordDate").value("2026-11-27"))
                    .andExpect(jsonPath("$[0].evaluation").value("SHORT"))
                    .andExpect(jsonPath("$[1].recordDate").value("2026-11-29"));

            // 수정 (덮어쓰기): 8시간 30분 → 과다, 개운함 해제
            mockMvc.perform(put("/sleep-record/{id}", id)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-28T23:00", "2026-11-29T07:30", null)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.durationMinutes").value(510))
                    .andExpect(jsonPath("$.evaluation").value("LONG"))
                    .andExpect(jsonPath("$.refreshed").value(org.hamcrest.Matchers.nullValue()));

            // 수정으로 다른 기록 날짜(11-27)와 겹치면 409
            mockMvc.perform(put("/sleep-record/{id}", id)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-26T23:00", "2026-11-27T07:00", null)))
                    .andExpect(status().isConflict());

            // 삭제 → 조회 404
            mockMvc.perform(delete("/sleep-record/{id}", id).header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
            mockMvc.perform(get("/sleep-record/date/{date}", "2026-11-29").header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("SLEEP_RECORD_NOT_FOUND"));
        }
    }

    @Nested
    @DisplayName("시나리오 2: 검증")
    class Validation {

        @Test
        @DisplayName("기상 ≤ 취침·24시간 초과·필수값 누락·잘못된 기간 → 400")
        void invalidRequests() throws Exception {
            loginAsTestMember();

            mockMvc.perform(post("/sleep-record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-29T07:00", "2026-11-29T07:00", null)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_SLEEP_PERIOD"));

            mockMvc.perform(post("/sleep-record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-27T07:00", "2026-11-28T07:01", null)))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(post("/sleep-record")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"wakeAt\":\"2026-11-29T07:00\"}"))
                    .andExpect(status().isBadRequest());

            mockMvc.perform(get("/sleep-record")
                            .param("from", "2026-11-30").param("to", "2026-11-29")
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_SLEEP_QUERY_RANGE"));
        }
    }

    @Nested
    @DisplayName("시나리오 3: 소유권 (실제 요청처럼 트랜잭션 없이)")
    class OwnershipWithoutTestTransaction {

        // BaseE2ETest 는 테스트 전체를 트랜잭션으로 감싸 지연 로딩이 항상 성공한다.
        // 운영(open-in-view=false)과 같게 트랜잭션을 꺼서 소유권 검증의 지연 로딩 문제를 재현한다.

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("본인은 수정·삭제 가능, 다른 회원은 404 이고 날짜 조회에도 안 보인다")
        void otherMemberCannotTouch() throws Exception {
            // given: 회원 A 의 기록
            loginAsTestMember();
            long id = create("2026-10-01T23:00", "2026-10-02T07:00");

            // when: 회원 B
            String otherLoginId = "other" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            // then
            mockMvc.perform(put("/sleep-record/{id}", id)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-10-01T22:00", "2026-10-02T07:00", false)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(delete("/sleep-record/{id}", id).header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/sleep-record/date/{date}", "2026-10-02").header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/sleep-record").param("from", "2026-10-01").param("to", "2026-10-31")
                            .header("Authorization", bearerToken()))
                    .andExpect(jsonPath("$", hasSize(0)));

            // 회원 A 는 수정·삭제 가능 (B 도 같은 날짜로 자기 기록을 만들 수 있음)
            create("2026-10-01T23:30", "2026-10-02T06:30");
            login(testLoginId, TEST_PASSWORD);
            mockMvc.perform(put("/sleep-record/{id}", id)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-10-01T22:00", "2026-10-02T07:00", false)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.durationMinutes").value(540))
                    .andExpect(jsonPath("$.updatedAt").exists());
            mockMvc.perform(delete("/sleep-record/{id}", id).header("Authorization", bearerToken()))
                    .andExpect(status().isNoContent());
        }
    }

    @Nested
    @DisplayName("시나리오 4: 인증 필요")
    class AuthRequired {

        @Test
        @DisplayName("토큰 없이 → 401")
        void unauthorized() throws Exception {
            mockMvc.perform(get("/sleep-record/date/{date}", "2026-11-29")).andExpect(status().isUnauthorized());
            mockMvc.perform(post("/sleep-record")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body("2026-11-28T23:00", "2026-11-29T07:00", null)))
                    .andExpect(status().isUnauthorized());
        }
    }

    @org.junit.jupiter.api.Test
    @DisplayName("기록 날짜(기상 시각의 04:00 기준 날짜)가 오늘 뒤면 400 INVALID_INPUT + violations.wakeAt, 내일 03:30 기상은 오늘 기록이라 201")
    void futureRecordDateRejected() throws Exception {
        loginAsTestMember();
        java.time.LocalDate today = com.Hamalog.config.TestClockConfig.NOW.toLocalDate();

        mockMvc.perform(post("/sleep-record")
                        .header("Authorization", bearerToken())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(String.format("{\"sleepAt\":\"%sT23:00\",\"wakeAt\":\"%sT07:00\"}", today, today.plusDays(1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.violations.wakeAt").exists());
        mockMvc.perform(post("/sleep-record")
                        .header("Authorization", bearerToken())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(String.format("{\"sleepAt\":\"%sT23:00\",\"wakeAt\":\"%sT03:30\"}", today, today.plusDays(1))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.recordDate").value(today.toString()));
    }
}
