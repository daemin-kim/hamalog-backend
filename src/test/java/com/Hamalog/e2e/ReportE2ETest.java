package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 리포트 집계 E2E 테스트 (G15)
 *
 * 실제 요청처럼 테스트 트랜잭션 없이 실행한다. 현재 시각은 TestClockConfig.NOW (2026-11-29 12:00) 로 고정.
 */
@DisplayName("E2E: 리포트 시나리오")
class ReportE2ETest extends RecordE2ESupport {

    private static List<String> texts(JsonNode array) {
        List<String> texts = new ArrayList<>();
        array.forEach(node -> texts.add(node.asText()));
        return texts;
    }

    @Nested
    @DisplayName("시나리오 1: 7일 리포트 (GET /report)")
    class WeekReport {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("복약·수면·증상·마음 집계와 하마씨 리포트 문장을 한 번에 돌려준다")
        void weekReport() throws Exception {
            // given: 3일 전 시작 7일 처방 08:00 / 20:00
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY.minusDays(3), 7, "혈압약");
            long morning = addTime(scheduleId, "08:00");
            long evening = addTime(scheduleId, "20:00");
            recordTakenAt(scheduleId, morning, TODAY.minusDays(3), TODAY.minusDays(3).atTime(8, 5));
            recordTakenAt(scheduleId, evening, TODAY.minusDays(3), TODAY.minusDays(3).atTime(20, 5));
            recordTakenAt(scheduleId, morning, TODAY.minusDays(2), TODAY.minusDays(2).atTime(8, 5));
            recordDose(scheduleId, evening, TODAY.minusDays(2), "SKIPPED");
            recordTakenAt(scheduleId, morning, TODAY.minusDays(1), TODAY.minusDays(1).atTime(8, 5));
            // 어제 20:00 기록 없음 (MISSED), 오늘 08:00 먹음, 오늘 20:00 은 아직
            recordTakenAt(scheduleId, morning, TODAY, TODAY.atTime(8, 5));

            // 수면 3일: 480분 / 420분 / 420분
            createSleep(TODAY.minusDays(3) + "T23:00", TODAY.minusDays(2) + "T07:00");
            createSleep(TODAY.minusDays(1) + "T00:00", TODAY.minusDays(1) + "T07:00");
            createSleep(TODAY.minusDays(1) + "T23:30", TODAY + "T06:30");

            // 증상 3일: 1점 → 2점 → 4점 (두통 3 + 어지러움 1)
            createSymptom(TODAY.minusDays(2).atTime(10, 0), "HEADACHE:1");
            createSymptom(TODAY.minusDays(1).atTime(10, 0), "HEADACHE:2");
            createSymptom(TODAY.atTime(10, 0), "HEADACHE:3", "DIZZINESS:1");

            // 마음 3일: 무기력 2 · 평온 1
            createDiary(TODAY.minusDays(2), "LETHARGIC", null);
            createDiary(TODAY.minusDays(1), "LETHARGIC", "기운이 없었다");
            createDiary(TODAY, "PEACEFUL", null);

            // when: days 생략 = 7
            JsonNode report = getJson("/report");

            // then: 기간·종합
            assertThat(report.get("from").asText()).isEqualTo(TODAY.minusDays(6).toString());
            assertThat(report.get("to").asText()).isEqualTo(TODAY.toString());
            assertThat(report.get("days").asInt()).isEqualTo(7);
            assertThat(report.get("recordDays").asInt()).isEqualTo(4);
            assertThat(report.get("hasEnoughData").asBoolean()).isTrue();

