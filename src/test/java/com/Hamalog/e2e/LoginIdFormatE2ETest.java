package com.Hamalog.e2e;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.Hamalog.dto.auth.request.SignupRequest;
import com.Hamalog.dto.auth.request.TermsAgreementFixtures;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

/**
 * 로그인 ID 형식 E2E (2026-11 보안 점검)
 *
 * <p>MySQL {@code utf8mb4_unicode_ci} 는 무시 문자(U+06DE)·{@code \u00DF}={@code ss}·다른 문자 체계의 숫자·결합 라틴 글자
 * (U+0363~036F)·전각 글자까지 같은 행으로 본다. 그런 변형 ID 로 잠긴 계정에 새 실패 횟수를 받아 로그인하거나
 * ({@code gl\u06DEass…}), 소셜 내부 ID 와 같은 이메일을 먼저 가입해 그 사람의 첫 카카오 로그인을 막을 수 있었다
 * ({@code kakao_<id>@oauth2.\u0365nternal}). 이제 로그인·가입 여부 확인·가입 모두 출력 가능한 ASCII 이메일만 받는다
 * (앞뒤 공백 제거·소문자 정규화 후). 이 E2E 는 verify-mysql-migrations.sh 의 mysqlE2eTest 로 MySQL 에서도 돈다.
 */
@DisplayName("E2E: 로그인 ID 형식 (ASCII 이메일만, 소문자 정규화)")
class LoginIdFormatE2ETest extends BaseE2ETest {

    private ResultActions loginRequest(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("loginId", loginId, "password", password))));
    }

    private ResultActions checkEmail(String loginId) throws Exception {
        return mockMvc.perform(post("/auth/check-email").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("loginId", loginId))));
    }

    private ResultActions signup(String loginId) throws Exception {
        String phone = "010" + String.format("%08d", Math.floorMod(loginId.hashCode(), 100_000_000));
        SignupRequest request = new SignupRequest(loginId, "Signup123!", "가입자", "가입자", phone,
                LocalDate.of(1990, 1, 1), TermsAgreementFixtures.requiredOnly());
        return mockMvc.perform(post("/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(request)));
    }

    /** 점검에서 MySQL 이 같은 행으로 본 변형들 (테스트 회원 ID 기준으로 만든다) */
    static java.util.stream.Stream<String> collationVariants() {
        return java.util.stream.Stream.of(
                "gl\u06DEass1234@hamalog.com",          // 무시 문자 U+06DE
                "gla\u00DF1234@hamalog.com",             // \u00DF = ss
                "glass\u0661\u0662\u0663\u0664@hamalog.com", // 아라비아-인도 숫자
                "glass1234@h\u0363malog.com",            // 결합 라틴 글자 a (U+0363)
                "\uFF47lass1234@hamalog.com",            // 전각 \uFF47
                "glass1234@hamalog.com\u200B",           // 폭 없는 공백
                "glass 1234@hamalog.com",                // 가운데 공백
                "glass1234@한국.kr",                      // 한글 도메인 (punycode 로 보내야 함)
                "kakao_4242424242@oauth2.\u0365nternal"  // 결합 라틴 글자 i (U+0365) — 소셜 내부 ID 와 같은 행
        );
    }

    @Nested
    @DisplayName("ASCII 가 아닌 로그인 ID 는 400 (violations.loginId)")
    class NonAscii {

        @ParameterizedTest
        @MethodSource("com.Hamalog.e2e.LoginIdFormatE2ETest#collationVariants")
        @DisplayName("로그인·가입 여부 확인·가입 모두 같은 400")
        void rejectedEverywhere(String variant) throws Exception {
            loginRequest(variant, TEST_PASSWORD)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.loginId").exists());
            checkEmail(variant)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.loginId").exists());
            signup(variant)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.loginId").exists());
        }

        @Test
        @DisplayName("소셜 내부 ID 와 DB 에서 같은 이메일(kakao_<id>@oauth2.\u0365nternal)로는 가입할 수 없다, 정확한 예약 도메인은 계속 RESERVED_EMAIL_DOMAIN")
        void reservedSocialDomainLookalike() throws Exception {
            signup("kakao_4242424242@oauth2.\u0365nternal").andExpect(status().isBadRequest());
            checkEmail("KAKAO_4242424242@OAUTH2.INTERNAL")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value("RESERVED_EMAIL_DOMAIN"));
            assertThat(memberRepository.findByLoginId("kakao_4242424242@oauth2.internal")).isEmpty();
        }

        @Test
        @DisplayName("100자를 넘는 로그인 ID 로 가입하면 400 (예전: DB 길이 초과로 500)")
        void tooLongSignupIsBadRequest() throws Exception {
            String tooLong = "a".repeat(95) + "@hamalog.com";

            signup(tooLong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.violations.loginId").exists());
        }
    }

    @Nested
    @DisplayName("정규화")
    class Normalization {

        @Test
        @DisplayName("가입은 소문자로 저장하고, 대소문자·앞뒤 공백만 다른 ID 로 로그인·가입 여부 확인이 된다")
        void storedLowercaseAndMatchedCaseInsensitively() throws Exception {
            String mixed = "Mixed" + UUID.randomUUID().toString().substring(0, 8).toUpperCase() + "@Hamalog.COM";
            signup("  " + mixed + " ").andExpect(status().isNoContent());

            String stored = mixed.toLowerCase(java.util.Locale.ROOT);
            assertThat(memberRepository.findByLoginId(stored)).get()
                    .extracting(member -> member.getLoginId()).isEqualTo(stored);
            loginRequest(mixed, "Signup123!").andExpect(status().isOk());
            loginRequest(" " + stored.toUpperCase(java.util.Locale.ROOT), "Signup123!").andExpect(status().isOk());
            checkEmail(mixed.toUpperCase(java.util.Locale.ROOT))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.exists").value(true));
        }

        @Test
        @DisplayName("한글 도메인은 punycode(xn--) 로 받는다, 영문·숫자·기호 로컬 부분은 그대로")
        void punycodeDomainAccepted() throws Exception {
            String id = "user+tag." + UUID.randomUUID().toString().substring(0, 6) + "@xn--3e0b707e.xn--3e0b707e";

            signup(id).andExpect(status().isNoContent());
            loginRequest(id, "Signup123!").andExpect(status().isOk());
        }

        @Test
        @DisplayName("기존 회원(테스트 회원)은 그대로 로그인된다")
        void existingMembersStillLogIn() throws Exception {
            loginRequest(testLoginId, TEST_PASSWORD).andExpect(status().isOk());
        }
    }
}
