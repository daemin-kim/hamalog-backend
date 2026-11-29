package com.Hamalog.e2e;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 입력 한도 (UX 확정 design/final/04, 한글 기준) - 한도까지는 저장되고, 넘으면 400 INVALID_INPUT + 한도 메시지.
 *
 * <p>자유 일기 1,500자 · 템플릿 답 문항당 500자 · 증상 직접 입력 20자 · 약 메모 200자 · 그룹 설명 100자.
 * 일기 본문은 암호화돼 길어지므로(한글 500자 → 2,040자) 한도까지 저장돼야 하고(V22),
 * 컬럼 길이 초과가 409 로 보이던 회귀도 막는다. mysqlE2eTest 가 같은 테스트를 MySQL 에서도 돌린다.
 */
@DisplayName("E2E: 입력 한도 (한글 최대 길이 저장 · 초과 400)")
class InputLimitE2ETest extends RecordE2ESupport {

    @Nested
    @DisplayName("마음 일기")
    class MoodDiary {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("한도까지 쓴 템플릿 일기를 자유 일기(1,500자)로, 다시 템플릿(500자 × 4)으로 수정해도 200 이고 그대로 읽힌다")
        void updateAtMaxLength() throws Exception {
            loginAsTestMember();
            String answer = "답".repeat(500);
            long diaryId = createTemplateDiary(TODAY.minusDays(5), answer);

            String content = "일기".repeat(750);
            mockMvc.perform(put("/mood-diary/{id}", diaryId)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("moodType", "PEACEFUL", "diaryType", "FREE_FORM", "freeContent", content))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.freeContent").value(content));

            String changed = "변".repeat(500);
            mockMvc.perform(put("/mood-diary/{id}", diaryId)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(templateBody(changed))))
                    .andExpect(status().isOk());
            mockMvc.perform(get("/mood-diary/{id}", diaryId).header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.templateAnswer1").value(changed))
                    .andExpect(jsonPath("$.templateAnswer4").value(changed));
        }

        @Test
        @DisplayName("템플릿 답 501자는 400 INVALID_INPUT + '문항당 500자' (409 아님)")
        void templateAnswerOverLimit() throws Exception {
            loginAsTestMember();
            Map<String, Object> body = templateBody("가".repeat(501));
            body.put("memberId", testMember.getMemberId());
            body.put("diaryDate", TODAY.minusDays(6).toString());

            mockMvc.perform(post("/mood-diary")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(body)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.violations.templateAnswer1").value(containsString("500자")));
        }

        @Test
        @DisplayName("자유 일기 1,501자는 400 INVALID_INPUT + '1,500자'")
        void freeContentOverLimit() throws Exception {
            loginAsTestMember();
            mockMvc.perform(post("/mood-diary")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("memberId", testMember.getMemberId(),
                                    "diaryDate", TODAY.minusDays(7).toString(), "moodType", "SAD",
                                    "diaryType", "FREE_FORM", "freeContent", "가".repeat(1501)))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.freeContent").value(containsString("1,500자")));
        }

        private long createTemplateDiary(java.time.LocalDate date, String answer) throws Exception {
            Map<String, Object> body = templateBody(answer);
            body.put("memberId", testMember.getMemberId());
            body.put("diaryDate", date.toString());
            String response = mockMvc.perform(post("/mood-diary")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(body)))
                    .andExpect(status().isCreated())
                    .andReturn().getResponse().getContentAsString();
            return objectMapper.readTree(response).get("moodDiaryId").asLong();
        }

        private Map<String, Object> templateBody(String answer) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("moodType", "SAD");
            body.put("diaryType", "TEMPLATE");
            body.put("templateAnswer1", answer);
            body.put("templateAnswer2", answer);
            body.put("templateAnswer3", answer);
            body.put("templateAnswer4", answer);
            return body;
        }
    }

    @Nested
    @DisplayName("약 메모 200자")
    class MedicationMemo {

        @Test
        @DisplayName("한글 200자는 201, 201자는 400 + '200자'")
        void memoLimit() throws Exception {
            loginAsTestMember();
            mockMvc.perform(createSchedule("가".repeat(200))).andExpect(status().isCreated())
                    .andExpect(jsonPath("$.memo").value("가".repeat(200)));
            mockMvc.perform(createSchedule("가".repeat(201)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_INPUT"))
                    .andExpect(jsonPath("$.violations.memo").value(containsString("200자")));
        }

        private org.springframework.test.web.servlet.RequestBuilder createSchedule(String memo) throws Exception {
            String data = json(Map.of("memberId", testMember.getMemberId(), "name", "혈압약", "memo", memo,
                    "startOfAd", TODAY.toString(), "prescriptionDays", 7, "perDay", 1, "alarmType", "SOUND"));
            return multipart("/medication-schedule")
                    .file(new MockMultipartFile("data", "", MediaType.APPLICATION_JSON_VALUE, data.getBytes()))
                    .header("Authorization", bearerToken());
        }
    }

    @Nested
    @DisplayName("그룹 설명 100자 · 증상 직접 입력 20자")
    class GroupAndSymptom {

        @Test
        @DisplayName("그룹 설명 한글 100자는 201, 101자는 400 + '100자' (수정도 같은 한도)")
        void groupDescriptionLimit() throws Exception {
            loginAsTestMember();
            String created = mockMvc.perform(post("/medication-group")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("name", "영양제", "description", "설".repeat(100)))))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.description").value("설".repeat(100)))
                    .andReturn().getResponse().getContentAsString();
            long groupId = objectMapper.readTree(created).get("groupId").asLong();

            mockMvc.perform(post("/medication-group")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("name", "처방약", "description", "설".repeat(101)))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.description").value(containsString("100자")));
            mockMvc.perform(put("/medication-group/{id}", groupId)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("description", "설".repeat(101)))))
                    .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("증상 직접 입력 한글 20자는 저장, 21자는 400 + '20자'")
        void customSymptomLimit() throws Exception {
            loginAsTestMember();
            mockMvc.perform(post("/side-effect/custom")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("name", "증".repeat(20)))))
                    .andExpect(status().isCreated());
            mockMvc.perform(post("/side-effect/custom")
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json(Map.of("name", "증".repeat(21)))))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.name").value(containsString("20자")));
        }
    }

    private String json(Object body) throws Exception {
        return objectMapper.writeValueAsString(body);
    }
}