            // 복약: 7번 중 5번 (안 먹음 1, 기록 없음 1), 이전 기간 회차 없음
            JsonNode medication = report.get("medication");
            assertThat(texts(medication.get("activeNames"))).containsExactly("혈압약");
            assertThat(medication.get("counted").asInt()).isEqualTo(7);
            assertThat(medication.get("taken").asInt()).isEqualTo(5);
            assertThat(medication.get("takenLate").asInt()).isZero();
            assertThat(medication.get("skipped").asInt()).isEqualTo(1);
            assertThat(medication.get("missed").asInt()).isEqualTo(1);
            assertThat(medication.get("rate").asDouble()).isEqualTo(71.4);
            assertThat(medication.get("previousRate").isNull()).isTrue();
            assertThat(medication.get("schedules").get(0).get("scheduleId").asLong()).isEqualTo(scheduleId);
            assertThat(texts(medication.get("feedback"))).containsExactly(
                    "지난 7일 동안 예정된 7번 중 5번 먹었어요.",
                    "아직 기록이 없는 약은 7일 안이라면 홈 달력에서 날짜를 골라 기록할 수 있어요.");

            // 수면: 평균 440분, 취침 23:00·00:00·23:30 → 23:30, 기상 07:00·07:00·06:30 → 06:50
            JsonNode sleep = report.get("sleep");
            assertThat(sleep.get("recordDays").asInt()).isEqualTo(3);
            assertThat(sleep.get("averageDurationMinutes").asInt()).isEqualTo(440);
            assertThat(sleep.get("averageSleepTime").asText()).isEqualTo("23:30:00");
            assertThat(sleep.get("averageWakeTime").asText()).isEqualTo("06:50:00");
            assertThat(sleep.get("evaluationCounts").get("GOOD").asInt()).isEqualTo(3);
            assertThat(sleep.get("longest").get("durationMinutes").asInt()).isEqualTo(480);
            assertThat(sleep.get("records")).hasSize(3);
            assertThat(texts(sleep.get("feedback"))).containsExactly(
                    "지난 7일 중 기록한 3일 동안 하루 평균 7시간 20분 잤고, 대체로 오후 11시 30분에 잠들어 오전 6시 50분에 일어났어요.");

            // 증상: 1 → 2 → 4점, 두통이 가장 높음
            JsonNode symptom = report.get("symptom");
            assertThat(symptom.get("recordDays").asInt()).isEqualTo(3);
            assertThat(symptom.get("totalScore").asInt()).isEqualTo(7);
            assertThat(symptom.get("averageScore").asDouble()).isEqualTo(2.3);
            assertThat(symptom.get("peak").get("date").asText()).isEqualTo(TODAY.toString());
            assertThat(symptom.get("peak").get("score").asInt()).isEqualTo(4);
            assertThat(symptom.get("rising").get("from").asText()).isEqualTo(TODAY.minusDays(2).toString());
            assertThat(symptom.get("mainCategory").get("category").asText()).isEqualTo("PHYSICAL");
            assertThat(symptom.get("top").get(0).get("code").asText()).isEqualTo("HEADACHE");
            assertThat(symptom.get("top").get(0).get("count").asInt()).isEqualTo(3);
            assertThat(symptom.get("top").get(0).get("totalScore").asInt()).isEqualTo(6);
            assertThat(symptom.get("daily")).hasSize(7);
            assertThat(symptom.get("daily").get(6).get("items").get(0).get("name").asText()).isEqualTo("두통");
            assertThat(texts(symptom.get("feedback"))).containsExactly(
                    "지난 7일 중 증상을 기록한 3일의 평균 점수는 2.3점이에요.",
                    "가장 자주 기록한 증상은 두통이에요. 3번 기록했어요.",
                    "11월 27일부터 증상 점수가 계속 높아졌어요. 증상이 이어지면 의사나 약사와 상담해 보세요.");

