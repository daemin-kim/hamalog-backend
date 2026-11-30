package com.Hamalog.e2e;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.Hamalog.config.TestClockConfig;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.EntityManager;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 복약 관리 E2E 통합 테스트
 */
@DisplayName("E2E: 복약 관리 시나리오")
class MedicationE2ETest extends BaseE2ETest {

    @Nested
    @DisplayName("시나리오 1: 복약 스케줄 조회")
    class MedicationScheduleRead {

        @Test
        @DisplayName("내 복약 스케줄 목록 조회")
        void getMySchedules() throws Exception {
            // Given: 로그인
            loginAsTestMember();

            // When & Then: 내 스케줄 목록 조회 (빈 목록이어도 200 OK)
            mockMvc.perform(get("/medication-schedule")
                    .header("Authorization", bearerToken()))
                .andDo(print())
                .andExpect(status().isOk());
        }
    }

    @Nested
    @DisplayName("시나리오 3: 스케줄 상세 · 복용 시각 (소유권 애스펙트를 실제로 통과)")
    class ScheduleOwnershipFlow {

        private long createSchedule() throws Exception {
            String data = String.format("""
                {
                    "name": "타이레놀",
                    "hospitalName": "하마내과",
                    "prescriptionDate": "%s",
                    "startOfAd": "%s",
                    "prescriptionDays": 7,
                    "perDay": 3,
                    "alarmType": "SOUND"
                }
                """, TestClockConfig.NOW.toLocalDate(), TestClockConfig.NOW.toLocalDate());
            MockMultipartFile part = new MockMultipartFile(
                "data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());

            String body = mockMvc.perform(multipart("/medication-schedule")
                    .file(part)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            JsonNode json = objectMapper.readTree(body);
            return json.get("medicationScheduleId").asLong();
        }

        @Test
        @DisplayName("본인 스케줄 상세 조회와 복용 시각 추가가 성공한다 (무한 재귀 회귀 방지)")
        void ownerCanReadScheduleAndAddTime() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();

            mockMvc.perform(get("/medication-schedule/{id}", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk());

            mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"takeTime\": \"08:00\"}"))
                .andExpect(status().isCreated());
        }

