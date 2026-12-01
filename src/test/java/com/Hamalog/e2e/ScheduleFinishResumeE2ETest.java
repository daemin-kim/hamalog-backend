package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * 복용 끝내기 → 다시 복용, 끝낸 날의 기록 되돌리기 (현재 시각 2026-11-29 12:00 고정)
 *
 * 회귀: 다시 복용(PATCH active=true)이 끝낸 시각만 지워, 쉰 기간 전체가 기록 없는 '놓침'으로 되살아났다
 * (통계·리포트·캘린더·내보내기). 끝낸 날 미리 기록한 회차를 지우고 [되돌리기] 하면 PUT 이 400 이라 되돌릴 수 없었다 (QA R4-008).
 * 며칠 전에 끝낸 상황은 finished_at 을 그 시각으로 옮겨 만든다.
 */
@DisplayName("E2E: 복용 끝내기 → 다시 복용 (쉰 기간에는 회차 없음), 끝낸 날 기록 되돌리기")
class ScheduleFinishResumeE2ETest extends RecordE2ESupport {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("며칠 뒤 다시 복용: 쉰 날에는 회차가 없고(놓침·이행률·CSV 에 안 생김), 끝낸 날 미리 기록한 회차·순번은 그대로, 오늘부터 새 시각")
    void resumeAfterDaysLeavesPausedPeriodEmpty() throws Exception {
        loginAsTestMember();
        LocalDate finishDay = TODAY.minusDays(4);
        long scheduleId = createSchedule(TODAY.minusDays(6), 14, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordTakenAt(scheduleId, morning, finishDay, finishDay.atTime(8, 5));
        recordTakenAt(scheduleId, evening, finishDay, finishDay.atTime(11, 0)); // 끝내기 전 미리 기록
        setActive(scheduleId, false);
        finishedAt(scheduleId, finishDay.atTime(12, 0));
        JsonNode beforeResume = dose(getJson("/medication-doses?date={d}", finishDay), evening);

        JsonNode resumed = setActive(scheduleId, true);

        assertThat(resumed.get("isActive").asBoolean()).isTrue();
        for (LocalDate paused = finishDay.plusDays(1); paused.isBefore(TODAY); paused = paused.plusDays(1)) {
            assertThat(timeIds(getJson("/medication-doses?date={d}", paused))).as("쉰 날 %s", paused).isEmpty();
        }
        JsonNode finished = getJson("/medication-doses?date={d}", finishDay);
        assertThat(timeIds(finished)).containsExactly(morning, evening);
        assertThat(dose(finished, evening).get("status").asString()).isEqualTo("TAKEN");
        assertThat(dose(finished, evening).get("doseIndex").asInt())
                .isEqualTo(beforeResume.get("doseIndex").asInt()).isEqualTo(6);

        // 오늘부터 같은 시각이 새 ID 로 - 다시 복용하기 전(12:00 전) 오늘 회차는 등록 전 회차(중립)
        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        List<Long> todayIds = timeIds(today);
        assertThat(todayIds).hasSize(2).doesNotContain(morning, evening);
        assertThat(statuses(today)).containsExactly("BEFORE_REGISTRATION", "UPCOMING");
        assertThat(today.at("/summary/missed").asInt()).isZero();
        // 전체 회차 = 끝내기 전 6개 + 오늘~마지막 날(TODAY+7) 8일 × 2
        assertThat(dose(today, todayIds.get(1)).get("totalCount").asInt()).isEqualTo(22);
        assertThat(getJson("/medication-schedule/{id}/times", scheduleId).findValuesAsString("medicationTimeId"))
                .containsExactlyElementsOf(todayIds.stream().map(String::valueOf).toList());

        JsonNode adherence = getJson("/medication-stats/adherence?startDate={s}&endDate={e}", TODAY.minusDays(6), TODAY);
        List<String> missedDates = new ArrayList<>();
        adherence.get("missedDates").forEach(date -> missedDates.add(date.asString()));
        assertThat(missedDates).as("쉰 날은 놓친 날이 아님 (앞 이틀만)")
                .containsExactly(TODAY.minusDays(6).toString(), TODAY.minusDays(5).toString());
        assertThat(adherence.get("totalScheduled").asInt()).as("앞 이틀 놓침 4 + 끝낸 날 2").isEqualTo(6);

        String csv = exportCsv(finishDay, TODAY.minusDays(1));
        assertThat(csv).contains(finishDay.toString())
                .doesNotContain(finishDay.plusDays(1).toString(), TODAY.minusDays(1).toString());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("끝낸 날 다시 복용: 시각 ID 그대로, 끝낸 뒤였던 오늘 회차가 그대로 돌아온다")
    void resumeOnFinishDayKeepsTimes() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        setActive(scheduleId, false);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(morning);

        setActive(scheduleId, true);

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(morning, evening);
        assertThat(statuses(today)).containsExactly("TAKEN_LATE", "UPCOMING");
        assertThat(dose(today, evening).get("totalCount").asInt()).isEqualTo(14);
        assertThat(getJson("/medication-schedule/{id}/times", scheduleId).findValuesAsString("medicationTimeId"))
                .containsExactly(String.valueOf(morning), String.valueOf(evening));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("끝낸 날: 미리 기록한 끝낸 뒤 회차를 취소(204)하고 되돌리면(PUT) 200 으로 다시 보인다 (R4-008)")
    void undoCancelOnFinishDay() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, evening, TODAY, "TAKEN"); // 예정 전 미리 기록
        setActive(scheduleId, false);                    // 12:00 에 끝냄

        cancelDose(scheduleId, evening, TODAY);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).isEmpty();
        recordDose(scheduleId, evening, TODAY, "TAKEN");

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(evening);
        assertThat(today.at("/summary/taken").asInt()).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("끝낸 다음 날부터는 끝낸 뒤 회차를 새로 기록할 수 없다 (취소는 되고, 다시 기록은 400 INVALID_DOSE_DATE)")
    void noNewLateRecordAfterFinishDay() throws Exception {
        loginAsTestMember();
        LocalDate yesterday = TODAY.minusDays(1);
        long scheduleId = createSchedule(TODAY.minusDays(3), 7, "혈압약");
        long evening = addTime(scheduleId, "20:00");
        recordTakenAt(scheduleId, evening, yesterday, yesterday.atTime(11, 0));
        setActive(scheduleId, false);
        finishedAt(scheduleId, yesterday.atTime(12, 0));

        cancelDose(scheduleId, evening, yesterday);
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, evening, yesterday)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));
        assertThat(timeIds(getJson("/medication-doses?date={d}", yesterday))).isEmpty();
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("현황 요약: 복용을 끝낸 약은 활성 스케줄 수·스케줄별 요약에서 빠지고, 끝내기 전 회차는 오늘 집계에 남는다")
    void summaryCountsOnlyOngoingSchedules() throws Exception {
        loginAsTestMember();
        long ongoing = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        addTime(ongoing, "20:00");
        long finished = createSchedule(TODAY.minusDays(2), 7, "항생제");
        long finishedMorning = addTime(finished, "08:00");
        recordDose(finished, finishedMorning, TODAY, "TAKEN");
        setActive(finished, false);

        JsonNode summary = getJson("/medication-stats/summary");

        assertThat(summary.get("totalActiveSchedules").asInt()).isEqualTo(1);
        assertThat(summary.get("scheduleSummaries").findValuesAsString("scheduleId")).containsExactly(String.valueOf(ongoing));
        assertThat(summary.get("todayScheduled").asInt()).as("혈압약 20:00 + 끝내기 전 항생제 08:00").isEqualTo(2);
        assertThat(summary.get("todayTaken").asInt()).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("다시 복용 뒤 보이는 끝낸 날 기록은 예전 기록 API 로도 고칠 수 있다 - 회차 API 와 같은 규칙 (리뷰 2차: 404 TIME_NOT_FOUND 였다)")
    void legacyRecordApiCanEditVisibleRecordAfterResume() throws Exception {
        loginAsTestMember();
        LocalDate finishDay = TODAY.minusDays(1);
        long scheduleId = createSchedule(TODAY.minusDays(3), 14, "혈압약");
        long evening = addTime(scheduleId, "20:00");
        recordTakenAt(scheduleId, evening, finishDay, finishDay.atTime(9, 0)); // 끝내기 전 미리 기록
        setActive(scheduleId, false);
        finishedAt(scheduleId, finishDay.atTime(10, 0));
        setActive(scheduleId, true);
        assertThat(timeIds(getJson("/medication-doses?date={d}", finishDay))).containsExactly(evening);

        JsonNode records = objectMapper.readTree(mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .get("/medication-record/list/{id}", scheduleId)
                                .header("Authorization", bearerToken()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        long recordId = records.findValues("medicationRecordId").getFirst().asLong();

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .put("/medication-record/{id}", recordId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"isTakeMedication\":false,\"realTakeTime\":null}"))
                .andExpect(status().isOk());
    }

    private JsonNode setActive(long scheduleId, boolean active) throws Exception {
        String body = mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": " + active + "}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    /** 며칠 전에 끝낸 것으로 옮긴다 */
    private void finishedAt(long scheduleId, LocalDateTime finishedAt) {
        jdbcTemplate.update("UPDATE medication_schedule SET finished_at = ? WHERE medication_schedule_id = ?",
                finishedAt, scheduleId);
    }

    private void cancelDose(long scheduleId, long timeId, LocalDate date) throws Exception {
        mockMvc.perform(delete("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
    }

    private static List<Long> timeIds(JsonNode daily) {
        List<Long> ids = new ArrayList<>();
        daily.get("slots").forEach(slot -> slot.get("doses").forEach(dose -> ids.add(dose.get("timeId").asLong())));
        return ids;
    }

    private static List<String> statuses(JsonNode daily) {
        List<String> result = new ArrayList<>();
        daily.get("slots").forEach(slot -> slot.get("doses").forEach(dose -> result.add(dose.get("status").asString())));
        return result;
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
}
