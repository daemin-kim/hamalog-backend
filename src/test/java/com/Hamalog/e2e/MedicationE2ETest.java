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
