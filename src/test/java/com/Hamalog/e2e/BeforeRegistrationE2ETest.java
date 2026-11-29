package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 등록 전 회차 (UX D44, 현재 시각 2026-11-29 12:00 고정) - 오늘 12:00 에 등록한 08:00·20:00 약
 *
 * 회귀(QA-018): 등록 직전 시각의 회차가 '놓침'으로 보이고 복용률 분모·'오늘 약 기록' 미션 조건에 들어갔다.
 */
@DisplayName("E2E: 등록 전 회차는 중립 (분모·놓침·미션 제외, 기록하면 포함)")
class BeforeRegistrationE2ETest extends RecordE2ESupport {

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("12:00 등록 → 08:00 은 BEFORE_REGISTRATION(순번·전체에는 포함), 20:00 만 기록하면 '오늘 약 기록' 미션 달성, 08:00 을 기록하면 복용률에 들어간다")
    void registeredAtNoon() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY, 7, "항생제");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");

        JsonNode daily = getJson("/medication-doses?date={d}", TODAY);
        assertThat(daily.at("/summary/scheduled").asInt()).isEqualTo(1);
        assertThat(daily.at("/summary/missed").asInt()).isZero();
        assertThat(daily.at("/summary/beforeRegistration").asInt()).isEqualTo(1);
        // 시간대 카드 진행도 summary 와 같은 규칙 (QA-027): 아침(08:00 등록 전)은 셀 회차 0, 저녁 1
        assertThat(daily.at("/slots/0/summary/scheduled").asInt()).isZero();
        assertThat(daily.at("/slots/0/summary/beforeRegistration").asInt()).isEqualTo(1);
        assertThat(daily.at("/slots/2/summary/scheduled").asInt()).isEqualTo(1);
        JsonNode morningDose = daily.at("/slots/0/doses/0");
        assertThat(morningDose.get("status").asText()).isEqualTo("BEFORE_REGISTRATION");
        assertThat(morningDose.get("beforeRegistration").asBoolean()).isTrue();
        assertThat(doseOf(daily, evening).get("beforeRegistration").asBoolean()).isFalse();
        // '(n/전체)' 는 기록 여부와 무관 (D22): 7일 × 2회, 등록 전 08:00 도 과정의 1번째 회차 (QA-025·026)
        assertThat(morningDose.get("totalCount").asInt()).isEqualTo(14);
        assertThat(morningDose.get("doseIndex").asInt()).isEqualTo(1);
        assertThat(doseOf(daily, evening).get("doseIndex").asInt()).as("순번이 겹치지 않는다").isEqualTo(2);

        // 기록해야 할 오늘 회차는 20:00 하나 → 기록하면 미션 달성 (08:00 은 기록하지 않아도 됨)
        String body = mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, evening, TODAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).at("/rewards/0/missionCode").asText()).isEqualTo("DOSE_ALL_RECORDED");

        // 등록 전 회차도 기록할 수 있고, 기록하면 평소처럼 센다
        recordDose(scheduleId, morning, TODAY, "SKIPPED");
        JsonNode after = getJson("/medication-doses?date={d}", TODAY);
        assertThat(after.at("/summary/scheduled").asInt()).isEqualTo(2);
        assertThat(after.at("/summary/skipped").asInt()).isEqualTo(1);
        assertThat(after.at("/summary/beforeRegistration").asInt()).isZero();
        assertThat(after.at("/slots/0/summary/scheduled").asInt()).as("기록하면 시간대 카드에도 센다").isEqualTo(1);
        assertThat(after.at("/slots/0/doses/0/status").asText()).isEqualTo("SKIPPED");
        // 기록해도 '등록 전 회차' 표시는 남는다 - 앱이 기록을 지울 때 MISSED 가 아니라 BEFORE_REGISTRATION 으로 되돌리게
        assertThat(after.at("/slots/0/doses/0/beforeRegistration").asBoolean()).isTrue();
        assertThat(after.at("/slots/0/doses/0/totalCount").asInt()).as("체크해도 전체 수는 그대로").isEqualTo(14);

        // 홈 캘린더·통계도 같은 계산 (오늘: 먹음 1 / 분모 2 = 50%)
        JsonNode calendar = getJson("/home/calendar?from={f}&to={t}", TODAY, TODAY);
        assertThat(calendar.at("/days/0/doseRate").asDouble()).isEqualTo(50.0);
    }

    private static JsonNode doseOf(JsonNode daily, long timeId) {
        for (JsonNode slot : daily.get("slots")) {
            for (JsonNode dose : slot.get("doses")) {
                if (dose.get("timeId").asLong() == timeId) {
                    return dose;
                }
            }
        }
        throw new AssertionError("timeId " + timeId + " 회차가 없음");
    }
}
