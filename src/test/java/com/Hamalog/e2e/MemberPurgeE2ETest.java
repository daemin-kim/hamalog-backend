package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.config.TestClockConfig;
import com.Hamalog.service.auth.MemberDeletionSchedulerService;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 회원 최종 삭제 E2E — 로그인한 적 있고 모든 도메인에 데이터가 있는 회원도 지워진다.
 *
 * <p>예전에는 refresh_tokens·login_history·medication_time 등이 먼저 지워지지 않아 FK 오류로 삭제가 실패했다
 * (H2 엔티티 DDL·ddl-auto 운영 DB 는 FK 에 ON DELETE CASCADE 가 없다).
 */
@DisplayName("E2E: 회원 최종 삭제 (탈퇴 유예 후)")
class MemberPurgeE2ETest extends BaseE2ETest {

    /** 회원을 참조하는 테이블 → 회원 ID 를 찾는 조건 */
    private static final Map<String, String> MEMBER_TABLES = new LinkedHashMap<>();

    static {
        MEMBER_TABLES.put("refresh_tokens", "member_id = ?");
        MEMBER_TABLES.put("login_history", "member_id = ?");
        MEMBER_TABLES.put("member_consent", "member_id = ?");
        MEMBER_TABLES.put("notification_settings", "member_id = ?");
        MEMBER_TABLES.put("fcm_device_token", "member_id = ?");
        MEMBER_TABLES.put("mood_diary", "member_id = ?");
        MEMBER_TABLES.put("sleep_record", "member_id = ?");
        MEMBER_TABLES.put("side_effect", "member_id = ?");
        MEMBER_TABLES.put("side_effect_record", "member_id = ?");
        MEMBER_TABLES.put("side_effect_recent_hide", "member_id = ?");
        MEMBER_TABLES.put("medication_schedule", "member_id = ?");
        MEMBER_TABLES.put("medication_schedule_group", "member_id = ?");
        MEMBER_TABLES.put("medication_time",
                "medication_schedule_id IN (SELECT medication_schedule_id FROM medication_schedule WHERE member_id = ?)");
        MEMBER_TABLES.put("medication_record",
                "medication_schedule_id IN (SELECT medication_schedule_id FROM medication_schedule WHERE member_id = ?)");
        MEMBER_TABLES.put("medication_schedule_medication_schedule_group",
                "medication_schedule_group_id IN (SELECT medication_schedule_group_id FROM medication_schedule_group WHERE member_id = ?)");
        MEMBER_TABLES.put("member_wallet", "member_id = ?");
        MEMBER_TABLES.put("coin_ledger", "member_id = ?");
        MEMBER_TABLES.put("mission_completion", "member_id = ?");
    }

    @Autowired
    private MemberDeletionSchedulerService memberDeletionSchedulerService;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private JsonNode json(String body) throws Exception {
        return objectMapper.readTree(body);
    }

    private String perform(org.springframework.test.web.servlet.RequestBuilder request, int expectedStatus) throws Exception {
        return mockMvc.perform(request)
                .andExpect(status().is(expectedStatus))
                .andReturn().getResponse().getContentAsString();
    }

    private int count(String table, Long memberId) {
        Integer rows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM " + table + " WHERE " + MEMBER_TABLES.get(table), Integer.class, memberId);
        return rows == null ? 0 : rows;
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("로그인(여러 기기·실패 기록)하고 복약·그룹·증상·수면·일기·알림·하마씨 데이터가 있는 회원을 끝까지 지운다")
    void purgeLoggedInMemberWithDataEverywhere() throws Exception {
        Long memberId = testMember.getMemberId();
        LocalDate today = TestClockConfig.NOW.toLocalDate();

        // 로그인 세션 2개 + refresh 로테이션 + 실패 기록
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"loginId\":\"" + testLoginId + "\",\"password\":\"Wrong1234!\"}"))
                .andExpect(status().isUnauthorized());
        String refreshToken = login(testLoginId, TEST_PASSWORD).refreshToken();
        loginAsTestMember();
        perform(post("/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + refreshToken + "\"}"), 200);

        // 복약: 스케줄 + 복용 시각 + 회차 기록 + 그룹 연결
        String scheduleData = String.format("""
            {"memberId": %d, "name": "혈압약", "startOfAd": "%s", "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
            """, memberId, today);
        long scheduleId = json(perform(multipart("/medication-schedule")
                .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, scheduleData.getBytes()))
                .header("Authorization", bearerToken()), 201)).get("medicationScheduleId").asLong();
        long timeId = json(perform(post("/medication-schedule/{id}/times", scheduleId)
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"takeTime\": \"08:00\"}"), 201)).get("medicationTimeId").asLong();
        perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, today)
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"TAKEN\"}"), 200);
        long groupId = json(perform(post("/medication-group")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"병원 처방약\",\"scheduleIds\":[" + scheduleId + "]}"), 201)).get("groupId").asLong();
        assertThat(groupId).isPositive();

        // 증상: 직접 입력 증상 + 기록(약 연결) + 최근 숨김
        long customId = json(perform(post("/side-effect/custom")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"손떨림\"}"), 201)).get("sideEffectId").asLong();
        perform(post("/side-effect/record")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"linkedMedicationScheduleId\":" + scheduleId
                        + ",\"sideEffects\":[{\"sideEffectId\":" + customId + ",\"degree\":2}]}"), 201);
        perform(delete("/side-effect/recent/{id}", customId).header("Authorization", bearerToken()), 204);

        // 수면·마음 일기 (하마씨 미션 보상 → 지갑·코인 내역)
        perform(post("/sleep-record")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{\"sleepAt\":\"%sT23:00:00\",\"wakeAt\":\"%sT07:00:00\"}", today.minusDays(1), today)), 201);
        perform(post("/mood-diary")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("{\"memberId\": %d, \"diaryDate\": \"%s\", \"moodType\": \"HAPPY\", \"diaryType\": \"MOOD_ONLY\"}",
                        memberId, today)), 201);
        perform(get("/hama").header("Authorization", bearerToken()), 200);

        // 알림 설정 + 알림 기기
        perform(put("/notification/settings")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pushEnabled\": true}"), 200);
        mockMvc.perform(post("/notification/token")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"token\":\"fcm-" + memberId + "\",\"deviceType\":\"IOS\",\"deviceName\":\"iPhone\"}"))
                .andExpect(status().is2xxSuccessful());

        // 데이터가 실제로 모든 테이블에 있다
        for (String table : new String[] {"refresh_tokens", "login_history", "member_consent", "notification_settings",
                "fcm_device_token", "mood_diary", "sleep_record", "side_effect", "side_effect_record",
                "side_effect_recent_hide", "medication_schedule", "medication_time", "medication_record",
                "medication_schedule_group", "medication_schedule_medication_schedule_group", "member_wallet",
                "coin_ledger"}) {
            assertThat(count(table, memberId)).as(table).isPositive();
        }

        // 탈퇴 접수 → 유예 기간이 지난 것으로 → 스케줄러
        perform(delete("/auth/account").header("Authorization", bearerToken()), 200);
        jdbcTemplate.update("UPDATE member SET deletion_due_at = ? WHERE member_id = ?",
                LocalDateTime.now().minusMinutes(1), memberId);

        memberDeletionSchedulerService.purgeScheduledMembers();

        assertThat(memberRepository.findById(memberId)).isEmpty();
        MEMBER_TABLES.keySet().forEach(table -> assertThat(count(table, memberId)).as(table).isZero());
    }
}
