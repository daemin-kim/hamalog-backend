package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * JSON 주고받는 모양 고정 (Spring Boot 4 · Jackson 3 전환 전후로 같아야 한다)
 *
 * <p>Jackson 을 직접 쓰지 않고 응답 문자열 그대로 비교한다 - 전환 때 이 테스트는 고치지 않는다.
 * <ul>
 *   <li>에러 응답 키 순서: 필터(SecurityErrorResponseWriter) 401 과 컨트롤러(GlobalExceptionHandler) 400 이 같은 순서.
 *       Jackson 3 은 기본이 알파벳순 정렬이다</li>
 *   <li>선택 약관 boolean 에 null 을 보내거나 빠뜨리면 false (Jackson 3 기본값은 null → 400)</li>
 *   <li>모르는 필드는 무시, 날짜는 ISO 문자열</li>
 * </ul>
 */
@DisplayName("E2E: JSON 형식 고정 (에러 응답 키 순서·null·날짜)")
class WireFormatE2ETest extends BaseE2ETest {

    private static final String TIMESTAMP = "\"\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?\"";
    private static final String TRACE_ID = "(null|\"[^\"]*\")";

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    @Test
    @DisplayName("필터 단계 401: code·message·path·violations(null)·timestamp·traceId 순서, details 는 빠진다")
    void filterUnauthorizedKeyOrder() throws Exception {
        String json = body(mockMvc.perform(get("/member/profile"))
                .andExpect(status().isUnauthorized()));

        assertThat(json).matches("\\{\"code\":\"UNAUTHORIZED\",\"message\":\"인증이 필요합니다\\.\","
                + "\"path\":\"/member/profile\",\"violations\":null,\"timestamp\":" + TIMESTAMP
                + ",\"traceId\":" + TRACE_ID + "}");
    }

    @Test
    @DisplayName("컨트롤러 400: 필터와 같은 키 순서, violations 는 필드 → 메시지")
    void controllerBadRequestKeyOrder() throws Exception {
        String json = body(mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content("""
                        {"loginId":"wire@hamalog.com","password":"password123","name":"하마","nickName":"하마",
                         "phoneNumber":"01055556666","birth":"1995-05-05",
                         "agreements":{"required":{"ageOver14":true,"termsOfService":true,"privacyPolicy":true,
                         "sensitiveInfo":true},"version":"v2"}}
                        """))
                .andExpect(status().isBadRequest()));