            // 마음
            JsonNode mood = report.get("mood");
            assertThat(mood.get("recordDays").asInt()).isEqualTo(3);
            assertThat(mood.get("distribution").get("LETHARGIC").asInt()).isEqualTo(2);
            assertThat(mood.get("distribution").size()).isEqualTo(7);
            assertThat(mood.get("top").get(0).get("moodType").asText()).isEqualTo("LETHARGIC");
            assertThat(mood.get("daily")).hasSize(3);
            assertThat(texts(mood.get("feedback")))
                    .containsExactly("지난 7일 동안 가장 많이 기록한 기분은 무기력이에요. 2일 기록했어요.");
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("기록이 없으면 모든 영역이 데이터 부족이고 문장이 없다 (30일)")
        void emptyReport() throws Exception {
            loginAsTestMember();

            mockMvc.perform(get("/report").param("days", "30").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.from").value(TODAY.minusDays(29).toString()))
                    .andExpect(jsonPath("$.hasEnoughData").value(false))
                    .andExpect(jsonPath("$.medication.counted").value(0))
                    .andExpect(jsonPath("$.medication.feedback.length()").value(0))
                    .andExpect(jsonPath("$.sleep.hasEnoughData").value(false))
                    .andExpect(jsonPath("$.sleep.averageSleepTime").isEmpty())
                    .andExpect(jsonPath("$.symptom.daily.length()").value(30))
                    .andExpect(jsonPath("$.symptom.peak").isEmpty())
                    .andExpect(jsonPath("$.mood.top.length()").value(0));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("이전 기간 영역별 기록일 수·증상 그룹별 횟수와 비율·이전 기간 증상 평균 (앱이 어림잡지 않게)")
        void previousPeriodAndCategories() throws Exception {
            loginAsTestMember();
            // 이전 7일(오늘−13 ~ 오늘−7): 증상 2일(2점·4점), 수면 1일, 일기 2일
            // (복약은 소급 기록이 오늘 포함 7일까지라 API 로 이전 기간 기록을 만들 수 없음 → ReportServiceTest 에서 확인)
            createSymptom(TODAY.minusDays(9).atTime(10, 0), "HEADACHE:2");
            createSymptom(TODAY.minusDays(8).atTime(10, 0), "HEADACHE:3", "DIZZINESS:1");
            createSleep(TODAY.minusDays(9) + "T23:00", TODAY.minusDays(8) + "T07:00");
            createDiary(TODAY.minusDays(10), "PEACEFUL", null);
            createDiary(TODAY.minusDays(8), "HAPPY", null);
            // 이번 7일: 신체 3번(두통 2·어지러움 1) · 감정 2번(불안·우울) → 신체 60%, 감정 40%
            createSymptom(TODAY.minusDays(2).atTime(10, 0), "HEADACHE:1", "ANXIOUS:2");
            createSymptom(TODAY.minusDays(1).atTime(10, 0), "HEADACHE:2", "DIZZINESS:1", "DEPRESSED:1");

            JsonNode report = getJson("/report");

            assertThat(report.at("/medication/previousRecordDays").asInt()).isZero();
            assertThat(report.at("/sleep/previousRecordDays").asInt()).isEqualTo(1);
            assertThat(report.at("/mood/previousRecordDays").asInt()).isEqualTo(2);
            JsonNode symptom = report.get("symptom");
            assertThat(symptom.get("previousRecordDays").asInt()).isEqualTo(2);
            assertThat(symptom.get("previousAverageScore").asDouble()).isEqualTo(3.0);
            JsonNode categories = symptom.get("categories");
            assertThat(categories).hasSize(2);
            assertThat(categories.get(0).get("category").asText()).isEqualTo("PHYSICAL");
            assertThat(categories.get(0).get("count").asInt()).isEqualTo(3);
            assertThat(categories.get(0).get("ratio").asDouble()).isEqualTo(60.0);
            assertThat(categories.get(0).get("tabLabel").asText()).isNotBlank();
            assertThat(categories.get(1).get("category").asText()).isEqualTo("EMOTION");
            assertThat(categories.get(1).get("ratio").asDouble()).isEqualTo(40.0);
            assertThat(symptom.at("/mainCategory/category").asText()).as("목록의 첫 그룹과 같다").isEqualTo("PHYSICAL");
        }

        @Test
        @DisplayName("7·30·60 이 아닌 기간은 400, 인증 없으면 401")
        void invalidRequests() throws Exception {
            loginAsTestMember();

            mockMvc.perform(get("/report").param("days", "14").header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_REPORT_PERIOD"));
            mockMvc.perform(get("/report").param("days", "abc").header("Authorization", bearerToken()))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get("/report"))
                    .andExpect(status().isUnauthorized());
        }
    }
}
