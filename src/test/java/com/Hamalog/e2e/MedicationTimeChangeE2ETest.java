package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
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
 * 복용 시각 수정·삭제가 지난 기록을 바꾸지 않는다 (현재 시각 2026-11-29 12:00 고정)
 *
 * 회귀: PUT /medication-time/{id} 가 take_time 을 그 자리에서 바꿔 지난 회차의 예정 시각·늦게 먹음 판정이 바뀌었다.
 * DELETE 는 삭제한 순간부터 회차를 지워, 오늘 이미 '안 먹음'으로 남긴 회차까지 사라져 복용률이 75% → 100% 가 됐다 (QA-019).
 */
@DisplayName("E2E: 복용 시각 수정·삭제 (지난 회차·오늘 기록 보존)")
class MedicationTimeChangeE2ETest extends RecordE2ESupport {

    private static final LocalDate YESTERDAY = TODAY.minusDays(1);

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
        assertThat(edited.get("effectiveFrom").asString()).isEqualTo(TODAY.toString());

        JsonNode yesterday = getJson("/medication-doses?date={d}", YESTERDAY);
        JsonNode yesterdayEvening = dose(yesterday, evening);
        assertThat(yesterdayEvening.get("plannedAt").asString()).isEqualTo(YESTERDAY + "T20:00:00");
        assertThat(yesterdayEvening.get("status").asString()).isEqualTo("TAKEN");
        assertThat(timeIds(yesterday)).doesNotContain(newEvening);

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(morning, newEvening);
        assertThat(dose(today, newEvening).get("plannedAt").asString()).isEqualTo(TODAY + "T21:00:00");
        assertThat(getJson("/medication-schedule/{id}/times", scheduleId).findValuesAsString("medicationTimeId"))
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
        assertThat(edited.get("effectiveFrom").asString()).isEqualTo(TODAY.plusDays(1).toString());

        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(morning);
        assertThat(statusOf(today, morning)).isIn("TAKEN", "TAKEN_LATE");
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.plusDays(1)))).containsExactly(newMorning);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("수정 두 번: 오늘 08:00 기록 → 20:00 → 21:00 이어도 오늘 회차는 기록한 08:00 하나, 요약·전체 회차 그대로")
    void editTwiceOnRecordedDayKeepsSingleDose() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        JsonNode before = getJson("/medication-doses?date={d}", TODAY);
        int totalBefore = dose(before, morning).get("totalCount").asInt();

        long evening = editTime(morning, "20:00").get("medicationTimeId").asLong();
        JsonNode edited = editTime(evening, "21:00");

        assertThat(edited.get("effectiveFrom").asString()).as("아직 적용 전이던 20:00 의 적용일(내일)을 이어받음")
                .isEqualTo(TODAY.plusDays(1).toString());
        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(morning);
        assertThat(today.get("summary")).isEqualTo(before.get("summary"));
        assertThat(dose(today, morning).get("totalCount").asInt()).isEqualTo(totalBefore).isEqualTo(7);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.plusDays(1))))
                .containsExactly(edited.get("medicationTimeId").asLong());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("다른 시각을 오늘 지운 같은 시각으로 수정: 08:00 기록 → 08:00 삭제 → 20:00 을 08:00 으로 바꿔도 오늘 08:00 회차 하나 (리뷰)")
    void editIntoTimeRetiredTodayStartsTomorrow() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");

        deleteTime(morning);
        JsonNode moved = editTime(evening, "08:00");

        assertThat(moved.get("effectiveFrom").asString()).isEqualTo(TODAY.plusDays(1).toString());
        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        // 기록 없는 20:00 은 바꾼 순간 끝나고, 새 08:00 은 오늘 08:00 을 이미 기록해 내일부터 - 오늘은 기록한 08:00 하나
        assertThat(timeIds(today)).containsExactly(morning);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.plusDays(1))))
                .containsExactly(moved.get("medicationTimeId").asLong());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("PUT 만으로: 08:00 기록 → 08:00 을 09:00 으로 → 20:00 을 08:00 으로 바꿔도 오늘 08:00 회차 하나 (리뷰)")
    void editIntoTimeEditedAwayTodayStartsTomorrow() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");

        editTime(morning, "09:00");
        JsonNode moved = editTime(evening, "08:00");

        assertThat(moved.get("effectiveFrom").asString()).isEqualTo(TODAY.plusDays(1).toString());
        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        long eights = timeIds(today).stream().filter(id -> dose(today, id).get("plannedAt").asString().endsWith("08:00:00"))
                .count();
        assertThat(eights).as("오늘 08:00 회차는 하나").isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("지웠다 다시 넣기: 오늘 기록한 08:00 을 지우고 08:00 을 다시 넣으면 새 시각은 내일부터 (오늘 08:00 회차 하나)")
    void deleteThenReAddSameTimeStartsTomorrow() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");

        deleteTime(morning);
        JsonNode reAdded = postTime(scheduleId, "08:00");

        assertThat(reAdded.get("effectiveFrom").asString()).isEqualTo(TODAY.plusDays(1).toString());
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(morning);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.plusDays(1))))
                .containsExactly(reAdded.get("medicationTimeId").asLong());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("시각 검증: 복용 중인 같은 시각은 409 DUPLICATE_MEDICATION_TIME (추가·수정), 복용 중인 시각 20개 뒤 추가는 400")
    void rejectsDuplicateAndTooManyTimes() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY, 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        addTime(scheduleId, "09:00");

        mockMvc.perform(timeRequest(post("/medication-schedule/{id}/times", scheduleId), "08:00"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_MEDICATION_TIME"));
        mockMvc.perform(timeRequest(put("/medication-time/{id}", morning), "09:00"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_MEDICATION_TIME"));
        // 지운 시각과 같은 시각은 다시 넣을 수 있다
        deleteTime(morning);
        postTime(scheduleId, "08:00");

        for (int hour = 10; hour < 28; hour++) {
            postTime(scheduleId, String.format("%02d:00", hour % 24));
        }
        mockMvc.perform(timeRequest(post("/medication-schedule/{id}/times", scheduleId), "04:30"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TOO_MANY_MEDICATION_TIMES"));
        assertThat(getJson("/medication-schedule/{id}/times", scheduleId)).hasSize(20);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("등록한 날 추가한 시각은 적용일 null - 나중에 시작일을 앞당기면 앞당긴 날짜에도 회차가 있고 소급 기록·전체 회차가 맞다")
    void timesAddedOnRegistrationDayFollowMovedStartDate() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY, 7, "혈압약");
        JsonNode added = postTime(scheduleId, "08:00");
        long morning = added.get("medicationTimeId").asLong();
        assertThat(added.get("effectiveFrom").isNull()).as("등록한 날 = 처음부터 있던 시각").isTrue();

        mockMvc.perform(put("/medication-schedule/{id}", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("name", "혈압약",
                                "startOfAd", TODAY.minusDays(3).toString(), "prescriptionDays", 7, "perDay", 1,
                                "alarmType", "SOUND"))))
                .andExpect(status().isOk());

        JsonNode earliest = getJson("/medication-doses?date={d}", TODAY.minusDays(3));
        assertThat(timeIds(earliest)).containsExactly(morning);
        assertThat(statusOf(earliest, morning)).isEqualTo("BEFORE_REGISTRATION");
        recordDose(scheduleId, morning, TODAY.minusDays(3), "TAKEN");
        JsonNode recorded = dose(getJson("/medication-doses?date={d}", TODAY.minusDays(3)), morning);
        assertThat(recorded.get("doseIndex").asInt()).isEqualTo(1);
        assertThat(recorded.get("totalCount").asInt()).isEqualTo(7);
        assertThat(dose(getJson("/medication-doses?date={d}", TODAY), morning).get("doseIndex").asInt()).isEqualTo(4);
    }

    /** 시각 추가 (RecordE2ESupport.addTime 과 달리 적용일을 되돌리지 않는다) */
    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("등록한 날 기록 없는 시각을 바꾸면 처음부터 새 시각 - 지난 날짜에도 09:00 만 (옛 08:00 없음), 소급 기록도 09:00 으로 (리뷰)")
    void editOnRegistrationDayReplacesFromStart() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY.minusDays(3), 7, "혈압약");
        long morning = postTime(scheduleId, "08:00").get("medicationTimeId").asLong();

        JsonNode edited = editTime(morning, "09:00");
        long newMorning = edited.get("medicationTimeId").asLong();

        assertThat(edited.get("effectiveFrom").isNull()).isTrue();
        JsonNode earliest = getJson("/medication-doses?date={d}", TODAY.minusDays(3));
        assertThat(timeIds(earliest)).containsExactly(newMorning);
        assertThat(statusOf(earliest, newMorning)).isEqualTo("BEFORE_REGISTRATION");
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(newMorning);
        assertThat(dose(getJson("/medication-doses?date={d}", TODAY), newMorning).get("totalCount").asInt()).isEqualTo(7);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("등록한 날 기록 없는 시각을 지우면 지난 날짜에도 없다 / 기록이 있으면 예전 규칙 그대로 (기록 보존)")
    void deleteOnRegistrationDayErasesUnlessRecorded() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY.minusDays(3), 7, "혈압약");
        long morning = postTime(scheduleId, "08:00").get("medicationTimeId").asLong();
        long evening = postTime(scheduleId, "20:00").get("medicationTimeId").asLong();
        recordDose(scheduleId, evening, TODAY.minusDays(3), "TAKEN"); // 소급 기록

        deleteTime(morning);
        long newEvening = editTime(evening, "21:00").get("medicationTimeId").asLong();

        JsonNode earliest = getJson("/medication-doses?date={d}", TODAY.minusDays(3));
        assertThat(timeIds(earliest)).as("지운 08:00 은 없고, 기록한 20:00 은 남음").containsExactly(evening);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(newEvening);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("등록한 날: 소급 기록한 08:00 을 지우고 08:00 을 다시 넣어도 지난 날짜에 08:00 이 둘이 되지 않는다 - 새 08:00 은 오늘부터 (리뷰 2차)")
    void reAddOnRegistrationDayDoesNotDuplicatePastDays() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY.minusDays(3), 7, "혈압약");
        long first = postTime(scheduleId, "08:00").get("medicationTimeId").asLong();
        recordDose(scheduleId, first, YESTERDAY, "TAKEN");

        deleteTime(first);
        JsonNode reAdded = postTime(scheduleId, "08:00");
        long second = reAdded.get("medicationTimeId").asLong();

        assertThat(reAdded.get("effectiveFrom").asString()).isEqualTo(TODAY.toString());
        assertThat(timeIds(getJson("/medication-doses?date={d}", YESTERDAY))).containsExactly(first);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.minusDays(3)))).containsExactly(first);
        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(second);
        assertThat(dose(today, second).get("totalCount").asInt()).isEqualTo(7);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("등록한 날: 소급 기록한 08:00 을 지우고 기록 없는 20:00 을 08:00 으로 바꿔도 지난 날짜에 08:00 하나 (리뷰 2차)")
    void editIntoRetiredTimeOnRegistrationDayDoesNotDuplicatePastDays() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY.minusDays(3), 7, "혈압약");
        long morning = postTime(scheduleId, "08:00").get("medicationTimeId").asLong();
        long evening = postTime(scheduleId, "20:00").get("medicationTimeId").asLong();
        recordDose(scheduleId, morning, YESTERDAY, "TAKEN");

        deleteTime(morning);
        long moved = editTime(evening, "08:00").get("medicationTimeId").asLong();

        assertThat(timeIds(getJson("/medication-doses?date={d}", YESTERDAY))).as("20:00 은 처음부터 없던 시각(D49)")
                .containsExactly(morning);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(moved);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("D49 로 처음부터 없던 시각은 나중에 시작일을 앞당겨도 되살아나지 않고 기록도 받지 않는다 (리뷰 2차)")
    void erasedTimeStaysGoneWhenStartMovesEarlier() throws Exception {
        loginAsTestMember();
        long scheduleId = createScheduleRegisteredNow(TODAY, 7, "혈압약");
        long morning = postTime(scheduleId, "08:00").get("medicationTimeId").asLong();
        long nine = editTime(morning, "09:00").get("medicationTimeId").asLong();
        long dropped = postTime(scheduleId, "13:00").get("medicationTimeId").asLong();
        deleteTime(dropped);

        mockMvc.perform(put("/medication-schedule/{id}", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(java.util.Map.of("name", "혈압약",
                                "startOfAd", TODAY.minusDays(3).toString(), "prescriptionDays", 7, "perDay", 1,
                                "alarmType", "SOUND"))))
                .andExpect(status().isOk());

        JsonNode earliest = getJson("/medication-doses?date={d}", TODAY.minusDays(3));
        assertThat(timeIds(earliest)).containsExactly(nine);
        assertThat(dose(earliest, nine).get("totalCount").asInt()).isEqualTo(7);
        for (long gone : List.of(morning, dropped)) {
            mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, gone, TODAY.minusDays(3))
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"TAKEN\"}"))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("TIME_NOT_FOUND"));
        }
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("D50: 오늘 기록한 08:00 을 지운 뒤 기록을 취소하면 그 회차도 사라진다(놓침 아님), 그날 안에는 [되돌리기]로 다시 기록된다")
    void cancelAfterDeletingRemovesDoseAndUndoWorksSameDay() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        deleteTime(morning);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(morning, evening);

        cancelDose(scheduleId, morning, TODAY);

        JsonNode cancelled = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(cancelled)).as("지운 08:00 의 오늘 회차는 사라짐").containsExactly(evening);
        assertThat(cancelled.at("/summary/missed").asInt()).isZero();

        recordDose(scheduleId, morning, TODAY, "TAKEN"); // [되돌리기] - 같은 PUT
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(morning, evening);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("D50: 지운 날이 지나면 그날 회차의 기록 취소 뒤 다시 기록은 받지 않는다 (목록에도 없음)")
    void undoIsOnlyForTheDayTheTimeEnded() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(3), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, YESTERDAY, "TAKEN");
        deleteTime(morning);
        // 어제 지운 것으로 옮긴다 (어제 04:00 에 끝남, 어제 회차는 기록이 있어 남음)
        jdbcTemplate.update("UPDATE medication_time SET deleted_at = ? WHERE medication_time_id = ?",
                YESTERDAY.atTime(4, 0), morning);
        assertThat(timeIds(getJson("/medication-doses?date={d}", YESTERDAY))).containsExactly(morning);

        mockMvc.perform(delete("/medication-doses/{s}/{t}/{d}", scheduleId, morning, YESTERDAY)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
        assertThat(timeIds(getJson("/medication-doses?date={d}", YESTERDAY))).isEmpty();
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, morning, YESTERDAY)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TIME_NOT_FOUND"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("D50: 기록한 08:00 을 09:00 으로 바꾸면(09:00 은 내일부터) 08:00 기록 취소 뒤 그날 [되돌리기]가 된다")
    void cancelAfterEditingRecordedTimeAndUndoWorksSameDay() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        JsonNode edited = editTime(morning, "09:00");
        assertThat(edited.get("effectiveFrom").asString()).isEqualTo(TODAY.plusDays(1).toString());

        cancelDose(scheduleId, morning, TODAY);
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).isEmpty();

        recordDose(scheduleId, morning, TODAY, "TAKEN"); // [되돌리기]
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(morning);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("리뷰 M1-A: 기록 없던 08:00 을 지우고 08:00 을 다시 넣으면 옛 08:00 기록은 단건·일괄·예전 기록 API 모두 404 TIME_NOT_FOUND - 오늘 08:00 하나")
    void oldTimeDeletedWithoutRecordIsNotRecordableAfterReAdd() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        deleteTime(morning);
        JsonNode reAdded = postTime(scheduleId, "08:00");
        long newMorning = reAdded.get("medicationTimeId").asLong();
        assertThat(reAdded.get("effectiveFrom").asString()).isEqualTo(TODAY.toString());

        assertNotRecordable(scheduleId, morning, TODAY);

        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(newMorning);
        recordDose(scheduleId, newMorning, TODAY, "TAKEN");
        JsonNode today = getJson("/medication-doses?date={d}", TODAY);
        assertThat(timeIds(today)).containsExactly(newMorning);
        assertThat(today.at("/summary/scheduled").asInt()).isEqualTo(1);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("리뷰 M1-B: 08:00 기록 → 취소 → 08:00 을 09:00 으로(오늘부터) 바꾸면 옛 08:00 다시 기록은 404 TIME_NOT_FOUND - 하루 1회 약의 오늘 회차는 09:00 하나")
    void oldTimeEditedAfterCancelIsNotRecordable() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        cancelDose(scheduleId, morning, TODAY);
        JsonNode edited = editTime(morning, "09:00");
        long nine = edited.get("medicationTimeId").asLong();
        assertThat(edited.get("effectiveFrom").asString()).as("바꿀 때 08:00 에 기록이 없었다").isEqualTo(TODAY.toString());

        assertNotRecordable(scheduleId, morning, TODAY);

        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(nine);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("리뷰 M1: 08:00 기록 → 지움 → 기록 취소 → 08:00 다시 넣음(오늘부터) → 옛 08:00 [되돌리기]는 404 TIME_NOT_FOUND - 오늘 08:00 하나")
    void undoOfOldTimeRejectedAfterReAddingSameTime() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY, "TAKEN");
        deleteTime(morning);
        cancelDose(scheduleId, morning, TODAY);
        JsonNode reAdded = postTime(scheduleId, "08:00");
        long newMorning = reAdded.get("medicationTimeId").asLong();
        assertThat(reAdded.get("effectiveFrom").asString()).as("옛 08:00 의 오늘 기록을 취소해서").isEqualTo(TODAY.toString());

        assertNotRecordable(scheduleId, morning, TODAY);

        recordDose(scheduleId, newMorning, TODAY, "TAKEN");
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).containsExactly(newMorning);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("리뷰 L3: 이틀 전에 지운(그날 기록 없음) 시각은 오늘 복용을 끝내도 그날 회차를 기록할 수 없다 (404 TIME_NOT_FOUND), 끝낸 날 오늘 회차 [되돌리기]는 그대로")
    void finishingTodayDoesNotReopenOldDeletedTime() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(4), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        long evening = addTime(scheduleId, "20:00");
        deleteTime(morning);
        // 이틀 전에 지운 것으로 옮긴다 (그날 04:00 에 끝남, 그날 기록 없음)
        jdbcTemplate.update("UPDATE medication_time SET deleted_at = ? WHERE medication_time_id = ?",
                TODAY.minusDays(2).atTime(4, 0), morning);
        recordDose(scheduleId, evening, TODAY, "TAKEN"); // 저녁 약을 미리 먹고 복용 끝내기 (R4-001)
        mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"active\": false}"))
                .andExpect(status().isOk());

        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.minusDays(2)))).containsExactly(evening);
        assertNotRecordable(scheduleId, morning, TODAY.minusDays(2));
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY.minusDays(2)))).containsExactly(evening);

        // 끝낸 날 예외(R4-008): 끝내기 전에 미리 기록한 오늘 20:00 을 취소해도 오늘 안에는 [되돌리기]
        cancelDose(scheduleId, evening, TODAY);
        recordDose(scheduleId, evening, TODAY, "TAKEN");
        assertThat(timeIds(getJson("/medication-doses?date={d}", TODAY))).contains(evening);
    }

    /**
     * 그 회차 기록을 받지 않는다 - 회차 API 단건(PUT)·일괄(POST batch)과 예전 기록 API(POST /medication-record) 모두
     * 404 TIME_NOT_FOUND (앱 R4-004 는 이 코드만 '목록이 바뀌었어요' 로 잡는다, 400·409 면 일반 실패 토스트)
     */
    private void assertNotRecordable(long scheduleId, long timeId, LocalDate date) throws Exception {
        mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"TAKEN\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TIME_NOT_FOUND"));
        mockMvc.perform(post("/medication-doses/batch")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"date\":\"%s\",\"doses\":[{\"scheduleId\":%d,\"timeId\":%d}]}",
                                date, scheduleId, timeId)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TIME_NOT_FOUND"));
        mockMvc.perform(post("/medication-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"medicationScheduleId\":%d,\"medicationTimeId\":%d,"
                                + "\"isTakeMedication\":true,\"scheduledDate\":\"%s\"}", scheduleId, timeId, date)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("TIME_NOT_FOUND"));
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM medication_record WHERE medication_time_id = ? AND scheduled_date = ?",
                Integer.class, timeId, date)).as("기록이 생기지 않았다").isZero();
    }

    private void cancelDose(long scheduleId, long timeId, LocalDate date) throws Exception {
        mockMvc.perform(delete("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                        .header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
    }

    private JsonNode postTime(long scheduleId, String takeTime) throws Exception {
        String body = mockMvc.perform(timeRequest(post("/medication-schedule/{id}/times", scheduleId), takeTime))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder timeRequest(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder builder, String takeTime) {
        return builder.header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"takeTime\":\"" + takeTime + "\"}");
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
        return dose(daily, timeId).get("status").asString();
    }
}
