package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.domain.sideEffect.SideEffect;
import com.Hamalog.domain.sideEffect.SideEffectRecord;
import com.Hamalog.domain.sideEffect.SideEffectSideEffectRecord;
import com.Hamalog.repository.sideEffect.SideEffectRecordRepository;
import com.Hamalog.repository.sideEffect.SideEffectRepository;
import com.Hamalog.repository.sideEffect.SideEffectSideEffectRecordRepository;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 홈 캘린더·하루 로그 E2E 테스트 (G19 · G20 · G21)
 *
 * 실제 요청처럼 테스트 트랜잭션 없이 실행해 지연 로딩·조회 쿼리를 그대로 검증한다 (운영 open-in-view=false).
 * 현재 시각은 TestClockConfig.NOW (2026-11-29 12:00) 로 고정.
 */
@DisplayName("E2E: 홈 캘린더·하루 로그 시나리오")
class HomeE2ETest extends BaseE2ETest {

    private static final LocalDate TODAY = TestClockConfig.NOW.toLocalDate();

    @Autowired
    private SideEffectRepository sideEffectRepository;

    @Autowired
    private SideEffectRecordRepository sideEffectRecordRepository;

    @Autowired
    private SideEffectSideEffectRecordRepository sideEffectSideEffectRecordRepository;

    // ========== 도우미 ==========

