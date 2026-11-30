package com.Hamalog.e2e;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 마음 일기 E2E 통합 테스트
 */
@DisplayName("E2E: 마음 일기 시나리오")
class MoodDiaryE2ETest extends BaseE2ETest {

    @Nested
    @DisplayName("시나리오 1: 마음 일기 CRUD")
    class MoodDiaryCRUD {

        @Test
        @DisplayName("자유 형식 일기 작성 후 조회")
        void createAndGetDiary() throws Exception {
            // Given: 로그인
            loginAsTestMember();

            // When: 자유 형식 일기 생성 (JSON 직접 구성)
            String createJson = String.format("""
                {
                    "diaryDate": "%s",
                    "moodType": "HAPPY",
                    "diaryType": "FREE_FORM",
                    "freeContent": "오늘은 정말 좋은 하루였다!"
                }
                """, com.Hamalog.config.TestClockConfig.NOW.toLocalDate().toString());

            mockMvc.perform(post("/mood-diary")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createJson))
                .andDo(print())
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.moodDiaryId").exists());
        }
    }

    @Nested
    @DisplayName("시나리오 2: 최대 길이 한글 본문 (암호화하면 컬럼 길이를 넘던 회귀, V22)")
    class MaxLengthKoreanContent {

        // 암호문 = Base64(IV 12 + UTF-8 본문 + 태그 16). 한글 500자 → 2,040자, 1,500자 → 6,040자라
        // 예전 VARCHAR(500)/(1500) 에서는 한글 약 115자/365자부터 500 에러였다.

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("템플릿 답변 4개를 한글 500자씩 써도 저장되고 그대로 읽힌다")
        void templateAnswersAt500KoreanChars() throws Exception {
            loginAsTestMember();
            String answer = "가".repeat(499) + "힣";
            String createJson = objectMapper.writeValueAsString(java.util.Map.of(
                    "diaryDate", com.Hamalog.config.TestClockConfig.NOW.toLocalDate().minusDays(3).toString(),
                    "moodType", "SAD",
                    "diaryType", "TEMPLATE",
                    "templateAnswer1", answer,
                    "templateAnswer2", answer,
                    "templateAnswer3", answer,
                    "templateAnswer4", answer));

            String body = mockMvc.perform(post("/mood-diary")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long diaryId = objectMapper.readTree(body).get("moodDiaryId").asLong();

            mockMvc.perform(get("/mood-diary/{id}", diaryId).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.templateAnswer1").value(answer))
                .andExpect(jsonPath("$.templateAnswer4").value(answer));
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("자유 형식 본문을 한글 1500자로 써도 저장되고 그대로 읽힌다")
        void freeContentAt1500KoreanChars() throws Exception {
            loginAsTestMember();
            String content = "마음".repeat(750);
            String createJson = objectMapper.writeValueAsString(java.util.Map.of(
                    "diaryDate", com.Hamalog.config.TestClockConfig.NOW.toLocalDate().minusDays(4).toString(),
                    "moodType", "PEACEFUL",
                    "diaryType", "FREE_FORM",
                    "freeContent", content));

            String body = mockMvc.perform(post("/mood-diary")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            long diaryId = objectMapper.readTree(body).get("moodDiaryId").asLong();

            mockMvc.perform(get("/mood-diary/{id}", diaryId).header("Authorization", bearerToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.freeContent").value(content));
        }
    }

    @Test
    @DisplayName("일기 검색 API 는 제거됨 → 404 (암호화된 본문은 서버에서 검색할 수 없어 항상 빈 결과였다)")
    void searchEndpointRemoved() throws Exception {
        loginAsTestMember();

        mockMvc.perform(get("/mood-diary/search/{id}", testMember.getMemberId())
                .param("keyword", "행복")
                .header("Authorization", bearerToken()))
            .andExpect(status().isNotFound());
    }

    @Nested
    @DisplayName("시나리오 3: ID 기반 조회·삭제 소유권 (실제 요청처럼 트랜잭션 없이)")
    class OwnershipWithoutTestTransaction {

        // BaseE2ETest 는 테스트 전체를 트랜잭션으로 감싸 지연 로딩이 항상 성공한다.
        // 운영(open-in-view=false)에서는 소유권 검증이 트랜잭션 밖에서 돌기 때문에 여기서는 꺼서 재현한다.

        private long createDiary() throws Exception {
            String createJson = String.format("""
                {
                    "diaryDate": "%s",
                    "moodType": "PEACEFUL",
                    "diaryType": "FREE_FORM",
                    "freeContent": "소유권 검증 회귀 테스트"
                }
                """, com.Hamalog.config.TestClockConfig.NOW.toLocalDate().toString());
            String body = mockMvc.perform(post("/mood-diary")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(createJson))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
            return objectMapper.readTree(body).get("moodDiaryId").asLong();
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("본인 일기는 ID 로 조회·삭제할 수 있다")
        void ownerCanReadAndDelete() throws Exception {
            loginAsTestMember();
            long diaryId = createDiary();

            mockMvc.perform(get("/mood-diary/{id}", diaryId).header("Authorization", bearerToken()))
                .andExpect(status().isOk());
            mockMvc.perform(delete("/mood-diary/{id}", diaryId).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("다른 회원의 일기는 404")
        void otherMemberIsForbidden() throws Exception {
            loginAsTestMember();
            long diaryId = createDiary();

            String otherLoginId = "other" + java.util.UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            createTestMember(otherLoginId, TEST_PASSWORD, "다른유저");
            login(otherLoginId, TEST_PASSWORD);

            mockMvc.perform(get("/mood-diary/{id}", diaryId).header("Authorization", bearerToken()))
                .andExpect(status().isNotFound());
        }
    }

    @Nested
    @DisplayName("시나리오 4: 기분만 기록 (오늘은 간단히)")
    class MoodOnly {

        @Test
        @DisplayName("본문 없이 기분만으로 일기를 저장한다")
        void createMoodOnlyDiary() throws Exception {
            loginAsTestMember();
            String json = String.format("""
                {"diaryDate": "%s", "moodType": "SAD", "diaryType": "MOOD_ONLY"}
                """, com.Hamalog.config.TestClockConfig.NOW.toLocalDate());

            mockMvc.perform(post("/mood-diary")
                    .header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(json))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.diaryType").value("MOOD_ONLY"))
                .andExpect(jsonPath("$.moodType").value("SAD"));
        }
    }

    @Nested
    @DisplayName("시나리오 2: 인증 필요")
    class AuthRequired {

        @Test
        @DisplayName("인증 없이 일기 조회 시 401 반환")
        void accessWithoutAuth() throws Exception {
            mockMvc.perform(get("/mood-diary"))
                .andExpect(status().isUnauthorized());
        }
    }

    @org.junit.jupiter.api.Test
    @DisplayName("미래 날짜(04:00 기준 오늘 뒤) 일기는 400 INVALID_INPUT + violations.diaryDate")
    void futureDiaryDateRejected() throws Exception {
        loginAsTestMember();
        mockMvc.perform(post("/mood-diary")
                        .header("Authorization", bearerToken())
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(String.format("{\"diaryDate\":\"%s\",\"moodType\":\"HAPPY\",\"diaryType\":\"MOOD_ONLY\"}",
                                com.Hamalog.config.TestClockConfig.NOW.toLocalDate().plusDays(1))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                .andExpect(jsonPath("$.violations.diaryDate").value("오늘 이후 날짜에는 일기를 쓸 수 없어요."));
    }
}
