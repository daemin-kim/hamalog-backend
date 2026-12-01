package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.Base64;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

/**
 * 요청 형식 오류의 HTTP 상태·코드 (실제 MVC 경로)
 *
 * 회귀: @ValidImage 위반(HandlerMethodValidationException) 이 500 + CRITICAL 알림이었고,
 * JSON 파싱 오류 메시지에 Jackson 내부 메시지(클래스 이름·enum 값 목록)가 그대로 나갔다.
 */
@DisplayName("E2E: 요청 오류 응답 (상태·코드·메시지)")
class ErrorMappingE2ETest extends RecordE2ESupport {

    private static final byte[] PNG = Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mNkYPhfDwAChwGA60e6kgAAAABJRU5ErkJggg==");

    @Nested
    @DisplayName("사진 업로드 (@ValidImage)")
    class ImageUpload {

        @Test
        @DisplayName("이미지가 아닌 파일은 400 INVALID_FILE_TYPE (예전 500)")
        void notAnImage() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY, 7, "혈압약");

            mockMvc.perform(imagePut(scheduleId, new MockMultipartFile("image", "memo.txt", "text/plain",
                            "hello".getBytes())))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_FILE_TYPE"))
                    .andExpect(jsonPath("$.violations.image").exists());
        }

        @Test
        @DisplayName("Content-Type 과 파일 내용이 다르면 400 INVALID_FILE_TYPE")
        void headerMismatch() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY, 7, "혈압약");

            mockMvc.perform(imagePut(scheduleId, new MockMultipartFile("image", "pill.jpg", "image/jpeg", PNG)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("INVALID_FILE_TYPE"));
        }

        @Test
        @DisplayName("5MB 를 넘으면 413 FILE_SIZE_EXCEEDED")
        void tooLarge() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY, 7, "혈압약");
            byte[] big = Arrays.copyOf(PNG, 5 * 1024 * 1024 + 1);

            mockMvc.perform(imagePut(scheduleId, new MockMultipartFile("image", "pill.png", "image/png", big)))
                    .andExpect(status().isContentTooLarge())
                    .andExpect(jsonPath("$.code").value("FILE_SIZE_EXCEEDED"));
        }

        private org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder imagePut(
                long scheduleId, MockMultipartFile file) {
            var builder = multipart(HttpMethod.PUT, "/medication-schedule/{id}/image", scheduleId).file(file);
            builder.header("Authorization", bearerToken());
            return builder;
        }
    }

    @Nested
    @DisplayName("JSON 본문 오류")
    class JsonBody {

        @Test
        @DisplayName("enum 값이 틀리면 400 MESSAGE_NOT_READABLE, 필드 이름만 알려 주고 클래스 이름·허용 값 목록은 숨긴다")
        void invalidEnum() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY, 7, "혈압약");
            long timeId = addTime(scheduleId, "08:00");

            String body = mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, TODAY)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"EATEN\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MESSAGE_NOT_READABLE"))
                    .andExpect(jsonPath("$.violations.status").exists())
                    .andReturn().getResponse().getContentAsString();

            assertThat(body).contains("'status'")
                    .doesNotContain("DoseRecordRequest", "com.Hamalog", "TAKEN", "SKIPPED", "Cannot deserialize");
        }

        @Test
        @DisplayName("JSON 문법 오류는 400, 파서 내부 메시지 없음")
        void malformedJson() throws Exception {
            loginAsTestMember();
            long scheduleId = createSchedule(TODAY, 7, "혈압약");
            long timeId = addTime(scheduleId, "08:00");

            String body = mockMvc.perform(put("/medication-doses/{s}/{t}/{d}", scheduleId, timeId, TODAY)
                            .header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\": TAKEN"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("MESSAGE_NOT_READABLE"))
                    .andReturn().getResponse().getContentAsString();

            assertThat(body).contains("JSON").doesNotContain("Unrecognized token", "line:");
        }
    }
}
