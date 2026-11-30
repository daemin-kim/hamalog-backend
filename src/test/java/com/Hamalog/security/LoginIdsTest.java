package com.Hamalog.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.Hamalog.dto.auth.request.EmailCheckRequest;
import com.Hamalog.dto.auth.request.LoginRequest;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

@DisplayName("로그인 ID 규칙 (LoginIds)")
class LoginIdsTest {

    @Nested
    @DisplayName("받는 형식 (ASCII 이메일)")
    class Format {

        @ParameterizedTest
        @ValueSource(strings = {"user@example.com", "a.b+c_d-e@sub.example.co.kr", "x@xn--3e0b707e.xn--3e0b707e",
                "demo@hamalog.local", "kakao_123@oauth2.internal", "o'brien!#$%&*=?^`{|}~@example.org"})
        @DisplayName("출력 가능한 ASCII 로컬 부분 + 영문·숫자·점·하이픈 도메인 + 영문 또는 punycode TLD")
        void accepted(String loginId) {
            assertThat(LoginIds.isAcceptable(LoginIds.normalize(loginId))).isTrue();
        }

        @ParameterizedTest
        @ValueSource(strings = {
                "gl\u06DEass@hamalog.com", "gla\u00DF@hamalog.com", "glass\u0661@hamalog.com", "glass@h\u0363malog.com",
                "\uFF47lass@hamalog.com", "glass\u200B@hamalog.com", "gla ss@hamalog.com", "glass@한국.kr",
                "kakao_1@oauth2.\u0365nternal", "a@b@example.com", "noatsign", "user@localhost", "user@example.c",
                "user@exa_mple.com", "user@example.123", "tab\t@example.com"})
        @DisplayName("공백·제어·비ASCII(무시 문자·\u00DF·다른 숫자·결합 글자·전각·한글 도메인)·@ 두 개·TLD 없음은 거절")
        void rejected(String loginId) {
            assertThat(LoginIds.isAcceptable(LoginIds.normalize(loginId))).isFalse();
        }

        @Test
        @DisplayName("최대 100자")
        void maxLength() {
            String atLimit = "a".repeat(88) + "@example.com";
            assertThat(atLimit).hasSize(100);
            assertThat(LoginIds.isAcceptable(atLimit)).isTrue();
            assertThat(LoginIds.isAcceptable("a" + atLimit)).isFalse();
            assertThat(LoginIds.isAcceptable(null)).isFalse();
        }
    }

    @Test
    @DisplayName("정규화: 앞뒤 공백 제거 + 소문자, null 은 그대로")
    void normalize() {
        assertThat(LoginIds.normalize("  User@Example.COM \t")).isEqualTo("user@example.com");
        assertThat(LoginIds.normalize(null)).isNull();
    }

    @Test
    @DisplayName("요청 DTO 는 정규화한 값을 검사·보관한다 (대문자·공백은 통과, 비ASCII 는 loginId 위반)")
    void requestDtosNormalizeBeforeValidation() {
        Validator validator = Validation.buildDefaultValidatorFactory().getValidator();

        LoginRequest login = new LoginRequest(" User@Example.com ", "Password1!");
        assertThat(login.loginId()).isEqualTo("user@example.com");
        assertThat(validator.validate(login)).isEmpty();
        assertThat(validator.validate(new LoginRequest("gl\u06DEass@hamalog.com", "Password1!")))
                .extracting(violation -> violation.getPropertyPath().toString()).containsExactly("loginId");
        assertThat(validator.validate(new EmailCheckRequest("glass@h\u0363malog.com")))
                .extracting(violation -> violation.getPropertyPath().toString()).contains("loginId");
    }

    @Test
    @DisplayName("비교용 정규형·예약 도메인 검사는 그대로 (형식 검사 전 단계용)")
    void canonicalAndReserved() {
        assertThat(LoginIds.canonical(" Victím@Example.com ")).isEqualTo("victim@example.com");
        assertThat(LoginIds.isReservedSocialLoginId("KAKAO_1@OAUTH2.INTERNAL")).isTrue();
        assertThat(LoginIds.isReservedSocialLoginId("x@sub.oauth2.internal.")).isTrue();
        assertThat(LoginIds.isReservedSocialLoginId("x@oauth2.internal.example.com")).isFalse();
    }
}
