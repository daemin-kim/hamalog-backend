package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 내 기록 내보내기 파일 이름 (gaps G-I7): 회원 번호 없이 영문 파일명, attachment 로 내려준다
 */
@DisplayName("E2E: 내 기록 내보내기 파일 이름")
class ExportE2ETest extends RecordE2ESupport {

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("전체 기록 JSON: hamalog-all-records_{오늘}.json")
    void allRecordsFilename() throws Exception {
        loginAsTestMember();

        String disposition = mockMvc.perform(get("/export/my-data/download").header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getHeader("Content-Disposition");

        assertThat(disposition)
                .isEqualTo("attachment; filename=\"hamalog-all-records_" + TestClockConfig.NOW.toLocalDate() + ".json\"")
                .doesNotContain(String.valueOf(testMember.getMemberId()) + "_");
    }

    @Test
    @DisplayName("진료용 복약 기록 CSV: hamalog-medication-records_{시작}_{끝}.csv")
    void medicationRecordsFilename() throws Exception {
        loginAsTestMember();

        mockMvc.perform(get("/export/medication-records")
                        .param("startDate", "2026-09-01")
                        .param("endDate", "2026-11-29")
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"hamalog-medication-records_2026-09-01_2026-11-29.csv\""));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("전체 내보내기에 모든 기록이 들어간다: 수면·직접 입력 증상·동의·그룹·회차 상태(안 먹음 포함)·복용 시각")
    void exportIsComplete() throws Exception {
        loginAsTestMember();
        long scheduleId = createSchedule(TODAY.minusDays(2), 7, "혈압약");
        long morning = addTime(scheduleId, "08:00");
        recordDose(scheduleId, morning, TODAY.minusDays(1), "SKIPPED");
        recordTakenAt(scheduleId, morning, TODAY, TODAY.atTime(8, 10));
        mockMvc.perform(post("/medication-group").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("name", "처방약", "scheduleIds", java.util.List.of(scheduleId)))))
                .andExpect(status().isCreated());
        mockMvc.perform(post("/side-effect/custom").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"손톱 깨짐\"}"))
                .andExpect(status().isCreated());
        createSleep(TODAY.minusDays(1) + "T23:40", TODAY + "T07:30");
        createDiary(TODAY.minusDays(400), "SAD", "1년도 더 된 일기");

        JsonNode data = getJson("/export/my-data");

        assertThat(data.at("/meta/version").asText()).isEqualTo("2.0");
        assertThat(data.at("/consent/termsVersion").asText()).isNotBlank();
        assertThat(data.at("/medicationSchedules/0/times/0/takeTime").asText()).isEqualTo("08:00:00");
        assertThat(data.at("/medicationSchedules/0/groupId").asLong()).isEqualTo(data.at("/medicationGroups/0/groupId").asLong());
        assertThat(data.at("/medicationGroups/0/scheduleIds/0").asLong()).isEqualTo(scheduleId);
        assertThat(data.get("medicationRecords")).hasSize(2);
        assertThat(data.at("/medicationRecords/0/status").asText()).isEqualTo("SKIPPED");
        assertThat(data.at("/medicationRecords/0/scheduledDate").asText()).isEqualTo(TODAY.minusDays(1).toString());
        assertThat(data.at("/medicationRecords/1/status").asText()).isEqualTo("TAKEN");
        assertThat(data.at("/customSideEffects/0/name").asText()).isEqualTo("손톱 깨짐");
        assertThat(data.at("/sleepRecords/0/durationMinutes").asInt()).isEqualTo(470);
        assertThat(data.at("/moodDiaries/0/freeContent").asText()).as("1년 넘은 일기도").isEqualTo("1년도 더 된 일기");

        // 진료용 CSV: 안 먹음 포함, 회차 날짜 순
        byte[] csv = mockMvc.perform(get("/export/medication-records")
                        .param("startDate", TODAY.minusDays(2).toString())
                        .param("endDate", TODAY.toString())
                        .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();
        String text = new String(csv, StandardCharsets.UTF_8).replace("\uFEFF", "");
        assertThat(text.split("\n")).containsExactly(
                "날짜,예정 시각,약 이름,상태,복용 시각",
                TODAY.minusDays(2) + ",08:00,혈압약,놓침,",
                TODAY.minusDays(1) + ",08:00,혈압약,안 먹음,",
                TODAY + ",08:00,혈압약,복용," + TODAY + " 08:10:00");
    }
}
