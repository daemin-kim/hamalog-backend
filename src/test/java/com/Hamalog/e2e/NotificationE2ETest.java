package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 알림 설정 E2E 테스트 (G17 · D3: 발송은 기기 로컬 알림, 서버는 설정 동기화만)
 */
@DisplayName("E2E: 알림 설정 시나리오")
class NotificationE2ETest extends BaseE2ETest {

    private void putSettings(String json) throws Exception {
        mockMvc.perform(put("/notification/settings")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json))
                .andExpect(status().isOk());
    }

    @Nested
    @DisplayName("시나리오 1: 처음 조회")
    class FirstRead {

        @Test
        @DisplayName("설정이 없으면 기본값(복용 시간 알림·리마인드 켬, 약 이름 숨김, 일기 21:00·증상 20:00·수면 09:00 꺼짐)으로 만든다")
        void createsDefaults() throws Exception {
            loginAsTestMember();

            mockMvc.perform(get("/notification/settings").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.notificationSettingsId").isNumber())
                    .andExpect(jsonPath("$.memberId").value(testMember.getMemberId()))
                    .andExpect(jsonPath("$.doseAlarmEnabled").value(true))
                    .andExpect(jsonPath("$.medicationReminderEnabled").value(true))
                    .andExpect(jsonPath("$.showMedicationName").value(false))
                    .andExpect(jsonPath("$.diaryReminderEnabled").value(false))
                    .andExpect(jsonPath("$.diaryReminderTime").value("21:00:00"))
                    .andExpect(jsonPath("$.symptomReminderEnabled").value(false))
                    .andExpect(jsonPath("$.symptomReminderTime").value("20:00:00"))
                    .andExpect(jsonPath("$.sleepReminderEnabled").value(false))
                    .andExpect(jsonPath("$.sleepReminderTime").value("09:00:00"))
                    .andExpect(jsonPath("$.updatedAt").isEmpty())
                    .andExpect(jsonPath("$.pushEnabled").doesNotExist())
                    .andExpect(jsonPath("$.medicationReminderMinutesBefore").doesNotExist())
                    .andExpect(jsonPath("$.quietHoursEnabled").doesNotExist());
        }

        @Test
        @DisplayName("인증 없이 조회하면 401")
        void requiresAuthentication() throws Exception {
            mockMvc.perform(get("/notification/settings"))
                    .andExpect(status().isUnauthorized());
        }
    }

    @Nested
    @DisplayName("시나리오 2: 부분 수정")
    class PartialUpdate {

        @Test
        @DisplayName("시간 피커 [확인] 한 번 = 켜기 + 시각 저장, 보낸 항목만 바뀐다")
        void turnOnWithTime() throws Exception {
            loginAsTestMember();

            mockMvc.perform(put("/notification/settings")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"symptomReminderEnabled": true, "symptomReminderTime": "19:30"}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.symptomReminderEnabled").value(true))
                    .andExpect(jsonPath("$.symptomReminderTime").value("19:30:00"))
                    .andExpect(jsonPath("$.doseAlarmEnabled").value(true))
                    .andExpect(jsonPath("$.medicationReminderEnabled").value(true))
                    .andExpect(jsonPath("$.diaryReminderEnabled").value(false))
                    .andExpect(jsonPath("$.diaryReminderTime").value("21:00:00"))
                    .andExpect(jsonPath("$.sleepReminderTime").value("09:00:00"))
                    .andExpect(jsonPath("$.updatedAt").isNotEmpty());
        }

        @Test
        @DisplayName("끄면 시각은 남아 다시 켤 때 이전 시각으로 열 수 있다")
        void turnOffKeepsTime() throws Exception {
            loginAsTestMember();
            putSettings("""
                    {"diaryReminderEnabled": true, "diaryReminderTime": "22:15"}
                    """);

            mockMvc.perform(put("/notification/settings")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"diaryReminderEnabled": false}
                                    """))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.diaryReminderEnabled").value(false))
                    .andExpect(jsonPath("$.diaryReminderTime").value("22:15:00"));
        }

        @Test
        @DisplayName("시각 형식이 틀리면 400")
        void invalidTime() throws Exception {
            loginAsTestMember();

            mockMvc.perform(put("/notification/settings")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"sleepReminderTime": "7시"}
                                    """))
                    .andExpect(status().isBadRequest());
        }
    }

    @Nested
    @DisplayName("시나리오 3: 기기 간 동기화 (실제 요청처럼 트랜잭션 없이)")
    class SyncAcrossDevices {

        // BaseE2ETest 는 테스트 전체를 트랜잭션으로 감싼다. 여기서는 꺼서 요청마다 커밋되는 운영과 같게
        // (조회 시 기본값 저장이 실제 쓰기 트랜잭션에서 커밋되는지, 다른 로그인 세션에서 같은 값이 보이는지) 확인한다.

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("한 기기에서 바꾼 설정을 다른 기기(다른 로그인)에서 그대로 읽는다")
        void otherDeviceReadsSameSettings() throws Exception {
            // 기기 A: 첫 조회(기본값 저장) → 수정
            loginAsTestMember();
            mockMvc.perform(get("/notification/settings").header("Authorization", bearerToken()))
                    .andExpect(status().isOk());
            putSettings("""
                    {"doseAlarmEnabled": false, "medicationReminderEnabled": false, "showMedicationName": true,
                     "sleepReminderEnabled": true, "sleepReminderTime": "07:05"}
                    """);

            // 기기 B: 새로 로그인해서 조회
            loginAsTestMember();
            mockMvc.perform(get("/notification/settings").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.doseAlarmEnabled").value(false))
                    .andExpect(jsonPath("$.medicationReminderEnabled").value(false))
                    .andExpect(jsonPath("$.showMedicationName").value(true))
                    .andExpect(jsonPath("$.sleepReminderEnabled").value(true))
                    .andExpect(jsonPath("$.sleepReminderTime").value("07:05:00"))
                    .andExpect(jsonPath("$.diaryReminderEnabled").value(false))
                    .andExpect(jsonPath("$.symptomReminderEnabled").value(false));
        }
    }

    @Nested
    @DisplayName("시나리오 4: 제거된 서버 푸시 API")
    class RemovedPushEndpoints {

        @Test
        @DisplayName("FCM 토큰 등록·기기 목록 API 는 더 이상 없다 (404)")
        void fcmEndpointsAreGone() throws Exception {
            loginAsTestMember();

            mockMvc.perform(post("/notification/token")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"token": "fcm-token", "deviceType": "IOS"}
                                    """))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/notification/devices").header("Authorization", bearerToken()))
                    .andExpect(status().isNotFound());
        }
    }
}
