package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 복용을 끝낸 뒤의 회차 기록 (현재 시각 2026-11-29 12:00 고정)
 *
 * 회귀: 회차 조회는 복용을 끝낸 뒤 회차를 보여 주지 않는데, 기록 API(PUT /medication-doses·POST /medication-record)는
 * 그 회차도 저장해 누적 복용 횟수(takenCount)가 전체 회차(totalCount)를 넘거나 연속 기록일에 섞였다.
 */
@DisplayName("E2E: 복용 끝낸 뒤 회차는 기록 불가, 누적 횟수·전체 회차는 같은 규칙")
class DoseLifecycleE2ETest extends RecordE2ESupport {

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("오늘 저녁 회차를 미리 기록한 뒤 낮에 복용을 끝내면 저녁 회차는 사라지고 기록·횟수에서도 빠진다")
    void finishedScheduleRejectsLaterDoses() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY, 7, "항생제");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        recordDose(scheduleId, evening, TODAY, "TAKEN");   // 예정 전 미리 기록 (허용)

        mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        // 끝낸 뒤(12:00 이후) 회차는 기록·취소할 수 없다
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, evening, TODAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SKIPPED\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));
        mockMvc.perform(post("/medication-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"medicationScheduleId\":%d,\"medicationTimeId\":%d,\"isTakeMedication\":true,"
                                        + "\"scheduledDate\":\"%s\"}", scheduleId, evening, TODAY)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));

        // 하루 회차에는 아침만, 누적 복용 1 (저녁 미리 기록은 세지 않음) ≤ 전체 회차 1
        JsonNode daily = getJson("/medication-doses?date={d}", TODAY);
        JsonNode doses = daily.get("slots");
        int count = 0;
        for (JsonNode slot : doses) {
            for (JsonNode dose : slot.get("doses")) {
                count++;
                assertThat(dose.get("timeId").asLong()).isEqualTo(morning);
                assertThat(dose.get("takenCount").asLong()).isEqualTo(1);
                assertThat(dose.get("totalCount").asInt()).isEqualTo(1);
                assertThat(dose.get("doseIndex").asInt()).isEqualTo(1);
            }
        }
        assertThat(count).isEqualTo(1);
    }
}