        @Test
        @DisplayName("이미지를 함께 등록하면 바로 조회된다 (등록 시 이미지 미저장 회귀 방지)")
        void createWithImageStoresImage() throws Exception {
            loginAsTestMember();
            String data = String.format("""
                {"name": "비타민D", "startOfAd": "%s",
                 "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
                """, TestClockConfig.NOW.toLocalDate());
            MockMultipartFile dataPart = new MockMultipartFile(
                "data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());
            // 최소 PNG (1x1)
            byte[] png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
            MockMultipartFile imagePart = new MockMultipartFile("image", "pill.png", "image/png", png);

            String body = mockMvc.perform(multipart("/medication-schedule")
                    .file(dataPart).file(imagePart)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long scheduleId = objectMapper.readTree(body).get("medicationScheduleId").asLong();

            mockMvc.perform(get("/medication-schedule/{id}/image", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk());
        }

        @Test
        @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
        @DisplayName("기존 약에서 가져오기: copyImageFromScheduleId 로 사진이 새 파일로 복사된다, 남의 스케줄은 없는 것과 같게 404")
        void copyImageFromExistingSchedule() throws Exception {
            loginAsTestMember();
            byte[] png = java.util.Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");
            String srcData = String.format("""
                {"name": "원본약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1, "alarmType": "SOUND"}
                """, TestClockConfig.NOW.toLocalDate());
            String srcBody = mockMvc.perform(multipart("/medication-schedule")
                    .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, srcData.getBytes()))
                    .file(new MockMultipartFile("image", "pill.png", "image/png", png))
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long srcId = objectMapper.readTree(srcBody).get("medicationScheduleId").asLong();
            String srcVersion = objectMapper.readTree(srcBody).get("imageVersion").asText();

            String copyData = String.format("""
                {"name": "가져온약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
                 "alarmType": "SOUND", "copyImageFromScheduleId": %d}
                """, TestClockConfig.NOW.toLocalDate(), srcId);
            String copyBody = mockMvc.perform(multipart("/medication-schedule")
                    .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, copyData.getBytes()))
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hasImage").value(true))
                .andReturn().getResponse().getContentAsString();
            long copyId = objectMapper.readTree(copyBody).get("medicationScheduleId").asLong();
            org.assertj.core.api.Assertions.assertThat(objectMapper.readTree(copyBody).get("imageVersion").asText())
                .isNotEqualTo(srcVersion);
            mockMvc.perform(get("/medication-schedule/{id}/image", copyId).header("Authorization", bearerToken()))
                .andExpect(status().isOk());

            // 회차 응답에도 같은 사진 버전 (홈·복약 모달 이미지 캐시 키)
            mockMvc.perform(post("/medication-schedule/{id}/times", srcId).header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"takeTime\":\"20:00\"}"))
                .andExpect(status().isCreated());
            mockMvc.perform(get("/medication-doses").param("date", TestClockConfig.NOW.toLocalDate().toString())
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.slots[2].doses[0].imageVersion").value(srcVersion));

            // 다른 회원은 남의 스케줄 사진을 복사할 수 없다
            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);
            String stealData = String.format("""
                {"name": "훔친약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
                 "alarmType": "SOUND", "copyImageFromScheduleId": %d}
                """, TestClockConfig.NOW.toLocalDate(), srcId);
            mockMvc.perform(multipart("/medication-schedule")
                    .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, stealData.getBytes()))
                    .header("Authorization", bearerToken()))
                .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("병원명·처방일 없이도 등록된다 (영양제 등)")
        void createWithoutHospitalAndPrescriptionDate() throws Exception {
            loginAsTestMember();
            String data = String.format("""
                {"name": "오메가3", "startOfAd": "%s",
                 "prescriptionDays": 90, "perDay": 1, "alarmType": "VIBE"}
                """, TestClockConfig.NOW.toLocalDate());
            MockMultipartFile dataPart = new MockMultipartFile(
                "data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());

            mockMvc.perform(multipart("/medication-schedule")
                    .file(dataPart)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.hospitalName").isEmpty())
                .andExpect(jsonPath("$.prescriptionDate").isEmpty());
        }

        @Test
        @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
        @DisplayName("복용 끝내기(active=false) 후 다시 복용(true)으로 전환된다")
        void finishAndResumeSchedule() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();

            mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"active\": false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(false))
                .andExpect(jsonPath("$.hasImage").value(false))
                .andExpect(jsonPath("$.endDate").value(TestClockConfig.NOW.toLocalDate().plusDays(6).toString()));

            mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"active\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(true));
        }

        @Test
        @DisplayName("다른 회원의 스케줄은 복용 끝내기 불가 (404)")
        void otherMemberCannotFinish() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"active\": false}"))
                .andExpect(status().isNotFound());
        }

        @Test
        @DisplayName("일괄 기록 API 로 다른 회원의 스케줄에 기록할 수 없다 (404)")
        void otherMemberCannotBatchCreateRecords() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();
            String timeBody = mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"takeTime\": \"08:00\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long timeId = objectMapper.readTree(timeBody).get("medicationTimeId").asLong();

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            String batch = String.format("""
                {"records": [{"medicationScheduleId": %d, "medicationTimeId": %d, "isTakeMedication": true}]}
                """, scheduleId, timeId);
            mockMvc.perform(post("/medication-record/batch")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(batch))
                .andExpect(status().isNotFound());
        }

        @Test
        @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
        @DisplayName("그룹에 들어 있는 스케줄도 삭제된다 (그룹 연결을 함께 끊음), 응답에 createdAt 이 있다")
        void deleteScheduleInGroup() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();
            mockMvc.perform(get("/medication-schedule/{id}", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.createdAt").isNotEmpty())
                .andExpect(jsonPath("$.imageVersion").isEmpty());

            mockMvc.perform(post("/medication-group")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(String.format("{\"name\":\"삭제테스트\",\"color\":\"blue\",\"scheduleIds\":[%d]}", scheduleId)))
                .andExpect(status().isCreated());

            mockMvc.perform(delete("/medication-schedule/{id}", scheduleId).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
        }

        @Test
        @DisplayName("다른 회원의 스케줄 상세 조회는 404")
        void otherMemberIsForbidden() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            mockMvc.perform(get("/medication-schedule/{id}", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("시나리오 4: 하루 복용 회차 (고정 시각 2026-11-29 12:00)")
    class DailyDoseFlow {

        private final LocalDate today = TestClockConfig.NOW.toLocalDate();
        private final LocalDate yesterday = today.minusDays(1);

        @Autowired
        private EntityManager entityManager;

        private long scheduleId;
        private long morningTimeId;
        private long lunchTimeId;
        private long eveningTimeId;

        /**
         * 3일 전 시작 7일 처방, 08:00 / 13:00 / 20:00 복용 스케줄 생성
         */
        private void setUpSchedule() throws Exception {
            loginAsTestMember();
            scheduleId = createSchedule(today.minusDays(3), "혈압약");
            morningTimeId = addTime(scheduleId, "08:00");
            lunchTimeId = addTime(scheduleId, "13:00");
            eveningTimeId = addTime(scheduleId, "20:00");
            // 시작 전에 앱에 등록해 둔 스케줄 (D44: 지금 등록하면 그 전 회차는 BEFORE_REGISTRATION)
            registerScheduleAt(scheduleId, today.minusDays(4).atStartOfDay());
            clearPersistenceContext();
        }

        private long createSchedule(LocalDate startOfAd, String name) throws Exception {
            String data = String.format("""
                {
                    "name": "%s",
                    "hospitalName": "하마내과",
                    "prescriptionDate": "%s",
                    "startOfAd": "%s",
                    "prescriptionDays": 7,
                    "perDay": 3,
                    "alarmType": "SOUND"
                }
                """, name, startOfAd, startOfAd);
            MockMultipartFile part = new MockMultipartFile(
                "data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes());
            String body = mockMvc.perform(multipart("/medication-schedule")
                    .file(part)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            return objectMapper.readTree(body).get("medicationScheduleId").asLong();
        }

        private long addTime(long targetScheduleId, String takeTime) throws Exception {
            String body = mockMvc.perform(post("/medication-schedule/{id}/times", targetScheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"takeTime\": \"" + takeTime + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            return objectMapper.readTree(body).get("medicationTimeId").asLong();
        }

        /**
         * 운영에서는 요청마다 영속성 컨텍스트가 새로 열리지만 테스트는 하나의 트랜잭션을 공유하므로,
         * 복용 시각을 저장소로 직접 추가한 뒤 스케줄의 시각 컬렉션이 다시 로드되도록 비운다.
         */
        private void clearPersistenceContext() {
            entityManager.flush();
            entityManager.clear();
        }

        private ResultActions putDose(long timeId, LocalDate date, String body) throws Exception {
            return mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, date)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body));
        }

        private ResultActions getDoses(LocalDate date) throws Exception {
            return mockMvc.perform(get("/medication-doses")
                    .param("date", date.toString())
                    .header("Authorization", bearerToken()));
        }

        private String takenAt(LocalDate date, String time) {
            return "{\"status\":\"TAKEN\",\"takenAt\":\"" + date + "T" + time + ":00\"}";
        }

        @Test
        @DisplayName("같은 회차를 여러 번 기록해도 1건만 남고, 하루 목록에 상태가 반영된다")
        void upsertAndDailyList() throws Exception {
            setUpSchedule();

            String first = putDose(morningTimeId, today, takenAt(today, "08:10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TAKEN"))
                .andExpect(jsonPath("$.plannedAt").value(today + "T08:00:00"))
                .andExpect(jsonPath("$.takenCount").value(1))
                .andExpect(jsonPath("$.totalCount").value(21))
                .andReturn().getResponse().getContentAsString();
            long recordId = objectMapper.readTree(first).get("recordId").asLong();

            putDose(morningTimeId, today, "{\"status\":\"SKIPPED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SKIPPED"))
                .andExpect(jsonPath("$.recordId").value(recordId))
                .andExpect(jsonPath("$.takenAt").doesNotExist());
            putDose(morningTimeId, today, takenAt(today, "08:10"))
                .andExpect(jsonPath("$.recordId").value(recordId));

            // 기록은 회차당 1건
            mockMvc.perform(get("/medication-record/list/{id}", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].scheduledDate").value(today.toString()));

            // 12:00 기준: 08:00 복용, 13:00·20:00 은 아직 (분모 제외)
            getDoses(today)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(today.toString()))
                .andExpect(jsonPath("$.summary.scheduled").value(3))
                .andExpect(jsonPath("$.summary.taken").value(1))
                .andExpect(jsonPath("$.summary.missed").value(0))
                .andExpect(jsonPath("$.summary.rate").value(100.0))
                .andExpect(jsonPath("$.slots[*].slot", contains("MORNING", "LUNCH", "EVENING")))
                .andExpect(jsonPath("$.slots[0].doses[0].timeId").value(morningTimeId))
                .andExpect(jsonPath("$.slots[0].doses[0].status").value("TAKEN"))
                .andExpect(jsonPath("$.slots[0].doses[0].recordId").value(recordId))
                .andExpect(jsonPath("$.slots[0].doses[0].name").value("혈압약"))
                .andExpect(jsonPath("$.slots[0].doses[0].hasImage").value(false))
                .andExpect(jsonPath("$.slots[1].doses[0].status").value("UPCOMING"))
                .andExpect(jsonPath("$.slots[2].doses[0].timeId").value(eveningTimeId));

            // 어제는 기록이 없어 전부 MISSED
            getDoses(yesterday)
                .andExpect(jsonPath("$.summary.missed").value(3))
                .andExpect(jsonPath("$.summary.rate").value(0.0));

            // 기록 취소 → 08:00 은 +2h 지나 MISSED
            mockMvc.perform(delete("/medication-doses/{s}/{t}/{d}", scheduleId, morningTimeId, today)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
            getDoses(today)
                .andExpect(jsonPath("$.slots[0].doses[0].status").value("MISSED"))
                .andExpect(jsonPath("$.slots[0].doses[0].recordId").doesNotExist());
        }

        @Test
        @DisplayName("일괄 기록 PLANNED 는 예정 시각으로 기록하고, 통계 이행률이 회차 기준으로 계산된다")
        void batchPlannedAndStats() throws Exception {
            setUpSchedule();

            mockMvc.perform(post("/medication-doses/batch")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(String.format("""
                        {"date":"%s","doses":[{"scheduleId":%d,"timeId":%d},{"scheduleId":%d,"timeId":%d}],
                         "takenAt":"PLANNED"}
                        """, yesterday, scheduleId, morningTimeId, scheduleId, lunchTimeId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.date").value(yesterday.toString()))
                .andExpect(jsonPath("$.summary.taken").value(2))
                .andExpect(jsonPath("$.summary.missed").value(1))
                .andExpect(jsonPath("$.summary.rate").value(66.7))
                .andExpect(jsonPath("$.slots[0].doses[0].takenAt").value(yesterday + "T08:00:00"))
                .andExpect(jsonPath("$.slots[1].doses[0].takenAt").value(yesterday + "T13:00:00"));

            // 시작일(3일 전) ~ 오늘 12:00: 시간이 지난 회차 3+3+3+1 = 10, 복용 2
            mockMvc.perform(get("/medication-stats/adherence")
                    .param("startDate", today.minusDays(3).toString())
                    .param("endDate", today.toString())
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalScheduled").value(10))
                .andExpect(jsonPath("$.totalTaken").value(2))
                .andExpect(jsonPath("$.adherenceRate").value(20.0))
                .andExpect(jsonPath("$.missedDates", contains(
                    today.minusDays(3).toString(), today.minusDays(2).toString(), today.toString())));

            mockMvc.perform(get("/medication-stats/summary")
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.todayScheduled").value(3))
                .andExpect(jsonPath("$.todayTaken").value(0))
                .andExpect(jsonPath("$.scheduleSummaries[0].totalRecords").value(10))
                .andExpect(jsonPath("$.scheduleSummaries[0].takenCount").value(2));
        }

        @Test
        @DisplayName("기록할 수 없는 회차: 미래 날짜·8일 전은 400, 다른 회원 404(없는 것과 같게), 다른 스케줄의 시각 404")
        void invalidDoses() throws Exception {
            setUpSchedule();
            String taken = "{\"status\":\"TAKEN\"}";

            putDose(morningTimeId, today.plusDays(1), taken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_DOSE_DATE"));
            putDose(morningTimeId, today.minusDays(8), taken)
                .andExpect(status().isBadRequest());
            putDose(morningTimeId, today, "{\"status\":\"UPCOMING\"}")
                .andExpect(status().isBadRequest());
            mockMvc.perform(get("/medication-doses").param("date", "2026-13-40")
                    .header("Authorization", bearerToken()))
                .andExpect(status().isBadRequest());

            long otherScheduleId = createSchedule(today, "비타민");
            long otherTimeId = addTime(otherScheduleId, "09:00");
            putDose(otherTimeId, today, taken)
                .andExpect(status().isNotFound());

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);
            putDose(morningTimeId, today, taken)
                .andExpect(status().isNotFound());
            mockMvc.perform(get("/medication-doses").param("date", today.toString())
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.summary.scheduled").value(0));
        }

        @Test
        @DisplayName("기존 복약 기록 API: 같은 회차(복약 시간·날짜)를 두 번 만들면 409")
        void legacyRecordDuplicateIs409() throws Exception {
            setUpSchedule();
            String body = String.format("""
                {"medicationScheduleId":%d,"medicationTimeId":%d,"isTakeMedication":true,
                 "realTakeTime":"%sT08:05:00","scheduledDate":"%s"}
                """, scheduleId, morningTimeId, yesterday, yesterday);

            mockMvc.perform(post("/medication-record")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.scheduledDate").value(yesterday.toString()));

            mockMvc.perform(post("/medication-record")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DUPLICATE_MEDICATION_RECORD"));

            // 회차 API 로 같은 회차를 다시 기록하면 덮어쓴다 (409 아님)
            putDose(morningTimeId, yesterday, "{\"status\":\"SKIPPED\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SKIPPED"));
        }

        @Test
        @DisplayName("복용 시각을 삭제해도 과거 기록은 남고, 삭제 이후 회차만 사라진다")
        void deletingTimeKeepsPastRecords() throws Exception {
            setUpSchedule();
            putDose(eveningTimeId, yesterday, takenAt(yesterday, "20:05"))
                .andExpect(status().isOk());

            mockMvc.perform(delete("/medication-time/{id}", eveningTimeId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());

            mockMvc.perform(get("/medication-record/list/{id}", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(jsonPath("$", hasSize(1)));
            mockMvc.perform(get("/medication-schedule/{id}/times", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(jsonPath("$", hasSize(2)));
            getDoses(yesterday)
                .andExpect(jsonPath("$.slots[2].doses[0].timeId").value(eveningTimeId))
                .andExpect(jsonPath("$.slots[2].doses[0].status").value("TAKEN"));
            getDoses(today)
                .andExpect(jsonPath("$.summary.scheduled").value(2))
                .andExpect(jsonPath("$.slots[2].doses", hasSize(0)));
        }
    }

    @Nested
    @DisplayName("시나리오 5: 같은 회차 연속 기록 (실제 요청처럼 테스트 트랜잭션 없이)")
    class SequentialDoseWrites {

        private final LocalDate today = TestClockConfig.NOW.toLocalDate();

        private ResultActions putDose(long scheduleId, long timeId, String status) throws Exception {
            return mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, today)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"status\":\"" + status + "\"}"));
        }

        @Test
        @org.springframework.transaction.annotation.Transactional(
            propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
        @DisplayName("SKIPPED → TAKEN → SKIPPED 를 차례로 보내면 모두 200, 기록은 1건 (낙관적 락 409 없음)")
        void skippedTakenSkipped() throws Exception {
            loginAsTestMember();
            String data = String.format("""
                {"name": "혈압약", "startOfAd": "%s", "prescriptionDays": 7, "perDay": 1,
                 "alarmType": "SOUND"}
                """, today.minusDays(1));
            String body = mockMvc.perform(multipart("/medication-schedule")
                    .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                    .header("Authorization", bearerToken()))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long scheduleId = objectMapper.readTree(body).get("medicationScheduleId").asLong();
            String time = mockMvc.perform(post("/medication-schedule/{id}/times", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"takeTime\": \"11:00\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long timeId = objectMapper.readTree(time).get("medicationTimeId").asLong();

            // 11:00 회차를 12:00 에 기록 (인정 시간 2시간 안 → TAKEN)
            String first = putDose(scheduleId, timeId, "SKIPPED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SKIPPED"))
                .andReturn().getResponse().getContentAsString();
            long recordId = objectMapper.readTree(first).get("recordId").asLong();

            putDose(scheduleId, timeId, "TAKEN")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("TAKEN"))
                .andExpect(jsonPath("$.recordId").value(recordId));
            putDose(scheduleId, timeId, "SKIPPED")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SKIPPED"))
                .andExpect(jsonPath("$.recordId").value(recordId))
                .andExpect(jsonPath("$.takenAt").doesNotExist());

            mockMvc.perform(get("/medication-record/list/{id}", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)));
        }
    }

    @Nested
    @DisplayName("시나리오 2: 권한 검증")
    class Authorization {

        @Test
        @DisplayName("인증 없이 API 접근하면 401 반환")
        void accessWithoutAuth_unauthorized() throws Exception {
            mockMvc.perform(get("/medication-schedule"))
                .andExpect(status().isUnauthorized());
        }
    }
}
