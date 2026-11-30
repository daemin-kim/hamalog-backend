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
        // 진료용 CSV 에도 미리 먹은 저녁 기록이 남는다 (기록 없는 22:00 은 없음)
        String csv = mockMvc.perform(get("/export/medication-records")
                        .param("startDate", TODAY.toString()).param("endDate", TODAY.toString())
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(csv).contains("20:00").doesNotContain("22:00");

        // 끝낸 날에는 끝낸 뒤 회차(22:00)도 기록할 수 있고(R4-008 - 취소 뒤 되돌리기), 기록하면 보인다.
        // 다음 날부터는 400 (ScheduleFinishResumeE2ETest)
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, night, TODAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isOk());
        assertThat(getJson("/medication-doses?date={d}", TODAY).findValuesAsText("timeId"))
                .containsExactly(String.valueOf(morning), String.valueOf(evening), String.valueOf(night));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("예전 /medication-record 도 PUT /medication-doses 와 같은 규칙: 7일보다 오래된 회차 400, 미래 복용 시각 400 INVALID_PARAMETER, 다른 스케줄의 시각 404")
    void legacyRecordApiFollowsDoseRules() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(10), 14, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long otherSchedule = createSchedule(TODAY.minusDays(2), 7, "비타민");
        long otherTime = addTime(otherSchedule, "09:00");

        mockMvc.perform(legacyCreate(scheduleId, morning, TODAY.minusDays(7), null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));
        mockMvc.perform(legacyCreate(scheduleId, morning, TODAY, "2099-01-01T09:00:00"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        mockMvc.perform(legacyCreate(scheduleId, otherTime, TODAY, null))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TIME_NOT_FOUND"));

        String created = mockMvc.perform(legacyCreate(scheduleId, morning, TODAY.minusDays(6), null))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long recordId = objectMapper.readTree(created).get("medicationRecordId").asLong();
        mockMvc.perform(put("/medication-record/{id}", recordId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isTakeMedication\":true,\"realTakeTime\":\"2099-01-01T09:00:00\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
        mockMvc.perform(put("/medication-record/batch")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"records\":[{\"medicationRecordId\":" + recordId
                                + ",\"isTakeMedication\":true,\"realTakeTime\":\"2099-01-01T09:00:00\"}]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_PARAMETER"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("복용 시각의 초 아래는 버린다 - 기록 응답과 다시 읽은 값이 같다 (real_take_time 은 초 단위 컬럼)")
    void takenAtTruncatedToSeconds() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(1), 7, "혈압약");
        long morning = addTime(scheduleId, "09:00");

        String body = mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, morning, TODAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\",\"takenAt\":\"" + TODAY + "T09:10:00.789\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(objectMapper.readTree(body).get("takenAt").asText()).isEqualTo(TODAY + "T09:10:00");
        assertThat(getJson("/medication-doses?date={d}", TODAY).findValuesAsText("takenAt"))
                .containsExactly(TODAY + "T09:10:00");
    }

    private org.springframework.test.web.servlet.RequestBuilder legacyCreate(
            long scheduleId, long timeId, java.time.LocalDate date, String realTakeTime) {
        String takeTime = realTakeTime == null ? "null" : "\"" + realTakeTime + "\"";
        return post("/medication-record")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{\"medicationScheduleId\":%d,\"medicationTimeId\":%d,\"isTakeMedication\":true,"
                        + "\"realTakeTime\":%s,\"scheduledDate\":\"%s\"}", scheduleId, timeId, takeTime, date));
    }
}
