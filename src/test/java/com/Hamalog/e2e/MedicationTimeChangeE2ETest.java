package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복용 시각 수정·삭제가 지난 기록을 바꾸지 않는다 (현재 시각 2026-11-29 12:00 고정)
 *
 * 회귀: PUT /medication-time/{id} 가 take_time 을 그 자리에서 바꿔 지난 회차의 예정 시각·늦게 먹음 판정이 바뀌었다.
 * DELETE 는 삭제한 순간부터 회차를 지워, 오늘 이미 '안 먹음'으로 남긴 회차까지 사라져 복용률이 75% → 100% 가 됐다 (QA-019).
 */
@DisplayName("E2E: 복용 시각 수정·삭제 (지난 회차·오늘 기록 보존)")
class MedicationTimeChangeE2ETest extends RecordE2ESupport {

    private static final LocalDate YESTERDAY = TODAY.minusDays(1);

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("삭제: 오늘 기록한 회차는 남고(복용률 그대로), 기록 없는 오늘 회차만 사라진다. 어제 회차는 그대로")
    void deleteKeepsRecordedTodayDose() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long seven = addTime(scheduleId, "07:00");
        long eight = addTime(scheduleId, "08:00");
        long nine = addTime(scheduleId, "09:00");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, seven, TODAY, "TAKEN");
        recordDose(scheduleId, eight, TODAY, "TAKEN");
        recordDose(scheduleId, nine, TODAY, "SKIPPED");
        double rateBefore = getJson("/medication-doses?date={d}", TODAY).at("/summary/rate").asDouble();

        deleteTime(nine);
        deleteTime(evening);

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(today.at("/summary/rate").asDouble()).as("복용률 그대로").isEqualTo(rateBefore).isEqualTo(66.7);
        assertThat(timeIds(today)).containsExactly(seven, eight, nine);
        assertThat(statusOf(today, nine)).isEqualTo("SKIPPED");
        // 어제 회차는 삭제 전 그대로 (기록 없으면 놓침)
        JsonNode yesterday = getJson("/medication-doses?date={d}", YESTERDAY);
        assertThat(timeIds(yesterday)).containsExactly(seven, eight, nine, evening);
        // 내일부터는 두 시각 모두 없음
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.plusDays(1)))).containsExactly(seven, eight);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("수정: 새 시각 ID 로 바뀌고, 어제 기록의 예정 시각·상태는 그대로, 오늘 옛 시각에 기록이 없으면 새 시각은 오늘부터")
    void editCreatesNewTimeFromToday() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordTakenAt(scheduleId, evening, YESTERDAY, YESTERDAY.atTime(20, 5));

        JsonNode edited = editTime(evening, "21:00");
        long newEvening = edited.get("medicationTimeId").asLong();
        assertThat(newEvening).isNotEqualTo(evening);
        assertThat(edited.get("effectiveFrom").asText()).isEqualTo(TODAY.toString());

        JsonNode yesterday = getJson("/medication-doses?date={d}", YESTERDAY);
        JsonNode yesterdayEvening = dose(yesterday, evening);
        assertThat(yesterdayEvening.get("plannedAt").asText()).isEqualTo(YESTERDAY + "T20:00:00");
        assertThat(yesterdayEvening.get("status").asText()).isEqualTo("TAKEN");
        assertThat(timeIds(yesterday)).doesNotContain(newEvening);

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(morning, newEvening);
        assertThat(dose(today, newEvening).get("plannedAt").asText()).isEqualTo(TODAY + "T21:00:00");
        assertThat(getJson("/medication-schedule/{id}/times", scheduleId).findValuesAsText("medicationTimeId"))
                .containsExactly(String.valueOf(morning), String.valueOf(newEvening));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("수정: 오늘 옛 시각에 기록이 있으면 그 회차는 남고 새 시각은 내일부터 (같은 날 회차 중복 없음)")
    void editAfterRecordingTodayStartsTomorrow() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");

        JsonNode edited = editTime(morning, "07:30");
        long newMorning = edited.get("medicationTimeId").asLong();
        assertThat(edited.get("effectiveFrom").asText()).isEqualTo(TODAY.plusDays(1).toString());

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(morning);
        assertThat(statusOf(today, morning)).isIn("TAKEN", "TAKEN_LATE");
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.plusDays(1)))).containsExactly(newMorning);
    }

    private void deleteTime(long timeId) throws Exception {
        mockMvc.perform(delete("/medication-time/{id}", timeId).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
    }

    private JsonNode editTime(long timeId, String takeTime) throws Exception {
        String body = mockMvc.perform(put("/medication-time/{id}", timeId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"takeTime\":\"" + takeTime + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private static List<Long> timeIds(JsonNode daily) {
        List<Long> ids = new ArrayList<>();
        daily.get("slots").forEach(slot -> slot.get("doses").forEach(dose -> ids.add(dose.get("timeId").asLong())));
        return ids;
    }

    private static JsonNode dose(JsonNode daily, long timeId) {
        for (JsonNode slot : daily.get("slots")) {
            for (JsonNode dose : slot.get("doses")) {
                if (dose.get("timeId").asLong() == timeId) {
                    return dose;
                }
            }
        }
        throw new AssertionError("회차 없음: timeId=" + timeId);
    }

    private static String statusOf(JsonNode daily, long timeId) {
        return dose(daily, timeId).get("status").asText();
    }
}
