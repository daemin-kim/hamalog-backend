package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

/**
 * 복약 관리 E2E 통합 테스트
 */
@DisplayName("E2E: 복약 관리 시나리오")
class MedicationE2ETest extends BaseE2ETest {

    @Nested
    @DisplayName("시나리오 1: 복약 스케줄 조회")
    class MedicationScheduleRead {

        @Test
        @DisplayName("회원의 복약 스케줄 목록 조회")
        void getSchedulesByMember() throws Exception {
            // Given: 로그인
            loginAsTestMember();

            // When & Then: 회원의 스케줄 목록 조회 (빈 목록이어도 200 OK)
            mockMvc.perform(get("/medication-schedule/list/{member-id}", testMember.getMemberId())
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
                    "memberId": %d,
                    "name": "타이레놀",
                    "hospitalName": "하마내과",
                    "prescriptionDate": "%s",
                    "startOfAd": "%s",
                    "prescriptionDays": 7,
                    "perDay": 3,
                    "alarmType": "SOUND"
                }
                """, testMember.getMemberId(), LocalDate.now(), LocalDate.now());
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
                {"memberId": %d, "name": "비타민D", "startOfAd": "%s",
                 "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
                """, testMember.getMemberId(), LocalDate.now());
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
        @DisplayName("병원명·처방일 없이도 등록된다 (영양제 등)")
        void createWithoutHospitalAndPrescriptionDate() throws Exception {
            loginAsTestMember();
            String data = String.format("""
                {"memberId": %d, "name": "오메가3", "startOfAd": "%s",
                 "prescriptionDays": 90, "perDay": 1, "alarmType": "VIBE"}
                """, testMember.getMemberId(), LocalDate.now());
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
                .andExpect(jsonPath("$.endDate").value(LocalDate.now().plusDays(6).toString()));

            mockMvc.perform(patch("/medication-schedule/{id}/active", scheduleId)
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"active\": true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isActive").value(true));
        }

        @Test
        @DisplayName("다른 회원의 스케줄은 복용 끝내기 불가 (403)")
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
                .andExpect(status().isForbidden());
        }

        @Test
        @DisplayName("다른 회원의 스케줄 상세 조회는 403")
        void otherMemberIsForbidden() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule();

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            mockMvc.perform(get("/medication-schedule/{id}", scheduleId)
                    .header("Authorization", bearerToken()))
                .andExpect(status().isForbidden());
        }
    }

    @Nested
    @DisplayName("시나리오 2: 권한 검증")
    class Authorization {

        @Test
        @DisplayName("인증 없이 API 접근하면 401 반환")
        void accessWithoutAuth_unauthorized() throws Exception {
            mockMvc.perform(get("/medication-schedule/list/1"))
                .andExpect(status().isUnauthorized());
        }
    }
}
