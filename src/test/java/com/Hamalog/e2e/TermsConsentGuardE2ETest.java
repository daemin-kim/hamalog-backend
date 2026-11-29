package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 약관 미동의 회원의 건강 기록 쓰기 차단 E2E (gaps G3) — 실제 요청처럼 테스트 트랜잭션 없이
 */
@DisplayName("E2E: 약관 미동의 회원은 건강 기록을 저장할 수 없다")
class TermsConsentGuardE2ETest extends BaseE2ETest {

    @Override
    protected boolean testMemberAgreesToTerms() {
        return false;
    }

    private ResultActions writeMoodDiary() throws Exception {
        return mockMvc.perform(post("/mood-diary")
                .header("Authorization", bearerToken())
                .contentType(MediaType.APPLICATION_JSON)
                .content(String.format("""
                    {"memberId": %d, "diaryDate": "%s", "moodType": "HAPPY", "diaryType": "MOOD_ONLY"}
                    """, testMember.getMemberId(), LocalDate.now())));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("쓰기는 403 TERMS_CONSENT_REQUIRED(표준 오류 형식), 조회·프로필·약관·로그아웃은 된다, 동의하면 바로 저장된다")
    void blocksWritesUntilTermsAgreed() throws Exception {
        loginAsTestMember();

        writeMoodDiary()
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TERMS_CONSENT_REQUIRED"))
                .andExpect(jsonPath("$.message").value("약관에 동의한 뒤 건강 기록을 저장할 수 있어요."))
                .andExpect(jsonPath("$.path").value("/mood-diary"))
                .andExpect(jsonPath("$.timestamp").exists());
        mockMvc.perform(post("/sleep-record")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("{\"sleepAt\":\"%sT23:00:00\",\"wakeAt\":\"%sT07:00:00\"}",
                                LocalDate.now().minusDays(1), LocalDate.now())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TERMS_CONSENT_REQUIRED"));
        String schedule = String.format("""
            {"memberId": %d, "name": "비타민", "startOfAd": "%s", "prescriptionDays": 30, "perDay": 1, "alarmType": "SOUND"}
            """, testMember.getMemberId(), LocalDate.now());
        mockMvc.perform(multipart("/medication-schedule")
                        .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, schedule.getBytes()))
                        .header("Authorization", bearerToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TERMS_CONSENT_REQUIRED"));
        mockMvc.perform(post("/medication-group")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"정신과 약\"}"))
                .andExpect(status().isForbidden());

        // 내 (빈) 기록 조회·프로필은 된다
        mockMvc.perform(get("/medication-schedule/list/{id}", testMember.getMemberId()).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(0));
        mockMvc.perform(get("/mood-diary/list/{id}", testMember.getMemberId()).header("Authorization", bearerToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/medication-group").header("Authorization", bearerToken()))
                .andExpect(status().isOk());
        mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.termsConsentRequired").value(true));
        mockMvc.perform(put("/notification/settings")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"diaryReminderEnabled\": true}"))
                .andExpect(status().isOk());

        // 약관 동의 → 커밋 직후부터 저장된다
        mockMvc.perform(post("/member/terms")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"required\":{\"ageOver14\":true,\"termsOfService\":true,\"privacyPolicy\":true, \"sensitiveInfo\": true},\"version\":\"v2\"}"))
                .andExpect(status().isOk());
        writeMoodDiary().andExpect(status().isCreated());

        mockMvc.perform(post("/auth/logout").header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[{index}] POST {0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/mood-diar%79", "/%6Dood-diary", "/mood%2Ddiary"})
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("인코딩한 경로로도 쓰기 차단을 빠져나가지 못한다 (예전엔 POST /mood-diar%79 가 201 로 저장됐다)")
    void encodedPathIsStillBlocked(String encodedPath) throws Exception {
        loginAsTestMember();

        mockMvc.perform(post(java.net.URI.create(encodedPath))
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                            {"memberId": %d, "diaryDate": "%s", "moodType": "HAPPY", "diaryType": "MOOD_ONLY"}
                            """, testMember.getMemberId(), LocalDate.now())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("TERMS_CONSENT_REQUIRED"));
        mockMvc.perform(get("/mood-diary/list/{id}", testMember.getMemberId()).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalCount").value(0));
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "[{index}] POST {0}")
    @org.junit.jupiter.params.provider.ValueSource(strings = {"/mood-diary%2F", "/x/%2E%2E/mood-diary", "/mood-diary%252F1"})
    @DisplayName("인코딩한 구분자·점·이중 인코딩 경로는 400 으로 거절한다")
    void ambiguousEncodedPathRejected(String encodedPath) throws Exception {
        loginAsTestMember();

        mockMvc.perform(post(java.net.URI.create(encodedPath))
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    @DisplayName("미동의 회원도 로그아웃은 된다")
    void logoutWorksWithoutConsent() throws Exception {
        loginAsTestMember();
        mockMvc.perform(post("/auth/logout").header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
    }
}
