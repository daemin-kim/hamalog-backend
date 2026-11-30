package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
    @DisplayName("오늘 저녁 회차를 미리 기록한 뒤 낮에 복용을 끝내면 그 기록은 남고(수정·취소 가능), 기록 없는 끝낸 뒤 회차는 없다 (R4-001)")
    void finishedScheduleKeepsRecordedLaterDoses() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY, 7, "항생제");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        long night = addTime(scheduleId, "22:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        recordDose(scheduleId, evening, TODAY, "TAKEN");   // 예정 전 미리 기록 (허용)

        mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        // 하루 회차: 아침·(미리 먹은) 저녁은 남고, 기록 없는 22:00 은 끝낸(12:00) 뒤라 없다
        JsonNode daily = getJson("/medication-doses?date={d}", TODAY);
        java.util.List<Long> timeIds = new java.util.ArrayList<>();
        for (JsonNode slot : daily.get("slots")) {
            for (JsonNode dose : slot.get("doses")) {
                timeIds.add(dose.get("timeId").asLong());
                assertThat(dose.get("takenCount").asLong()).isEqualTo(2);
                assertThat(dose.get("totalCount").asInt()).isEqualTo(2);
            }
        }
        assertThat(timeIds).containsExactly(morning, evening);
        assertThat(daily.at("/summary/taken").asInt()).isEqualTo(2);

        // 남아 보이는 저녁 기록은 고치거나 취소할 수 있다
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, evening, TODAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"SKIPPED\"}"))
                .andExpect(status().isOk());
        // 끝낸 뒤의 기록 없는 회차(22:00)에는 새로 기록할 수 없다
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, night, TODAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));
        mockMvc.perform(post("/medication-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format(
                                "{\"medicationScheduleId\":%d,\"medicationTimeId\":%d,\"isTakeMedication\":true,"
                                        + "\"scheduledDate\":\"%s\"}", scheduleId, night, TODAY)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));

        // 진료용 CSV 에도 미리 먹은 저녁 기록이 남는다
        String csv = mockMvc.perform(get("/export/medication-records")
                        .param("startDate", TODAY.toString()).param("endDate", TODAY.toString())
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("20:00").doesNotContain("22:00");
    }
}