    private JsonNode getJson(String url, Object... params) throws Exception {
        String body = mockMvc.perform(get(url, params).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private long createSchedule(LocalDate startOfAd, int days, String name) throws Exception {
        String data = String.format("""
                {"memberId": %d, "name": "%s", "startOfAd": "%s",
                 "prescriptionDays": %d, "perDay": 3, "alarmType": "SOUND"}
                """, testMember.getMemberId(), name, startOfAd, days);
        MockMultipartFile part = new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());
        String body = mockMvc.perform(multipart("/medication-schedule").file(part)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("medicationScheduleId").asLong();
    }

    private long addTime(long scheduleId, String takeTime) throws Exception {
        String body = mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"takeTime\": \"" + takeTime + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).get("medicationTimeId").asLong();
    }

    private void recordDose(long scheduleId, long timeId, LocalDate date, String status) throws Exception {
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"" + status + "\"}"))
                .andExpect(status().isOk());
    }

    private void createSleep(String sleepAt, String wakeAt) throws Exception {
        mockMvc.perform(post("/sleep-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"sleepAt\":\"%s\",\"wakeAt\":\"%s\",\"refreshed\":true}",
                                sleepAt, wakeAt)))
                .andExpect(status().isCreated());
    }

    /**
     * 증상 기록을 원하는 기록 시각으로 저장 (API 는 서버 저장 시각을 쓰므로 저장소로 직접 넣는다)
     */
    private long createSymptom(LocalDateTime createdAt, String code, int degree) {
        SideEffect sideEffect = sideEffectRepository.findByCodeIn(List.of(code)).get(0);
        SideEffectRecord record = sideEffectRecordRepository.save(SideEffectRecord.builder()
                .member(testMember)
                .createdAt(createdAt)
                .build());
        sideEffectSideEffectRecordRepository.save(SideEffectSideEffectRecord.builder()
                .sideEffectRecordId(record.getSideEffectRecordId())
                .sideEffectId(sideEffect.getSideEffectId())
                .sideEffectRecord(record)
                .sideEffect(sideEffect)
                .degree(degree)
                .build());
        return record.getSideEffectRecordId();
    }

    // ========== 시나리오 ==========

    @Nested
    @DisplayName("시나리오 1: 홈 캘린더 (GET /home/calendar)")
    class Calendar {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("날짜별 이행률이 하루 회차 조회와 같고, 기록 표시·연속 기록일이 계산된다")
        void calendarSummaryAndStreak() throws Exception {
            // given: 3일 전 시작 7일 처방, 08:00 / 13:00 / 20:00
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY.minusDays(3), 7, "혈압약");
            long morning = addTime(scheduleId, "08:00");
            long lunch = addTime(scheduleId, "13:00");
            addTime(scheduleId, "20:00");

            // 오늘 08:00 먹음, 어제 08:00 먹음·13:00 안 먹음
            recordDose(scheduleId, morning, TODAY, "TAKEN");
            recordDose(scheduleId, morning, TODAY.minusDays(1), "TAKEN");
            recordDose(scheduleId, lunch, TODAY.minusDays(1), "SKIPPED");
            // 그저께: 수면(기상 날짜) + 어제 새벽 03:59 증상(= 그저께 기록)
            createSleep(TODAY.minusDays(3) + "T23:30", TODAY.minusDays(2) + "T07:00");
            createSymptom(TODAY.minusDays(1).atTime(3, 59), "HEADACHE", 2);

            // when
            JsonNode calendar = getJson("/home/calendar?from={from}&to={to}", TODAY.minusDays(6), TODAY.plusDays(1));

            // then
            assertThat(calendar.get("from").asText()).isEqualTo(TODAY.minusDays(6).toString());
            assertThat(calendar.get("today").asText()).isEqualTo(TODAY.toString());
            assertThat(calendar.get("streakDays").asInt()).isEqualTo(3); // 오늘·어제(복약), 그저께(수면·증상)
            assertThat(calendar.get("hasAnyRecord").asBoolean()).isTrue();

            JsonNode days = calendar.get("days");
            assertThat(days).hasSize(8);
            assertThat(days.get(0).get("doseRate").isNull()).isTrue(); // 6일 전: 시작 전
            assertThat(days.get(4).get("hasSleep").asBoolean()).isTrue(); // 그저께
            assertThat(days.get(4).get("hasSymptom").asBoolean()).isTrue();
            assertThat(days.get(5).get("hasSymptom").asBoolean()).isFalse(); // 어제 03:59 는 그저께
            assertThat(days.get(5).get("doseRate").asDouble()).isEqualTo(33.3); // 먹음 1 / 안 먹음 1 / 놓침 1
            assertThat(days.get(6).get("doseRate").asDouble()).isEqualTo(100.0); // 13:00·20:00 은 아직
            assertThat(days.get(7).get("isFuture").asBoolean()).isTrue();

            // 각 날짜의 doseRate = GET /medication-doses?date= 의 summary.rate (예정 없으면 null)
            for (JsonNode day : days) {
                JsonNode daily = getJson("/medication-doses?date={date}", day.get("date").asText());
                if (daily.get("summary").get("scheduled").asInt() == 0) {
                    assertThat(day.get("doseRate").isNull()).as(day.get("date").asText()).isTrue();
                } else {
                    assertThat(day.get("doseRate").asDouble()).as(day.get("date").asText())
                            .isEqualTo(daily.get("summary").get("rate").asDouble());
                }
            }
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("기록이 하나도 없으면 연속 0, hasAnyRecord false (첫 방문)")
        void firstVisit() throws Exception {
            loginAsTestMember();

            mockMvc.perform(get("/home/calendar")
                            .param("from", TODAY.minusDays(6).toString())
                            .param("to", TODAY.toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.streakDays").value(0))
                    .andExpect(jsonPath("$.hasAnyRecord").value(false))
                    .andExpect(jsonPath("$.days.length()").value(7))
                    .andExpect(jsonPath("$.days[6].doseRate").isEmpty())
                    .andExpect(jsonPath("$.days[6].isFuture").value(false));
        }

        @Test
        @DisplayName("62일 초과·from > to 는 400, 인증 없으면 401")
        void invalidRequests() throws Exception {
            loginAsTestMember();

            mockMvc.perform(get("/home/calendar")
                            .param("from", TODAY.minusDays(62).toString())
                            .param("to", TODAY.toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_QUERY_RANGE"));
            mockMvc.perform(get("/home/calendar")
                            .param("from", TODAY.toString())
                            .param("to", TODAY.minusDays(1).toString())
                            .header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get("/home/calendar")
                            .param("from", TODAY.minusDays(6).toString())
                            .param("to", TODAY.toString()))
                    .andExpect(status().isUnauthorized());
        }
    }
}