        assertThat(json).matches("\\{\"code\":\"INVALID_INPUT\",\"message\":\"[^\"]+\",\"path\":\"/auth/signup\","
                + "\"violations\":\\{\"password\":\"비밀번호는 영문, 숫자, 특수문자를 섞어 8~20자로 입력해 주세요\\.\"},"
                + "\"timestamp\":" + TIMESTAMP + ",\"traceId\":" + TRACE_ID + "}");
    }

    @Test
    @DisplayName("JSON 값 형식 오류는 400, 어느 필드인지 경로로 알려 준다 (Jackson 내부 메시지 없음)")
    void invalidFieldFormatNamesField() throws Exception {
        mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content("""
                        {"loginId":"wire@hamalog.com","password":"Hamalog123!","name":"하마","nickName":"하마",
                         "phoneNumber":"01055556666","birth":"1995-13-45",
                         "agreements":{"required":{"ageOver14":true},"version":"v2"}}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MESSAGE_NOT_READABLE"))
                .andExpect(jsonPath("$.message").value("'birth' 값의 형식이 올바르지 않습니다."))
                .andExpect(jsonPath("$.violations.birth").value("형식이 올바르지 않습니다."));

        mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content("""
                        {"loginId":"wire@hamalog.com","agreements":{"required":{"ageOver14":"네"}}}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.violations['agreements.required.ageOver14']").value("형식이 올바르지 않습니다."));
    }

    @Test
    @DisplayName("JSON 이 깨졌으면 400 '올바른 JSON 형식이 아닙니다'")
    void malformedJson() throws Exception {
        mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content("{\"loginId\": "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MESSAGE_NOT_READABLE"))
                .andExpect(jsonPath("$.message").value("요청 본문이 올바른 JSON 형식이 아닙니다."))
                .andExpect(jsonPath("$.violations").isEmpty());
    }

    @Test
    @DisplayName("모르는 필드는 무시한다 (앱이 새 필드를 먼저 보내도 로그인된다). 응답 키는 record 선언 순서")
    void unknownPropertiesIgnored() throws Exception {
        String json = body(mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON).content(
                        String.format("{\"loginId\":\"%s\",\"password\":\"%s\",\"deviceName\":\"iPhone\","
                                + "\"extra\":{\"a\":[1,2]}}", testLoginId, TEST_PASSWORD)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.access_token").isNotEmpty()));

        assertThat(json).matches("\\{\"access_token\":\"[^\"]+\",\"refresh_token\":\"[^\"]+\",\"expires_in\":\\d+,"
                + "\"token_type\":\"Bearer\",\"member_id\":\\d+,\"terms_consent_required\":false,\"email_account_exists\":false}");
    }

    @Test
    @DisplayName("날짜는 ISO 문자열 (LocalDate yyyy-MM-dd, LocalDateTime 은 시간대 없이)")
    void datesAreIsoStrings() throws Exception {
        loginAsTestMember();
        String json = body(mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                .andExpect(status().isOk()));

        assertThat(json).contains("\"birth\":\"1990-01-01\"");
        assertThat(json).containsPattern("\"termsAgreedAt\":" + TIMESTAMP);
    }

    @Test
    @DisplayName("응답(UTF-8)의 이모지는 \\uD83D\\uDE00 처럼 이스케이프한다 (Jackson 2 와 같은 바이트, Jackson 3 기본값은 그대로 씀)")
    void emojiIsEscapedInUtf8Responses() throws Exception {
        loginAsTestMember();
        String json = body(mockMvc.perform(post("/mood-diary")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(String.format("""
                                {"diaryDate": "%s", "moodType": "HAPPY", "diaryType": "FREE_FORM", "freeContent": "좋음 😀"}
                                """, com.Hamalog.config.TestClockConfig.NOW.toLocalDate())))
                .andExpect(status().isCreated()));

        assertThat(json).contains("\"freeContent\":\"좋음 \\uD83D\\uDE00\"");
        assertThat(json.codePoints().filter(cp -> cp > 0xFFFF).count()).as("이스케이프하지 않은 이모지").isZero();
    }

    @Nested
    @DisplayName("선택 약관 (실제 요청처럼 트랜잭션 없이)")
    class OptionalTermsNullOrMissing {

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        @DisplayName("선택 약관 boolean 에 null 을 보내거나 빠뜨리면 미동의(false)로 가입된다")
        void nullOrMissingIsFalse() throws Exception {
            String email = "wire" + UUID.randomUUID().toString().substring(0, 8) + "@hamalog.com";
            mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON).content(String.format("""
                            {"loginId":"%s","password":"Hamalog123!","name":"하마","nickName":"하마선택",
                             "phoneNumber":"01055556667","birth":"1995-05-05",
                             "agreements":{"required":{"ageOver14":true,"termsOfService":true,"privacyPolicy":true,
                             "sensitiveInfo":true},"optional":{"nightNotification":null,"marketing":null},
                             "version":"v2"}}
                            """, email)))
                    .andExpect(status().isNoContent());

            login(email, "Hamalog123!");
            mockMvc.perform(get("/member/profile").header("Authorization", bearerToken()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.optionalConsents.nightNotification.agreed").value(false))
                    .andExpect(jsonPath("$.optionalConsents.marketing.agreed").value(false))
                    .andExpect(jsonPath("$.optionalConsents.marketingThirdParty.agreed").value(false));
        }
    }
}
